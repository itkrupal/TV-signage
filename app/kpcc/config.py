"""Bootstrap configuration and filesystem layout.

Settings needed before the database opens (paths, network binding) live in
``<base>/config/kpcc.json``. Everything else lives in the database ``settings`` table.
"""
from __future__ import annotations

import json
import os
import secrets
import threading
from pathlib import Path

DEFAULT_BASE = "/opt/kpcc-signage"

DEFAULTS = {
    "bind_host": "0.0.0.0",
    "port": 8080,
    # Only these client networks may reach the server at all. Public internet
    # addresses are refused by default even if the port were forwarded.
    "allowed_networks": [
        "127.0.0.0/8", "::1/128", "10.0.0.0/8", "172.16.0.0/12",
        "192.168.0.0/16", "169.254.0.0/16", "fc00::/7", "fe80::/10",
    ],
    "media_root": None,           # default: <base>/media
    "max_upload_mb": 4096,
    "session_hours": 12,
    "cookie_secure": False,       # set true when served behind TLS
    "player_token": None,         # generated on first run
    "log_level": "INFO",
    "browser": "auto",            # auto | chromium | google-chrome | <absolute path>
    "browser_extra_flags": [],
    "hw_video_flags": True,
}

MEDIA_CATEGORIES = ("images", "videos", "banners", "backgrounds", "audio")


class Config:
    def __init__(self, base: str | os.PathLike | None = None):
        self.base = Path(base or os.environ.get("KPCC_BASE") or DEFAULT_BASE).resolve()
        self.app_dir = Path(__file__).resolve().parent.parent
        self.static_dir = self.app_dir / "static"
        self.config_dir = self.base / "config"
        self.config_file = self.config_dir / "kpcc.json"
        self.database_dir = self.base / "database"
        self.db_path = self.database_dir / "kpcc.db"
        self.thumbnails_dir = self.base / "thumbnails"
        self.playlists_dir = self.base / "playlists"
        self.logs_dir = self.base / "logs"
        self.backups_dir = self.base / "backups"
        self.cache_dir = self.base / "cache"
        self._lock = threading.Lock()
        self.data: dict = {}
        self.ensure_dirs()
        self.load()

    # ------------------------------------------------------------------ paths
    def ensure_dirs(self) -> None:
        for d in (self.config_dir, self.database_dir, self.thumbnails_dir,
                  self.playlists_dir, self.logs_dir, self.backups_dir, self.cache_dir):
            d.mkdir(parents=True, exist_ok=True)

    @property
    def media_root(self) -> Path:
        return Path(self.data.get("media_root") or (self.base / "media")).resolve()

    def ensure_media_dirs(self, root: Path | None = None) -> list[str]:
        """Create the media folder structure. Returns problems (empty == ok)."""
        root = root or self.media_root
        problems = []
        try:
            root.mkdir(parents=True, exist_ok=True)
            for c in MEDIA_CATEGORIES:
                (root / c).mkdir(exist_ok=True)
            (root / ".incoming").mkdir(exist_ok=True)
        except OSError as e:
            problems.append(f"Cannot create media folders in {root}: {e}")
            return problems
        if not os.access(root, os.W_OK):
            problems.append(f"Media root {root} is not writable by the service user")
        return problems

    # ---------------------------------------------------------------- persist
    def load(self) -> None:
        data = dict(DEFAULTS)
        if self.config_file.exists():
            try:
                data.update(json.loads(self.config_file.read_text()))
            except (OSError, ValueError) as e:  # keep running on defaults
                print(f"[kpcc] WARNING: unreadable {self.config_file}: {e}")
        if not data.get("player_token"):
            data["player_token"] = secrets.token_urlsafe(24)
            self.data = data
            self.save()
        self.data = data

    def save(self) -> None:
        with self._lock:
            tmp = self.config_file.with_suffix(".tmp")
            tmp.write_text(json.dumps(self.data, indent=2))
            os.chmod(tmp, 0o600)
            os.replace(tmp, self.config_file)

    def get(self, key, default=None):
        return self.data.get(key, default)

    def update(self, **values) -> None:
        self.data.update(values)
        self.save()
