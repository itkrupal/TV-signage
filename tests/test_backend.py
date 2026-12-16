"""KPCC Signage backend tests (stdlib only).

    cd app && python3 -m unittest discover -s ../tests -v
"""
from __future__ import annotations

import datetime as dt
import http.cookiejar
import io
import json
import os
import socket
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

APP_DIR = Path(__file__).resolve().parent.parent / "app"
sys.path.insert(0, str(APP_DIR))
os.environ["KPCC_PLAYER_MODE"] = "direct"

from kpcc.config import Config  # noqa: E402
from kpcc.content import Content  # noqa: E402
from kpcc.server import App  # noqa: E402
from kpcc.web import make_server  # noqa: E402


def free_port():
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    p = s.getsockname()[1]
    s.close()
    return p


def png_bytes(w=64, h=36, color=(30, 60, 200)):
    from PIL import Image
    b = io.BytesIO()
    Image.new("RGB", (w, h), color).save(b, "PNG")
    return b.getvalue()


class Client:
    def __init__(self, base):
        self.base = base
        self.jar = http.cookiejar.CookieJar()
        self.op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def req(self, method, path, body=None, headers=None, raw=None):
        data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
        h = {"Content-Type": "application/json"} if body is not None else {}
        h.update(headers or {})
        r = urllib.request.Request(self.base + path, data=data, method=method, headers=h)
        try:
            with self.op.open(r, timeout=20) as resp:
                content = resp.read()
                return resp.status, (json.loads(content) if resp.headers.get_content_type() == "application/json" else content), resp.headers
        except urllib.error.HTTPError as e:
            content = e.read()
            try:
                content = json.loads(content)
            except ValueError:
                pass
            return e.code, content, e.headers


class BackendTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.app = App(Config(cls.tmp.name))
        cls.app.player.autostart = lambda: None  # never launch a browser in tests
        cls.app.init(demo=False)
        cls.password = "test-password-123"
        cls.app.auth.reset_password("admin", cls.password)
        cls.port = free_port()
        cls.app.server = make_server(cls.app, "127.0.0.1", cls.port)
        cls.thread = threading.Thread(target=cls.app.server.serve_forever, daemon=True)
        cls.thread.start()
        threading.Thread(target=cls.app.manifest.run, args=(cls.app.stop_event,), daemon=True).start()
        cls.base = f"http://127.0.0.1:{cls.port}"
        cls.c = Client(cls.base)
        st, _, _ = cls.c.req("POST", "/api/auth/login", {"username": "admin", "password": cls.password})
        assert st == 200

    @classmethod
    def tearDownClass(cls):
        cls.app.stop_event.set()
        cls.app.server.shutdown()
        cls.app.server.server_close()
        cls.tmp.cleanup()

    # --------------------------------------------------------------- auth
    def test_auth_required_and_login(self):
        anon = Client(self.base)
        self.assertEqual(anon.req("GET", "/api/overview")[0], 401)
        self.assertEqual(anon.req("POST", "/api/auth/login", {"username": "admin", "password": "wrong"})[0], 401)
        self.assertEqual(anon.req("GET", "/api/health")[0], 200)
        st, body, hdr = anon.req("POST", "/api/auth/login", {"username": "admin", "password": self.password})
        self.assertEqual(st, 200)
        self.assertIn("HttpOnly", hdr["Set-Cookie"])
        self.assertIn("SameSite=Strict", hdr["Set-Cookie"])
        self.assertEqual(anon.req("GET", "/api/overview")[0], 200)

    def test_password_hash_not_plaintext(self):
        row = self.app.db.one("SELECT password_hash FROM users WHERE username='admin'")
        self.assertTrue(row["password_hash"].startswith("scrypt$"))
        self.assertNotIn(self.password, row["password_hash"])

    def test_cross_origin_mutation_refused(self):
        st, body, _ = self.c.req("POST", "/api/playlists", {"name": "x"}, headers={"Origin": "http://evil.example"})
        self.assertEqual(st, 403)

    def test_json_content_type_required(self):
        st, _, _ = self.c.req("POST", "/api/playlists", raw=b'{"name":"x"}', headers={"Content-Type": "text/plain"})
        self.assertEqual(st, 415)

    def test_public_client_network_refused(self):
        self.assertFalse(self.app.client_allowed("8.8.8.8"))
        self.assertTrue(self.app.client_allowed("192.168.1.20"))
        self.assertTrue(self.app.client_allowed("127.0.0.1"))
        self.assertTrue(self.app.client_allowed("::ffff:10.1.2.3"))

    def test_settings_reject_world_network(self):
        st, body, _ = self.c.req("PUT", "/api/settings", {"config": {"allowed_networks": ["0.0.0.0/0"]}})
        self.assertEqual(st, 400)

    # ----------------------------------------------------------- security
    def test_path_traversal_blocked(self):
        for p in ("/static/../kpcc/config.py", "/static/%2e%2e/kpcc/config.py", "/admin/..%2f..%2fkpcc%2fconfig.py"):
            st, _, _ = self.c.req("GET", p)
            self.assertIn(st, (403, 404), p)
        st, _, _ = self.c.req("GET", "/api/media/browse?path=../../")
        self.assertEqual(st, 403)
        st, _, _ = self.c.req("PUT", "/api/storage", {"media_root": "/etc", "migrate": False})
        self.assertEqual(st, 400)

    def test_player_endpoints_need_token_from_lan(self):
        # simulate a LAN client: not loopback, no token, no session
        class FakeReq:
            is_local = False
            query = {}
            headers = {}
            cookies = {}
            method = "GET"
            path = "/api/player/1/manifest"
        from kpcc.web import HTTPError
        with self.assertRaises(HTTPError) as cm:
            self.app.authorize(FakeReq(), "player")
        self.assertEqual(cm.exception.status, 401)
        FakeReq.query = {"token": self.app.config.get("player_token")}
        self.app.authorize(FakeReq(), "player")  # no exception

    # -------------------------------------------------------------- media
    def upload(self, name, data, category=None):
        q = f"/api/media/upload?filename={name}" + (f"&category={category}" if category else "")
        return self.c.req("PUT", q, raw=data, headers={"Content-Type": "application/octet-stream"})

    @unittest.skipUnless(__import__("shutil").which("ffmpeg"), "ffmpeg not installed")
    def test_mislabelled_mp3_uploads(self):
        """".mp3" files that are really M4A/WebM (downloaders) or MPEG-2.5 are accepted; a video is not."""
        import subprocess
        def make(args, fmt=None):
            with tempfile.TemporaryDirectory() as d:
                out = os.path.join(d, "x.mp3")
                subprocess.run(["ffmpeg", "-v", "error", "-y", *args, *(["-f", fmt] if fmt else []), out], check=True)
                return open(out, "rb").read()
        sine = ["-f", "lavfi", "-i", "sine=f=440:d=2"]
        for name, data, fmt in (("m4a-named.mp3", make([*sine, "-c:a", "aac"], "mp4"), "M4A"),
                                ("webm-named.mp3", make([*sine, "-c:a", "libopus"], "webm"), "WEBA"),
                                ("mpeg25.mp3", make([*sine, "-ar", "8000", "-c:a", "libmp3lame", "-id3v2_version", "0"]), "MP3")):
            st, body, _ = self.upload(name, data)
            self.assertEqual(st, 200, (name, body))
            self.assertEqual((body["kind"], body["format"]), ("audio", fmt), name)
        vid = make(["-f", "lavfi", "-i", "testsrc=d=1", "-c:v", "libx264"], "mp4")
        st, _, _ = self.upload("video-named.mp3", vid)
        self.assertEqual(st, 400)

    def test_upload_validation(self):
        st, body, _ = self.upload("ok.png", png_bytes())
        self.assertEqual(st, 200, body)
        self.assertEqual((body["width"], body["height"]), (64, 36))
        self.assertEqual(self.upload("fake.jpg", b"this is not an image at all")[0], 400)
        self.assertEqual(self.upload("mismatch.jpg", png_bytes())[0], 400)
        self.assertEqual(self.upload("evil.sh", b"#!/bin/sh\n")[0], 400)
        self.assertEqual(self.upload("../../escape.png", png_bytes())[0], 200)  # name sanitised
        rows = self.app.db.all("SELECT rel_path FROM media")
        for r in rows:
            self.assertTrue((self.app.config.media_root / r["rel_path"]).resolve().is_relative_to(self.app.config.media_root))

    def test_range_request_and_thumbnail(self):
        st, m, _ = self.upload("range.png", png_bytes(320, 180))
        self.assertEqual(st, 200)
        st, data, hdr = self.c.req("GET", m["url"], headers={"Range": "bytes=0-9"})
        self.assertEqual(st, 206)
        self.assertEqual(len(data), 10)
        self.assertTrue(hdr["Content-Range"].startswith("bytes 0-9/"))
        st, data, hdr = self.c.req("GET", m["thumb"])
        self.assertEqual(st, 200)
        self.assertEqual(hdr.get_content_type(), "image/jpeg")

    def test_scan_detects_missing_and_new(self):
        st, m, _ = self.upload("gone.png", png_bytes())
        (self.app.config.media_root / m["rel_path"]).unlink()
        newfile = self.app.config.media_root / "banners" / "dropped-in.png"
        newfile.write_bytes(png_bytes(100, 50))
        r = self.c.req("POST", "/api/media/scan", {})[1]
        self.assertGreaterEqual(r["added"], 1)
        self.assertGreaterEqual(r["missing"], 1)
        self.assertEqual(self.app.db.one("SELECT status FROM media WHERE id=?", (m["id"],))["status"], "missing")

    # ---------------------------------------------- playlists & manifest
    def make_board(self):
        st, b, _ = self.c.req("POST", "/api/clocks", {"name": "Test", "cities": [
            {"name": "Ahmedabad", "country": "India", "cc": "IN", "tz": "Asia/Kolkata"},
            {"name": "Austin", "country": "USA", "cc": "US", "tz": "America/Chicago"}]})
        self.assertEqual(st, 200, b)
        return b

    def test_invalid_timezone_rejected(self):
        st, _, _ = self.c.req("POST", "/api/clocks", {"name": "Bad", "cities": [{"name": "X", "tz": "Mars/Olympus"}]})
        self.assertEqual(st, 400)

    def test_clock_face_and_numerals(self):
        board = self.make_board()
        self.assertEqual((board["settings"]["face"], board["settings"]["numerals"]), ("modern", "auto"))
        st, b, _ = self.c.req("PUT", f"/api/clocks/{board['id']}",
                              {"settings": {**board["settings"], "layout": "analog", "face": "heritage", "numerals": "arabic"}})
        self.assertEqual(st, 200, b)
        self.assertEqual((b["settings"]["face"], b["settings"]["numerals"]), ("heritage", "arabic"))
        for bad in ({"face": "nope"}, {"numerals": "klingon"}):
            st, _, _ = self.c.req("PUT", f"/api/clocks/{board['id']}", {"settings": {**board["settings"], **bad}})
            self.assertEqual(st, 400, bad)

    def test_playlist_crud_and_manifest(self):
        board = self.make_board()
        _, img, _ = self.upload("pl.png", png_bytes())
        _, missing, _ = self.upload("pl-missing.png", png_bytes())
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Mixed", "items": [
            {"type": "image", "media_id": img["id"], "duration": 15},
            {"type": "clock", "clock_board_id": board["id"], "duration": 30},
            {"type": "promo", "options": {"title": "Hello", "body": "a\nb"}},
            {"type": "image", "media_id": missing["id"]},
            {"type": "image", "media_id": img["id"], "enabled": False},
        ]})
        self.assertEqual(st, 200, p)
        self.assertEqual(len(p["items"]), 5)
        # wrong media kind for type is rejected
        st, _, _ = self.c.req("PUT", f"/api/playlists/{p['id']}", {"items": [{"type": "video", "media_id": img["id"]}]})
        self.assertEqual(st, 400)
        (self.app.config.media_root / missing["rel_path"]).unlink()
        self.app.media.validate_files()
        m = self.app.manifest.build(1, p["id"])
        types = [i["type"] for i in m["items"]]
        self.assertEqual(types, ["image", "clock", "promo"])  # missing + disabled skipped
        self.assertEqual(len(m["skipped"]), 1)
        self.assertIn(str(board["id"]), m["boards"])
        v1 = m["version"]
        self.c.req("PUT", f"/api/playlists/{p['id']}", {"name": "Mixed 2"})
        self.assertNotEqual(self.app.manifest.build(1, p["id"])["version"], v1)
        st, dup, _ = self.c.req("POST", f"/api/playlists/{p['id']}/duplicate", {})
        self.assertEqual(len(dup["items"]), len(p["items"]))
        st, d, _ = self.c.req("POST", f"/api/playlists/{dup['id']}/default", {})
        self.assertTrue(d["is_default"])
        self.assertEqual(self.app.db.value("SELECT COUNT(*) FROM playlists WHERE is_default=1"), 1)
        self.assertTrue(any(self.app.config.playlists_dir.glob(f"{p['id']}-*.json")))

    def test_schedule_resolution(self):
        _, a, _ = self.c.req("POST", "/api/playlists", {"name": "Day"})
        _, b, _ = self.c.req("POST", "/api/playlists", {"name": "Night"})
        sched = {"name": "Night", "playlist_id": b["id"], "days": "1111111", "start_time": "22:00", "end_time": "06:00", "priority": 50}
        st, s, _ = self.c.req("POST", "/api/schedules", sched)
        self.assertEqual(st, 200, s)
        screen = self.app.content.screen(1)
        at = lambda h, m=0, d=24: dt.datetime(2026, 11, d, h, m)
        self.assertEqual(self.app.content.active_playlist(screen, at(23))[0], b["id"])
        self.assertEqual(self.app.content.active_playlist(screen, at(5, 59, 25))[0], b["id"])
        self.assertNotEqual(self.app.content.active_playlist(screen, at(12))[0], b["id"])
        # weekday-only schedule, overnight window belongs to the day it starts
        s2 = Content.schedule_matches({"enabled": 1, "days": "0000100", "start_time": "22:00", "end_time": "02:00",
                                       "start_date": None, "end_date": None}, dt.datetime(2026, 11, 28, 1, 0))  # Sat 01:00 → Friday window
        self.assertTrue(s2)
        self.assertEqual(self.c.req("POST", "/api/schedules", {**sched, "start_time": "25:00"})[0], 400)
        self.c.req("DELETE", f"/api/schedules/{s['id']}")

    def test_player_events_stream_pushes_manifest(self):
        got = []

        def listen():
            req = urllib.request.Request(self.base + "/api/player/1/events")
            with urllib.request.urlopen(req, timeout=15) as r:
                for line in r:
                    got.append(line.decode().strip())
                    if line.startswith(b"event: manifest"):
                        return
        t = threading.Thread(target=listen, daemon=True)
        t.start()
        time.sleep(0.6)
        self.c.req("POST", "/api/playlists", {"name": f"Push {time.time()}"})
        self.app.content.set_default_playlist(self.app.db.value("SELECT MAX(id) FROM playlists"))
        t.join(10)
        self.assertIn("event: manifest", got)

    def test_heartbeat_and_status(self):
        st, _, _ = self.c.req("POST", "/api/player/1/heartbeat", {"state": "playing", "item": {"id": 1, "title": "x"}})
        self.assertEqual(st, 200)
        s = self.app.player.status(1)
        self.assertEqual(s["heartbeat"]["state"], "playing")

    # ------------------------------------------------------------ backups
    def test_backup_and_restore(self):
        _, p, _ = self.c.req("POST", "/api/playlists", {"name": "Before backup"})
        st, b, _ = self.c.req("POST", "/api/backups", {})
        self.assertEqual(st, 200)
        self.c.req("DELETE", f"/api/playlists/{p['id']}")
        self.assertIsNone(self.app.db.one("SELECT id FROM playlists WHERE id=?", (p["id"],)))
        st, r, _ = self.c.req("POST", f"/api/backups/{b['name']}/restore", {})
        self.assertEqual(st, 200, r)
        self.assertIsNotNone(self.app.db.one("SELECT id FROM playlists WHERE id=?", (p["id"],)))
        self.assertIn(self.c.req("GET", "/api/backups/..%2f..%2fetc%2fpasswd/download")[0], (400, 404))
        self.assertEqual(self.c.req("GET", "/api/backups/passwd/download")[0], 400)

    def test_screen_settings_validation(self):
        st, _, _ = self.c.req("PUT", "/api/screens/1", {"settings": {"theme": "neon-pink"}})
        self.assertEqual(st, 400)
        st, s, _ = self.c.req("PUT", "/api/screens/1", {"settings": {"theme": "premium-light", "image_duration": 9}})
        self.assertEqual(st, 200)
        self.assertEqual(s["screen"]["settings"]["theme"], "premium-light")
        self.assertEqual(self.app.manifest.build(1)["screen"]["theme"], "premium-light")

    # ------------------------------------------------- streams / design / channel switching
    def test_capture_item(self):
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "HDMI", "items": [
            {"type": "capture", "title": "Laptop", "options": {"device": "USB3 Video", "audio": False, "resolution": "720", "fit": "cover", "evil": 1}}]})
        self.assertEqual(st, 200, p)
        o = p["items"][0]["options"]
        self.assertEqual((o["device"], o["audio"], o["resolution"], o["fit"], o["skip_black"]), ("USB3 Video", False, "720", "cover", True))
        self.assertNotIn("evil", o)
        m = self.app.manifest.build(1, p["id"])
        it = m["items"][0]
        self.assertEqual((it["type"], it["duration"], it["options"]["volume"]), ("capture", None, 1.0))
        st, _, _ = self.c.req("POST", "/api/playlists", {"name": "Bad", "items": [{"type": "capture", "options": {"resolution": "8k"}}]})
        self.assertEqual(st, 400)
        st, p2, _ = self.c.req("POST", "/api/playlists", {"name": "Phone", "items": [{"type": "capture", "options": {"rotate": 90, "crop": "auto"}}]})
        self.assertEqual((p2["items"][0]["options"]["rotate"], p2["items"][0]["options"]["crop"]), (90, "auto"))
        st, _, _ = self.c.req("POST", "/api/playlists", {"name": "Bad", "items": [{"type": "capture", "options": {"rotate": 45}}]})
        self.assertEqual(st, 400)
        st, d, _ = self.c.req("GET", "/api/capture/devices")
        self.assertEqual(st, 200)
        self.assertIsInstance(d["items"], list)

    @unittest.skipUnless(__import__("shutil").which("ffmpeg"), "ffmpeg not installed")
    def test_capture_page_simulated_card(self):
        """Capture page endpoints against the simulated card: list, signal, live picture, show on TV."""
        from unittest import mock
        with mock.patch.dict(os.environ, {"KPCC_FAKE_CAPTURE": "1"}):
            st, d, _ = self.c.req("GET", "/api/capture/devices")
            fake = [x for x in d["items"] if x["node"] == "fake"]
            self.assertEqual(len(fake), 1)
            st, sig, _ = self.c.req("GET", "/api/capture/probe?node=fake")
            self.assertEqual(st, 200, sig)
            self.assertEqual((sig["width"], sig["height"], sig["picture"], sig["sound"]), (1280, 720, True, True))
            run = self.app.capture.video_preview("fake")
            got = bytearray()
            def write(b):
                got.extend(b)
                if len(got) > 40000:
                    raise BrokenPipeError
            with self.assertRaises(BrokenPipeError):
                run(write)
            self.assertTrue(got.startswith(b"--kpccframe"))
            self.assertEqual(self.app.capture._procs, {})  # ffmpeg stopped when the viewer left
            st, ov, _ = self.c.req("POST", "/api/capture/show", {"node": "fake", "minutes": 2})
            self.assertEqual(st, 200, ov)
            pl = self.app.content.playlist(ov["playlist_id"])
            self.assertEqual(pl["items"][0]["type"], "capture")
            self.c.req("DELETE", "/api/screens/1/override")
        st, _, _ = self.c.req("GET", "/api/capture/probe?node=/dev/nothing")
        self.assertEqual(st, 404)

    def test_fallback_playlist(self):
        """When the playlist on air cannot play, the manifest offers the next rule down of the schedule."""
        _, img, _ = self.upload("fb.png", png_bytes())
        mk = lambda name, items: self.c.req("POST", "/api/playlists", {"name": name, "items": items})[1]
        default = mk("Default", [{"type": "image", "media_id": img["id"]}])
        slot = mk("Slot", [{"type": "image", "media_id": img["id"]}])
        cap = mk("Capture", [{"type": "capture", "options": {}}])
        self.c.req("PUT", "/api/screens/1", {"default_playlist_id": default["id"]})
        m = self.app.manifest.build(1)
        self.assertIsNone(m["fallback"])  # the default playlist has nothing below it
        st, sc, _ = self.c.req("POST", "/api/schedules", {"name": "All day", "playlist_id": slot["id"], "days": "1111111",
                                                          "start_time": "00:00", "end_time": "00:00"})
        self.assertEqual(st, 200, sc)
        self.assertEqual(self.app.manifest.build(1)["fallback"]["playlist"]["id"], default["id"])  # slot -> default
        self.c.req("POST", "/api/screens/1/override", {"playlist_id": cap["id"], "minutes": 5})
        m = self.app.manifest.build(1)
        self.assertEqual(m["playlist"]["id"], cap["id"])
        self.assertEqual(m["fallback"]["playlist"]["id"], slot["id"])  # override -> the time slot on now
        self.assertTrue(all(str(i["id"]).startswith("fb:") for i in m["fallback"]["items"]))
        self.c.req("DELETE", "/api/screens/1/override")
        self.c.req("DELETE", f"/api/schedules/{sc['id']}")

    def test_youtube_channel_handles(self):
        """@handle links become the channel's permanent live link; the live list parses YouTube's page (no network here)."""
        from unittest import mock
        from kpcc import youtube
        cid = "UC" + "a" * 22
        lockup = lambda vid, title, rows: {"lockupViewModel": {"contentId": vid, "metadata": {"lockupMetadataViewModel": {
            "title": {"content": title}, "metadata": {"rows": [{"parts": [{"text": {"content": r}} for r in rows]}]}}}}}
        page = (f'<link rel="canonical" href="https://www.youtube.com/channel/{cid}"><meta property="og:title" content="News &amp; Co">'
                '<script>var ytInitialData = ' + json.dumps({"items": [lockup("AAAAAAAAAAA", "24x7 live", ["120 watching"]),
                                                                    lockup("BBBBBBBBBBB", "Yesterday's show", ["Streamed 1 day ago"]),
                                                                    lockup("CCCCCCCCCCC", "Tonight", ["Scheduled for 8 PM"])]}) + ';</script>')
        youtube._IDS.clear(); youtube._LIVES.clear()
        with mock.patch.object(youtube, "_get", return_value=page), mock.patch.object(youtube, "_embeddable", return_value=True):
            from kpcc.content import parse_stream_url
            info = parse_stream_url("https://www.youtube.com/@newsco/live")
            self.assertEqual((info["kind"], info["url"]), ("channel-live", f"https://www.youtube.com/channel/{cid}/live"))
            st, r, _ = self.c.req("GET", "/api/youtube/lives?channel=newsco")
            self.assertEqual(st, 200, r)
            self.assertEqual(r["name"], "News & Co")
            self.assertEqual([(x["video_id"], x["live"], x["upcoming"]) for x in r["streams"]],
                             [("AAAAAAAAAAA", True, False), ("CCCCCCCCCCC", False, True)])
            st, p, _ = self.c.req("POST", "/api/playlists", {"name": "News", "items": [
                {"type": "youtube", "options": {"url": "youtube.com/@newsco/live"}}]})
            self.assertEqual(p["items"][0]["options"]["url"], f"https://www.youtube.com/channel/{cid}/live")
        st, _, _ = self.c.req("GET", "/api/youtube/lives?channel=" + "bad%20%3Cname%3E!")
        self.assertEqual(st, 400)

    def test_stream_links(self):
        from kpcc.content import parse_stream_url
        self.assertEqual(parse_stream_url("https://youtu.be/aqz-KE-bpKQ?t=1m5s")["start"], 65)
        self.assertEqual(parse_stream_url("youtube.com/live/jfKfPfyJRdk")["kind"], "live")
        self.assertEqual(parse_stream_url("https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI")["kind"], "playlist")
        self.assertEqual(parse_stream_url("https://cdn.example.com/live/index.m3u8")["kind"], "hls")
        for bad in ("", "https://example.com/page.html", "javascript:alert(1)"):
            with self.assertRaises(Exception):
                parse_stream_url(bad)
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Streams", "items": [
            {"type": "youtube", "options": {"url": "https://youtu.be/aqz-KE-bpKQ", "evil": 1}}]})
        self.assertEqual(st, 200)
        self.assertNotIn("evil", p["items"][0]["options"])
        m = self.app.manifest.build(1, p["id"])
        self.assertEqual(m["items"][0]["stream"]["video_id"], "aqz-KE-bpKQ")
        self.assertIsNone(m["items"][0]["duration"])  # plays to the end
        st, body, _ = self.c.req("POST", "/api/playlists", {"name": "Bad", "items": [{"type": "youtube", "options": {"url": "https://example.com/x"}}]})
        self.assertEqual(st, 400)

    def test_design_validation(self):
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Designed", "settings": {"design": {
            "layout": "lband", "side": {"size": 0.3, "media_ids": [99999, "x"], "mode": "ads"},
            "bar": {"text": "Hello", "style": "weird"}, "logo": {"media_id": 99999}}}})
        self.assertEqual(st, 200)
        d = p["settings"]["design"]
        self.assertEqual(d["side"]["media_ids"], [])  # unknown media dropped
        self.assertEqual(d["bar"]["style"], "accent")
        self.assertIsNone(d["logo"]["media_id"])
        self.assertEqual(self.app.manifest.build(1, p["id"])["design"]["layout"], "lband")
        self.assertEqual(self.c.req("POST", "/api/playlists", {"name": "x", "settings": {"design": {"layout": "nope"}}})[0], 400)
        self.assertEqual(self.c.req("POST", "/api/playlists", {"name": "x", "settings": {"design": {"side": {"size": 5}}}})[0], 400)

    def test_override_and_all_day_slot(self):
        st, a, _ = self.c.req("POST", "/api/playlists", {"name": "Normal"})
        st, b, _ = self.c.req("POST", "/api/playlists", {"name": "Breaking"})
        self.c.req("PUT", "/api/screens/1", {"default_playlist_id": a["id"]})
        st, ov, _ = self.c.req("POST", "/api/screens/1/override", {"playlist_id": b["id"], "minutes": 30})
        self.assertEqual(st, 200)
        self.assertEqual(self.app.content.active_playlist(self.app.content.screen(1))[:2], (b["id"], "override"))
        # expiry
        self.app.db.set_setting("override_1", {**ov, "until": time.time() - 1})
        self.assertEqual(self.app.content.active_playlist(self.app.content.screen(1))[0], a["id"])
        # quick link creates/reuses one playlist
        st, q1, _ = self.c.req("POST", "/api/screens/1/override", {"url": "https://youtu.be/aqz-KE-bpKQ"})
        st, q2, _ = self.c.req("POST", "/api/screens/1/override", {"url": "https://youtu.be/jNQXAC9IVRw", "minutes": 15})
        self.assertEqual(q1["playlist_id"], q2["playlist_id"])
        self.assertEqual(self.c.req("DELETE", "/api/screens/1/override")[0], 200)
        self.assertIsNone(self.app.content.override(1))
        self.c.req("PUT", "/api/screens/1", {"default_playlist_id": None})
        # start == end means all day
        import datetime as dt
        slot = {"enabled": True, "start_time": "00:00", "end_time": "00:00", "days": "0000011", "start_date": None, "end_date": None}
        self.assertTrue(self.app.content.schedule_matches(slot, dt.datetime(2026, 11, 28, 23, 59)))  # Saturday
        self.assertFalse(self.app.content.schedule_matches(slot, dt.datetime(2026, 11, 27, 12, 0)))  # Friday

    def test_schema_v1_upgrade(self):
        import sqlite3
        from kpcc import db as dbmod
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "old.db"
            c = sqlite3.connect(path)
            c.executescript(dbmod.SCHEMA_V1 + "; PRAGMA user_version=1;")
            c.execute("INSERT INTO playlists(name, created_at, updated_at) VALUES('p', 0, 0)")
            c.execute("INSERT INTO playlist_items(playlist_id, position, type) VALUES(1, 0, 'image')")
            c.commit(); c.close()
            new = dbmod.Database(path)
            self.assertEqual(new.value("PRAGMA user_version"), len(dbmod.MIGRATIONS))
            self.assertEqual(new.value("SELECT type FROM playlist_items"), "image")
            new.execute("INSERT INTO playlist_items(playlist_id, position, type) VALUES(1, 1, 'youtube')")
            new.close_thread()

    # ------------------------------------------------- audio library / bulk delete / music / mirror
    def _make_audio(self, name="tone.mp3"):
        import shutil, subprocess
        if not shutil.which("ffmpeg"):
            self.skipTest("ffmpeg not installed")
        out = Path(self.tmp.name) / name
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
                        "-metadata", "title=Test Tone", "-metadata", "artist=KPCC", str(out)], check=True)
        return out.read_bytes()

    def test_audio_upload_and_music(self):
        st, m, _ = self.c.req("PUT", "/api/media/upload?filename=tone.mp3", raw=self._make_audio(),
                              headers={"Content-Type": "application/octet-stream"})
        self.assertEqual(st, 200, m)
        self.assertEqual(m["kind"], "audio")
        self.assertEqual(m["category"], "audio")
        self.assertEqual(m["title"], "KPCC – Test Tone")
        self.assertGreater(m["duration"], 1.5)
        st, _, _ = self.c.req("GET", f"/api/media/{m['id']}/thumbnail")
        self.assertEqual(st, 200)
        # wrong extension for audio content is refused
        st, _, _ = self.c.req("PUT", "/api/media/upload?filename=tone.png", raw=self._make_audio("t2.mp3"),
                              headers={"Content-Type": "application/octet-stream"})
        self.assertEqual(st, 400)
        # background music belongs to the screen and plays whatever playlist is on
        scr = self.app.content.screen(1)["settings"]
        st, body, _ = self.c.req("PUT", "/api/screens/1", {"settings": {**scr, "music": {
            "enabled": True, "volume": 0.4, "tracks": [{"media_id": m["id"]}, {"url": "https://youtu.be/aqz-KE-bpKQ"}, {"media_id": 999999}]}}})
        self.assertEqual(st, 200, body)
        self.assertEqual(len(body["screen"]["settings"]["music"]["tracks"]), 2)  # unknown media dropped
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Any playlist"})
        mf = self.app.manifest.build(1, p["id"])["music"]
        self.assertEqual([t["kind"] for t in mf["tracks"]], ["file", "youtube"])
        self.assertEqual(mf["volume"], 0.4)
        st, _, _ = self.c.req("PUT", "/api/screens/1", {"settings": {**scr, "music": {"tracks": [{"url": "https://example.com/a.mp4"}]}}})
        self.assertEqual(st, 400)
        self.c.req("PUT", "/api/screens/1", {"settings": {**scr, "music": {"enabled": False, "tracks": []}}})

    def test_bulk_delete(self):
        ids = []
        for i in range(3):
            st, m, _ = self.c.req("PUT", f"/api/media/upload?filename=bulk{i}.png", raw=png_bytes(32 + i, 18),
                                  headers={"Content-Type": "application/octet-stream"})
            ids.append(m["id"])
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "uses bulk0", "items": [{"type": "image", "media_id": ids[0]}]})
        st, r, _ = self.c.req("POST", "/api/media/delete", {"ids": ids, "force": False})
        self.assertEqual(sorted(r["deleted"]), sorted(ids[1:]))
        self.assertEqual([x["id"] for x in r["in_use"]], [ids[0]])
        st, r, _ = self.c.req("POST", "/api/media/delete", {"ids": [ids[0]], "force": True})
        self.assertEqual(r["deleted"], [ids[0]])
        self.assertEqual(self.app.content.playlist(p["id"])["items"], [])
        self.assertEqual(self.c.req("POST", "/api/media/delete", {"ids": []})[0], 400)

    def test_now_mirror_and_net(self):
        self.app.player.heartbeats.pop(1, None)
        self.assertFalse(self.app.player.now(1)["live"])
        t0 = time.time() * 1000 - 5000
        self.app.player.heartbeat(1, {"state": "playing", "item": {"id": 42, "index": 2, "started_at": t0}, "manifest_version": "v1"}, False)
        n = self.app.player.now(1)
        self.assertTrue(n["live"]); self.assertEqual(n["item_id"], 42)
        self.assertAlmostEqual(n["elapsed"], 5, delta=1.5)
        self.app.player.heartbeat(1, {"state": "playing", "item": {"id": 43}}, True)  # previews never count
        self.assertEqual(self.app.player.now(1)["item_id"], 42)
        st, body, _ = self.c.req("GET", "/api/player/1/net")
        self.assertEqual(st, 200)
        self.assertIn("online", body)

    def test_schema_v2_to_v3_keeps_media_links(self):
        import sqlite3
        from kpcc import db as dbmod
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "v2.db"
            c = sqlite3.connect(path)
            c.executescript(dbmod.SCHEMA_V1 + ";" + dbmod.SCHEMA_V2 + "; PRAGMA user_version=2;")
            c.execute("INSERT INTO media(kind, category, rel_path, original_name, title, created_at, updated_at) "
                      "VALUES('image','images','images/a.png','a.png','A',0,0)")
            c.execute("INSERT INTO playlists(name, created_at, updated_at) VALUES('p', 0, 0)")
            c.execute("INSERT INTO playlist_items(playlist_id, position, type, media_id) VALUES(1, 0, 'image', 1)")
            c.commit(); c.close()
            new = dbmod.Database(path)
            self.assertEqual(new.value("PRAGMA user_version"), 3)
            self.assertEqual(new.value("SELECT media_id FROM playlist_items"), 1)  # link survived the rebuild
            self.assertEqual(new.value("PRAGMA foreign_keys"), 1)
            new.execute("INSERT INTO media(kind, category, rel_path, original_name, title, created_at, updated_at) "
                        "VALUES('audio','audio','audio/b.mp3','b.mp3','B',0,0)")
            new.close_thread()

    def test_qr_overlay_and_slide(self):
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "QR", "settings": {"design": {"layout": "full", "qr": {
            "enabled": True, "kind": "wifi", "ssid": "KPCC-Guest", "password": "Welcome2026", "style": "dark", "opacity": 0.4,
            "size": 0.5}}}})
        self.assertEqual(st, 400)  # size above the limit
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "QR", "settings": {"design": {"layout": "full", "qr": {
            "enabled": True, "kind": "wifi", "ssid": "KPCC-Guest", "password": "Welcome2026", "style": "weird", "opacity": 0.4}}},
            "items": [{"type": "qr", "duration": 15, "options": {"kind": "contact", "name": "Krupal Projects", "phone": "+91 90999 79977",
                                                                 "title": "Save our number", "evil": "x"}}]})
        self.assertEqual(st, 200, p)
        q = p["settings"]["design"]["qr"]
        self.assertEqual((q["style"], q["opacity"], q["ssid"]), ("auto", 0.4, "KPCC-Guest"))
        self.assertNotIn("evil", p["items"][0]["options"])
        m = self.app.manifest.build(1, p["id"])
        self.assertTrue(m["design"]["qr"]["enabled"])
        self.assertEqual(m["items"][0]["type"], "qr")
        self.assertEqual(m["items"][0]["duration"], 15)
        # a shown code must have content; a switched-off overlay may be empty
        st, body, _ = self.c.req("POST", "/api/playlists", {"name": "x", "items": [{"type": "qr", "options": {"kind": "contact", "name": "A"}}]})
        self.assertEqual(st, 400)
        st, _, _ = self.c.req("POST", "/api/playlists", {"name": "x", "settings": {"design": {"qr": {"enabled": False, "kind": "link"}}}})
        self.assertEqual(st, 200)

    def test_unread_body_does_not_break_keepalive(self):
        """A POST whose body the handler ignores must not corrupt the next request on the same connection."""
        import http.client
        cookie = "; ".join(f"{c.name}={c.value}" for c in self.c.jar)
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        h = {"Content-Type": "application/json", "Cookie": cookie}
        conn.request("POST", "/api/screens/1/player/identify", body=b"{}", headers=h)
        r1 = conn.getresponse(); r1.read()
        conn.request("GET", "/api/playlists", headers=h)
        r2 = conn.getresponse(); r2.read()
        conn.close()
        self.assertEqual(r1.status, 200)
        self.assertEqual(r2.status, 200)

    def test_playlist_queue(self):
        st, a, _ = self.c.req("PUT", "/api/media/upload?filename=qa.png", raw=png_bytes(40, 22), headers={"Content-Type": "application/octet-stream"})
        st, pa, _ = self.c.req("POST", "/api/playlists", {"name": "Part A", "settings": {"image_duration": 30, "design": {"layout": "bar"}},
                                                          "items": [{"type": "image", "media_id": a["id"]}, {"type": "clock", "duration": 7}]})
        st, pb, _ = self.c.req("POST", "/api/playlists", {"name": "Part B", "items": [{"type": "image", "media_id": a["id"], "duration": 5}]})
        st, q, _ = self.c.req("POST", "/api/playlists", {"name": "Queue", "items": [
            {"type": "playlist", "options": {"playlist_id": pa["id"]}}, {"type": "playlist", "options": {"playlist_id": pb["id"]}},
            {"type": "playlist", "options": {"playlist_id": pa["id"]}}]})
        self.assertEqual(st, 200, q)
        m = self.app.manifest.build(1, q["id"])
        self.assertEqual([i["duration"] for i in m["items"]], [30, 7, 5, 30, 7])  # each part keeps its own defaults
        self.assertEqual(len({str(i["id"]) for i in m["items"]}), 5)  # repeated parts still get unique ids
        self.assertEqual(m["designs"][str(pa["id"])]["layout"], "bar")
        self.assertEqual(m["items"][0]["design_ref"], str(pa["id"]))
        self.assertAlmostEqual(self.app.content.estimate_duration(q["id"]), 37 + 5 + 37, delta=0.5)
        # no self reference; deleting a part removes it from the queue
        self.assertEqual(self.c.req("PUT", f"/api/playlists/{q['id']}", {"items": [{"type": "playlist", "options": {"playlist_id": q["id"]}}]})[0], 400)
        self.c.req("DELETE", f"/api/playlists/{pb['id']}")
        self.assertEqual(len(self.app.content.playlist(q["id"])["items"]), 2)

    def test_image_duration_upgrade(self):
        st, a, _ = self.c.req("PUT", "/api/media/upload?filename=up.png", raw=png_bytes(44, 22), headers={"Content-Type": "application/octet-stream"})
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Old", "settings": {"image_duration": 25},
                                                         "items": [{"type": "image", "media_id": a["id"], "duration": 12},
                                                                   {"type": "image", "media_id": a["id"], "duration": 8}]})
        done = [x for x in (self.app.db.get_setting("data_upgrades") or []) if x != "image-default-duration"]
        self.app.db.set_setting("data_upgrades", done)
        self.app.content.upgrade_data()
        self.assertEqual([i["duration"] for i in self.app.manifest.build(1, p["id"])["items"]], [25, 8])


    def test_append_uploaded_media(self):
        st, a, _ = self.c.req("PUT", "/api/media/upload?filename=ap.png", raw=png_bytes(46, 22), headers={"Content-Type": "application/octet-stream"})
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Uploads", "items": [{"type": "image", "media_id": a["id"], "duration": 5}]})
        st, r, _ = self.c.req("POST", f"/api/playlists/{p['id']}/append", {"media_ids": [a["id"], 999999]})
        self.assertEqual(st, 200, r)
        self.assertEqual(r["added"], 1)
        self.assertEqual([i["type"] for i in r["items"]], ["image", "image"])
        self.assertIsNone(r["items"][1]["duration"])  # follows the playlist's image duration
        st, r, _ = self.c.req("POST", f"/api/playlists/{p['id']}/append", {"media_ids": []})
        self.assertEqual(st, 400)

    def test_discover_identity_is_public(self):
        anon = Client(self.base)
        st, d, _ = anon.req("GET", "/api/discover")
        self.assertEqual(st, 200)
        self.assertEqual(d["service"], "kpcc-signage")
        self.assertEqual(d["port"], self.port)
        self.assertTrue(d["name"] and d["version"])
        self.assertTrue(d["screens"])
        s0 = d["screens"][0]
        self.assertEqual(set(s0), {"id", "name", "enabled", "playback"})
        self.assertIn(s0["playback"], ("stopped", "starting", "unresponsive", "playing", "idle", "unknown"))
        self.assertNotIn("player_token", json.dumps(d))
        self.assertEqual(anon.req("GET", "/api/health")[1]["service"], "kpcc-signage")

    def test_item_and_playlist_volume(self):
        st, a, _ = self.c.req("PUT", "/api/media/upload?filename=vv.png", raw=png_bytes(48, 22), headers={"Content-Type": "application/octet-stream"})
        st, p, _ = self.c.req("POST", "/api/playlists", {"name": "Vol", "settings": {"video_volume": 0.5}, "items": [
            {"type": "youtube", "options": {"url": "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "volume": 0.3}},
            {"type": "youtube", "options": {"url": "https://www.youtube.com/watch?v=dQw4w9WgXcQ"}}]})
        self.assertEqual(st, 200, p)
        self.assertEqual(p["settings"]["video_volume"], 0.5)
        m = self.app.manifest.build(1, p["id"])
        self.assertEqual([i["options"]["volume"] for i in m["items"]], [0.3, 0.5])  # own, then playlist default
        st, p2, _ = self.c.req("PUT", f"/api/playlists/{p['id']}", {"settings": {"video_volume": None}})
        m = self.app.manifest.build(1, p["id"])
        self.assertEqual(m["items"][1]["options"]["volume"], 0.8)  # screen default
        st, e, _ = self.c.req("POST", "/api/playlists", {"name": "Bad", "items": [
            {"type": "youtube", "options": {"url": "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "volume": 3}}]})
        self.assertEqual(st, 400)

if __name__ == "__main__":
    unittest.main(verbosity=2)
