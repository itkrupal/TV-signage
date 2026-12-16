"""Builds the self-contained manifest a player needs, and pushes changes over SSE."""
from __future__ import annotations

import hashlib
import json
import threading
import time

from .content import DESIGN_DEFAULTS, deep_merge, parse_stream_url


class ManifestService:
    def __init__(self, app):
        self.app = app
        self.db = app.db
        self._last: dict[int, str] = {}
        self._lock = threading.Lock()
        self._pending = threading.Event()

    def _media(self, media_id):
        if not media_id:
            return None
        m = self.db.one("SELECT * FROM media WHERE id=?", (media_id,))
        if not m or m["status"] != "ok":
            return None
        pub = self.app.media.public(m)
        return {k: pub.get(k) for k in ("id", "kind", "url", "thumb", "width", "height", "mime", "duration",
                                        "title", "codec", "animated")}

    def resolve_design(self, design: dict | None, use_board) -> dict:
        """Turns a stored playlist design into what the player needs (media URLs, clock board)."""
        d = deep_merge(DESIGN_DEFAULTS, design or {})
        side = d["side"]
        side["media"] = [m for m in (self._media(i) for i in side.get("media_ids") or []) if m]
        if side["mode"] == "clock":
            bid = side.get("clock_board_id") or self.db.value("SELECT id FROM clock_boards ORDER BY id LIMIT 1")
            side["board"] = use_board(bid) if bid else None
        d["logo"]["media"] = self._media(d["logo"].get("media_id"))
        return d

    def resolve_music(self, m: dict | None) -> dict | None:
        if not m or not m.get("enabled"):
            return None
        tracks = []
        for t in m.get("tracks") or []:
            if t.get("media_id"):
                md = self._media(t["media_id"])
                if md:
                    tracks.append({"kind": "file", "id": f"m{md['id']}", "url": md["url"], "title": md["title"],
                                   "duration": md.get("duration")})
            elif t.get("url"):
                try:
                    st = parse_stream_url(t["url"])
                except Exception:
                    continue
                tracks.append({"kind": "youtube", "id": "y" + (st.get("video_id") or st.get("list_id") or st.get("channel_id") or ""),
                               "stream": st, "title": t.get("title") or "YouTube"})
        if not tracks:
            return None
        return {"tracks": tracks, "volume": m.get("volume", 0.6), "shuffle": bool(m.get("shuffle")),
                "duck": m.get("duck", True), "player_position": m.get("player_position", "bl")}

    def build(self, screen_id: int, playlist_override: int | None = None) -> dict:
        content = self.app.content
        screen = content.screen(screen_id)
        s = screen["settings"]
        if playlist_override:
            pid, reason, sched = playlist_override, "preview", None
        else:
            pid, reason, sched = content.active_playlist(screen)
        boards: dict[int, dict] = {}

        def use_board(bid):
            if bid and bid not in boards:
                try:
                    b = content.board(bid)
                    b["settings"]["background_media"] = self._media(b["settings"]["background"].get("media_id"))
                    boards[bid] = {"id": b["id"], "name": b["name"], "cities": b["cities"], "settings": b["settings"]}
                except Exception:
                    return None
            return bid if bid in boards else None

        playlist, items, skipped, design, designs = None, [], [], None, {}

        def add_items(p, prefix="", depth=0, out=None):
            """Appends a playlist's enabled items. A 'playlist' item plays another playlist in its place (one level
            deep, so queues cannot loop into themselves); its slides keep their own playlist's design and defaults."""
            ps = p["settings"] or {}
            # sound level: the item's own, else this playlist's default, else the screen's
            vol = lambda o: next(v for v in (o.get("volume"), ps.get("video_volume"), s["video"]["volume"]) if v is not None)
            ref = str(p["id"])
            if ref not in designs:
                designs[ref] = self.resolve_design(ps.get("design"), use_board)
            for it in p["items"]:
                if not it["enabled"]:
                    continue
                t = it["type"]
                o = it["options"]
                iid = f"{prefix}{it['id']}"
                if t == "playlist":
                    sub_id = o.get("playlist_id")
                    if depth >= 1 or not sub_id or sub_id == p["id"]:
                        skipped.append({"id": iid, "reason": "nested playlist inside a playlist item is not played"})
                        continue
                    try:
                        sub = content.playlist(sub_id)
                    except Exception:
                        skipped.append({"id": iid, "reason": "playlist not found"})
                        continue
                    add_items(sub, f"{iid}:", depth + 1, out)
                    continue
                media = self._media(it["media_id"])
                if t in ("image", "video") and not media:
                    skipped.append({"id": iid, "reason": "media missing"})
                    continue
                if t in ("split", "promo") and it["media_id"] and not media:
                    skipped.append({"id": iid, "reason": "media missing (shown without media)"})
                if t == "image":
                    dur = it["duration"] or ps.get("image_duration") or s["image_duration"]
                elif t == "video":
                    dur = it["duration"]  # None => play to the end
                elif t == "clock":
                    dur = it["duration"] or s["clock_duration"]
                elif t in ("youtube", "capture"):
                    dur = it["duration"]  # None => until the video ends (live / capture input: stays on air)
                else:
                    dur = it["duration"] or s["layout_duration"]
                stream = None
                if t == "youtube":
                    try:
                        stream = parse_stream_url(o.get("url"))
                    except Exception:
                        skipped.append({"id": iid, "reason": "invalid link"})
                        continue
                    o = {**o, "muted": s["video"]["muted"] if o.get("muted") is None else o["muted"],
                         "volume": vol(o), "fit": o.get("fit") or "contain"}
                if t == "capture":
                    o = {**o, "volume": o["volume"] if o.get("volume") is not None else 1.0}
                if t == "video":
                    o = {**o, "muted": s["video"]["muted"] if o.get("muted") is None else o["muted"],
                         "volume": vol(o),
                         "max_seconds": s["video"]["max_seconds"]}
                if t in ("image", "video"):
                    o = {**o, "fit": o.get("fit") or s["fit"], "backdrop": o.get("backdrop") or s["backdrop"]}
                (items if out is None else out).append({
                    "id": iid if prefix else it["id"], "type": t, "title": it["title"] or it.get("media_title") or t.title(),
                    "duration": dur,
                    "transition": it["transition"] or ps.get("transition") or s["transition"],
                    "transition_ms": ps.get("transition_ms") if ps.get("transition_ms") is not None else s["transition_ms"],
                    "media": media, "board": use_board(it["clock_board_id"]), "options": o,
                    "stream": stream, "design_ref": ref, "source": p["name"] if prefix else None,
                })

        if pid:
            try:
                p = content.playlist(pid)
            except Exception:
                p = None
            if p:
                ps = p["settings"] or {}
                playlist = {"id": p["id"], "name": p["name"], "shuffle": bool(ps.get("shuffle"))}
                add_items(p)
                design = designs.get(str(p["id"]))
        # nothing on air can play (capture card unplugged, YouTube offline…): the player falls back to these
        fallback = None
        if not playlist_override and pid:
            fid = content.fallback_playlist(screen)
            if fid:
                try:
                    fp = content.playlist(fid)
                    fb_items: list = []
                    add_items(fp, "fb:", 0, fb_items)
                    fallback = {"playlist": {"id": fp["id"], "name": fp["name"]}, "items": fb_items}
                except Exception:
                    fallback = None
        music = self.resolve_music(s.get("music"))  # background music belongs to the screen, not to a playlist
        idle = dict(s["idle"])
        idle["clock_board_id"] = use_board(idle.get("clock_board_id") or self.db.value(
            "SELECT id FROM clock_boards ORDER BY id LIMIT 1"))
        bg = dict(s["background"])
        bg["media"] = self._media(bg.get("media_id"))
        brand = dict(s["brand"])
        brand["logo"] = self._media(brand.get("logo_media_id"))
        body = {
            "screen": {"id": screen["id"], "name": screen["name"], "enabled": screen["enabled"],
                       "theme": s["theme"], "hide_cursor": s["hide_cursor"], "background": bg, "brand": brand,
                       "idle": idle, "restart": s["restart"], "video": s["video"]},
            "playlist": playlist, "items": items, "fallback": fallback, "skipped": skipped, "design": design, "designs": designs, "music": music,
            "boards": {str(k): v for k, v in boards.items()},
            "source": {"reason": reason, "schedule": {"id": sched["id"], "name": sched["name"]} if sched else None},
        }
        version = hashlib.sha1(json.dumps(body, sort_keys=True, default=str).encode()).hexdigest()[:16]
        return {"version": version, "generated_at": time.time(), **body}

    # -------------------------------------------------------------- push
    def notify_changed(self):
        """Debounced: many rapid edits produce a single push."""
        self._pending.set()

    def run(self, stop: threading.Event):
        last_check = 0.0
        while not stop.is_set():
            triggered = self._pending.wait(timeout=1.0)
            if triggered:
                time.sleep(0.4)  # debounce bursts
                self._pending.clear()
            if triggered or time.time() - last_check >= 20:  # schedules change with time
                last_check = time.time()
                self.push_all()

    def push_all(self, force: bool = False):
        for screen in self.db.all("SELECT id FROM screens"):
            sid = screen["id"]
            try:
                m = self.build(sid)
            except Exception as e:
                self.app.events.error("manifest", f"Failed to build manifest for screen {sid}: {e}")
                continue
            with self._lock:
                changed = self._last.get(sid) != m["version"]
                self._last[sid] = m["version"]
            if changed or force:
                self.app.hub.publish(f"player:{sid}", "manifest", {"version": m["version"]})
                self.app.hub.publish("admin", "manifest", {"screen_id": sid, "version": m["version"],
                                                           "playlist": m["playlist"], "source": m["source"]})
