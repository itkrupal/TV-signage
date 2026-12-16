"""Application wiring: services, background threads, security middleware and the route table."""
from __future__ import annotations

import ipaddress
import json
import logging
import logging.handlers
import os
import re
import signal
import sys
import threading
import subprocess
import time
from pathlib import Path

from . import VERSION
from .auth import COOKIE, Auth
from .backup import Backups
from .config import Config, MEDIA_CATEGORIES
from .content import CLOCK_LAYOUTS, DATE_FORMATS, FITS, THEMES, TRANSITIONS, Content, all_timezones
from .db import Database
from .displays import DisplayManager
from .events import EventLog, Hub
from .manifest import ManifestService
from .media import MediaService
from .player import PlayerManager, browser_version, find_browser
from .system import Metrics, hardware_video_check
from .web import (FileResponse, HTTPError, Response, Router, StreamResponse, json_response, make_server,
                  safe_join)

log = logging.getLogger("kpcc")
router = Router()
R = router.route

ADMIN_CSP = ("default-src 'self'; img-src 'self' data: blob:; media-src 'self' blob:; style-src 'self' 'unsafe-inline'; "
             "script-src 'self'; frame-src 'self'; connect-src 'self'; font-src 'self'; object-src 'none'; "
             "base-uri 'self'; form-action 'self'; frame-ancestors 'self'")


def setup_logging(config: Config):
    level = getattr(logging, str(config.get("log_level", "INFO")).upper(), logging.INFO)
    root = logging.getLogger()
    root.setLevel(level)
    fmt = logging.Formatter("%(asctime)s %(levelname)-7s %(name)s: %(message)s")
    if not any(isinstance(h, logging.handlers.RotatingFileHandler) for h in root.handlers):
        fh = logging.handlers.RotatingFileHandler(config.logs_dir / "kpcc.log", maxBytes=5 * 1024 * 1024,
                                                  backupCount=5, encoding="utf-8")
        fh.setFormatter(fmt)
        root.addHandler(fh)
        sh = logging.StreamHandler(sys.stderr)
        sh.setFormatter(fmt)
        root.addHandler(sh)


class App:
    def __init__(self, config: Config | None = None):
        self.config = config or Config()
        setup_logging(self.config)
        self.db = Database(self.config.db_path)
        self.hub = Hub()
        self.events = EventLog(self.db, self.hub)
        self.auth = Auth(self.db, self.config)
        self.media = MediaService(self)
        self.content = Content(self)
        self.manifest = ManifestService(self)
        self.displays = DisplayManager(self)
        self.player = PlayerManager(self)
        self.metrics = Metrics(self)
        from .net import NetService
        from .audio import AudioService
        self.net = NetService(self)
        self.audio = AudioService(self)
        from .capture import CaptureService
        self.capture = CaptureService(self)
        self.backups = Backups(self)
        self.stop_event = threading.Event()
        self.started = time.time()
        self.router = router
        self._networks = None
        self.server = None

    # --------------------------------------------------------- lifecycle
    def content_changed(self):
        self.manifest.notify_changed()

    def init(self, demo: bool = True):
        problems = self.config.ensure_media_dirs()
        for p in problems:
            self.events.error("storage", p)
        pw = self.auth.ensure_admin()
        if pw:
            msg = (f"Initial admin account created — username: admin  password: {pw}  "
                   f"(also saved to {self.config.config_dir / 'initial-admin-password.txt'})")
            print("\n" + "=" * 78 + f"\n  {msg}\n" + "=" * 78 + "\n", flush=True)
            self.events.info("setup", "Initial administrator account created")
        if demo:
            try:
                from .demo import install_demo
                install_demo(self)
            except Exception as e:
                self.events.error("setup", f"Demo content could not be created: {e}")
        if not self.db.value("SELECT COUNT(*) FROM screens"):
            self.content.create_screen({"name": "Reception TV"})
        self.media.validate_files()
        try:
            self.content.upgrade_data()
        except Exception as e:
            self.events.error("setup", f"Data upgrade failed: {e}")

    def client_allowed(self, ip: str) -> bool:
        if self._networks is None:
            nets = []
            for n in self.config.get("allowed_networks") or []:
                try:
                    nets.append(ipaddress.ip_network(n, strict=False))
                except ValueError:
                    log.warning("ignoring invalid allowed network %s", n)
            self._networks = nets
        try:
            addr = ipaddress.ip_address(ip)
        except ValueError:
            return False
        if addr.version == 6 and addr.ipv4_mapped:
            addr = addr.ipv4_mapped
        return addr.is_loopback or any(addr in n for n in self._networks)

    def _thread(self, target, name):
        t = threading.Thread(target=target, args=(self.stop_event,), name=name, daemon=True)
        t.start()
        return t

    def maintenance(self, stop):
        while not stop.is_set():
            try:
                self.events.prune()
                self.media.validate_files()
                self.db.execute("DELETE FROM sessions WHERE expires_at < ?", (time.time(),))
                self.db.execute("PRAGMA wal_checkpoint(PASSIVE)")
            except Exception as e:
                log.warning("maintenance: %s", e)
            stop.wait(3600)

    def serve(self, host: str | None = None, port: int | None = None):
        host = host or self.config.get("bind_host", "0.0.0.0")
        port = int(port or self.config.get("port", 8080))
        self.server = make_server(self, host, port)
        self.events.info("system", f"KPCC Signage {VERSION} listening on http://{host}:{port} "
                                   f"(player control: {self.player.mode})")
        self.displays.on_change(self.player.on_displays_changed)
        for target, name in ((self.manifest.run, "manifest"), (self.metrics.run, "metrics"),
                             (self.player.watchdog, "watchdog"), (self.displays.watch, "displays"),
                             (self.backups.run, "backups"), (self.maintenance, "maintenance"),
                             (self.net.run, "network"), (self.audio.run, "audio")):
            self._thread(target, name)

        def delayed_start():
            time.sleep(1.0)
            self.displays.reapply_profile("startup")
            self.player.autostart()
        threading.Thread(target=delayed_start, daemon=True).start()

        def on_signal(signum, _frame):
            log.info("signal %s received, shutting down", signum)
            self.stop_event.set()
            threading.Thread(target=self.server.shutdown, daemon=True).start()
        signal.signal(signal.SIGTERM, on_signal)
        signal.signal(signal.SIGINT, on_signal)
        try:
            self.server.serve_forever(poll_interval=0.5)
        finally:
            self.stop_event.set()
            self.player.stop_all()
            self.server.server_close()
            self.events.info("system", "Backend stopped")

    # ---------------------------------------------------------- dispatch
    def handle(self, req):
        path = req.path
        if path.startswith("/api/") or path.startswith("/media/"):
            m = self.router.match(req.method, path)
            if not m:
                raise HTTPError(404, "Not found")
            func, level, params = m
            req.params = params
            self.authorize(req, level)
            return func(self, req, **params)
        return self.static(req)

    def authorize(self, req, level: str):
        token = req.cookies.get(COOKIE)
        if level == "public":
            req.user = self.auth.user_for_token(token)
            return
        player_ok = req.query.get("token") == self.config.get("player_token") or \
            req.headers.get("X-KPCC-Token") == self.config.get("player_token")
        if level == "internal":
            if not (req.is_local and player_ok):
                raise HTTPError(403, "Internal endpoint")
            return
        if level == "player" and (req.is_local or player_ok):
            return
        user = self.auth.user_for_token(token)
        if not user:
            raise HTTPError(401, "Authentication required")
        req.user = user
        if req.method in ("POST", "PUT", "PATCH", "DELETE"):
            origin = req.headers.get("Origin")
            host = req.headers.get("Host")
            if origin and host and re.sub(r"^https?://", "", origin) != host:
                raise HTTPError(403, "Cross-origin request refused")
            if user["must_change"] and not req.path.startswith("/api/auth/"):
                raise HTTPError(403, "Change the initial password before making changes", {"must_change": True})

    def static(self, req):
        p = req.path
        if p in ("/", ""):
            return Response("", 302, headers={"Location": "/admin/"})
        if p == "/admin":
            return Response("", 302, headers={"Location": "/admin/"})
        if p == "/player":
            return Response("", 302, headers={"Location": "/player/" + ("?" + req.handler.path.split("?", 1)[1]
                                                                       if "?" in req.handler.path else "")})
        sd = self.config.static_dir
        if p.startswith("/admin/"):
            rel = p[len("/admin/"):]
            f = safe_join(sd / "admin", rel) if rel and "." in rel.rsplit("/", 1)[-1] else sd / "admin" / "index.html"
            resp = FileResponse(f, cache="no-cache")
            return resp
        if p.startswith("/player/"):
            rel = p[len("/player/"):]
            f = safe_join(sd / "player", rel) if rel else sd / "player" / "index.html"
            return FileResponse(f, cache="no-cache")
        if p.startswith("/static/"):
            f = safe_join(sd, p[len("/static/"):])
            cache = "public, max-age=604800, immutable" if "/fonts/" in p or "/vendor/" in p else "no-cache"
            return FileResponse(f, cache=cache)
        if p == "/favicon.ico":
            return FileResponse(sd / "admin" / "favicon.svg", "image/svg+xml", cache="public, max-age=86400")
        raise HTTPError(404, "Not found")


# ======================================================================
#                                  ROUTES
# ======================================================================
def _int(v, default=None):
    try:
        return int(v)
    except (TypeError, ValueError):
        return default


_assets = {"at": 0.0, "v": ""}


def assets_version(app) -> str:
    """Fingerprint of the admin/player files, so open pages can notice an update and reload."""
    if time.time() - _assets["at"] > 20:
        import hashlib
        h = hashlib.sha1()
        for f in sorted(app.config.static_dir.rglob("*")):
            if f.is_file() and "/fonts/" not in str(f) and "/vendor/" not in str(f):
                st = f.stat()
                h.update(f"{f}:{st.st_mtime_ns}:{st.st_size}".encode())
        _assets.update(at=time.time(), v=h.hexdigest()[:12])
    return _assets["v"]


@R("GET", "/api/health", auth="public")
def health(app, req):
    return {"ok": True, "service": "kpcc-signage", "version": VERSION, "assets": assets_version(app),
            "time": time.time(), "tz": time.strftime("%Z")}


@R("GET", "/api/discover", auth="public")
def discover(app, req):
    """Identity for LAN discovery (the mobile app scans the subnet and calls this): who we are and,
    without signing in, a one-word state per screen. Nothing here reveals content or configuration."""
    screens = []
    for s in app.content.screens():
        try:
            playback = app.player.status(s["id"])["playback"]
        except Exception:
            playback = "unknown"
        screens.append({"id": s["id"], "name": s["name"], "enabled": bool(s.get("enabled", True)), "playback": playback})
    return {"service": "kpcc-signage", "name": app.db.get_setting("system_name", "KPCC Signage"), "version": VERSION,
            "port": app.server.server_address[1] if app.server else int(app.config.get("port", 8080)), "time": time.time(), "screens": screens}


# ---------------------------------------------------------------- auth
@R("POST", "/api/auth/login", auth="public")
def login(app, req):
    d = req.json()
    token, max_age, user = app.auth.login(d.get("username"), d.get("password"), req.client_ip,
                                          req.headers.get("User-Agent", ""), bool(d.get("remember")))
    resp = json_response({"user": user})
    resp.set_cookie(COOKIE, token, max_age=max_age, secure=bool(app.config.get("cookie_secure")))
    app.events.info("auth", f"Administrator '{user['username']}' signed in from {req.client_ip}")
    return resp


@R("POST", "/api/auth/logout", auth="public")
def logout(app, req):
    app.auth.logout(req.cookies.get(COOKIE))
    resp = json_response({"ok": True})
    resp.set_cookie(COOKIE, "", max_age=0)
    return resp


@R("GET", "/api/auth/me", auth="public")
def me(app, req):
    return {"user": req.user, "system_name": app.db.get_setting("system_name", "KPCC Signage")}


@R("POST", "/api/auth/password")
def change_password(app, req):
    d = req.json()
    app.auth.change_password(req.user["id"], d.get("current"), d.get("new"))
    app.events.info("auth", f"Password changed for '{req.user['username']}'")
    return {"ok": True}


# ------------------------------------------------------------ overview
def _screen_summary(app, s):
    st = app.player.status(s["id"])
    try:
        m = app.manifest.build(s["id"])
        playlist, source, n = m["playlist"], m["source"], len(m["items"])
    except Exception:
        playlist, source, n = None, None, 0
    return {"screen": s, "status": st, "playlist": playlist, "source": source, "items": n,
            "override": app.content.override(s["id"]),
            "target": app.displays.resolve_target(s)}


@R("GET", "/api/overview")
def overview(app, req):
    disp = app.displays.state()
    return {
        "app": {"version": VERSION, "started": app.started, "uptime": time.time() - app.started,
                "player_mode": app.player.mode, "system_name": app.db.get_setting("system_name", "KPCC Signage")},
        "screens": [_screen_summary(app, s) for s in app.content.screens()],
        "storage": app.media.storage(),
        "net": app.net.state(),
        "metrics": app.metrics.latest or app.metrics.sample(),
        "history": list(app.metrics.history)[-60:],
        "displays": {"backend": disp["backend"], "count": len(disp["monitors"]), "mirrored": disp.get("mirrored"),
                     "monitors": [{k: m.get(k) for k in ("connector", "display_name", "primary", "enabled")}
                                  | {"mode": (m.get("current_mode") or {}).get("id")} for m in disp["monitors"]]},
        "counts": {"playlists": app.db.value("SELECT COUNT(*) FROM playlists"),
                   "schedules": app.db.value("SELECT COUNT(*) FROM schedules WHERE enabled=1"),
                   "boards": app.db.value("SELECT COUNT(*) FROM clock_boards")},
        "events": app.db.all("SELECT * FROM event_log ORDER BY id DESC LIMIT 12"),
    }


@R("GET", "/api/admin/events")
def admin_events(app, req):
    def initial():
        yield "hello", {"t": time.time(), "version": VERSION, "assets": assets_version(app)}
    return StreamResponse(app.hub.stream("admin", initial, stop=app.stop_event))


# --------------------------------------------------------------- media
@R("GET", "/api/media")
def media_list(app, req):
    return {"items": app.media.list(req.query), "categories": MEDIA_CATEGORIES}


@R("GET", "/api/media/browse")
def media_browse(app, req):
    return app.media.browse(req.query.get("path", ""))


@R("POST", "/api/media/scan")
def media_scan(app, req):
    r = app.media.scan()
    app.events.info("media", f"Library scan: {r['added']} added, {r['missing']} missing, {r['restored']} restored")
    return r


@R("PUT", "/api/media/upload")
def media_upload(app, req):
    return app.media.import_upload(req, req.query.get("filename", ""), req.query.get("category"),
                                   req.query.get("title"))


@R("GET", "/api/media/{id:int}")
def media_get(app, req, id):
    return app.media.detail(id)


@R("PATCH", "/api/media/{id:int}")
def media_patch(app, req, id):
    return app.media.update(id, req.json())


@R("POST", "/api/media/delete")
def media_delete_many(app, req):
    d = req.json()
    if not isinstance(d.get("ids"), list) or not d["ids"]:
        raise HTTPError(400, "Choose the files to delete")
    r = app.media.delete_many(d["ids"], bool(d.get("force")))
    if r["deleted"]:
        app.events.info("media", f"Deleted {len(r['deleted'])} file(s) from the library")
    return r


@R("DELETE", "/api/media/{id:int}")
def media_delete(app, req, id):
    return app.media.delete(id, req.query.get("force") == "1")


PLACEHOLDER_SVG = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 360"><rect width="640" height="360" '
                   'fill="#111827"/><path d="M270 140l110 40-110 40z" fill="#4b5563"/></svg>')


@R("GET", "/api/media/{id:int}/thumbnail", auth="player")
def media_thumb(app, req, id):
    p = app.media.thumbnail(id)
    if not p:
        return Response(PLACEHOLDER_SVG, 200, "image/svg+xml", {"Cache-Control": "no-cache"})
    return FileResponse(p, "image/jpeg", cache="public, max-age=31536000, immutable")


@R("GET", "/media/{id:int}/{name}", auth="player")
def media_file(app, req, id, name):
    row = app.media.get(id)
    p = app.media.abs_path(row)
    if not p.is_file():
        raise HTTPError(404, "Media file missing on disk")
    return FileResponse(p, row["mime"], cache="public, max-age=86400")


@R("GET", "/api/storage")
def storage_get(app, req):
    return app.media.storage()


@R("PUT", "/api/storage")
def storage_put(app, req):
    d = req.json()
    return app.media.change_root(d.get("media_root"), bool(d.get("migrate")))


# ----------------------------------------------------------- playlists
@R("GET", "/api/playlists")
def pl_list(app, req):
    return {"items": app.content.playlists()}


@R("POST", "/api/playlists")
def pl_create(app, req):
    return app.content.create_playlist(req.json())


@R("GET", "/api/playlists/{id:int}")
def pl_get(app, req, id):
    return app.content.playlist(id)


@R("PUT", "/api/playlists/{id:int}")
def pl_put(app, req, id):
    p = app.content.update_playlist(id, req.json())
    app.events.info("playlists", f"Playlist '{p['name']}' saved ({len(p['items'])} items)")
    return p


@R("DELETE", "/api/playlists/{id:int}")
def pl_delete(app, req, id):
    app.content.delete_playlist(id)
    return {"ok": True}


@R("POST", "/api/playlists/{id:int}/append")
def pl_append(app, req, id):
    p = app.content.append_media(id, req.json().get("media_ids"))
    if p["added"]:
        app.events.info("playlists", f"{p['added']} uploaded file(s) added to playlist '{p['name']}'")
    return p


@R("POST", "/api/playlists/{id:int}/duplicate")
def pl_dup(app, req, id):
    return app.content.duplicate_playlist(id)


@R("POST", "/api/playlists/{id:int}/default")
def pl_default(app, req, id):
    return app.content.set_default_playlist(id)


# -------------------------------------------------------------- clocks
@R("GET", "/api/clocks")
def clocks_list(app, req):
    return {"items": app.content.boards(), "layouts": CLOCK_LAYOUTS, "date_formats": DATE_FORMATS, "themes": THEMES}


@R("GET", "/api/clocks/cities")
def clocks_cities(app, req):
    data = json.loads((Path(__file__).parent / "data" / "cities.json").read_text())
    return {"cities": data, "timezones": all_timezones()}


@R("POST", "/api/clocks")
def clocks_create(app, req):
    return app.content.create_board(req.json())


@R("GET", "/api/clocks/{id:int}")
def clocks_get(app, req, id):
    return app.content.board(id)


@R("PUT", "/api/clocks/{id:int}")
def clocks_put(app, req, id):
    return app.content.update_board(id, req.json())


@R("DELETE", "/api/clocks/{id:int}")
def clocks_delete(app, req, id):
    app.content.delete_board(id)
    return {"ok": True}


# ------------------------------------------------------------- screens
@R("GET", "/api/screens")
def screens_list(app, req):
    return {"items": [_screen_summary(app, s) for s in app.content.screens()],
            "themes": THEMES, "transitions": TRANSITIONS, "fits": FITS}


@R("POST", "/api/screens")
def screens_create(app, req):
    return app.content.create_screen(req.json())


@R("GET", "/api/screens/{id:int}")
def screens_get(app, req, id):
    return _screen_summary(app, app.content.screen(id))


@R("PUT", "/api/screens/{id:int}")
def screens_put(app, req, id):
    s = app.content.update_screen(id, req.json())
    app.events.info("screens", f"Screen '{s['name']}' settings saved")
    return _screen_summary(app, s)


@R("DELETE", "/api/screens/{id:int}")
def screens_delete(app, req, id):
    app.content.delete_screen(id)
    return {"ok": True}


@R("POST", "/api/screens/{id:int}/player/{action}")
def screens_player(app, req, id, action):
    app.content.screen(id)
    pm = app.player
    if action == "start":
        pm.start(id)
    elif action == "stop":
        pm.stop(id)
    elif action == "restart":
        pm.restart(id, f"admin request from {req.client_ip}")
    elif action in ("reload", "next", "previous", "apply_now", "identify"):
        pm.command(id, action)
        app.events.info("player", f"Command '{action}' sent to screen {id}")
    else:
        raise HTTPError(400, "Unknown player action")
    return pm.status(id)


@R("POST", "/api/screens/{id:int}/override")
def screens_override(app, req, id):
    """'Switch channel now': play a playlist (or a pasted link) right away, for a while or until stopped."""
    d = req.json()
    if d.get("url"):
        from .content import parse_stream_url
        parse_stream_url(d["url"])
        pid = app.content.quick_stream_playlist(d["url"], d.get("muted"))["id"]
    else:
        pid = _int(d.get("playlist_id"))
        if not pid:
            raise HTTPError(400, "Choose a playlist or paste a link")
    ov = app.content.set_override(id, pid, d.get("minutes"))
    app.events.info("schedule", f"Screen {id} switched to '{ov['playlist_name']}'"
                    + (f" for {int(round((ov['until'] - ov['started']) / 60))} min" if ov["until"] else " until stopped"))
    app.player.command(id, "apply_now")
    return ov


@R("DELETE", "/api/screens/{id:int}/override")
def screens_override_clear(app, req, id):
    app.content.clear_override(id)
    app.events.info("schedule", f"Screen {id} returned to its normal schedule")
    app.player.command(id, "apply_now")
    return {"ok": True}


@R("POST", "/api/playlists/design-preview")
def pl_design_preview(app, req):
    """Resolves an unsaved screen design so the admin can show it live in the preview."""
    d = app.content.clean_design(req.json().get("design"))
    boards = {}

    def use_board(bid):
        try:
            b = app.content.board(bid)
        except Exception:
            return None
        b["settings"]["background_media"] = app.manifest._media(b["settings"]["background"].get("media_id"))
        boards[bid] = {"id": b["id"], "name": b["name"], "cities": b["cities"], "settings": b["settings"]}
        return bid
    return {"design": app.manifest.resolve_design(d, use_board), "boards": {str(k): v for k, v in boards.items()}}


@R("GET", "/api/capture/devices")
def capture_devices(app, req):
    """Video capture devices (USB capture cards, webcams) connected to the signage PC, with their sound inputs."""
    from .capture import devices
    return {"items": devices()}


@R("GET", "/api/capture/preview")
def capture_preview(app, req):
    """Live MJPEG picture of a capture card for the admin (<img src>)."""
    from .web import PipeResponse
    return PipeResponse("multipart/x-mixed-replace;boundary=kpccframe", app.capture.video_preview(req.query.get("node", "")))


@R("GET", "/api/capture/audio")
def capture_audio(app, req):
    """Live sound of a capture card as an MP3 stream (<audio src>)."""
    from .web import PipeResponse
    return PipeResponse("audio/mpeg", app.capture.audio_preview(req.query.get("node", "")))


@R("POST", "/api/capture/stop")
def capture_stop(app, req):
    app.capture.stop()
    return {"ok": True}


@R("GET", "/api/capture/probe")
def capture_probe(app, req):
    return app.capture.probe(req.query.get("node", ""))


@R("POST", "/api/capture/show")
def capture_show(app, req):
    """'Show on TV now': puts the capture card on a screen for a few minutes (an override, like Switch channel)."""
    from .capture import find
    d = req.json()
    sid = _int(d.get("screen_id")) or 1
    dev = find(str(d.get("node") or ""))
    app.capture.stop()  # the TV needs the card for itself
    item = {"type": "capture", "title": f"Capture test · {dev['name']}"[:120], "duration": None, "enabled": True,
            "options": {"device": "" if dev["node"] == "fake" else dev["name"].split(":")[0].strip(), "audio": d.get("audio", True) is not False,
                        "skip_black": False, "fit": d.get("fit") or "contain", "frame": "full",
                        "rotate": d.get("rotate") or 0, "crop": "auto" if d.get("crop") == "auto" else "none"}}
    pid = app.db.get_setting("capture_test_playlist_id")
    if pid and app.db.one("SELECT 1 FROM playlists WHERE id=?", (pid,)):
        app.content.update_playlist(pid, {"items": [item]})
    else:
        pid = app.content.create_playlist({"name": "Capture test", "description": "Used by Capture → Show on TV. Safe to delete.",
                                           "items": [item]})["id"]
        app.db.set_setting("capture_test_playlist_id", pid)
    ov = app.content.set_override(sid, pid, d.get("minutes") or 5)
    app.events.info("capture", f"Capture card '{dev['name']}' shown on screen {sid} for a test")
    app.player.command(sid, "apply_now")
    return ov


@R("GET", "/api/youtube/lives")
def youtube_lives(app, req):
    """Live (and upcoming) streams of a YouTube channel, to pick one for a playlist item."""
    from .youtube import live_streams
    return live_streams(req.query.get("channel", ""))


@R("POST", "/api/stream/check")
def stream_check(app, req):
    from .content import parse_stream_url
    return parse_stream_url(req.json().get("url"))


@R("GET", "/api/screens/{id:int}/status")
def screens_status(app, req, id):
    return app.player.status(id)


# ----------------------------------------------------------- schedules
@R("GET", "/api/schedules")
def sched_list(app, req):
    active = {}
    for s in app.content.screens():
        pid, reason, sch = app.content.active_playlist(s)
        active[s["id"]] = {"playlist_id": pid, "reason": reason, "schedule_id": sch["id"] if sch else None}
        active[s["id"]]["override"] = app.content.override(s["id"])
    return {"items": app.content.schedules(), "active": active, "now": time.time()}


@R("POST", "/api/schedules")
def sched_create(app, req):
    return app.content.create_schedule(req.json())


@R("PUT", "/api/schedules/{id:int}")
def sched_put(app, req, id):
    return app.content.update_schedule(id, req.json())


@R("DELETE", "/api/schedules/{id:int}")
def sched_delete(app, req, id):
    app.content.delete_schedule(id)
    return {"ok": True}


# ------------------------------------------------------------ displays
@R("GET", "/api/displays")
def displays_get(app, req):
    st = app.displays.state(max_age=0 if req.query.get("refresh") else 3)
    return {**st, "profile": app.db.get_setting("display_profile"),
            "screens": [{"id": s["id"], "name": s["name"], "target": s["target"],
                         "resolved": app.displays.resolve_target(s)} for s in app.content.screens()]}


@R("POST", "/api/displays/apply")
def displays_apply(app, req):
    st = app.displays.apply(req.json())
    return st


@R("DELETE", "/api/displays/profile")
def displays_profile_delete(app, req):
    app.db.set_setting("display_profile", None)
    return {"ok": True}


# ------------------------------------------------------------ settings
SETTING_KEYS = {"bind_host", "port", "allowed_networks", "session_hours", "max_upload_mb", "browser",
                "hw_video_flags", "browser_extra_flags", "cookie_secure", "log_level", "relogin_seconds"}


@R("GET", "/api/settings")
def settings_get(app, req):
    cfg = {k: app.config.get(k) for k in SETTING_KEYS}
    browser = find_browser(app.config.get("browser", "auto"))
    return {"config": cfg, "system_name": app.db.get_setting("system_name", "KPCC Signage"),
            "session_tweaks": app.db.get_setting("session_tweaks", True),
            "paths": {"base": str(app.config.base), "media_root": str(app.config.media_root),
                      "database": str(app.config.db_path), "logs": str(app.config.logs_dir),
                      "backups": str(app.config.backups_dir), "thumbnails": str(app.config.thumbnails_dir),
                      "app": str(app.config.app_dir)},
            "player_token": app.config.get("player_token"), "browser": browser,
            "version": VERSION, "backup": app.backups.settings(), "player_mode": app.player.mode,
            "login_guard": _login_guard_state()}


def _login_guard_state() -> str:
    """Whether the root 'sign back in after sign-out' service (scripts/kiosk-login-guard.sh) is running."""
    try:
        r = subprocess.run(["systemctl", "is-active", "kpcc-relogin.service"], capture_output=True, text=True, timeout=5)
        return r.stdout.strip() or "unknown"
    except Exception:
        return "unknown"


@R("PUT", "/api/settings")
def settings_put(app, req):
    d = req.json()
    cfg = d.get("config") or {}
    upd = {}
    restart_needed = False
    for k, v in cfg.items():
        if k not in SETTING_KEYS:
            continue
        if k == "port":
            v = _int(v)
            if not v or not 1024 <= v <= 65535:
                raise HTTPError(400, "Port must be between 1024 and 65535")
        if k == "bind_host":
            try:
                ipaddress.ip_address(v)
            except ValueError:
                raise HTTPError(400, "Bind address must be an IP address (0.0.0.0 = all LAN interfaces, "
                                     "127.0.0.1 = this PC only)")
        if k == "allowed_networks":
            if not isinstance(v, list) or not v:
                raise HTTPError(400, "Allowed networks must be a non-empty list")
            for n in v:
                try:
                    net = ipaddress.ip_network(n, strict=False)
                except ValueError:
                    raise HTTPError(400, f"Invalid network '{n}'")
                if net.prefixlen == 0:
                    raise HTTPError(400, "Allowing every address (0.0.0.0/0) would expose the admin to the internet")
        if k == "relogin_seconds":
            v = _int(v)
            if not v or not 5 <= v <= 600:
                raise HTTPError(400, "Sign-back-in delay must be between 5 and 600 seconds")
        if k in ("session_hours", "max_upload_mb"):
            v = _int(v)
            if not v or v < 1:
                raise HTTPError(400, f"{k} must be a positive number")
        if k == "browser_extra_flags":
            v = [f for f in (v if isinstance(v, list) else str(v).split()) if f.startswith("--")]
        if k == "log_level" and v not in ("DEBUG", "INFO", "WARNING", "ERROR"):
            raise HTTPError(400, "Unknown log level")
        if app.config.get(k) != v:
            upd[k] = v
            if k in ("bind_host", "port"):
                restart_needed = True
    if upd:
        app.config.update(**upd)
        app._networks = None
        app.events.info("settings", "Settings changed: " + ", ".join(upd))
    if "system_name" in d:
        app.db.set_setting("system_name", str(d["system_name"])[:60] or "KPCC Signage")
    if "session_tweaks" in d:
        app.db.set_setting("session_tweaks", bool(d["session_tweaks"]))
    if "backup" in d:
        b = {**app.backups.settings(), **(d["backup"] or {})}
        if not re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", str(b["time"])):
            raise HTTPError(400, "Backup time must be HH:MM")
        b["keep"] = max(1, min(365, _int(b["keep"], 14)))
        app.db.set_setting("backup", {"time": b["time"], "keep": b["keep"], "enabled": bool(b["enabled"])})
    out = settings_get(app, req)
    out["restart_needed"] = restart_needed
    return out


@R("POST", "/api/settings/regenerate-token")
def settings_token(app, req):
    import secrets
    app.config.update(player_token=secrets.token_urlsafe(24))
    app.events.warning("settings", "Player token regenerated — players will be relaunched")
    for s in app.content.screens():
        app.player.relaunch_if_running(s["id"], "player token changed")
    return {"player_token": app.config.get("player_token")}


@R("POST", "/api/system/restart-backend")
def restart_backend(app, req):
    app.events.warning("system", f"Backend restart requested by {req.user['username']}")

    def later():
        time.sleep(0.7)
        if os.environ.get("INVOCATION_ID"):  # running under systemd: exit, Restart=always brings us back
            os.kill(os.getpid(), signal.SIGTERM)
        else:
            app.server.shutdown()
            app.server.server_close()
            os.execv(sys.executable, [sys.executable, *sys.orig_argv[1:]])
    threading.Thread(target=later, daemon=True).start()
    return {"ok": True}


# ---------------------------------------------------------------- logs
@R("GET", "/api/logs")
def logs_get(app, req):
    q = req.query
    sql, args = "SELECT * FROM event_log WHERE 1=1", []
    if q.get("level") in ("INFO", "WARNING", "ERROR"):
        levels = {"INFO": ("INFO", "WARNING", "ERROR"), "WARNING": ("WARNING", "ERROR"), "ERROR": ("ERROR",)}[q["level"]]
        sql += f" AND level IN ({','.join('?' * len(levels))})"
        args += levels
    if q.get("source"):
        sql += " AND source=?"
        args.append(q["source"])
    if q.get("q"):
        sql += " AND message LIKE ?"
        args.append(f"%{q['q']}%")
    if _int(q.get("before")):
        sql += " AND id < ?"
        args.append(_int(q["before"]))
    limit = max(1, min(500, _int(q.get("limit"), 200)))
    rows = app.db.all(sql + f" ORDER BY id DESC LIMIT {limit}", args)
    sources = [r["source"] for r in app.db.all("SELECT DISTINCT source FROM event_log ORDER BY source")]
    return {"items": rows, "sources": sources}


@R("GET", "/api/logs/file")
def logs_file(app, req):
    return FileResponse(app.config.logs_dir / "kpcc.log", "text/plain; charset=utf-8", download_name="kpcc.log")


# --------------------------------------------------------- diagnostics
_browser_version_cache = {}


@R("GET", "/api/diagnostics")
def diagnostics(app, req):
    b = find_browser(app.config.get("browser", "auto"))
    if b not in _browser_version_cache:
        _browser_version_cache[b] = browser_version(b)
    players = []
    for s in app.content.screens():
        players.append({"screen": {"id": s["id"], "name": s["name"]}, **app.player.status(s["id"]),
                        "restarts": app.player.restart_log.get(s["id"], [])})
    return {"system": app.metrics.summary(), "players": players,
            "browser": {"path": b, "version": _browser_version_cache.get(b)},
            "launch": app.player.launch_config(app.content.screens()[0]["id"]) if app.content.screens() else None}


@R("GET", "/api/diagnostics/hwvideo")
def diagnostics_hw(app, req):
    return hardware_video_check()


# ------------------------------------------------------------- backups
@R("GET", "/api/backups")
def backups_list(app, req):
    return {"items": app.backups.list(), "settings": app.backups.settings(), "dir": str(app.backups.dir)}


@R("POST", "/api/backups")
def backups_create(app, req):
    return app.backups.create("manual")


@R("GET", "/api/backups/{name}/download")
def backups_download(app, req, name):
    p = app.backups.path(name)
    return FileResponse(p, "application/gzip", download_name=p.name)


@R("POST", "/api/backups/{name}/restore")
def backups_restore(app, req, name):
    return app.backups.restore(name, bool(req.json().get("restore_config")))


@R("DELETE", "/api/backups/{name}")
def backups_delete(app, req, name):
    app.backups.delete(name)
    return {"ok": True}


# -------------------------------------------------------------- player
@R("GET", "/api/player/{id:int}/manifest", auth="player")
def player_manifest(app, req, id):
    return app.manifest.build(id, _int(req.query.get("playlist")))


@R("GET", "/api/player/{id:int}/events", auth="player")
def player_events(app, req, id):
    app.content.screen(id)
    preview = req.query.get("preview") == "1"

    def initial():
        yield "hello", {"t": time.time(), "server_version": VERSION, "preview": preview}
    if not preview and not app.player.heartbeats.get(id):
        app.events.info("player", f"Screen {id} player connected from {req.client_ip}")
    return StreamResponse(app.hub.stream(f"player:{id}", initial, stop=app.stop_event))


@R("GET", "/api/player/{id:int}/now", auth="player")
def player_now(app, req, id):
    return app.player.now(id)


@R("GET", "/api/player/{id:int}/net", auth="player")
def player_net(app, req, id):
    return app.net.current()


# --------------------------------------------------------------- audio
@R("GET", "/api/audio")
def audio_get(app, req):
    return {**app.audio.outputs(), **app.audio.volume()}


@R("PUT", "/api/audio")
def audio_put(app, req):
    d = req.json()
    try:
        out = app.audio.set_mode(d.get("mode", "follow"), d.get("profile"))
    except ValueError as e:
        raise HTTPError(400, str(e))
    if d.get("volume") is not None:
        app.audio.set_volume(d["volume"])
    return {**out, **app.audio.volume()}


@R("POST", "/api/audio/test")
def audio_test(app, req):
    try:
        app.audio.test_tone()
    except RuntimeError as e:
        raise HTTPError(500, str(e))
    return {"ok": True}


@R("POST", "/api/player/{id:int}/heartbeat", auth="player")
def player_heartbeat(app, req, id):
    d = req.json()
    app.player.heartbeat(id, d if isinstance(d, dict) else {}, req.query.get("preview") == "1")
    return {"ok": True, "t": time.time(), "assets": assets_version(app)}


@R("POST", "/api/player/{id:int}/error", auth="player")
def player_error(app, req, id):
    d = req.json()
    if req.query.get("preview") == "1":
        return {"ok": True}
    level = {"error": "ERROR", "info": "INFO"}.get(d.get("level"), "WARNING")
    app.events.write(level, f"player:{id}", str(d.get("message", "Player error"))[:500],
                     {k: d.get(k) for k in ("item_id", "media_id", "detail") if k in d})
    return {"ok": True}


@R("POST", "/api/player/{id:int}/capture-release", auth="player")
def player_capture_release(app, req, id):
    """The TV needs the capture card: stop the admin's live preview, which holds it."""
    app.capture.stop()
    app.events.info("capture", f"Screen {id} took over the capture card (admin preview stopped)")
    return {"ok": True}


@R("GET", "/api/internal/launch/{id:int}", auth="internal")
def internal_launch(app, req, id):
    return app.player.launch_config(id)


@R("POST", "/api/internal/closed/{id:int}", auth="internal")
def internal_closed(app, req, id):
    d = req.json()
    up = d.get("uptime") or 0
    app.events.warning("player", f"Signage window on screen {id} was closed (browser exit code {d.get('rc')}, after "
                                 f"{int(up // 60)} min {int(up % 60)} s) — reopening in {int(d.get('delay') or 0)} s")
    app.player.heartbeats.pop(id, None)
    app.player.closed_at[id] = (time.time(), float(d.get("delay") or 10))
    app.player.started_at[id] = time.time() + float(d.get("delay") or 10)  # heartbeat grace starts at reopen
    return {"ok": True}


@R("POST", "/api/internal/launched/{id:int}", auth="internal")
def internal_launched(app, req, id):
    app.player.mark_launched(id, req.json())
    return {"ok": True}
