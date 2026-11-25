"""Internet reachability, checked from the signage PC itself.

The player asks before each YouTube item so that, without internet, those slides are skipped at once
instead of waiting for the YouTube player to time out."""
from __future__ import annotations

import os
import socket
import threading
import time

TARGETS = (("www.youtube.com", 443), ("www.youtube-nocookie.com", 443), ("1.1.1.1", 443))
if os.environ.get("KPCC_NET_TARGETS"):  # testing: e.g. "127.0.0.1:9" simulates no internet
    TARGETS = tuple((h, int(p)) for h, p in (t.rsplit(":", 1) for t in os.environ["KPCC_NET_TARGETS"].split(",")))


class NetService:
    def __init__(self, app):
        self.app = app
        self.online: bool | None = None
        self.checked_at = 0.0
        self.changed_at = 0.0
        self._lock = threading.Lock()

    @staticmethod
    def _probe() -> bool:
        for host, port in TARGETS:
            try:
                with socket.create_connection((host, port), timeout=3):
                    return True
            except OSError:
                continue
        return False

    def check(self) -> bool:
        ok = self._probe()
        with self._lock:
            prev, self.online, self.checked_at = self.online, ok, time.time()
            if prev is not None and prev != ok:
                self.changed_at = self.checked_at
                (self.app.events.info if ok else self.app.events.warning)(
                    "network", "Internet connection restored — YouTube items play again" if ok
                    else "No internet connection — YouTube items are skipped until it returns")
                self.app.hub.publish("admin", "net", self.state())
        return ok

    def state(self) -> dict:
        return {"online": self.online, "checked_at": self.checked_at, "changed_at": self.changed_at}

    def current(self) -> dict:
        if time.time() - self.checked_at > 30:  # stale (or never checked): check now
            self.check()
        return self.state()

    def run(self, stop: threading.Event):
        while not stop.is_set():
            try:
                self.check()
            except Exception:
                pass
            stop.wait(30 if self.online else 15)
