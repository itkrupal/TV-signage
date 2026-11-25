"""SQLite storage: one connection per thread, WAL mode, versioned migrations."""
from __future__ import annotations

import json
import sqlite3
import threading
import time
from pathlib import Path

SCHEMA_V1 = """
CREATE TABLE settings (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
CREATE TABLE users (
    id            INTEGER PRIMARY KEY,
    username      TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password_hash TEXT NOT NULL,
    must_change   INTEGER NOT NULL DEFAULT 0,
    created_at    REAL NOT NULL,
    last_login    REAL
);
CREATE TABLE sessions (
    token_hash TEXT PRIMARY KEY,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at REAL NOT NULL,
    expires_at REAL NOT NULL,
    ip         TEXT,
    user_agent TEXT
);
CREATE TABLE media (
    id            INTEGER PRIMARY KEY,
    kind          TEXT NOT NULL CHECK (kind IN ('image','video')),
    category      TEXT NOT NULL,
    rel_path      TEXT NOT NULL UNIQUE,
    original_name TEXT NOT NULL,
    title         TEXT NOT NULL,
    mime          TEXT,
    format        TEXT,
    size          INTEGER NOT NULL DEFAULT 0,
    width         INTEGER,
    height        INTEGER,
    duration      REAL,
    codec         TEXT,
    fps           REAL,
    bitrate       INTEGER,
    animated      INTEGER NOT NULL DEFAULT 0,
    tags          TEXT NOT NULL DEFAULT '[]',
    status        TEXT NOT NULL DEFAULT 'ok',
    error         TEXT,
    mtime         REAL,
    created_at    REAL NOT NULL,
    updated_at    REAL NOT NULL
);
CREATE INDEX media_kind ON media(kind);
CREATE TABLE clock_boards (
    id         INTEGER PRIMARY KEY,
    name       TEXT NOT NULL,
    cities     TEXT NOT NULL DEFAULT '[]',
    settings   TEXT NOT NULL DEFAULT '{}',
    created_at REAL NOT NULL,
    updated_at REAL NOT NULL
);
CREATE TABLE playlists (
    id          INTEGER PRIMARY KEY,
    name        TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    is_default  INTEGER NOT NULL DEFAULT 0,
    settings    TEXT NOT NULL DEFAULT '{}',
    created_at  REAL NOT NULL,
    updated_at  REAL NOT NULL
);
CREATE TABLE playlist_items (
    id             INTEGER PRIMARY KEY,
    playlist_id    INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    position       INTEGER NOT NULL,
    type           TEXT NOT NULL CHECK (type IN ('image','video','clock','split','promo')),
    title          TEXT NOT NULL DEFAULT '',
    media_id       INTEGER REFERENCES media(id) ON DELETE SET NULL,
    clock_board_id INTEGER REFERENCES clock_boards(id) ON DELETE SET NULL,
    duration       REAL,
    enabled        INTEGER NOT NULL DEFAULT 1,
    transition     TEXT,
    options        TEXT NOT NULL DEFAULT '{}'
);
CREATE INDEX playlist_items_pl ON playlist_items(playlist_id, position);
CREATE TABLE screens (
    id                  INTEGER PRIMARY KEY,
    name                TEXT NOT NULL,
    enabled             INTEGER NOT NULL DEFAULT 1,
    target              TEXT NOT NULL DEFAULT '{}',
    default_playlist_id INTEGER REFERENCES playlists(id) ON DELETE SET NULL,
    settings            TEXT NOT NULL DEFAULT '{}',
    created_at          REAL NOT NULL,
    updated_at          REAL NOT NULL
);
CREATE TABLE schedules (
    id          INTEGER PRIMARY KEY,
    name        TEXT NOT NULL,
    playlist_id INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    screen_id   INTEGER REFERENCES screens(id) ON DELETE CASCADE,
    days        TEXT NOT NULL DEFAULT '1111111',
    start_time  TEXT NOT NULL DEFAULT '00:00',
    end_time    TEXT NOT NULL DEFAULT '23:59',
    start_date  TEXT,
    end_date    TEXT,
    priority    INTEGER NOT NULL DEFAULT 10,
    enabled     INTEGER NOT NULL DEFAULT 1,
    created_at  REAL NOT NULL,
    updated_at  REAL NOT NULL
);
CREATE TABLE event_log (
    id      INTEGER PRIMARY KEY,
    ts      REAL NOT NULL,
    level   TEXT NOT NULL,
    source  TEXT NOT NULL,
    message TEXT NOT NULL,
    data    TEXT
);
CREATE INDEX event_log_ts ON event_log(ts);
"""

# v2: new item types (YouTube / streams). The type list now lives in the application (content.ITEM_TYPES),
# so the table is rebuilt without the old CHECK constraint. Older KPCC versions still read it fine.
SCHEMA_V2 = """
CREATE TABLE playlist_items_v2 (
    id             INTEGER PRIMARY KEY,
    playlist_id    INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    position       INTEGER NOT NULL,
    type           TEXT NOT NULL,
    title          TEXT NOT NULL DEFAULT '',
    media_id       INTEGER REFERENCES media(id) ON DELETE SET NULL,
    clock_board_id INTEGER REFERENCES clock_boards(id) ON DELETE SET NULL,
    duration       REAL,
    enabled        INTEGER NOT NULL DEFAULT 1,
    transition     TEXT,
    options        TEXT NOT NULL DEFAULT '{}'
);
INSERT INTO playlist_items_v2 (id, playlist_id, position, type, title, media_id, clock_board_id, duration, enabled, transition, options)
    SELECT id, playlist_id, position, type, title, media_id, clock_board_id, duration, enabled, transition, options FROM playlist_items;
DROP TABLE playlist_items;
ALTER TABLE playlist_items_v2 RENAME TO playlist_items;
CREATE INDEX playlist_items_pl ON playlist_items(playlist_id, position);
"""

# v3: audio files in the media library (background music). Rebuilds `media` without the kind CHECK.
# Runs with foreign keys off (see migrate) so playlist links to media survive the table swap.
SCHEMA_V3 = """
CREATE TABLE media_v3 (
    id            INTEGER PRIMARY KEY,
    kind          TEXT NOT NULL,
    category      TEXT NOT NULL,
    rel_path      TEXT NOT NULL UNIQUE,
    original_name TEXT NOT NULL,
    title         TEXT NOT NULL,
    mime          TEXT,
    format        TEXT,
    size          INTEGER NOT NULL DEFAULT 0,
    width         INTEGER,
    height        INTEGER,
    duration      REAL,
    codec         TEXT,
    fps           REAL,
    bitrate       INTEGER,
    animated      INTEGER NOT NULL DEFAULT 0,
    tags          TEXT NOT NULL DEFAULT '[]',
    status        TEXT NOT NULL DEFAULT 'ok',
    error         TEXT,
    mtime         REAL,
    created_at    REAL NOT NULL,
    updated_at    REAL NOT NULL
);
INSERT INTO media_v3 SELECT id, kind, category, rel_path, original_name, title, mime, format, size, width, height,
    duration, codec, fps, bitrate, animated, tags, status, error, mtime, created_at, updated_at FROM media;
DROP TABLE media;
ALTER TABLE media_v3 RENAME TO media;
CREATE INDEX media_kind ON media(kind);
"""

MIGRATIONS = [SCHEMA_V1, SCHEMA_V2, SCHEMA_V3]

JSON_COLUMNS = {"tags", "cities", "settings", "options", "target", "data"}


def _row_factory(cursor, row):
    d = {}
    for (name, *_), value in zip(cursor.description, row):
        if name in JSON_COLUMNS and isinstance(value, str):
            try:
                value = json.loads(value)
            except ValueError:
                pass
        d[name] = value
    return d


class Database:
    def __init__(self, path: Path):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self._local = threading.local()
        self.write_lock = threading.RLock()
        self.migrate()

    def connect(self) -> sqlite3.Connection:
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(self.path, timeout=15, isolation_level=None, check_same_thread=False)
            conn.row_factory = _row_factory
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA synchronous=NORMAL")
            conn.execute("PRAGMA foreign_keys=ON")
            conn.execute("PRAGMA busy_timeout=15000")
            self._local.conn = conn
        return conn

    def migrate(self) -> None:
        conn = self.connect()
        version = conn.execute("PRAGMA user_version").fetchone()["user_version"]
        if version >= len(MIGRATIONS):
            return
        # Table rebuilds must not trigger ON DELETE actions in other tables (SQLite's documented procedure).
        conn.execute("PRAGMA foreign_keys=OFF")
        try:
            for i, sql in enumerate(MIGRATIONS[version:], start=version + 1):
                conn.executescript("BEGIN;" + sql + f"; PRAGMA user_version={i}; COMMIT;")
            bad = conn.execute("PRAGMA foreign_key_check").fetchall()
            if bad:
                raise RuntimeError(f"Database migration left broken references: {bad[:5]}")
        finally:
            conn.execute("PRAGMA foreign_keys=ON")

    # ----------------------------------------------------------- helpers
    def all(self, sql: str, args=()) -> list[dict]:
        return self.connect().execute(sql, args).fetchall()

    def one(self, sql: str, args=()) -> dict | None:
        return self.connect().execute(sql, args).fetchone()

    def value(self, sql: str, args=()):
        row = self.connect().execute(sql, args).fetchone()
        return next(iter(row.values())) if row else None

    def execute(self, sql: str, args=()) -> sqlite3.Cursor:
        with self.write_lock:
            return self.connect().execute(sql, args)

    def insert(self, table: str, data: dict) -> int:
        data = {k: _enc(v) for k, v in data.items()}
        cols = ",".join(data)
        marks = ",".join("?" * len(data))
        with self.write_lock:
            cur = self.connect().execute(f"INSERT INTO {table} ({cols}) VALUES ({marks})", tuple(data.values()))
            return cur.lastrowid

    def update(self, table: str, row_id: int, data: dict) -> None:
        if not data:
            return
        data = {k: _enc(v) for k, v in data.items()}
        sets = ",".join(f"{k}=?" for k in data)
        with self.write_lock:
            self.connect().execute(f"UPDATE {table} SET {sets} WHERE id=?", (*data.values(), row_id))

    def transaction(self):
        return _Tx(self)

    # ---------------------------------------------------------- settings
    def get_setting(self, key: str, default=None):
        row = self.one("SELECT value FROM settings WHERE key=?", (key,))
        if not row:
            return default
        try:
            return json.loads(row["value"])
        except ValueError:
            return default

    def set_setting(self, key: str, value) -> None:
        self.execute("INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                     (key, json.dumps(value)))

    def close_thread(self) -> None:
        conn = getattr(self._local, "conn", None)
        if conn is not None:
            conn.close()
            self._local.conn = None


class _Tx:
    def __init__(self, db: Database):
        self.db = db

    def __enter__(self):
        self.db.write_lock.acquire()
        self.conn = self.db.connect()
        self.conn.execute("BEGIN IMMEDIATE")
        return self.conn

    def __exit__(self, exc_type, *_):
        try:
            self.conn.execute("ROLLBACK" if exc_type else "COMMIT")
        finally:
            self.db.write_lock.release()


def _enc(v):
    if isinstance(v, (dict, list)):
        return json.dumps(v)
    if isinstance(v, bool):
        return int(v)
    return v


def now() -> float:
    return time.time()
