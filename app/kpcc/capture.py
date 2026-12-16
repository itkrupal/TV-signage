"""USB capture cards (HDMI in): find them, preview their picture and sound in the admin, read the signal.

The TV player opens the card itself (Chromium getUserMedia). The admin preview here runs ffmpeg on the signage PC
and streams a light MJPEG picture and an MP3 sound stream to the browser. A V4L2 card can only be opened by one
program at a time, so the preview stops whenever the TV needs the card.
"""
from __future__ import annotations

import os
import re
import shutil
import subprocess
import threading
import time
from pathlib import Path

from .web import HTTPError

V4L = Path("/sys/class/video4linux")
FAKE = "fake"  # KPCC_FAKE_CAPTURE=1: a simulated card (test pattern + tone) for development and demos


def _usb_root(dev: Path) -> str | None:
    """The USB device a v4l2 node or sound card belongs to (its sysfs path without the interface part)."""
    try:
        p = dev.resolve()
    except OSError:
        return None
    for parent in [p, *p.parents]:
        if re.fullmatch(r"\d+-[\d.]+", parent.name):  # e.g. 1-4 or 2-1.3 (a USB device, not ":1.0" interfaces)
            return str(parent)
    return None


def _sound_cards() -> list[dict]:
    out = []
    for c in sorted(Path("/sys/class/sound").glob("card*")):
        try:
            idx = int(c.name[4:])
            name = (c / "id").read_text().strip()
        except (OSError, ValueError):
            continue
        has_capture = any(Path("/proc/asound", c.name).glob("pcm*c"))
        out.append({"index": idx, "name": name, "usb": _usb_root(c / "device"), "capture": has_capture})
    return out


def _holders(node: str) -> list[str]:
    """Names of processes (of this user) that have the device open."""
    names = []
    for pid in os.listdir("/proc"):
        if not pid.isdigit():
            continue
        try:
            for fd in os.listdir(f"/proc/{pid}/fd"):
                if os.readlink(f"/proc/{pid}/fd/{fd}") == node:
                    names.append(Path(f"/proc/{pid}/comm").read_text().strip())
                    break
        except OSError:
            continue
    return names


def devices() -> list[dict]:
    cards = _sound_cards()
    out = []
    for d in sorted(V4L.glob("video*"), key=lambda p: int(p.name[5:] or 0)):
        try:
            if (d / "index").read_text().strip() != "0":
                continue  # metadata node of the same device
            name = (d / "name").read_text().strip()
        except OSError:
            continue
        node = f"/dev/{d.name}"
        usb = _usb_root(d / "device")
        snd = next((c for c in cards if usb and c["usb"] == usb and c["capture"]), None)
        holders = _holders(node)
        out.append({"node": node, "name": name, "usb": bool(usb), "audio": f"hw:{snd['index']},0" if snd else None,
                    "audio_name": snd["name"] if snd else None,
                    "busy": bool(holders), "busy_by": "TV player" if any("chrom" in h for h in holders) else (holders[0] if holders else None)})
    if os.environ.get("KPCC_FAKE_CAPTURE"):
        out.append({"node": FAKE, "name": "Simulated capture card (test pattern)", "usb": True, "audio": FAKE,
                    "audio_name": "Test tone", "busy": False, "busy_by": None})
    return out


def find(node: str) -> dict:
    for d in devices():
        if d["node"] == node:
            return d
    raise HTTPError(404, "That capture device is not connected")


def _ffmpeg() -> str:
    exe = shutil.which("ffmpeg")
    if not exe:
        raise HTTPError(500, "ffmpeg is not installed on the signage PC")
    return exe


_FORMATS: dict[str, set[str]] = {}


def _formats(node: str) -> set[str]:
    """Pixel formats a card offers ('mjpeg', 'yuyv422', …), read once per device."""
    if node not in _FORMATS:
        try:
            r = subprocess.run([_ffmpeg(), "-hide_banner", "-f", "v4l2", "-list_formats", "all", "-i", node],
                               capture_output=True, text=True, timeout=8)
            found = set(re.findall(r"(?:Compressed|Raw)\s*:\s*(\w+)", r.stderr))
        except Exception:
            found = set()
        if not found:
            return found  # unplugged or busy: ask again next time
        _FORMATS[node] = found
    return _FORMATS[node]


def _video_in(node: str, size: str = "1280x720") -> list[str]:
    if node == FAKE:  # KPCC_FAKE_CAPTURE=phone imitates a phone sending its screen sideways with black bars
        src = ("testsrc2=size=1080x1130:rate=25,transpose=2,pad=1920:1080:(ow-iw)/2:(oh-ih)/2"
               if os.environ.get("KPCC_FAKE_CAPTURE") == "phone" else "testsrc2=size=1280x720:rate=25")
        return ["-re", "-f", "lavfi", "-i", src]
    low = ["-fflags", "nobuffer", "-flags", "low_delay", "-probesize", "32", "-analyzeduration", "0"]
    # USB 2 cards (MS2109 and friends) only manage a few uncompressed frames a second at full HD:
    # ask for their MJPEG stream, which runs at 30 fps with little delay
    fmt = ["-input_format", "mjpeg", "-video_size", size, "-framerate", "30"] if "mjpeg" in _formats(node) else []
    return [*low, "-f", "v4l2", "-thread_queue_size", "8", *fmt, "-i", node]


def _audio_in(dev: str) -> list[str]:
    if dev == FAKE:
        return ["-re", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000"]
    return ["-f", "alsa", "-thread_queue_size", "1024", "-i", dev]


def _end(p: subprocess.Popen):
    """Stops an ffmpeg and collects its exit, so no zombie process is left behind."""
    if p.poll() is None:
        p.kill()
    try:
        p.wait(3)
    except subprocess.TimeoutExpired:
        pass
    for f in (p.stdout, p.stderr):
        try:
            f and f.close()
        except OSError:
            pass


class CaptureService:
    def __init__(self, app):
        self.app = app
        self._procs: dict[str, subprocess.Popen] = {}  # node or audio device -> running preview ffmpeg
        self._lock = threading.Lock()

    # ---------------------------------------------------------------- previews
    def _start(self, key: str, args: list[str]) -> subprocess.Popen:
        with self._lock:
            old = self._procs.pop(key, None)  # one viewer per device: a new preview replaces the old one
            if old:
                _end(old)
            p = subprocess.Popen([_ffmpeg(), "-hide_banner", "-loglevel", "error", "-nostdin", *args],
                                 stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0)
            self._procs[key] = p
            return p

    def stop(self, key: str | None = None):
        with self._lock:
            keys = [key] if key else list(self._procs)
            for k in keys:
                p = self._procs.pop(k, None)
                if p:
                    _end(p)

    def _pump(self, key: str, p: subprocess.Popen, write, max_seconds: int):
        """Copies ffmpeg's output to the browser until the browser leaves, ffmpeg stops or time runs out."""
        end = time.time() + max_seconds
        try:
            while time.time() < end:
                chunk = p.stdout.read(65536)
                if not chunk:
                    break
                write(chunk)
        finally:
            _end(p)
            with self._lock:
                if self._procs.get(key) is p:
                    self._procs.pop(key, None)

    def _check_free(self, dev: dict):
        if dev["busy"] and dev["busy_by"] == "TV player":
            raise HTTPError(409, "The TV is showing this capture card right now. See Live Preview, or stop it there first.")

    def video_preview(self, node: str, width: int = 960, fps: int = 20):
        dev = find(node)
        self._check_free(dev)
        p = self._start(node, [*_video_in(node), "-an", "-vf", f"scale={width}:-2,fps={fps}", "-flush_packets", "1",
                               "-q:v", "6", "-f", "mpjpeg", "-boundary_tag", "kpccframe", "pipe:1"])
        return lambda write: self._pump(node, p, write, 30 * 60)

    def audio_preview(self, node: str):
        dev = find(node)
        if not dev["audio"]:
            raise HTTPError(404, "This capture device has no sound input")
        p = self._start("audio:" + dev["audio"], [*_audio_in(dev["audio"]), "-vn", "-ac", "2", "-c:a", "libmp3lame",
                                                  "-b:a", "128k", "-f", "mp3", "-flush_packets", "1", "pipe:1"])
        return lambda write: self._pump("audio:" + dev["audio"], p, write, 30 * 60)

    # ---------------------------------------------------------------- signal
    def probe(self, node: str) -> dict:
        """What the card receives: resolution, frame rate, whether there is a picture, sound level."""
        dev = find(node)
        self._check_free(dev)
        self.stop(node)  # the card is free for the probe only when no preview holds it
        info: dict = {"node": node, "name": dev["name"], "audio": dev["audio"]}
        r = subprocess.run([_ffmpeg(), "-hide_banner", "-nostdin", *_video_in(node, "1920x1080"), "-frames:v", "1", "-an",
                            "-vf", "scale=32:18,format=gray", "-f", "rawvideo", "pipe:1"],
                           capture_output=True, timeout=15)
        err = r.stderr.decode("utf-8", "replace")
        m = re.search(r"Video: (\w+).*?, (\d{2,5})x(\d{2,5})", err)
        if m:
            info.update(codec=m.group(1), width=int(m.group(2)), height=int(m.group(3)))
        f = re.search(r"([\d.]+) fps", err)
        if f:
            info["fps"] = float(f.group(1))
        if r.returncode != 0 or not r.stdout:
            busy = "busy" in err.lower()
            raise HTTPError(409 if busy else 502, "The capture card is in use by another program" if busy
                            else "Could not read a picture from the capture card")
        px = r.stdout[:32 * 18]
        mean = sum(px) / max(1, len(px))
        info["brightness"] = round(mean / 255, 3)
        info["picture"] = mean > 10 or max(px) > 40
        if dev["audio"]:
            self.stop("audio:" + dev["audio"])
            a = subprocess.run([_ffmpeg(), "-hide_banner", "-nostdin", *_audio_in(dev["audio"]), "-t", "1.5",
                                "-af", "volumedetect", "-f", "null", "-"], capture_output=True, timeout=15)
            v = re.search(r"mean_volume: (-?[\d.]+) dB", a.stderr.decode("utf-8", "replace"))
            info["sound_db"] = float(v.group(1)) if v else None
            info["sound"] = bool(v) and float(v.group(1)) > -60
        return info
