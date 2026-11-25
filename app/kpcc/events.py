"""In-process publish/subscribe hub feeding SSE streams, plus the persistent event log."""
from __future__ import annotations

import logging
import queue
import threading
import time

log = logging.getLogger("kpcc")


class Subscription:
    def __init__(self, hub: "Hub", channel: str):
        self.hub = hub
        self.channel = channel
        self.q: queue.Queue = queue.Queue(maxsize=500)

    def get(self, timeout: float):
        try:
            return self.q.get(timeout=timeout)
        except queue.Empty:
            return None

    def close(self):
        self.hub.unsubscribe(self)


class Hub:
    def __init__(self):
        self._subs: list[Subscription] = []
        self._lock = threading.Lock()

    def subscribe(self, channel: str) -> Subscription:
        s = Subscription(self, channel)
        with self._lock:
            self._subs.append(s)
        return s

    def unsubscribe(self, s: Subscription):
        with self._lock:
            if s in self._subs:
                self._subs.remove(s)

    def count(self, channel: str) -> int:
        with self._lock:
            return sum(1 for s in self._subs if s.channel == channel)

    def publish(self, channel: str, event: str, data) -> None:
        with self._lock:
            subs = [s for s in self._subs if s.channel == channel]
        for s in subs:
            try:
                s.q.put_nowait((event, data))
            except queue.Full:  # slow consumer: drop oldest
                try:
                    s.q.get_nowait()
                    s.q.put_nowait((event, data))
                except queue.Empty:
                    pass

    def stream(self, channel: str, initial=None, keepalive: float = 20.0, stop: threading.Event | None = None):
        """Return a runner for ``web.StreamResponse``."""
        def runner(write):
            sub = self.subscribe(channel)
            try:
                for ev, data in (initial() if callable(initial) else initial or []):
                    write(ev, data)
                while not (stop and stop.is_set()):
                    item = sub.get(keepalive)
                    if item is None:
                        write("ping", {"t": time.time()})
                        continue
                    write(*item)
            finally:
                sub.close()
        return runner


class EventLog:
    """Writes important events to the database and to the admin live stream."""

    def __init__(self, db, hub: Hub, retention_days: int = 30, max_rows: int = 50000):
        self.db = db
        self.hub = hub
        self.retention_days = retention_days
        self.max_rows = max_rows

    def write(self, level: str, source: str, message: str, data: dict | None = None) -> None:
        level = level.upper()
        getattr(log, level.lower() if level != "WARN" else "warning", log.info)(f"[{source}] {message}")
        entry = {"ts": time.time(), "level": level, "source": source, "message": message, "data": data}
        try:
            entry["id"] = self.db.insert("event_log", entry)
        except Exception as e:  # logging must never break the caller
            log.error("event log write failed: %s", e)
        self.hub.publish("admin", "log", entry)

    def info(self, source, message, data=None):
        self.write("INFO", source, message, data)

    def warning(self, source, message, data=None):
        self.write("WARNING", source, message, data)

    def error(self, source, message, data=None):
        self.write("ERROR", source, message, data)

    def prune(self) -> None:
        cutoff = time.time() - self.retention_days * 86400
        self.db.execute("DELETE FROM event_log WHERE ts < ?", (cutoff,))
        self.db.execute("DELETE FROM event_log WHERE id <= (SELECT id FROM event_log ORDER BY id DESC LIMIT 1 OFFSET ?)",
                        (self.max_rows,))
