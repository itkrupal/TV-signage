"""Tiny stdlib-only Marionette client to drive a headless Firefox for UI smoke tests.

Firefox is used only as a *test* browser (it ships with Ubuntu); production playback uses Chromium.

    python3 tests/browser.py shot URL out.png [--size 1920x1080] [--wait 4]
"""
from __future__ import annotations

import base64
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path


class Marionette:
    def __init__(self, width=1920, height=1080, port=2828, profile_dir: str | None = None):
        self.port = port
        base = Path(profile_dir or (Path(__file__).resolve().parent.parent / "runtime" / "ff-profile"))
        if base.exists():
            shutil.rmtree(base)
        base.mkdir(parents=True)
        (base / "user.js").write_text(
            'user_pref("marionette.port", %d);\n'
            'user_pref("browser.shell.checkDefaultBrowser", false);\n'
            'user_pref("datareporting.policy.dataSubmissionEnabled", false);\n'
            'user_pref("toolkit.telemetry.reportingpolicy.firstRun", false);\n'
            'user_pref("media.autoplay.default", 0);\n'
            'user_pref("browser.startup.homepage_override.mstone", "ignore");\n' % port)
        ff = shutil.which("firefox") or "/snap/bin/firefox"
        env = {**os.environ, "MOZ_HEADLESS": "1", "MOZ_HEADLESS_WIDTH": str(width), "MOZ_HEADLESS_HEIGHT": str(height)}
        self.proc = subprocess.Popen([ff, "--marionette", "--headless", "--no-remote", "-profile", str(base)],
                                     env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.sock = None
        for _ in range(120):
            try:
                self.sock = socket.create_connection(("127.0.0.1", port), timeout=60)
                break
            except OSError:
                time.sleep(0.5)
        if not self.sock:
            raise RuntimeError("Firefox marionette did not start")
        self._buf = b""
        self._read()  # greeting
        self.msgid = 0
        self.cmd("WebDriver:NewSession", {"capabilities": {"alwaysMatch": {"acceptInsecureCerts": True}}})
        self.cmd("WebDriver:SetWindowRect", {"width": width, "height": height})

    def _read(self):
        while b":" not in self._buf:
            self._buf += self.sock.recv(65536)
        n, rest = self._buf.split(b":", 1)
        n = int(n)
        while len(rest) < n:
            rest += self.sock.recv(1 << 20)
        self._buf = rest[n:]
        return json.loads(rest[:n])

    def cmd(self, name, params=None):
        self.msgid += 1
        data = json.dumps([0, self.msgid, name, params or {}]).encode()
        self.sock.sendall(str(len(data)).encode() + b":" + data)
        while True:
            msg = self._read()
            if msg[0] == 1 and msg[1] == self.msgid:
                if msg[2]:
                    raise RuntimeError(f"{name}: {msg[2]}")
                return msg[3]

    def go(self, url):
        self.cmd("WebDriver:Navigate", {"url": url})

    def js(self, script, args=None):
        return self.cmd("WebDriver:ExecuteScript", {"script": script, "args": args or []}).get("value")

    def shot(self, path):
        data = self.cmd("WebDriver:TakeScreenshot", {"full": False})["value"]
        Path(path).write_bytes(base64.b64decode(data))

    def close(self):
        try:
            self.cmd("WebDriver:DeleteSession")
        except Exception:
            pass
        self.proc.terminate()
        try:
            self.proc.wait(10)
        except Exception:
            self.proc.kill()


if __name__ == "__main__":
    if len(sys.argv) >= 4 and sys.argv[1] == "shot":
        size = "1920x1080"
        wait = 4.0
        if "--size" in sys.argv:
            size = sys.argv[sys.argv.index("--size") + 1]
        if "--wait" in sys.argv:
            wait = float(sys.argv[sys.argv.index("--wait") + 1])
        w, h = map(int, size.split("x"))
        m = Marionette(w, h)
        try:
            m.go(sys.argv[2])
            time.sleep(wait)
            m.shot(sys.argv[3])
        finally:
            m.close()
    else:
        print(__doc__)
