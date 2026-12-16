"""Playlists, world-clock boards, signage screens and schedules."""
from __future__ import annotations

import copy
import datetime as dt
import json
import re
import time
import urllib.parse
import zoneinfo
from functools import lru_cache
from pathlib import Path

from .db import now
from .web import HTTPError

ITEM_TYPES = ("image", "video", "clock", "split", "promo", "youtube", "qr", "playlist", "capture")
CAPTURE_RESOLUTIONS = ("auto", "720", "1080", "2160")
TRANSITIONS = ("fade", "crossfade", "slide-left", "slide-up", "zoom", "blur", "none")
THEMES = ("corporate-dark", "premium-light", "minimal-black", "modern-gradient", "elegant-clock")
FITS = ("contain", "cover", "stretch")
CLOCK_LAYOUTS = ("grid", "hero", "list", "analog")
DATE_FORMATS = ("long", "medium", "short", "us", "iso", "none")
# analog dial designs (static/shared/dials.js) and the numerals shown on them
CLOCK_FACES = ("modern", "heritage", "classic", "midnight", "bold", "soft", "minimal")
CLOCK_NUMERALS = ("auto", "roman", "arabic", "quarters", "none")

SCREEN_DEFAULTS = {
    "theme": "corporate-dark",
    "transition": "fade",
    "transition_ms": 900,
    "image_duration": 12,
    "clock_duration": 30,
    "layout_duration": 20,
    "fit": "contain",
    "backdrop": "blur",
    "video": {"muted": False, "volume": 0.8, "max_seconds": 0},
    "background": {"type": "theme", "color": "#05070c", "media_id": None},
    "fallback": "primary",
    "autostart": True,
    "window_mode": "kiosk",
    "hide_cursor": True,
    "brand": {"name": "KPCC", "tagline": "Welcome", "logo_media_id": None},
    "idle": {"mode": "clock", "clock_board_id": None, "message": "Welcome"},
    "restart": {"daily_reload": "04:00", "watchdog_seconds": 90, "browser_restart": "", "reopen_seconds": 10},
    "resolution_hint": None,
    # background music plays for the whole screen, continuously, whatever playlist is on
    "music": {"enabled": False, "tracks": [], "volume": 0.6, "shuffle": False, "duck": True, "player_position": "bl"},
}

BOARD_DEFAULTS = {
    "layout": "grid",
    "hour12": False,
    "show_seconds": False,
    "date_format": "long",
    "theme": "elegant-clock",
    "background": {"type": "theme", "color": "#06080f", "gradient": "aurora", "media_id": None},
    "font_scale": 1.0,
    "title": "World Time",
    "subtitle": "",
    "show_flags": True,
    "show_offset": True,
    "show_daynight": True,
    "home_index": 0,
    "face": "modern",
    "numerals": "auto",
}

ITEM_OPTION_DEFAULTS = {
    "image": {"fit": None, "backdrop": None, "zoom": False},
    "video": {"fit": None, "muted": None, "play_full": True, "plays": 1, "volume": None},
    "clock": {},
    "split": {"clock_side": "right", "ratio": 0.36, "max_cities": 4, "fit": "contain", "headline": "", "caption": ""},
    "promo": {"title": "", "subtitle": "", "body": "", "footer": "", "badge": "", "media_side": "left",
              "accent": "", "show_clock": True, "fit": "cover"},
    # YouTube video / live / playlist, or a direct stream URL (MP4, WebM, HLS)
    "youtube": {"url": "", "muted": None, "start": 0, "captions": False, "fit": None, "volume": None},
    # live picture from a USB capture card (HDMI in); device "" = the first one the TV's PC finds
    "capture": {"device": "", "audio": True, "volume": None, "fit": "contain", "resolution": "auto", "skip_black": True,
                "rotate": 0, "crop": "none"},
}
# QR payload fields, shared by the "Scan me" slide and the screen-design overlay
QR_FIELDS = {"kind": "link", "url": "", "text": "", "name": "", "org": "", "phone": "", "email": "", "website": "",
             "address": "", "ssid": "", "password": "", "security": "WPA", "hidden": False, "wa_phone": "",
             "wa_message": "", "caption": ""}
ITEM_OPTION_DEFAULTS["qr"] = {**QR_FIELDS, "title": "Scan me", "subtitle": "", "accent": ""}
ITEM_OPTION_DEFAULTS["playlist"] = {"playlist_id": None}  # plays another playlist in this position (queues)
# every item may hide the playlist's screen-design zones while it plays ("full screen takeover")
for _o in ITEM_OPTION_DEFAULTS.values():
    _o["frame"] = "design"

DESIGN_LAYOUTS = ("full", "side", "bar", "lband")
DESIGN_DEFAULTS = {
    "layout": "full",
    "side": {"position": "right", "size": 0.26, "mode": "ads", "media_ids": [], "seconds": 8, "fit": "cover",
             "clock_board_id": None, "title": "", "text": ""},
    "bar": {"size": 0.09, "label": "NEWS", "text": "", "speed": 1.0, "show_clock": True, "style": "accent"},
    "logo": {"media_id": None, "position": "tr", "size": 0.09, "opacity": 0.92},
    # QR code overlay; `style` auto = follows the screen theme (dark or light), `opacity` = card background only
    # placement: "zone" = its own space (a block in the side panel, or its own column), "corner" = floating overlay
    "qr": {**QR_FIELDS, "enabled": False, "placement": "zone", "zone_pos": "bottom", "column_side": "right",
           "position": "br", "size": 0.18, "style": "auto", "opacity": 0.85, "hide_on_full": True},
}

_QR_LIMITS = {"url": 2000, "text": 1500, "name": 120, "org": 120, "phone": 40, "email": 120, "website": 300,
              "address": 300, "ssid": 64, "password": 64, "wa_phone": 20, "wa_message": 500, "caption": 80}


def clean_qr(o: dict, required: bool) -> dict:
    """Validates QR payload fields in place. `required` = the code is shown, so it must have content."""
    if o.get("kind") not in ("link", "text", "contact", "wifi", "whatsapp"):
        raise HTTPError(400, "Unknown QR code type")
    for k, n in _QR_LIMITS.items():
        o[k] = str(o.get(k) or "").strip()[:n]
    o["security"] = o.get("security") if o.get("security") in ("WPA", "WEP", "nopass") else "WPA"
    o["hidden"] = bool(o.get("hidden"))
    o["wa_phone"] = re.sub(r"[^0-9+]", "", o["wa_phone"])
    if required:
        k = o["kind"]
        missing = {"link": not o["url"], "text": not o["text"], "contact": not o["name"] or not (o["phone"] or o["email"]),
                   "wifi": not o["ssid"] or (o["security"] != "nopass" and not o["password"]),
                   "whatsapp": len(re.sub(r"\D", "", o["wa_phone"])) < 6}[k]
        if missing:
            raise HTTPError(400, {"link": "QR code: enter the web address", "text": "QR code: enter the text",
                                  "contact": "QR code: enter a name and a phone number or email",
                                  "wifi": "QR code: enter the Wi-Fi name and password",
                                  "whatsapp": "QR code: enter the WhatsApp number with country code"}[k])
        if k == "link" and not re.match(r"^(https?://|[\w-]+\.[\w.-]+)", o["url"], re.I):
            raise HTTPError(400, "QR code: the link must be a web address (https://…)")
    return o

_YT_ID = re.compile(r"^[A-Za-z0-9_-]{11}$")


def resolve_youtube_channel(page: str) -> str:
    from .youtube import resolve_channel
    return resolve_channel(page)


def parse_stream_url(url: str) -> dict:
    """Classifies a YouTube link or direct stream URL. Raises HTTPError with a helpful message."""
    url = str(url or "").strip()
    if not url:
        raise HTTPError(400, "Paste a YouTube link or stream URL")
    if len(url) > 2000:
        raise HTTPError(400, "URL is too long")
    if not re.match(r"^https?://", url, re.I):
        url = "https://" + url
    u = urllib.parse.urlsplit(url)
    host = (u.hostname or "").lower()
    q = urllib.parse.parse_qs(u.query)
    parts = [p for p in u.path.split("/") if p]
    if u.scheme not in ("http", "https") or not host:
        raise HTTPError(400, "That does not look like a web address")
    start = 0
    t = (q.get("t") or q.get("start") or [""])[0]
    m = re.fullmatch(r"(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?", t or "")
    if t and m:
        start = int(m.group(1) or 0) * 3600 + int(m.group(2) or 0) * 60 + int(m.group(3) or 0)
    if host in ("youtu.be", "www.youtu.be"):
        vid = parts[0] if parts else ""
        if _YT_ID.match(vid):
            return {"source": "youtube", "kind": "video", "video_id": vid, "start": start, "url": url}
    if host.endswith("youtube.com") or host.endswith("youtube-nocookie.com"):
        vid = (q.get("v") or [""])[0]
        lst = (q.get("list") or [""])[0]
        if not vid and len(parts) >= 2 and parts[0] in ("shorts", "live", "embed", "v") and _YT_ID.match(parts[1]):
            vid = parts[1]
        if vid and _YT_ID.match(vid):
            return {"source": "youtube", "kind": "live" if parts[:1] == ["live"] else "video", "video_id": vid,
                    "start": start, "url": url}
        if lst and re.fullmatch(r"[A-Za-z0-9_-]{10,64}", lst):
            return {"source": "youtube", "kind": "playlist", "list_id": lst, "url": url}
        if len(parts) >= 3 and parts[0] == "channel" and parts[2] == "live" and re.fullmatch(r"UC[A-Za-z0-9_-]{22}", parts[1]):
            return {"source": "youtube", "kind": "channel-live", "channel_id": parts[1], "url": url}
        if parts and (parts[0].startswith("@") or (parts[0] in ("c", "user") and len(parts) >= 2)):
            # youtube.com/@name/live (or the channel page): becomes the channel's permanent live link, which
            # always plays whatever the channel is broadcasting now, so a daily schedule needs no new link.
            page = "/".join(parts[:1] if parts[0].startswith("@") else parts[:2])
            cid = resolve_youtube_channel(page)
            return {"source": "youtube", "kind": "channel-live", "channel_id": cid,
                    "url": f"https://www.youtube.com/channel/{cid}/live", "channel": page}
        raise HTTPError(400, "Unsupported YouTube link. Use a video, Shorts, live (youtube.com/live/…) or playlist link.")
    path = u.path.lower()
    if path.endswith((".mp4", ".webm", ".m4v", ".mov", ".ogv")):
        return {"source": "url", "kind": "file", "url": url}
    if path.endswith(".m3u8"):
        return {"source": "url", "kind": "hls", "url": url}
    raise HTTPError(400, "Use a YouTube link or a direct video/stream URL ending in .mp4, .webm or .m3u8. "
                         "Web pages from other sites cannot be embedded.")


def deep_merge(base: dict, over: dict | None) -> dict:
    out = copy.deepcopy(base)
    for k, v in (over or {}).items():
        if isinstance(v, dict) and isinstance(out.get(k), dict):
            out[k] = deep_merge(out[k], v)
        else:
            out[k] = v
    return out


@lru_cache(maxsize=1)
def all_timezones() -> list[str]:
    return sorted(z for z in zoneinfo.available_timezones() if "/" in z and not z.startswith(("Etc/", "SystemV/")))


def validate_tz(tz: str) -> str:
    try:
        zoneinfo.ZoneInfo(tz)
    except (zoneinfo.ZoneInfoNotFoundError, ValueError, TypeError):
        raise HTTPError(400, f"Unknown time zone '{tz}'")
    return tz


def _hhmm(v: str, field: str) -> str:
    if not isinstance(v, str) or not re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", v):
        raise HTTPError(400, f"{field} must be HH:MM (24-hour)")
    return v


def _date(v, field):
    if v in (None, ""):
        return None
    try:
        dt.date.fromisoformat(v)
    except (ValueError, TypeError):
        raise HTTPError(400, f"{field} must be YYYY-MM-DD")
    return v


def _num(v, field, lo, hi, allow_none=True):
    if v is None or v == "":
        if allow_none:
            return None
        raise HTTPError(400, f"{field} is required")
    try:
        f = float(v)
    except (TypeError, ValueError):
        raise HTTPError(400, f"{field} must be a number")
    if not lo <= f <= hi:
        raise HTTPError(400, f"{field} must be between {lo} and {hi}")
    return f


class Content:
    def __init__(self, app):
        self.app = app
        self.db = app.db

    def changed(self):
        self.app.content_changed()

    # ============================================================ boards
    def boards(self) -> list[dict]:
        return [self._board(r) for r in self.db.all("SELECT * FROM clock_boards ORDER BY name COLLATE NOCASE")]

    def board(self, board_id: int) -> dict:
        r = self.db.one("SELECT * FROM clock_boards WHERE id=?", (board_id,))
        if not r:
            raise HTTPError(404, "Clock board not found")
        return self._board(r)

    @staticmethod
    def _board(r):
        r["settings"] = deep_merge(BOARD_DEFAULTS, r.get("settings"))
        return r

    def _clean_board(self, data: dict) -> dict:
        out = {}
        if "name" in data:
            out["name"] = str(data["name"]).strip()[:80] or "World Clock"
        if "cities" in data:
            cities = []
            for c in data["cities"][:24]:
                name = str(c.get("name", "")).strip()[:60]
                if not name:
                    raise HTTPError(400, "Every city needs a name")
                cities.append({"name": name, "country": str(c.get("country", "")).strip()[:60],
                               "cc": re.sub(r"[^A-Z]", "", str(c.get("cc", "")).upper())[:2],
                               "tz": validate_tz(c.get("tz")), "label": str(c.get("label", "")).strip()[:40]})
            out["cities"] = cities
        if "settings" in data:
            s = deep_merge(BOARD_DEFAULTS, data["settings"])
            if s["layout"] not in CLOCK_LAYOUTS:
                raise HTTPError(400, "Unknown clock layout")
            if s["date_format"] not in DATE_FORMATS:
                raise HTTPError(400, "Unknown date format")
            if s["theme"] not in THEMES + ("inherit",):
                raise HTTPError(400, "Unknown theme")
            if s["face"] not in CLOCK_FACES:
                raise HTTPError(400, "Unknown clock face")
            if s["numerals"] not in CLOCK_NUMERALS:
                raise HTTPError(400, "Unknown numerals style")
            s["font_scale"] = _num(s["font_scale"], "Font size", 0.5, 2.0, False)
            s["hour12"], s["show_seconds"] = bool(s["hour12"]), bool(s["show_seconds"])
            s["title"] = str(s.get("title") or "")[:80]
            s["subtitle"] = str(s.get("subtitle") or "")[:120]
            out["settings"] = s
        return out

    def create_board(self, data: dict) -> dict:
        d = self._clean_board({"name": "World Clock", "cities": [], "settings": {}, **data})
        bid = self.db.insert("clock_boards", {**d, "created_at": now(), "updated_at": now()})
        self.changed()
        return self.board(bid)

    def update_board(self, board_id: int, data: dict) -> dict:
        self.board(board_id)
        self.db.update("clock_boards", board_id, {**self._clean_board(data), "updated_at": now()})
        self.changed()
        return self.board(board_id)

    def delete_board(self, board_id: int):
        self.board(board_id)
        used = self.db.value("SELECT COUNT(*) FROM playlist_items WHERE clock_board_id=?", (board_id,))
        if used:
            raise HTTPError(409, f"This clock board is used by {used} playlist item(s)")
        self.db.execute("DELETE FROM clock_boards WHERE id=?", (board_id,))
        self.changed()

    # ========================================================= playlists
    def playlists(self) -> list[dict]:
        rows = self.db.all("SELECT p.*, (SELECT COUNT(*) FROM playlist_items i WHERE i.playlist_id=p.id) items, "
                           "(SELECT COUNT(*) FROM playlist_items i WHERE i.playlist_id=p.id AND i.enabled=1) enabled_items "
                           "FROM playlists p ORDER BY p.is_default DESC, p.name COLLATE NOCASE")
        for r in rows:
            r["is_default"] = bool(r["is_default"])
            r["total_seconds"] = self.estimate_duration(r["id"])
        return rows

    def playlist(self, pid: int) -> dict:
        p = self.db.one("SELECT * FROM playlists WHERE id=?", (pid,))
        if not p:
            raise HTTPError(404, "Playlist not found")
        p["is_default"] = bool(p["is_default"])
        p["items"] = self.items(pid)
        p["total_seconds"] = self.estimate_duration(pid)
        return p

    def items(self, pid: int) -> list[dict]:
        rows = self.db.all(
            "SELECT i.*, m.title media_title, m.kind media_kind, m.status media_status, m.width media_width, "
            "m.height media_height, m.duration media_duration, m.mtime media_mtime, b.name board_name "
            "FROM playlist_items i LEFT JOIN media m ON m.id=i.media_id "
            "LEFT JOIN clock_boards b ON b.id=i.clock_board_id WHERE i.playlist_id=? ORDER BY i.position, i.id",
            (pid,))
        for r in rows:
            r["enabled"] = bool(r["enabled"])
            r["options"] = deep_merge(ITEM_OPTION_DEFAULTS.get(r["type"], {}), r["options"])
            if r["media_id"]:
                r["thumb"] = f"/api/media/{r['media_id']}/thumbnail?v={int(r['media_mtime'] or 0)}"
        return rows

    def estimate_duration(self, pid: int, depth: int = 0) -> float:
        rows = self.db.all("SELECT i.type, i.duration, i.options, m.duration md FROM playlist_items i "
                           "LEFT JOIN media m ON m.id=i.media_id WHERE i.playlist_id=? AND i.enabled=1", (pid,))
        ps = (self.db.one("SELECT settings FROM playlists WHERE id=?", (pid,)) or {}).get("settings") or {}
        d = SCREEN_DEFAULTS
        total = 0.0
        for r in rows:
            if r["type"] == "playlist":
                ref = (r["options"] or {}).get("playlist_id")
                if depth == 0 and ref and ref != pid:
                    total += self.estimate_duration(ref, 1)
            elif r["duration"]:
                total += r["duration"]
            elif r["type"] == "video":
                total += r["md"] or 30
            elif r["type"] == "image":
                total += ps.get("image_duration") or d["image_duration"]
            elif r["type"] == "clock":
                total += d["clock_duration"]
            elif r["type"] == "youtube":
                total += 60
            else:
                total += d["layout_duration"]
        return round(total, 1)

    def _clean_playlist(self, data):
        out = {}
        if "name" in data:
            out["name"] = str(data["name"]).strip()[:100]
            if not out["name"]:
                raise HTTPError(400, "Playlist name is required")
        if "description" in data:
            out["description"] = str(data["description"] or "")[:500]
        if "settings" in data:
            s = data["settings"] or {}
            if s.get("transition") and s["transition"] not in TRANSITIONS:
                raise HTTPError(400, "Unknown transition")
            out["settings"] = {"transition": s.get("transition") or None,
                               "transition_ms": _num(s.get("transition_ms"), "Transition time", 0, 5000),
                               "image_duration": _num(s.get("image_duration"), "Image duration", 1, 3600),
                               "shuffle": bool(s.get("shuffle", False)),
                               # default sound level for this playlist's videos and YouTube links (None = screen default)
                               "video_volume": None if s.get("video_volume") in (None, "") else
                               _num(s.get("video_volume"), "Video volume", 0, 1, False),
                               "design": self.clean_design(s.get("design")),
                               "music": self.clean_music(s.get("music"))}
        return out

    def clean_music(self, m) -> dict:
        """Background music for a playlist: library audio files and/or YouTube links, played in order."""
        m = m if isinstance(m, dict) else {}
        tracks = []
        for t in (m.get("tracks") or [])[:100]:
            if not isinstance(t, dict):
                continue
            if t.get("media_id"):
                row = self.db.one("SELECT kind FROM media WHERE id=?", (t["media_id"],))
                if row and row["kind"] in ("audio", "video"):
                    tracks.append({"media_id": int(t["media_id"])})
            elif t.get("url"):
                info = parse_stream_url(t["url"])
                if info["source"] != "youtube":
                    raise HTTPError(400, "Background music links must be YouTube links (or upload an audio file)")
                tracks.append({"url": info["url"], "title": str(t.get("title") or "")[:120]})
        pos = m.get("player_position") if m.get("player_position") in ("tl", "tr", "bl", "br") else "bl"
        return {"enabled": bool(m.get("enabled")) and bool(tracks), "tracks": tracks,
                "volume": _num(m.get("volume") if m.get("volume") is not None else 0.6, "Music volume", 0, 1, False),
                "shuffle": bool(m.get("shuffle")), "duck": m.get("duck", True) is not False,
                "player_position": pos}

    def clean_design(self, d) -> dict:
        d = deep_merge(DESIGN_DEFAULTS, d if isinstance(d, dict) else {})
        if d["layout"] not in DESIGN_LAYOUTS:
            raise HTTPError(400, "Unknown screen layout")
        sd, bar, logo = d["side"], d["bar"], d["logo"]
        if sd["position"] not in ("left", "right"):
            sd["position"] = "right"
        if sd["mode"] not in ("ads", "clock", "text"):
            raise HTTPError(400, "Unknown side panel content")
        sd["size"] = _num(sd["size"], "Side panel width", 0.15, 0.5, False)
        sd["seconds"] = _num(sd["seconds"], "Seconds per ad", 2, 600, False)
        if sd["fit"] not in FITS:
            sd["fit"] = "cover"
        ids = []
        for mid in (sd.get("media_ids") or [])[:50]:
            try:
                mid = int(mid)
            except (TypeError, ValueError):
                continue
            if self.db.one("SELECT 1 FROM media WHERE id=?", (mid,)):
                ids.append(mid)
        sd["media_ids"] = ids
        if sd.get("clock_board_id") and not self.db.one("SELECT 1 FROM clock_boards WHERE id=?", (sd["clock_board_id"],)):
            sd["clock_board_id"] = None
        sd["title"], sd["text"] = str(sd.get("title") or "")[:120], str(sd.get("text") or "")[:1500]
        bar["size"] = _num(bar["size"], "Ticker height", 0.05, 0.2, False)
        bar["speed"] = _num(bar["speed"], "Ticker speed", 0.25, 4, False)
        bar["label"], bar["text"] = str(bar.get("label") or "")[:30], str(bar.get("text") or "")[:3000]
        bar["show_clock"] = bool(bar.get("show_clock"))
        if bar["style"] not in ("accent", "dark", "light"):
            bar["style"] = "accent"
        if logo.get("media_id"):
            m = self.db.one("SELECT kind FROM media WHERE id=?", (logo["media_id"],))
            if not m or m["kind"] != "image":
                logo["media_id"] = None
        if logo["position"] not in ("tl", "tr", "bl", "br"):
            logo["position"] = "tr"
        logo["size"] = _num(logo["size"], "Logo size", 0.03, 0.3, False)
        q = d["qr"]
        q["enabled"] = bool(q.get("enabled"))
        clean_qr(q, q["enabled"])
        if q["position"] not in ("tl", "tr", "bl", "br"):
            q["position"] = "br"
        q["size"] = _num(q["size"], "QR code size", 0.08, 0.35, False)
        q["style"] = q["style"] if q.get("style") in ("auto", "light", "dark", "none") else "auto"
        q["opacity"] = _num(q["opacity"], "QR background opacity", 0, 1, False)
        q["hide_on_full"] = bool(q.get("hide_on_full", True))
        q["placement"] = q["placement"] if q.get("placement") in ("zone", "corner") else "zone"
        q["zone_pos"] = q["zone_pos"] if q.get("zone_pos") in ("top", "bottom") else "bottom"
        q["column_side"] = q["column_side"] if q.get("column_side") in ("left", "right") else "right"
        logo["opacity"] = _num(logo["opacity"], "Logo opacity", 0.1, 1, False)
        return d

    def _clean_item(self, it: dict) -> dict:
        t = it.get("type")
        if t not in ITEM_TYPES:
            raise HTTPError(400, f"Unknown item type '{t}'")
        media_id = it.get("media_id") or None
        if t in ("image", "video"):
            if not media_id:
                raise HTTPError(400, f"{t.title()} items need a media file")
            m = self.db.one("SELECT kind FROM media WHERE id=?", (media_id,))
            if not m:
                raise HTTPError(400, f"Media #{media_id} does not exist")
            if m["kind"] != t:
                raise HTTPError(400, f"Media #{media_id} is a {m['kind']}, not a {t}")
        elif media_id and not self.db.one("SELECT 1 FROM media WHERE id=?", (media_id,)):
            raise HTTPError(400, f"Media #{media_id} does not exist")
        board = it.get("clock_board_id") or None
        if t in ("clock", "split") and not board:
            first = self.db.value("SELECT id FROM clock_boards ORDER BY id LIMIT 1")
            board = first
            if not board:
                raise HTTPError(400, "Create a world clock board first")
        if board and not self.db.one("SELECT 1 FROM clock_boards WHERE id=?", (board,)):
            raise HTTPError(400, "Clock board does not exist")
        tr = it.get("transition") or None
        if tr and tr not in TRANSITIONS:
            raise HTTPError(400, "Unknown transition")
        opts = it.get("options") or {}
        allowed = ITEM_OPTION_DEFAULTS[t]
        opts = {k: v for k, v in opts.items() if k in allowed}
        for k in ("title", "subtitle", "footer", "badge", "headline", "caption"):
            if k in opts:
                opts[k] = str(opts[k] or "")[:200]
        if "body" in opts:
            opts["body"] = str(opts["body"] or "")[:2000]
        if opts.get("fit") and opts["fit"] not in FITS:
            raise HTTPError(400, "Unknown fit mode")
        if "ratio" in opts:
            opts["ratio"] = _num(opts["ratio"], "Split ratio", 0.2, 0.6, False)
        if "accent" in opts and opts["accent"] and not re.fullmatch(r"#[0-9a-fA-F]{6}", opts["accent"]):
            raise HTTPError(400, "Accent must be a #RRGGBB colour")
        if t == "capture":
            opts = {**ITEM_OPTION_DEFAULTS["capture"], **opts}
            opts["device"] = str(opts.get("device") or "").strip()[:100]
            opts["audio"] = opts.get("audio") is not False
            opts["skip_black"] = opts.get("skip_black") is not False
            if opts.get("fit") not in FITS:
                opts["fit"] = "contain"
            if str(opts.get("resolution")) not in CAPTURE_RESOLUTIONS:
                raise HTTPError(400, "Unknown capture resolution")
            opts["resolution"] = str(opts["resolution"])
            try:
                opts["rotate"] = int(opts.get("rotate") or 0)
            except (TypeError, ValueError):
                opts["rotate"] = -1
            if opts["rotate"] not in (0, 90, 180, 270):
                raise HTTPError(400, "Rotation must be 0, 90, 180 or 270 degrees")
            opts["crop"] = "auto" if opts.get("crop") == "auto" else "none"
            media_id, board = None, None
        if t in ("video", "youtube", "capture") and "volume" in opts:  # 0..1, or None = the playlist's / screen's default
            opts["volume"] = None if opts["volume"] in (None, "") else _num(opts["volume"], "Volume", 0, 1, False)
        if opts.get("frame") not in (None, "design", "full"):
            opts["frame"] = "design"
        if t == "playlist":
            try:
                ref = int(opts.get("playlist_id") or 0)
            except (TypeError, ValueError):
                ref = 0
            if not ref or not self.db.one("SELECT 1 FROM playlists WHERE id=?", (ref,)):
                raise HTTPError(400, "Choose the playlist to play")
            opts = {"playlist_id": ref, "frame": "design"}
            media_id, board = None, None
        if t == "qr":
            clean_qr(opts, True)
            for k in ("title", "subtitle"):
                opts[k] = str(opts.get(k) or "")[:120]
        if t == "youtube":
            info = parse_stream_url(opts.get("url"))
            opts["url"] = info["url"]
            opts["start"] = int(_num(opts.get("start") or info.get("start") or 0, "Start at", 0, 86400, False))
            opts["captions"] = bool(opts.get("captions"))
            if opts.get("muted") is not None:
                opts["muted"] = bool(opts["muted"])
        return {"type": t, "title": str(it.get("title") or "")[:120], "media_id": media_id,
                "clock_board_id": board, "duration": _num(it.get("duration"), "Duration", 1, 86400),
                "enabled": bool(it.get("enabled", True)), "transition": tr, "options": opts}

    def create_playlist(self, data: dict) -> dict:
        d = self._clean_playlist({"name": data.get("name") or "New playlist", **data})
        with self.db.transaction():
            pid = self.db.insert("playlists", {**d, "created_at": now(), "updated_at": now()})
            if not self.db.value("SELECT COUNT(*) FROM playlists WHERE is_default=1"):
                self.db.update("playlists", pid, {"is_default": 1})
            if "items" in data:
                self._replace_items(pid, data["items"])
        self.export_playlist(pid)
        self.changed()
        return self.playlist(pid)

    def update_playlist(self, pid: int, data: dict) -> dict:
        self.playlist(pid)
        with self.db.transaction():
            self.db.update("playlists", pid, {**self._clean_playlist(data), "updated_at": now()})
            if "items" in data:
                self._replace_items(pid, data["items"])
        self.export_playlist(pid)
        self.changed()
        return self.playlist(pid)

    def _replace_items(self, pid: int, items: list):
        if not isinstance(items, list) or len(items) > 500:
            raise HTTPError(400, "Items must be a list (max 500)")
        cleaned = [self._clean_item(i) for i in items]
        if any(c["type"] == "playlist" and c["options"]["playlist_id"] == pid for c in cleaned):
            raise HTTPError(400, "A playlist cannot play itself")
        self.db.execute("DELETE FROM playlist_items WHERE playlist_id=?", (pid,))
        for pos, c in enumerate(cleaned):
            self.db.insert("playlist_items", {**c, "playlist_id": pid, "position": pos})

    def append_media(self, pid: int, media_ids: list) -> dict:
        """Add library images/videos to the end of a playlist (used by "Upload into playlist")."""
        self.playlist(pid)
        if not isinstance(media_ids, list) or not media_ids or len(media_ids) > 500:
            raise HTTPError(400, "media_ids must be a non-empty list")
        pos = self.db.value("SELECT COALESCE(MAX(position), -1) FROM playlist_items WHERE playlist_id=?", (pid,))
        if pos + 1 + len(media_ids) > 500:
            raise HTTPError(400, "A playlist can hold at most 500 items")
        added = 0
        with self.db.transaction():
            for mid in media_ids:
                m = self.db.one("SELECT id, kind, title FROM media WHERE id=?", (mid,))
                if not m or m["kind"] not in ("image", "video"):
                    continue  # audio belongs in Background music, not in the slide list
                c = self._clean_item({"type": m["kind"], "media_id": m["id"], "title": m["title"], "duration": None})
                pos += 1
                self.db.insert("playlist_items", {**c, "playlist_id": pid, "position": pos})
                added += 1
            self.db.update("playlists", pid, {"updated_at": now()})
        self.export_playlist(pid)
        self.changed()
        return {**self.playlist(pid), "added": added}

    def duplicate_playlist(self, pid: int) -> dict:
        p = self.playlist(pid)
        items = [{k: i[k] for k in ("type", "title", "media_id", "clock_board_id", "duration", "enabled",
                                    "transition", "options")} for i in p["items"]]
        return self.create_playlist({"name": f"{p['name']} (copy)", "description": p["description"],
                                     "settings": p["settings"], "items": items})

    def set_default_playlist(self, pid: int) -> dict:
        self.playlist(pid)
        with self.db.transaction():
            self.db.execute("UPDATE playlists SET is_default=0")
            self.db.execute("UPDATE playlists SET is_default=1 WHERE id=?", (pid,))
        self.changed()
        return self.playlist(pid)

    def delete_playlist(self, pid: int):
        p = self.playlist(pid)
        self.db.execute("DELETE FROM playlist_items WHERE type='playlist' AND json_extract(options, '$.playlist_id')=?", (pid,))
        self.db.execute("DELETE FROM playlists WHERE id=?", (pid,))
        if p["is_default"]:
            nxt = self.db.value("SELECT id FROM playlists ORDER BY id LIMIT 1")
            if nxt:
                self.db.execute("UPDATE playlists SET is_default=1 WHERE id=?", (nxt,))
        for f in self.app.config.playlists_dir.glob(f"{pid}-*.json"):
            f.unlink(missing_ok=True)
        self.changed()

    def export_playlist(self, pid: int):
        """Human-readable copy in <base>/playlists (also part of disaster recovery)."""
        try:
            p = self.playlist(pid)
            slug = re.sub(r"[^a-z0-9]+", "-", p["name"].lower()).strip("-")[:40] or "playlist"
            d = self.app.config.playlists_dir
            for f in d.glob(f"{pid}-*.json"):
                f.unlink(missing_ok=True)
            (d / f"{pid}-{slug}.json").write_text(json.dumps(p, indent=2, default=str))
        except Exception:
            pass

    # =========================================================== screens
    def screens(self) -> list[dict]:
        return [self._screen(r) for r in self.db.all("SELECT * FROM screens ORDER BY id")]

    def screen(self, sid: int) -> dict:
        r = self.db.one("SELECT * FROM screens WHERE id=?", (sid,))
        if not r:
            raise HTTPError(404, "Screen not found")
        return self._screen(r)

    @staticmethod
    def _screen(r):
        r["enabled"] = bool(r["enabled"])
        r["settings"] = deep_merge(SCREEN_DEFAULTS, r.get("settings"))
        return r

    def _clean_screen(self, data):
        out = {}
        if "name" in data:
            out["name"] = str(data["name"]).strip()[:80] or "Screen"
        if "enabled" in data:
            out["enabled"] = bool(data["enabled"])
        if "target" in data:
            t = data["target"] or {}
            out["target"] = {k: (str(t[k])[:80] if t.get(k) is not None else None)
                             for k in ("connector", "vendor", "product", "serial", "mode")}
        if "default_playlist_id" in data:
            pid = data["default_playlist_id"] or None
            if pid and not self.db.one("SELECT 1 FROM playlists WHERE id=?", (pid,)):
                raise HTTPError(400, "Playlist does not exist")
            out["default_playlist_id"] = pid
        if "settings" in data:
            s = deep_merge(SCREEN_DEFAULTS, data["settings"])
            if s["theme"] not in THEMES:
                raise HTTPError(400, "Unknown theme")
            if s["transition"] not in TRANSITIONS:
                raise HTTPError(400, "Unknown transition")
            if s["fit"] not in FITS:
                raise HTTPError(400, "Unknown fit mode")
            if s["fallback"] not in ("primary", "any", "none"):
                raise HTTPError(400, "Unknown fallback mode")
            if s["window_mode"] not in ("kiosk", "fullscreen", "window"):
                raise HTTPError(400, "Unknown window mode")
            for k, lo, hi in (("transition_ms", 0, 5000), ("image_duration", 1, 3600),
                              ("clock_duration", 1, 3600), ("layout_duration", 1, 3600)):
                s[k] = _num(s[k], k.replace("_", " "), lo, hi, False)
            s["restart"]["watchdog_seconds"] = _num(s["restart"]["watchdog_seconds"], "Watchdog", 30, 3600, False)
            s["restart"]["reopen_seconds"] = _num(s["restart"].get("reopen_seconds") or 10, "Reopen delay", 1, 600, False)
            for k in ("daily_reload", "browser_restart"):
                if s["restart"].get(k):
                    _hhmm(s["restart"][k], k)
            s["video"]["volume"] = _num(s["video"]["volume"], "Volume", 0, 1, False)
            s["music"] = self.clean_music(s.get("music"))
            s["video"]["max_seconds"] = _num(s["video"].get("max_seconds") or 0, "Max video length", 0, 86400, False)
            out["settings"] = s
        return out

    def create_screen(self, data: dict) -> dict:
        d = self._clean_screen({"name": "Reception TV", "target": {}, "settings": {}, **data})
        sid = self.db.insert("screens", {**d, "created_at": now(), "updated_at": now()})
        self.changed()
        return self.screen(sid)

    def update_screen(self, sid: int, data: dict) -> dict:
        before = self.screen(sid)
        self.db.update("screens", sid, {**self._clean_screen(data), "updated_at": now()})
        after = self.screen(sid)
        self.changed()
        # display target / window mode changes need a relaunch, everything else is live
        if (before["target"] != after["target"] or before["settings"]["window_mode"] != after["settings"]["window_mode"]
                or before["settings"]["fallback"] != after["settings"]["fallback"]):
            self.app.player.relaunch_if_running(sid, "display target changed")
        if before["enabled"] != after["enabled"]:
            (self.app.player.start if after["enabled"] else self.app.player.stop)(sid)
        return after

    def delete_screen(self, sid: int):
        self.screen(sid)
        if self.db.value("SELECT COUNT(*) FROM screens") <= 1:
            raise HTTPError(400, "At least one signage screen must exist")
        self.app.player.stop(sid)
        self.db.execute("DELETE FROM screens WHERE id=?", (sid,))
        self.changed()

    # ====================================================== data upgrades
    def upgrade_data(self):
        """One-time fixes to stored content after an update (each runs once, recorded in settings)."""
        done = set(self.db.get_setting("data_upgrades") or [])
        if "image-default-duration" not in done:
            # Image slides used to be saved with a fixed 12 s, so the playlist's "Image duration" never applied.
            # 12 s was the automatic value; clearing it makes those slides follow the playlist setting.
            n = self.db.execute("UPDATE playlist_items SET duration=NULL WHERE type='image' AND duration=12").rowcount
            if n:
                self.app.events.info("playlists", f"{n} image slide(s) now follow their playlist's image duration")
            done.add("image-default-duration")
        if "music-to-screen" not in done:
            # Background music moved from playlists to the screen: keep the music of the playlist that is on air.
            for scr in self.screens():
                if scr["settings"]["music"].get("tracks"):
                    continue
                pid = self.active_playlist(scr)[0]
                row = self.db.one("SELECT name, settings FROM playlists WHERE id=?", (pid,)) if pid else None
                m = ((row or {}).get("settings") or {}).get("music") or {}
                if m.get("tracks"):
                    st = {**scr["settings"], "music": m}
                    self.db.update("screens", scr["id"], {"settings": self._clean_screen({"settings": st})["settings"], "updated_at": now()})
                    self.app.events.info("audio", f"Background music moved to screen '{scr['name']}' (from playlist '{row['name']}')")
            done.add("music-to-screen")
        self.db.set_setting("data_upgrades", sorted(done))

    # ========================================================= overrides
    def override(self, sid: int) -> dict | None:
        """'Switch channel now': a playlist that temporarily replaces schedules and defaults."""
        ov = self.db.get_setting(f"override_{sid}")
        if not ov:
            return None
        if ov.get("until") and ov["until"] <= time.time():
            self.db.set_setting(f"override_{sid}", None)
            self.app.events.info("schedule", f"Override on screen {sid} ended ({ov.get('playlist_name', '')})")
            return None
        if not self.db.one("SELECT 1 FROM playlists WHERE id=?", (ov.get("playlist_id"),)):
            self.db.set_setting(f"override_{sid}", None)
            return None
        return ov

    def set_override(self, sid: int, playlist_id: int, minutes) -> dict:
        self.screen(sid)
        p = self.playlist(playlist_id)
        minutes = _num(minutes, "Duration", 1, 60 * 24 * 30)
        ov = {"playlist_id": p["id"], "playlist_name": p["name"], "started": time.time(),
              "until": time.time() + minutes * 60 if minutes else None}
        self.db.set_setting(f"override_{sid}", ov)
        self.changed()
        return ov

    def clear_override(self, sid: int):
        self.db.set_setting(f"override_{sid}", None)
        self.changed()

    def quick_stream_playlist(self, url: str, muted) -> dict:
        """Creates or updates the single 'Quick play' playlist used by 'Play a link now'."""
        item = {"type": "youtube", "title": "Quick play", "duration": None, "enabled": True,
                "options": {"url": url, "muted": muted, "frame": "design"}}
        pid = self.db.get_setting("quick_playlist_id")
        if pid and self.db.one("SELECT 1 FROM playlists WHERE id=?", (pid,)):
            return self.update_playlist(pid, {"items": [item]})
        p = self.create_playlist({"name": "Quick play (link)", "description": "Used by 'Play a link now'. Safe to edit.",
                                  "items": [item]})
        self.db.set_setting("quick_playlist_id", p["id"])
        return p

    # ========================================================= schedules
    def schedules(self) -> list[dict]:
        rows = self.db.all("SELECT s.*, p.name playlist_name, sc.name screen_name FROM schedules s "
                           "JOIN playlists p ON p.id=s.playlist_id LEFT JOIN screens sc ON sc.id=s.screen_id "
                           "ORDER BY s.priority DESC, s.start_time")
        for r in rows:
            r["enabled"] = bool(r["enabled"])
        return rows

    def _clean_schedule(self, d):
        out = {}
        if "name" in d:
            out["name"] = str(d["name"]).strip()[:100] or "Schedule"
        if "playlist_id" in d:
            if not self.db.one("SELECT 1 FROM playlists WHERE id=?", (d["playlist_id"],)):
                raise HTTPError(400, "Choose a playlist")
            out["playlist_id"] = d["playlist_id"]
        if "screen_id" in d:
            sid = d["screen_id"] or None
            if sid and not self.db.one("SELECT 1 FROM screens WHERE id=?", (sid,)):
                raise HTTPError(400, "Screen does not exist")
            out["screen_id"] = sid
        if "days" in d:
            if not re.fullmatch(r"[01]{7}", str(d["days"])) or d["days"] == "0000000":
                raise HTTPError(400, "Select at least one day")
            out["days"] = d["days"]
        if "start_time" in d:
            out["start_time"] = _hhmm(d["start_time"], "Start time")
        if "end_time" in d:
            out["end_time"] = _hhmm(d["end_time"], "End time")
        if "start_date" in d:
            out["start_date"] = _date(d["start_date"], "Start date")
        if "end_date" in d:
            out["end_date"] = _date(d["end_date"], "End date")
        if out.get("start_date") and out.get("end_date") and out["end_date"] < out["start_date"]:
            raise HTTPError(400, "End date is before start date")
        if "priority" in d:
            out["priority"] = int(_num(d["priority"], "Priority", 0, 1000, False))
        if "enabled" in d:
            out["enabled"] = bool(d["enabled"])
        return out

    def create_schedule(self, d):
        if not d.get("playlist_id"):
            raise HTTPError(400, "Choose a playlist")
        data = self._clean_schedule({"name": "Schedule", "days": "1111100", "start_time": "09:00",
                                     "end_time": "18:00", **d})
        sid = self.db.insert("schedules", {**data, "created_at": now(), "updated_at": now()})
        self.changed()
        return self.db.one("SELECT * FROM schedules WHERE id=?", (sid,))

    def update_schedule(self, sid, d):
        if not self.db.one("SELECT 1 FROM schedules WHERE id=?", (sid,)):
            raise HTTPError(404, "Schedule not found")
        self.db.update("schedules", sid, {**self._clean_schedule(d), "updated_at": now()})
        self.changed()
        return self.db.one("SELECT * FROM schedules WHERE id=?", (sid,))

    def delete_schedule(self, sid):
        self.db.execute("DELETE FROM schedules WHERE id=?", (sid,))
        self.changed()

    @staticmethod
    def schedule_matches(s: dict, at: dt.datetime) -> bool:
        if not s["enabled"]:
            return False
        today = at.date().isoformat()
        hm = at.strftime("%H:%M")
        start, end = s["start_time"], s["end_time"]
        if start == end:  # same start and end = the whole day
            in_window, day = True, at.weekday()
        elif start < end:
            in_window, day = start <= hm < end, at.weekday()
        else:  # overnight window, e.g. 22:00 → 06:00 belongs to the day it started
            in_window = hm >= start or hm < end
            day = at.weekday() if hm >= start else (at.weekday() - 1) % 7
            if hm < end:
                today = (at.date() - dt.timedelta(days=1)).isoformat()
        if not in_window or s["days"][day] != "1":
            return False
        if s.get("start_date") and today < s["start_date"]:
            return False
        if s.get("end_date") and today > s["end_date"]:
            return False
        return True

    def fallback_playlist(self, screen: dict, at: dt.datetime | None = None) -> int | None:
        """What the schedule plays when the playlist on air has nothing it can show (capture card unplugged,
        no internet for YouTube…): the next rule down: override -> time slot -> the screen's default."""
        at = at or dt.datetime.now()
        pid, reason, sched = self.active_playlist(screen, at)
        rows = self.db.all("SELECT * FROM schedules WHERE enabled=1 AND (screen_id IS NULL OR screen_id=?) "
                           "ORDER BY priority DESC, (screen_id IS NULL), id DESC", (screen["id"],))
        below = rows if reason == "override" else rows[[r["id"] for r in rows].index(sched["id"]) + 1:] if sched else []
        for s in below:
            if self.schedule_matches(s, at) and s["playlist_id"] != pid:
                return s["playlist_id"]
        if reason in ("override", "schedule"):
            d = screen.get("default_playlist_id") or self.db.value("SELECT id FROM playlists WHERE is_default=1 LIMIT 1")
            if d and d != pid:
                return d
        return None

    def active_playlist(self, screen: dict, at: dt.datetime | None = None) -> tuple[int | None, str, dict | None]:
        """Returns (playlist_id, reason, schedule)."""
        at = at or dt.datetime.now()
        ov = self.override(screen["id"])
        if ov:
            return ov["playlist_id"], "override", None
        rows = self.db.all("SELECT * FROM schedules WHERE enabled=1 AND (screen_id IS NULL OR screen_id=?) "
                           "ORDER BY priority DESC, (screen_id IS NULL), id DESC", (screen["id"],))
        for s in rows:
            if self.schedule_matches(s, at):
                return s["playlist_id"], "schedule", s
        if screen.get("default_playlist_id"):
            return screen["default_playlist_id"], "screen-default", None
        pid = self.db.value("SELECT id FROM playlists WHERE is_default=1 LIMIT 1")
        return pid, ("global-default" if pid else "none"), None
