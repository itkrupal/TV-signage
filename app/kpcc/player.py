"""Player process control (systemd user units or managed subprocess), watchdog and launcher."""
from __future__ import annotations

import datetime as dt
import json
import logging
import os
import shutil
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

log = logging.getLogger("kpcc.player")

UNIT = "kpcc-signage-player@{}.service"
SEARCH_PATH = os.environ.get("PATH", "") + ":/snap/bin:/usr/local/bin:/opt/google/chrome"
BROWSERS = ["google-chrome-stable", "google-chrome", "chromium", "chromium-browser"]


def find_browser(pref: str = "auto") -> str | None:
    if pref and pref != "auto":
        if os.path.isabs(pref):
            return pref if os.access(pref, os.X_OK) else None
        return shutil.which(pref, path=SEARCH_PATH)
    for b in BROWSERS:
        p = shutil.which(b, path=SEARCH_PATH)
        if p:
            return p
    return None


def is_snap(path: str) -> bool:
    return "/snap/" in os.path.realpath(path) or path.startswith("/snap/")


def browser_version(path: str | None) -> str | None:
    if not path:
        return None
    try:
        r = subprocess.run([path, "--version"], capture_output=True, text=True, timeout=20)
        return (r.stdout or r.stderr).strip().splitlines()[0][:120]
    except Exception:
        return None


def _systemctl(*args, timeout=15):
    return subprocess.run(["systemctl", "--user", *args], capture_output=True, text=True, timeout=timeout)


class PlayerManager:
    def __init__(self, app):
        self.app = app
        self.heartbeats: dict[int, dict] = {}
        self.launched: dict[int, dict] = {}
        self.desired: dict[int, bool] = {}
        self.procs: dict[int, subprocess.Popen] = {}
        self.started_at: dict[int, float] = {}
        self.restart_log: dict[int, list] = {}
        self._lock = threading.Lock()
        self._browser_restart_done: dict[int, str] = {}
        self.closed_at: dict[int, tuple[float, float]] = {}
        self.mode = "systemd" if self._unit_installed() else "direct"

    # ------------------------------------------------------------- mode
    @staticmethod
    def _unit_installed() -> bool:
        if os.environ.get("KPCC_PLAYER_MODE") == "direct" or not shutil.which("systemctl"):
            return False
        try:
            r = _systemctl("cat", UNIT.format("1"), timeout=5)
            return r.returncode == 0
        except Exception:
            return False

    # ---------------------------------------------------------- control
    def start(self, sid: int, reason: str = "admin request"):
        self.desired[sid] = True
        self.started_at[sid] = time.time()
        self.heartbeats.pop(sid, None)
        if self.mode == "systemd":
            try:  # make sure this screen also comes back after a reboot
                if self.app.content.screen(sid)["settings"]["autostart"]:
                    _systemctl("enable", UNIT.format(sid), timeout=10)
            except Exception:
                pass
            r = _systemctl("start", UNIT.format(sid))
            if r.returncode:
                raise RuntimeError(r.stderr.strip() or "systemctl start failed")
        else:
            p = self.procs.get(sid)
            if p and p.poll() is None:
                return
            env = {**os.environ, "KPCC_BASE": str(self.app.config.base)}
            self.procs[sid] = subprocess.Popen([sys.executable, "-m", "kpcc", "launch-player", "--screen", str(sid)],
                                               cwd=str(self.app.config.app_dir), env=env,
                                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                               start_new_session=True)
        self.app.events.info("player", f"Player for screen {sid} started ({reason})")
        self._publish(sid)

    def stop(self, sid: int, reason: str = "admin request"):
        self.desired[sid] = False
        if self.mode == "systemd":
            _systemctl("stop", UNIT.format(sid))
        else:
            p = self.procs.pop(sid, None)
            if p and p.poll() is None:
                try:
                    os.killpg(p.pid, 15)
                    p.wait(timeout=10)
                except Exception:
                    try:
                        os.killpg(p.pid, 9)
                    except Exception:
                        pass
        self.heartbeats.pop(sid, None)
        self.launched.pop(sid, None)
        self.app.events.info("player", f"Player for screen {sid} stopped ({reason})")
        self._publish(sid)

    def restart(self, sid: int, reason: str = "admin request"):
        self.restart_log.setdefault(sid, []).append({"ts": time.time(), "reason": reason})
        self.restart_log[sid] = self.restart_log[sid][-50:]
        self.app.db.set_setting(f"player_last_restart_{sid}", {"ts": time.time(), "reason": reason})
        if self.mode == "systemd":
            self.desired[sid] = True
            self.started_at[sid] = time.time()
            self.heartbeats.pop(sid, None)
            r = _systemctl("restart", UNIT.format(sid))
            if r.returncode:
                raise RuntimeError(r.stderr.strip() or "systemctl restart failed")
            self.app.events.info("player", f"Player for screen {sid} restarted ({reason})")
            self._publish(sid)
        else:
            self.stop(sid, reason)
            time.sleep(1.0)
            self.start(sid, reason)

    def relaunch_if_running(self, sid: int, reason: str):
        if self.is_running(sid):
            threading.Thread(target=self.restart, args=(sid, reason), daemon=True).start()

    def is_running(self, sid: int) -> bool:
        if self.mode == "systemd":
            try:
                return _systemctl("is-active", UNIT.format(sid), timeout=5).stdout.strip() in ("active", "activating")
            except Exception:
                return False
        p = self.procs.get(sid)
        return bool(p and p.poll() is None)

    def service_info(self, sid: int) -> dict:
        info = {"mode": self.mode, "running": self.is_running(sid), "desired": self.desired.get(sid)}
        if self.mode == "systemd":
            try:
                r = _systemctl("show", UNIT.format(sid), "-p", "ActiveState,SubState,MainPID,NRestarts,"
                               "ActiveEnterTimestamp,Result", timeout=5)
                kv = dict(l.split("=", 1) for l in r.stdout.splitlines() if "=" in l)
                info.update({"state": kv.get("ActiveState"), "sub_state": kv.get("SubState"),
                             "pid": int(kv.get("MainPID") or 0) or None, "systemd_restarts": int(kv.get("NRestarts") or 0),
                             "since": kv.get("ActiveEnterTimestamp"), "result": kv.get("Result")})
            except Exception as e:
                info["error"] = str(e)
        else:
            p = self.procs.get(sid)
            info.update({"state": "active" if info["running"] else "inactive", "pid": p.pid if p else None})
        info["started_at"] = self.started_at.get(sid)
        info["last_restart"] = self.app.db.get_setting(f"player_last_restart_{sid}")
        return info

    def status(self, sid: int) -> dict:
        hb = self.heartbeats.get(sid)
        age = time.time() - hb["ts"] if hb else None
        info = self.service_info(sid)
        if not info["running"]:
            playback = "stopped"
        elif hb is None:
            playback = "starting"
        elif age > 60:
            playback = "unresponsive"
        else:
            playback = (hb["data"].get("state") or "playing")
        return {"screen_id": sid, "service": info, "heartbeat": hb["data"] if hb else None,
                "heartbeat_age": round(age, 1) if age is not None else None, "playback": playback,
                "launched": self.launched.get(sid)}

    def _publish(self, sid):
        try:
            self.app.hub.publish("admin", "player", self.status(sid))
        except Exception:
            pass

    # --------------------------------------------------------- heartbeat
    def heartbeat(self, sid: int, data: dict, preview: bool):
        if preview:
            return
        prev = (self.heartbeats.get(sid) or {}).get("data") or {}
        self.heartbeats[sid] = {"ts": time.time(), "data": data}
        self.app.hub.publish("admin", "player", {"screen_id": sid, "heartbeat": data, "heartbeat_age": 0,
                                                 "playback": data.get("state") or "playing"})
        it, pit = data.get("item") or {}, prev.get("item") or {}
        if (it.get("id"), it.get("started_at")) != (pit.get("id"), pit.get("started_at")):
            # previews in "follow the TV" mode jump to the same item at the same position
            self.app.hub.publish(f"player:{sid}", "now", self.now(sid))

    def now(self, sid: int) -> dict:
        """What the TV shows right now, for previews that mirror it."""
        hb = self.heartbeats.get(sid)
        if not hb or time.time() - hb["ts"] > 60:
            return {"live": False}
        d = hb["data"]
        it = d.get("item") or {}
        started = (it.get("started_at") or 0) / 1000
        return {"live": True, "state": d.get("state"), "item_id": it.get("id"), "index": it.get("index"),
                "elapsed": max(0.0, time.time() - started) if started else 0.0,
                "manifest_version": d.get("manifest_version"), "playlist": d.get("playlist")}

    def command(self, sid: int, cmd: str, **extra):
        self.app.hub.publish(f"player:{sid}", "command", {"cmd": cmd, **extra})

    # ----------------------------------------------------------- startup
    def autostart(self):
        if os.environ.get("KPCC_NO_AUTOSTART"):  # development / UI testing
            return
        for s in self.app.content.screens():
            if s["enabled"] and s["settings"]["autostart"]:
                if self.mode == "systemd" and self.is_running(s["id"]):
                    self.desired[s["id"]] = True  # already launched by the session
                    self.started_at.setdefault(s["id"], time.time())
                    continue
                if self.mode == "systemd" and not os.environ.get("WAYLAND_DISPLAY") and not os.environ.get("DISPLAY"):
                    # Backend started before the desktop session: the unit itself is WantedBy
                    # graphical-session.target, so the session will start it.
                    self.desired[s["id"]] = True
                    continue
                try:
                    self.start(s["id"], "autostart")
                except Exception as e:
                    self.app.events.error("player", f"Autostart failed for screen {s['id']}: {e}")

    def stop_all(self):
        if self.mode == "direct":
            for sid in list(self.procs):
                self.stop(sid, "backend shutdown")

    # ---------------------------------------------------------- watchdog
    def watchdog(self, stop: threading.Event):
        stop.wait(20)
        while not stop.is_set():
            try:
                self._watch_once()
            except Exception as e:
                log.warning("watchdog error: %s", e)
            stop.wait(15)

    def _watch_once(self):
        now = time.time()
        hm = dt.datetime.now().strftime("%H:%M")
        today = dt.date.today().isoformat()
        for s in self.app.content.screens():
            sid = s["id"]
            if not s["enabled"] or not self.desired.get(sid):
                continue
            running = self.is_running(sid)
            if not running:
                if self.mode == "direct":
                    self.app.events.warning("watchdog", f"Player for screen {sid} exited — restarting")
                    self.start(sid, "watchdog: process exited")
                # systemd restarts the unit itself (Restart=always)
                continue
            limit = s["settings"]["restart"]["watchdog_seconds"]
            hb = self.heartbeats.get(sid)
            since = self.started_at.get(sid, now)
            last = hb["ts"] if hb else since
            closed = self.closed_at.get(sid)
            if closed and now < closed[0] + closed[1] + 60:  # window was closed; the launcher is reopening it
                continue
            if now - last > limit and now - since > max(limit, 60):
                self.app.events.warning("watchdog", f"No heartbeat from screen {sid} for {int(now - last)} s — "
                                                    "restarting player")
                self.restart(sid, "watchdog: no heartbeat")
                continue
            br = s["settings"]["restart"].get("browser_restart")
            if br and hm == br and self._browser_restart_done.get(sid) != today:
                self._browser_restart_done[sid] = today
                self.restart(sid, "scheduled daily browser restart")

    # -------------------------------------------------- display follow-up
    def on_displays_changed(self, _state):
        for s in self.app.content.screens():
            sid = s["id"]
            if not self.desired.get(sid):
                continue
            target = self.app.displays.resolve_target(s)
            prev = self.launched.get(sid) or {}
            # Only a different display or size needs a new window. When another monitor is unplugged/replugged the
            # TV's position in the desktop layout shifts, but GNOME keeps a fullscreen window on its own monitor,
            # so restarting the player would only interrupt the screen.
            sig = lambda t: (t.get("ok"), t.get("connector"), t.get("width"), t.get("height"))
            if sig(target) != sig(prev.get("target") or {}):
                why = target.get("reason") or "display layout changed"
                self.app.events.info("player", f"Screen {sid}: moving player — {why}")
                self.relaunch_if_running(sid, f"display change: {why}")

    # ------------------------------------------------------ launch config
    def launch_config(self, sid: int) -> dict:
        cfg = self.app.config
        screen = self.app.content.screen(sid)
        target = self.app.displays.resolve_target(screen)
        browser = find_browser(cfg.get("browser", "auto"))
        port = cfg.get("port", 8080)
        url = f"http://127.0.0.1:{port}/player/?screen={sid}&token={cfg.get('player_token')}"
        snap = bool(browser and is_snap(browser))
        if snap:
            profile = Path.home() / "snap" / "chromium" / "common" / f"kpcc-player-{sid}"
        else:
            profile = cfg.cache_dir / f"browser-profile-{sid}"
        mode = screen["settings"]["window_mode"]
        enable = ["CanvasOopRasterization"]
        # The kiosk page must never be treated as a background tab: when Chromium thinks the window is covered
        # (e.g. other windows on a mirrored display) it throttles timers after 5 minutes, the heartbeats stop
        # and the watchdog restarts the player every ~8 minutes.
        disable = ["Translate", "MediaRouter", "DialMediaRouteProvider", "GlobalMediaControls", "HardwareMediaKeyHandling",
                   "CalculateNativeWinOcclusion", "IntensiveWakeUpThrottling"]
        args = [f"--user-data-dir={profile}", "--ozone-platform=x11", "--no-first-run", "--no-default-browser-check",
                "--noerrdialogs", "--disable-infobars", "--disable-session-crashed-bubble", "--disable-translate",
                "--autoplay-policy=no-user-gesture-required", "--password-store=basic", "--disable-pinch",
                "--overscroll-history-navigation=0", "--check-for-update-interval=31536000", "--hide-scrollbars",
                "--disable-component-update", "--disable-sync", "--deny-permission-prompts",
                # capture-card items: the kiosk only ever opens our own player page, so its camera/microphone
                # requests are granted without a prompt nobody could click
                "--use-fake-ui-for-media-stream",
                "--disable-background-networking", "--simulate-outdated-no-au=Tue, 31 Dec 2099 23:59:59 GMT",
                "--class=kpcc-signage-player", "--disable-background-timer-throttling",
                "--disable-backgrounding-occluded-windows", "--disable-renderer-backgrounding"]
        if cfg.get("hw_video_flags", True):
            enable += ["AcceleratedVideoDecodeLinuxGL", "AcceleratedVideoDecodeLinuxZeroCopyGL",
                       "VaapiVideoDecoder", "VaapiIgnoreDriverChecks", "PlatformHEVCDecoderSupport"]
            args += ["--ignore-gpu-blocklist", "--enable-gpu-rasterization", "--enable-zero-copy"]
        if target.get("ok"):
            args += [f"--window-position={target['x']},{target['y']}", f"--window-size={target['width']},{target['height']}"]
        if mode == "kiosk":
            args += ["--kiosk", url]
        elif mode == "fullscreen":
            args += ["--start-fullscreen", f"--app={url}"]
        else:
            args += [f"--app={url}"]
        extra = [a for a in cfg.get("browser_extra_flags", []) if isinstance(a, str) and a.startswith("--")]
        args += extra
        args.insert(0, f"--disable-features={','.join(disable)}")
        args.insert(0, f"--enable-features={','.join(enable)}")
        env = {"LIBVA_DRIVER_NAME": os.environ.get("LIBVA_DRIVER_NAME", "iHD")}
        should_run = bool(screen["enabled"] and self.desired.get(sid, screen["settings"]["autostart"]))
        return {"screen_id": sid, "should_run": should_run, "browser": browser, "snap": snap, "profile": str(profile), "args": args,
                "env": env, "target": target, "url": url, "session_tweaks": bool(self.app.db.get_setting("session_tweaks", True)),
                "reopen_seconds": float(screen["settings"]["restart"].get("reopen_seconds") or 10)}

    def mark_launched(self, sid: int, info: dict):
        self.launched[sid] = {"ts": time.time(), **info}
        self.started_at[sid] = time.time()
        t = info.get("target") or {}
        if t.get("ok"):
            msg = f"Screen {sid} launching on {t.get('connector')} ({t.get('name')}) at {t.get('x')},{t.get('y')} {t.get('width')}×{t.get('height')}"
            if t.get("mirrored"):
                msg += " — WARNING: this display is mirrored with another display"
            self.app.events.info("player", msg)
        self._publish(sid)


# ======================================================================
# Launcher: runs as the systemd unit's main process, then exec()s the browser
# ======================================================================
def _get(url, token=None, timeout=5):
    req = urllib.request.Request(url, headers={"X-KPCC-Token": token} if token else {})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def _post(url, data, token=None):
    req = urllib.request.Request(url, data=json.dumps(data).encode(), method="POST",
                                 headers={"Content-Type": "application/json", **({"X-KPCC-Token": token} if token else {})})
    with urllib.request.urlopen(req, timeout=5) as r:
        return json.loads(r.read())


def session_tweaks():
    """Keep the GNOME session awake and quiet (idempotent)."""
    gs = shutil.which("gsettings")
    if not gs:
        return
    for schema, key, value in (
        ("org.gnome.desktop.session", "idle-delay", "uint32 0"),
        ("org.gnome.desktop.screensaver", "lock-enabled", "false"),
        ("org.gnome.desktop.screensaver", "idle-activation-enabled", "false"),
        ("org.gnome.settings-daemon.plugins.power", "sleep-inactive-ac-type", "'nothing'"),
        ("org.gnome.settings-daemon.plugins.power", "idle-dim", "false"),
        ("org.gnome.desktop.notifications", "show-banners", "false"),
        ("org.gnome.desktop.lockdown", "disable-lock-screen", "true"),
    ):
        subprocess.run([gs, "set", schema, key, value], capture_output=True)


def _clean_exit_flag(profile: Path):
    """Stop Chromium from offering 'Restore pages?' after a crash or power loss."""
    pref = profile / "Default" / "Preferences"
    try:
        data = json.loads(pref.read_text())
        data.setdefault("profile", {})["exit_type"] = "Normal"
        data["profile"]["exited_cleanly"] = True
        pref.write_text(json.dumps(data))
    except (OSError, ValueError):
        pass


def launch(screen_id: int, config) -> int:
    """Supervises Chromium for one screen. If the window is closed (Alt+F4, crash, kill) it is reopened after the
    screen's 'reopen after' delay; systemd only restarts this launcher itself if it dies."""
    import signal
    base = f"http://127.0.0.1:{config.get('port', 8080)}"
    token = config.get("player_token")
    current = {"proc": None}

    def stop(signum, _frame):
        p = current["proc"]
        if p and p.poll() is None:
            try:
                p.terminate()
                p.wait(timeout=8)
            except Exception:
                p.kill()
        sys.exit(0)
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)

    print(f"[kpcc-launcher] screen {screen_id}: waiting for backend at {base}", flush=True)
    while True:
        try:
            _get(base + "/api/health")
            break
        except Exception:
            time.sleep(2)
    tweaked = False
    while True:
        while True:
            try:
                lc = _get(f"{base}/api/internal/launch/{screen_id}", token)
            except Exception as e:
                print(f"[kpcc-launcher] cannot get launch config: {e}", flush=True)
                time.sleep(5)
                continue
            if not lc.get("should_run", True):
                print("[kpcc-launcher] screen is disabled or stopped by the administrator — waiting", flush=True)
                time.sleep(15)
                continue
            if not lc["browser"]:
                print("[kpcc-launcher] ERROR: no Chromium/Chrome browser found. Install with: sudo snap install chromium",
                      flush=True)
                time.sleep(30)
                continue
            if not lc["target"].get("ok"):
                print(f"[kpcc-launcher] waiting for display: {lc['target'].get('reason')}", flush=True)
                time.sleep(10)
                continue
            break
        if lc.get("session_tweaks") and not tweaked:
            session_tweaks()
            tweaked = True
        profile = Path(lc["profile"])
        profile.mkdir(parents=True, exist_ok=True)
        _clean_exit_flag(profile)
        try:
            _post(f"{base}/api/internal/launched/{screen_id}", {"target": lc["target"], "browser": lc["browser"],
                                                                 "args": lc["args"]}, token)
        except Exception:
            pass
        env = {**os.environ, **lc["env"]}
        argv = [lc["browser"], *lc["args"]]
        print("[kpcc-launcher] starting " + " ".join(a if "token=" not in a else a.split("token=")[0] + "token=***"
                                                    for a in argv), flush=True)
        # Supervise instead of exec(): the snap launcher may move Chromium into its own
        # cgroup scope, so we stay as the unit's main process and forward stop signals.
        started = time.time()
        current["proc"] = proc = subprocess.Popen(argv, env=env)
        rc = proc.wait()
        # Chromium hands off to an already-running instance with the same profile and exits 0:
        # if that happens, keep waiting on the profile's real browser process.
        if rc == 0:
            while any(True for _ in _profile_pids(lc["profile"])):
                time.sleep(2)
        delay = max(1.0, min(600.0, float(lc.get("reopen_seconds") or 10)))
        print(f"[kpcc-launcher] browser exited with code {rc} after {time.time() - started:.0f} s — reopening in {delay:.0f} s",
              flush=True)
        try:
            _post(f"{base}/api/internal/closed/{screen_id}", {"rc": rc, "delay": delay,
                                                               "uptime": time.time() - started}, token)
        except Exception:
            pass
        time.sleep(delay)


def _profile_pids(profile: str):
    for pid in os.listdir("/proc"):
        if pid.isdigit():
            try:
                if f"--user-data-dir={profile}".encode() in Path(f"/proc/{pid}/cmdline").read_bytes():
                    yield int(pid)
            except OSError:
                continue
