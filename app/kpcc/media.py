"""Media library: validated import, metadata probing, lazy thumbnails, scanning, storage."""
from __future__ import annotations

import json
import logging
import os
import re
import secrets
import shutil
import subprocess
import threading
import time
from pathlib import Path

from .config import MEDIA_CATEGORIES
from .db import now
from .web import HTTPError

log = logging.getLogger("kpcc.media")

try:
    from PIL import Image, ImageOps
    Image.MAX_IMAGE_PIXELS = 16384 * 16384
except ImportError:  # Pillow is optional; ffprobe is used as fallback
    Image = None

IMAGE_EXT = {".jpg": "jpeg", ".jpeg": "jpeg", ".png": "png", ".webp": "webp", ".gif": "gif"}
VIDEO_EXT = {".mp4": "mp4", ".m4v": "mp4", ".webm": "webm", ".mov": "mov", ".mkv": "mkv"}
AUDIO_EXT = {".mp3": "mp3", ".m4a": "m4a", ".aac": "aac", ".ogg": "ogg", ".oga": "ogg", ".opus": "ogg",
             ".wav": "wav", ".flac": "flac"}
ALL_EXT = {**IMAGE_EXT, **VIDEO_EXT, **AUDIO_EXT}
MIME = {"jpeg": "image/jpeg", "png": "image/png", "webp": "image/webp", "gif": "image/gif",
        "mp4": "video/mp4", "webm": "video/webm", "mov": "video/quicktime", "mkv": "video/x-matroska",
        "mp3": "audio/mpeg", "m4a": "audio/mp4", "aac": "audio/aac", "ogg": "audio/ogg", "wav": "audio/wav",
        "flac": "audio/flac", "weba": "audio/webm"}

FORBIDDEN_ROOTS = [Path(p) for p in ("/", "/bin", "/boot", "/dev", "/etc", "/lib", "/lib64", "/proc", "/root",
                                     "/run", "/sbin", "/sys", "/usr", "/var", "/snap")]


def sniff(head: bytes) -> tuple[str, str] | None:
    """Identify a file from its magic bytes -> (kind, format)."""
    if head[:3] == b"\xff\xd8\xff":
        return "image", "jpeg"
    if head[:8] == b"\x89PNG\r\n\x1a\n":
        return "image", "png"
    if head[:6] in (b"GIF87a", b"GIF89a"):
        return "image", "gif"
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "image", "webp"
    if head[4:8] == b"ftyp":
        brand = head[8:12]
        if brand in (b"M4A ", b"M4B ", b"M4P "):
            return "audio", "m4a"
        return "video", "mov" if brand == b"qt  " else "mp4"
    if head[:3] == b"ID3" or (len(head) > 1 and head[0] == 0xFF and head[1] & 0xF6 in (0xF2, 0xF4) and head[1] & 0xE0 == 0xE0):
        return "audio", "mp3"
    if len(head) > 1 and head[0] == 0xFF and head[1] & 0xF6 == 0xF0:
        return "audio", "aac"
    if head[:4] == b"OggS":
        return "audio", "ogg"
    if head[:4] == b"fLaC":
        return "audio", "flac"
    if head[:4] == b"RIFF" and head[8:12] == b"WAVE":
        return "audio", "wav"
    if head[:4] == b"\x1a\x45\xdf\xa3":
        return "video", "webm" if b"webm" in head[:64] else "mkv"
    return None


def which(name: str) -> str | None:
    return shutil.which(name)


def probe_video(path: Path) -> dict:
    ffprobe = which("ffprobe")
    if not ffprobe:
        return {"warning": "ffprobe not installed — video metadata unavailable"}
    try:
        out = subprocess.run([ffprobe, "-v", "error", "-print_format", "json", "-show_format", "-show_streams",
                              str(path)], capture_output=True, text=True, timeout=30)
    except subprocess.TimeoutExpired:
        raise ValueError("ffprobe timed out")
    if out.returncode != 0:
        raise ValueError((out.stderr or "ffprobe failed").strip().splitlines()[-1][:300])
    info = json.loads(out.stdout or "{}")
    vstreams = [s for s in info.get("streams", []) if s.get("codec_type") == "video"
                and not (s.get("disposition") or {}).get("attached_pic")]
    if not vstreams:
        raise ValueError("No video stream found")
    v = vstreams[0]
    fps = None
    try:
        num, den = (v.get("avg_frame_rate") or v.get("r_frame_rate") or "0/1").split("/")
        fps = round(int(num) / int(den), 3) if int(den) else None
    except (ValueError, ZeroDivisionError):
        pass
    fmt = info.get("format", {})
    codec = v.get("codec_name")
    profile = v.get("profile")
    pix = v.get("pix_fmt") or ""
    return {
        "width": v.get("width"), "height": v.get("height"),
        "duration": float(fmt.get("duration") or v.get("duration") or 0) or None,
        "codec": f"{codec}{' ' + profile if profile else ''}{' 10-bit' if '10' in pix else ''}",
        "fps": fps,
        "bitrate": int(fmt.get("bit_rate") or 0) or None,
        "has_audio": any(s.get("codec_type") == "audio" for s in info.get("streams", [])),
    }


def identify_audio(path: Path) -> str | None:
    """Real format of an audio-only file whose magic bytes didn't settle it (an ".mp3" that is really
    M4A/WebM from a downloader, MPEG-2.5, a leading junk/padding block, …). None if it isn't audio."""
    ffprobe = which("ffprobe")
    if not ffprobe:
        return None
    out = subprocess.run([ffprobe, "-v", "error", "-print_format", "json", "-show_format", "-show_streams", str(path)],
                         capture_output=True, text=True, timeout=30)
    if out.returncode != 0:
        return None
    info = json.loads(out.stdout or "{}")
    streams = info.get("streams", [])
    if not any(x.get("codec_type") == "audio" for x in streams):
        return None
    if any(x.get("codec_type") == "video" and not (x.get("disposition") or {}).get("attached_pic") for x in streams):
        return None  # real video: not an audio file
    names = (info.get("format", {}).get("format_name") or "").split(",")
    for n, fmt in (("mp3", "mp3"), ("mp4", "m4a"), ("m4a", "m4a"), ("mov", "m4a"), ("webm", "weba"),
                   ("matroska", "weba"), ("ogg", "ogg"), ("flac", "flac"), ("wav", "wav"), ("aac", "aac")):
        if n in names:
            return fmt
    return None


def probe_audio(path: Path) -> dict:
    ffprobe = which("ffprobe")
    if not ffprobe:
        return {"warning": "ffprobe not installed — audio metadata unavailable"}
    out = subprocess.run([ffprobe, "-v", "error", "-print_format", "json", "-show_format", "-show_streams", str(path)],
                         capture_output=True, text=True, timeout=30)
    if out.returncode != 0:
        raise ValueError((out.stderr or "ffprobe failed").strip().splitlines()[-1][:300])
    info = json.loads(out.stdout or "{}")
    a = next((x for x in info.get("streams", []) if x.get("codec_type") == "audio"), None)
    if not a:
        raise ValueError("No audio stream found")
    fmt = info.get("format", {})
    tags = {k.lower(): v for k, v in (fmt.get("tags") or {}).items()}
    return {"duration": float(fmt.get("duration") or a.get("duration") or 0) or None, "codec": a.get("codec_name"),
            "bitrate": int(fmt.get("bit_rate") or 0) or None,
            "tag_title": " – ".join(x for x in (tags.get("artist"), tags.get("title")) if x)[:200] or None}


def probe_image(path: Path) -> dict:
    if Image is None:
        return {"warning": "Pillow not installed — image metadata unavailable"}
    with Image.open(path) as im:
        im.verify()
    with Image.open(path) as im:
        w, h = im.size
        if im.format == "JPEG" or "exif" in im.info:
            try:
                o = im.getexif().get(0x0112)
                if o in (5, 6, 7, 8):
                    w, h = h, w
            except Exception:
                pass
        animated = bool(getattr(im, "is_animated", False))
        return {"width": w, "height": h, "animated": int(animated),
                "frames": getattr(im, "n_frames", 1)}


def video_compat_warnings(meta: dict) -> list[str]:
    """Human-readable warnings for formats HD Graphics 530 cannot decode in hardware."""
    warn = []
    codec = (meta.get("codec") or "").lower()
    w, h = meta.get("width") or 0, meta.get("height") or 0
    big = w * h > 2560 * 1440
    if "vp9" in codec and big:
        warn.append("VP9 has no hardware decoder on HD Graphics 530 — 4K VP9 will use the CPU and may stutter. "
                    "Prefer H.264.")
    if "hevc" in codec and "10-bit" not in codec:
        warn.append("HEVC failed to decode in Chromium on this PC during testing (VA-API lists it, the browser "
                    "pipeline rejected it). Re-encode as H.264 for reliable playback.")
    if "hevc" in codec and "10-bit" in codec:
        warn.append("HEVC 10-bit is not hardware-decoded on Skylake. Re-encode as H.264 or 8-bit HEVC.")
    if "av1" in codec:
        warn.append("AV1 is not hardware-decoded on this GPU. Re-encode as H.264.")
    if (meta.get("fps") or 0) > 31 and big:
        warn.append("4K above 30 fps: the HDMI 1.4 output of HD 530 is limited to 4K30; use DisplayPort for 4K60.")
    if w > 4096 or h > 2304:
        warn.append("Resolution exceeds the H.264 hardware decoder limit (4096×2304).")
    return warn


def audio_tile(title: str):
    """Placeholder thumbnail for audio files without cover art."""
    from PIL import ImageDraw
    im = Image.new("RGB", (640, 360), (24, 28, 48))
    d = ImageDraw.Draw(im)
    for i in range(360):  # vertical gradient
        d.line([(0, i), (640, i)], fill=(24 + i // 8, 28 + i // 14, 60 + i // 5))
    cx, cy = 320, 165
    d.ellipse([cx - 62, cy + 18, cx - 10, cy + 62], fill=(236, 240, 255))
    d.rectangle([cx - 16, cy - 70, cx - 6, cy + 40], fill=(236, 240, 255))
    d.polygon([(cx - 6, cy - 70), (cx + 52, cy - 50), (cx + 52, cy - 28), (cx - 6, cy - 48)], fill=(236, 240, 255))
    d.text((24, 318), title[:60], fill=(220, 226, 245))
    return im


def safe_filename(name: str) -> str:
    stem, ext = os.path.splitext(os.path.basename(name))
    stem = re.sub(r"[^A-Za-z0-9._-]+", "-", stem).strip("-._")[:60] or "media"
    return f"{stem}-{secrets.token_hex(3)}{ext.lower()}"


class MediaService:
    def __init__(self, app):
        self.app = app
        self.db = app.db
        self.config = app.config
        self._thumb_lock = threading.Lock()
        self._scan_lock = threading.Lock()

    @property
    def root(self) -> Path:
        return self.config.media_root

    def abs_path(self, row: dict) -> Path:
        p = (self.root / row["rel_path"]).resolve()
        if not p.is_relative_to(self.root):
            raise HTTPError(403, "Media path outside media root")
        return p

    # ------------------------------------------------------------- listing
    def list(self, q: dict) -> list[dict]:
        sql, args = "SELECT * FROM media WHERE 1=1", []
        if q.get("kind") in ("image", "video", "audio"):
            sql += " AND kind=?"
            args.append(q["kind"])
        if q.get("category") in MEDIA_CATEGORIES:
            sql += " AND category=?"
            args.append(q["category"])
        if q.get("status") in ("ok", "missing", "invalid"):
            sql += " AND status=?"
            args.append(q["status"])
        if q.get("search"):
            sql += " AND (title LIKE ? OR original_name LIKE ? OR tags LIKE ?)"
            s = f"%{q['search']}%"
            args += [s, s, s]
        order = {"name": "title COLLATE NOCASE", "size": "size DESC", "oldest": "created_at"}.get(q.get("sort"),
                                                                                                "created_at DESC")
        rows = self.db.all(sql + f" ORDER BY {order}", args)
        usage = self.usage_counts()
        return [self.public(r, usage.get(r["id"], 0)) for r in rows]

    def usage_counts(self) -> dict[int, int]:
        rows = self.db.all("SELECT media_id, COUNT(*) n FROM playlist_items WHERE media_id IS NOT NULL GROUP BY media_id")
        counts = {r["media_id"]: r["n"] for r in rows}
        for r in self.db.all("SELECT options FROM playlist_items WHERE type IN ('split','promo')"):
            bg = (r["options"] or {}).get("background_media_id")
            if bg:
                counts[bg] = counts.get(bg, 0) + 1
        return counts

    def public(self, r: dict, used: int | None = None) -> dict:
        d = dict(r)
        d["url"] = f"/media/{r['id']}/{Path(r['rel_path']).name}"
        d["thumb"] = f"/api/media/{r['id']}/thumbnail?v={int(r.get('mtime') or 0)}"
        if used is not None:
            d["used_in"] = used
        d["warnings"] = video_compat_warnings(r) if r["kind"] == "video" else []
        if r["kind"] == "image" and (r.get("width") or 0) * (r.get("height") or 0) > 7680 * 4320:
            d["warnings"].append("Very large image: will be downscaled; consider exporting at 3840×2160.")
        return d

    def get(self, media_id: int) -> dict:
        row = self.db.one("SELECT * FROM media WHERE id=?", (media_id,))
        if not row:
            raise HTTPError(404, "Media not found")
        return row

    def detail(self, media_id: int) -> dict:
        row = self.get(media_id)
        d = self.public(row, self.usage_counts().get(media_id, 0))
        d["playlists"] = self.db.all(
            "SELECT DISTINCT p.id, p.name FROM playlist_items i JOIN playlists p ON p.id=i.playlist_id "
            "WHERE i.media_id=?", (media_id,))
        d["path"] = str(self.abs_path(row))
        return d

    # -------------------------------------------------------------- import
    def import_upload(self, req, filename: str, category: str | None, title: str | None) -> dict:
        ext = os.path.splitext(filename or "")[1].lower()
        if ext not in ALL_EXT:
            raise HTTPError(400, f"Unsupported file type '{ext or '?'}'. Allowed: " + ", ".join(sorted(ALL_EXT)))
        problems = self.config.ensure_media_dirs()
        if problems:
            raise HTTPError(500, problems[0])
        free = shutil.disk_usage(self.root).free
        if req.content_length > free - 256 * 1024 * 1024:
            raise HTTPError(507, "Not enough free disk space for this upload")
        incoming = self.root / ".incoming" / f"{secrets.token_hex(8)}.part"
        limit = int(self.config.get("max_upload_mb", 4096)) * 1024 * 1024
        try:
            with open(incoming, "wb") as fh:
                req.stream_body_to(fh, limit)
            return self._register(incoming, filename, category, title, move=True)
        finally:
            if incoming.exists():
                incoming.unlink()

    def _register(self, src: Path, original_name: str, category: str | None, title: str | None,
                  move: bool) -> dict:
        with open(src, "rb") as f:
            head = f.read(64)
        kind_fmt = sniff(head)
        ext = os.path.splitext(original_name)[1].lower()
        if ext in AUDIO_EXT and (not kind_fmt or kind_fmt != ("audio", AUDIO_EXT[ext])):
            real = identify_audio(src)  # audio named by its downloader, not by its content
            if real:
                kind_fmt = ("audio", real)
        if not kind_fmt:
            raise HTTPError(400, "File content is not a recognised image, video or audio file")
        kind, fmt = kind_fmt
        expected = IMAGE_EXT.get(ext) or VIDEO_EXT.get(ext) or AUDIO_EXT.get(ext)
        ext_kind = "image" if ext in IMAGE_EXT else "video" if ext in VIDEO_EXT else "audio" if ext in AUDIO_EXT else None
        if ext_kind != kind or (kind == "image" and expected != fmt):
            raise HTTPError(400, f"File extension {ext} does not match its content ({fmt})")
        try:
            meta = (probe_image(src) if kind == "image" else probe_audio(src) if kind == "audio" else probe_video(src))
        except Exception as e:
            raise HTTPError(400, f"File is damaged or unreadable: {e}")
        if category not in MEDIA_CATEGORIES:
            category = {"video": "videos", "audio": "audio"}.get(kind, "images")
        if not title and meta.get("tag_title"):
            title = meta["tag_title"]
        if move:
            dest = self.root / category / safe_filename(original_name)
            shutil.move(str(src), dest)
        else:
            dest = src
        st = dest.stat()
        rel = str(dest.relative_to(self.root))
        data = {
            "kind": kind, "category": category, "rel_path": rel, "original_name": os.path.basename(original_name),
            "title": (title or os.path.splitext(os.path.basename(original_name))[0]).strip()[:200],
            "mime": MIME.get(fmt), "format": fmt.upper(), "size": st.st_size,
            "width": meta.get("width"), "height": meta.get("height"), "duration": meta.get("duration"),
            "codec": meta.get("codec"), "fps": meta.get("fps"), "bitrate": meta.get("bitrate"),
            "animated": meta.get("animated", 0), "status": "ok", "error": meta.get("warning"),
            "mtime": st.st_mtime, "created_at": now(), "updated_at": now(),
        }
        media_id = self.db.insert("media", data)
        size_txt = f"{data['width']}×{data['height']}" if data["width"] else f"{round(data['duration'] or 0)} s"
        self.app.events.info("media", f"Imported {kind} '{data['title']}' ({size_txt})",
                             {"media_id": media_id})
        self.app.content_changed()
        return self.public(self.get(media_id), 0)

    # ---------------------------------------------------------------- scan
    def scan(self) -> dict:
        """Register new files found in the media folders and flag missing ones."""
        if not self._scan_lock.acquire(blocking=False):
            raise HTTPError(409, "A scan is already running")
        try:
            self.config.ensure_media_dirs()
            known = {r["rel_path"]: r for r in self.db.all("SELECT id, rel_path, status, mtime, size FROM media")}
            added, missing, restored, invalid = 0, 0, 0, []
            for cat in MEDIA_CATEGORIES:
                base = self.root / cat
                if not base.is_dir():
                    continue
                for dirpath, dirnames, files in os.walk(base):
                    dirnames[:] = [d for d in dirnames if not d.startswith(".")]
                    for fn in files:
                        if fn.startswith("."):
                            continue
                        p = Path(dirpath) / fn
                        ext = p.suffix.lower()
                        if ext not in ALL_EXT:
                            continue
                        rel = str(p.relative_to(self.root))
                        if rel in known:
                            row = known.pop(rel)
                            if row["status"] == "missing":
                                self.db.update("media", row["id"], {"status": "ok", "updated_at": now()})
                                restored += 1
                            continue
                        try:
                            self._register(p, fn, cat, None, move=False)
                            added += 1
                        except HTTPError as e:
                            invalid.append({"file": rel, "error": e.message})
            for rel, row in known.items():
                if row["status"] != "missing":
                    self.db.update("media", row["id"], {"status": "missing", "updated_at": now()})
                    missing += 1
            if missing:
                self.app.events.warning("media", f"{missing} media file(s) are missing from disk")
            if added or missing or restored:
                self.app.content_changed()
            return {"added": added, "missing": missing, "restored": restored, "invalid": invalid}
        finally:
            self._scan_lock.release()

    def validate_files(self) -> int:
        """Cheap existence check of all media (startup / periodic)."""
        changed = 0
        for r in self.db.all("SELECT id, rel_path, status FROM media"):
            exists = (self.root / r["rel_path"]).is_file()
            status = "ok" if exists else "missing"
            if (r["status"] == "missing") != (not exists):
                self.db.update("media", r["id"], {"status": status, "updated_at": now()})
                changed += 1
        if changed:
            self.app.content_changed()
        return changed

    # -------------------------------------------------------------- update
    def update(self, media_id: int, data: dict) -> dict:
        row = self.get(media_id)
        upd = {}
        if "title" in data:
            upd["title"] = str(data["title"]).strip()[:200] or row["title"]
        if "tags" in data:
            upd["tags"] = [str(t).strip()[:40] for t in data["tags"] if str(t).strip()][:20]
        if "category" in data and data["category"] != row["category"]:
            if data["category"] not in MEDIA_CATEGORIES:
                raise HTTPError(400, "Unknown category")
            src = self.abs_path(row)
            dest = self.root / data["category"] / src.name
            if src.exists():
                if dest.exists():
                    dest = self.root / data["category"] / safe_filename(src.name)
                shutil.move(str(src), dest)
            upd["category"] = data["category"]
            upd["rel_path"] = str(dest.relative_to(self.root))
        upd["updated_at"] = now()
        self.db.update("media", media_id, upd)
        self.app.content_changed()
        return self.detail(media_id)

    def delete(self, media_id: int, force: bool) -> dict:
        row = self.get(media_id)
        used = self.usage_counts().get(media_id, 0)
        if used and not force:
            raise HTTPError(409, f"This file is used {used} time(s) in playlists", {"used_in": used})
        p = self.abs_path(row)
        if p.exists():
            p.unlink()
        for t in self.config.thumbnails_dir.glob(f"{media_id}-*"):
            t.unlink(missing_ok=True)
        self.db.execute("DELETE FROM playlist_items WHERE media_id=? AND type IN ('image','video')", (media_id,))
        self.db.execute("DELETE FROM media WHERE id=?", (media_id,))
        self.app.events.info("media", f"Deleted '{row['title']}'")
        self.app.content_changed()
        return {"ok": True}

    def delete_many(self, ids: list, force: bool) -> dict:
        """Deletes several files; files used in playlists are skipped unless force is set."""
        deleted, in_use, missing = [], [], []
        usage = self.usage_counts()
        for raw in ids[:500]:
            try:
                mid = int(raw)
            except (TypeError, ValueError):
                continue
            if not self.db.one("SELECT 1 FROM media WHERE id=?", (mid,)):
                missing.append(mid)
                continue
            if usage.get(mid) and not force:
                in_use.append({"id": mid, "used_in": usage[mid]})
                continue
            self.delete(mid, True)
            deleted.append(mid)
        return {"deleted": deleted, "in_use": in_use, "not_found": missing}

    # ----------------------------------------------------------- thumbnail
    def thumbnail(self, media_id: int) -> Path | None:
        row = self.get(media_id)
        src = self.abs_path(row)
        if not src.exists():
            return None
        out = self.config.thumbnails_dir / f"{media_id}-{int(row.get('mtime') or 0)}.jpg"
        if out.exists():
            return out
        with self._thumb_lock:  # one generator at a time keeps CPU usage low
            if out.exists():
                return out
            tmp = out.with_suffix(".tmp.jpg")
            try:
                if row["kind"] == "audio":
                    ffmpeg = which("ffmpeg")
                    ok = False
                    if ffmpeg:  # embedded cover art, if the file has one
                        r = subprocess.run([ffmpeg, "-v", "error", "-y", "-i", str(src), "-an", "-frames:v", "1",
                                            "-vf", "scale=640:-2", str(tmp)], capture_output=True, timeout=60)
                        ok = r.returncode == 0 and tmp.exists() and tmp.stat().st_size > 0
                    if not ok:
                        if Image is None:
                            return None
                        audio_tile(row.get("title") or "Audio").save(tmp, "JPEG", quality=85)
                elif row["kind"] == "image" and Image is not None:
                    with Image.open(src) as im:
                        im.draft("RGB", (960, 540))
                        im = ImageOps.exif_transpose(im)
                        im.thumbnail((640, 360))
                        im.convert("RGB").save(tmp, "JPEG", quality=82)
                else:
                    ffmpeg = which("ffmpeg")
                    if not ffmpeg:
                        return None
                    at = max(0.0, min(3.0, (row.get("duration") or 0) * 0.1))
                    r = subprocess.run([ffmpeg, "-v", "error", "-y", "-ss", f"{at:.2f}", "-i", str(src),
                                        "-frames:v", "1", "-vf", "scale=640:-2", "-q:v", "4", str(tmp)],
                                       capture_output=True, timeout=60)
                    if r.returncode != 0 or not tmp.exists():
                        return None
                os.replace(tmp, out)
            except Exception as e:
                log.warning("thumbnail failed for %s: %s", media_id, e)
                return None
            finally:
                tmp.unlink(missing_ok=True)
        return out

    # ------------------------------------------------------------- storage
    def storage(self) -> dict:
        root = self.root
        try:
            du = shutil.disk_usage(root if root.exists() else root.parent)
        except OSError:
            du = None
        cats = {}
        for c in MEDIA_CATEGORIES:
            row = self.db.one("SELECT COUNT(*) n, COALESCE(SUM(size),0) s FROM media WHERE category=?", (c,))
            cats[c] = {"count": row["n"], "bytes": row["s"]}
        totals = self.db.one("SELECT COUNT(*) n, COALESCE(SUM(size),0) s, "
                             "SUM(kind='image') images, SUM(kind='video') videos, SUM(kind='audio') audio, "
                             "SUM(status='missing') missing FROM media")
        return {
            "media_root": str(root), "exists": root.is_dir(), "writable": os.access(root, os.W_OK),
            "disk_total": du.total if du else None, "disk_free": du.free if du else None,
            "disk_used": du.used if du else None,
            "media_bytes": totals["s"], "media_count": totals["n"], "images": totals["images"] or 0,
            "videos": totals["videos"] or 0, "audio": totals["audio"] or 0, "missing": totals["missing"] or 0, "categories": cats,
            "thumbnails_bytes": sum(f.stat().st_size for f in self.config.thumbnails_dir.glob("*") if f.is_file()),
        }

    def change_root(self, new_root: str, migrate: bool) -> dict:
        if not new_root or not os.path.isabs(new_root):
            raise HTTPError(400, "Media folder must be an absolute path")
        new = Path(new_root).resolve()
        if new in FORBIDDEN_ROOTS or any(new == p for p in FORBIDDEN_ROOTS):
            raise HTTPError(400, f"{new} is a system directory and cannot be used")
        if new == self.root:
            return self.storage()
        problems = self.config.ensure_media_dirs(new)
        if problems:
            raise HTTPError(400, problems[0])
        moved = 0
        if migrate:
            old = self.root
            for r in self.db.all("SELECT id, rel_path FROM media"):
                s, d = old / r["rel_path"], new / r["rel_path"]
                if s.exists() and not d.exists():
                    d.parent.mkdir(parents=True, exist_ok=True)
                    shutil.move(str(s), d)
                    moved += 1
        self.config.update(media_root=str(new))
        self.app.events.info("storage", f"Media folder changed to {new}" + (f" ({moved} files moved)" if migrate else ""))
        self.validate_files()
        self.app.content_changed()
        return {**self.storage(), "moved": moved}

    # -------------------------------------------------------------- browse
    def browse(self, rel: str) -> dict:
        base = self.root.resolve()
        target = (base / (rel or "").lstrip("/")).resolve()
        if target != base and not target.is_relative_to(base):
            raise HTTPError(403, "Outside the media folder")
        if not target.is_dir():
            raise HTTPError(404, "Folder not found")
        known = {r["rel_path"]: r["id"] for r in self.db.all("SELECT id, rel_path FROM media")}
        dirs, files = [], []
        for e in sorted(target.iterdir(), key=lambda p: p.name.lower()):
            if e.name.startswith("."):
                continue
            relp = str(e.relative_to(base))
            if e.is_dir():
                dirs.append({"name": e.name, "path": relp})
            elif e.suffix.lower() in ALL_EXT:
                st = e.stat()
                files.append({"name": e.name, "path": relp, "size": st.st_size, "mtime": st.st_mtime,
                              "media_id": known.get(relp)})
        return {"root": str(base), "path": str(target.relative_to(base)) if target != base else "",
                "dirs": dirs, "files": files}
