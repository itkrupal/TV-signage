"""Database + configuration backups (online SQLite backup API, retention, restore)."""
from __future__ import annotations

import datetime as dt
import io
import json
import re
import sqlite3
import tarfile
import tempfile
import threading
import time
from pathlib import Path

from . import VERSION
from .web import HTTPError

NAME_RX = re.compile(r"^kpcc-backup-\d{8}-\d{6}(-[a-z0-9-]+)?\.tar\.gz$")


class Backups:
    def __init__(self, app):
        self.app = app
        self.dir: Path = app.config.backups_dir
        self._lock = threading.Lock()

    def settings(self) -> dict:
        return {"time": "02:30", "keep": 14, "enabled": True, **(self.app.db.get_setting("backup", {}) or {})}

    def list(self) -> list[dict]:
        out = []
        for p in sorted(self.dir.glob("kpcc-backup-*.tar.gz"), reverse=True):
            meta = {}
            try:
                with tarfile.open(p) as t:
                    f = t.extractfile("backup.json")
                    meta = json.loads(f.read()) if f else {}
            except Exception:
                meta = {"error": "unreadable"}
            out.append({"name": p.name, "size": p.stat().st_size, "created": p.stat().st_mtime, "meta": meta})
        return out

    def path(self, name: str) -> Path:
        if not NAME_RX.match(name or ""):
            raise HTTPError(400, "Invalid backup name")
        p = self.dir / name
        if not p.exists():
            raise HTTPError(404, "Backup not found")
        return p

    def create(self, label: str = "manual") -> dict:
        label = re.sub(r"[^a-z0-9-]", "", label.lower())[:20]
        with self._lock:
            stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
            name = f"kpcc-backup-{stamp}{'-' + label if label else ''}.tar.gz"
            out = self.dir / name
            with tempfile.TemporaryDirectory(dir=self.app.config.cache_dir) as td:
                snap = Path(td) / "kpcc.db"
                dest = sqlite3.connect(snap)
                self.app.db.connect().backup(dest)
                dest.close()
                db = self.app.db
                meta = {"version": VERSION, "created": time.time(), "label": label,
                        "counts": {t: db.value(f"SELECT COUNT(*) FROM {t}") for t in
                                   ("media", "playlists", "playlist_items", "clock_boards", "screens", "schedules")}}
                tmp = out.with_suffix(".part")
                with tarfile.open(tmp, "w:gz") as tar:
                    tar.add(snap, "database/kpcc.db")
                    cfg = self.app.config.config_file
                    if cfg.exists():
                        tar.add(cfg, "config/kpcc.json")
                    for pl in self.app.config.playlists_dir.glob("*.json"):
                        tar.add(pl, f"playlists/{pl.name}")
                    data = json.dumps(meta, indent=2).encode()
                    ti = tarfile.TarInfo("backup.json")
                    ti.size = len(data)
                    ti.mtime = int(time.time())
                    tar.addfile(ti, io.BytesIO(data))
                tmp.rename(out)
            out.chmod(0o600)
        self.prune()
        self.app.events.info("backup", f"Backup created: {name}")
        return {"name": name, "size": out.stat().st_size}

    def prune(self):
        keep = int(self.settings()["keep"])
        files = sorted(self.dir.glob("kpcc-backup-*.tar.gz"), reverse=True)
        auto = [f for f in files if f.name.endswith("-auto.tar.gz")]
        for f in auto[keep:]:
            f.unlink(missing_ok=True)

    def delete(self, name: str):
        self.path(name).unlink()

    def restore(self, name: str, restore_config: bool = False) -> dict:
        src = self.path(name)
        with tempfile.TemporaryDirectory(dir=self.app.config.cache_dir) as td:
            with tarfile.open(src) as tar:
                members = {m.name: m for m in tar.getmembers()}
                if "database/kpcc.db" not in members:
                    raise HTTPError(400, "Backup does not contain a database")
                tar.extract(members["database/kpcc.db"], td, filter="data")
                cfg_member = members.get("config/kpcc.json")
                if restore_config and cfg_member:
                    tar.extract(cfg_member, td, filter="data")
            snap = Path(td) / "database" / "kpcc.db"
            conn = sqlite3.connect(snap)
            try:
                ok = conn.execute("PRAGMA integrity_check").fetchone()[0]
                tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
                if ok != "ok" or not {"media", "playlists", "screens"} <= tables:
                    raise HTTPError(400, f"Backup database failed validation ({ok})")
                self.create("pre-restore")
                with self.app.db.write_lock:
                    conn.backup(self.app.db.connect())
            finally:
                conn.close()
            if restore_config and cfg_member:
                data = json.loads((Path(td) / "config" / "kpcc.json").read_text())
                data["player_token"] = self.app.config.get("player_token")
                self.app.config.update(**data)
        self.app.db.migrate()
        self.app.events.warning("backup", f"Restored backup {name}")
        self.app.media.validate_files()
        self.app.content_changed()
        return {"ok": True}

    def run(self, stop: threading.Event):
        done_for = None
        while not stop.is_set():
            s = self.settings()
            now = dt.datetime.now()
            key = now.date().isoformat()
            if s["enabled"] and now.strftime("%H:%M") >= s["time"] and done_for != key:
                last = max((p.stat().st_mtime for p in self.dir.glob("kpcc-backup-*-auto.tar.gz")), default=0)
                if dt.date.fromtimestamp(last) != now.date():
                    try:
                        self.create("auto")
                    except Exception as e:
                        self.app.events.error("backup", f"Automatic backup failed: {e}")
                done_for = key
            stop.wait(300)
