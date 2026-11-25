"""System metrics (from /proc and /sys, no extra packages) and hardware-video diagnostics."""
from __future__ import annotations

import collections
import os
import platform
import re
import shutil
import subprocess
import threading
import time
from pathlib import Path

CLK_TCK = os.sysconf("SC_CLK_TCK") if hasattr(os, "sysconf") else 100


def _read(p, default=""):
    try:
        return Path(p).read_text()
    except OSError:
        return default


def cpu_times():
    parts = _read("/proc/stat").splitlines()[0].split()[1:]
    vals = list(map(int, parts))
    idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
    return sum(vals), idle


def meminfo() -> dict:
    info = {}
    for line in _read("/proc/meminfo").splitlines():
        k, _, v = line.partition(":")
        info[k] = int(v.split()[0]) * 1024 if v.strip() else 0
    total = info.get("MemTotal", 0)
    avail = info.get("MemAvailable", 0)
    return {"total": total, "available": avail, "used": total - avail,
            "percent": round(100 * (total - avail) / total, 1) if total else 0,
            "swap_total": info.get("SwapTotal", 0), "swap_used": info.get("SwapTotal", 0) - info.get("SwapFree", 0)}


def cpu_temp() -> float | None:
    for hw in Path("/sys/class/hwmon").glob("hwmon*"):
        if _read(hw / "name").strip() in ("coretemp", "k10temp", "zenpower"):
            t = _read(hw / "temp1_input").strip()
            if t:
                return round(int(t) / 1000, 1)
    for tz in Path("/sys/class/thermal").glob("thermal_zone*"):
        if "pkg" in _read(tz / "type") or "x86" in _read(tz / "type"):
            t = _read(tz / "temp").strip()
            if t:
                return round(int(t) / 1000, 1)
    return None


def gpu_info() -> dict:
    for card in sorted(Path("/sys/class/drm").glob("card[0-9]")):
        cur = _read(card / "gt_act_freq_mhz").strip() or _read(card / "gt_cur_freq_mhz").strip()
        if cur:
            return {"card": card.name, "freq_mhz": int(cur), "max_mhz": int(_read(card / "gt_max_freq_mhz").strip() or 0),
                    "driver": os.path.basename(os.path.realpath(card / "device" / "driver"))}
    return {}


def uptime() -> float:
    try:
        return float(_read("/proc/uptime").split()[0])
    except (ValueError, IndexError):
        return 0.0


def process_stats(match: str) -> dict:
    """Aggregate RSS and CPU ticks for processes whose cmdline contains ``match``."""
    rss, ticks, count = 0, 0, 0
    for pid in os.listdir("/proc"):
        if not pid.isdigit():
            continue
        try:
            cmd = Path(f"/proc/{pid}/cmdline").read_bytes()
            if match.encode() not in cmd:
                continue
            stat = Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split()
            ticks += int(stat[11]) + int(stat[12])
            rss += int(stat[21]) * os.sysconf("SC_PAGE_SIZE")
            count += 1
        except (OSError, IndexError, ValueError):
            continue
    return {"rss": rss, "ticks": ticks, "processes": count}


class Metrics:
    def __init__(self, app):
        self.app = app
        self.history = collections.deque(maxlen=180)  # 15 min at 5 s
        self._prev = cpu_times()
        self._player_prev: dict[int, tuple[float, int]] = {}
        self.started = time.time()
        self.latest: dict = {}

    def sample(self) -> dict:
        total, idle = cpu_times()
        pt, pi = self._prev
        self._prev = (total, idle)
        dt_total = total - pt
        cpu = round(100 * (1 - (idle - pi) / dt_total), 1) if dt_total > 0 else 0.0
        mem = meminfo()
        load = _read("/proc/loadavg").split()[:3]
        players = {}
        for s in self.app.db.all("SELECT id FROM screens"):
            sid = s["id"]
            ps = process_stats(f"kpcc-player-{sid}")
            if not ps["processes"]:
                ps = process_stats(f"browser-profile-{sid}")
            now = time.time()
            prev = self._player_prev.get(sid)
            pcpu = None
            if prev and ps["processes"]:
                pcpu = round(100 * (ps["ticks"] - prev[1]) / CLK_TCK / (now - prev[0]) / (os.cpu_count() or 1), 1)
            self._player_prev[sid] = (now, ps["ticks"])
            players[sid] = {"rss": ps["rss"], "processes": ps["processes"], "cpu": pcpu}
        own_rss = 0
        try:
            own_rss = int(_read("/proc/self/statm").split()[1]) * os.sysconf("SC_PAGE_SIZE")
        except (IndexError, ValueError):
            pass
        m = {"ts": time.time(), "cpu": max(0.0, cpu), "mem": mem, "load": [float(x) for x in load] if load else [],
             "temp": cpu_temp(), "gpu": gpu_info(), "players": players, "backend_rss": own_rss}
        self.history.append({"ts": m["ts"], "cpu": m["cpu"], "mem": mem["percent"], "temp": m["temp"],
                             "player_rss": sum(p["rss"] for p in players.values()),
                             "player_cpu": sum((p["cpu"] or 0) for p in players.values())})
        self.latest = m
        return m

    def run(self, stop: threading.Event):
        while not stop.is_set():
            try:
                m = self.sample()
                if self.app.hub.count("admin"):
                    self.app.hub.publish("admin", "metrics", {**m, "point": self.history[-1]})
            except Exception:
                pass
            stop.wait(5)

    def summary(self) -> dict:
        return {"latest": self.latest or self.sample(), "history": list(self.history),
                "uptime": uptime(), "app_uptime": time.time() - self.started,
                "host": platform.node(), "kernel": platform.release(), "cpu_model": cpu_model(),
                "cpu_count": os.cpu_count(), "os": os_release()}


def cpu_model() -> str:
    m = re.search(r"model name\s*:\s*(.+)", _read("/proc/cpuinfo"))
    return m.group(1).strip() if m else platform.processor()


def os_release() -> str:
    m = re.search(r'PRETTY_NAME="([^"]+)"', _read("/etc/os-release"))
    return m.group(1) if m else platform.platform()


def gpu_model() -> str:
    try:
        out = subprocess.run(["lspci"], capture_output=True, text=True, timeout=5).stdout
        for line in out.splitlines():
            if "VGA" in line or "Display controller" in line:
                return line.split(": ", 1)[-1]
    except Exception:
        pass
    return "unknown"


def hardware_video_check() -> dict:
    """Run vainfo and summarise which codecs the VA-API driver can decode."""
    result = {"gpu": gpu_model(), "render_node": os.path.exists("/dev/dri/renderD128"),
              "render_access": os.access("/dev/dri/renderD128", os.R_OK | os.W_OK),
              "vainfo_installed": bool(shutil.which("vainfo")), "driver": None, "decode": {}, "raw": "",
              "drivers_present": [p.name for p in Path("/usr/lib/x86_64-linux-gnu/dri").glob("*_drv_video.so")]
              if Path("/usr/lib/x86_64-linux-gnu/dri").exists() else []}
    if result["vainfo_installed"]:
        env = {**os.environ, "LIBVA_DRIVER_NAME": os.environ.get("LIBVA_DRIVER_NAME", "iHD")}
        try:
            r = subprocess.run(["vainfo", "--display", "drm", "--device", "/dev/dri/renderD128"],
                               capture_output=True, text=True, timeout=15, env=env)
            out = r.stdout + r.stderr
            result["raw"] = out[-6000:]
            m = re.search(r"Driver version:\s*(.+)", out)
            result["driver"] = m.group(1).strip() if m else None
            profiles = set(re.findall(r"(VAProfile\w+)\s*:\s*VAEntrypointVLD", out))
            checks = {
                "H.264 (AVC)": ["VAProfileH264High", "VAProfileH264Main"],
                "HEVC 8-bit": ["VAProfileHEVCMain"],
                "HEVC 10-bit": ["VAProfileHEVCMain10"],
                "VP9 8-bit": ["VAProfileVP9Profile0"],
                "VP9 10-bit": ["VAProfileVP9Profile2"],
                "AV1": ["VAProfileAV1Profile0"],
            }
            result["decode"] = {k: any(p in profiles for p in v) for k, v in checks.items()}
            result["ok"] = r.returncode == 0 and result["decode"].get("H.264 (AVC)", False)
        except Exception as e:
            result["error"] = str(e)
    recs = []
    if not result["vainfo_installed"]:
        recs.append("Install diagnostics: sudo apt install vainfo intel-gpu-tools")
    if not any("iHD" in d for d in result["drivers_present"]):
        recs.append("Install the Intel media driver: sudo apt install intel-media-va-driver-non-free")
    if result["render_node"] and not result["render_access"]:
        recs.append("The service user cannot open /dev/dri/renderD128: add it to the 'render' and 'video' groups.")
    if result.get("decode") and not result["decode"].get("H.264 (AVC)"):
        recs.append("VA-API reports no H.264 decoding: check the driver (LIBVA_DRIVER_NAME=iHD).")
    result["recommendations"] = recs
    return result
