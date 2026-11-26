"""Physical display detection and configuration.

Primary backend: GNOME Mutter's ``org.gnome.Mutter.DisplayConfig`` D-Bus API, which
exposes real connectors, EDID identity, modes and the logical layout. Fallbacks:
``xrandr`` (X11 sessions) and ``/sys/class/drm`` (no session yet; status only).
"""
from __future__ import annotations

import logging
import os
import re
import shutil
import subprocess
import threading
import time
from pathlib import Path

from .web import HTTPError

log = logging.getLogger("kpcc.displays")

try:
    import gi
    gi.require_version("Gio", "2.0")
    from gi.repository import Gio, GLib
except Exception:  # PyGObject missing: mutter backend unavailable
    Gio = GLib = None

BUS = "org.gnome.Mutter.DisplayConfig"
PATH = "/org/gnome/Mutter/DisplayConfig"
TRANSFORMS = {0: "normal", 1: "90", 2: "180", 3: "270", 4: "flipped", 5: "flipped-90", 6: "flipped-180",
              7: "flipped-270"}
TRANSFORM_IDS = {v: k for k, v in TRANSFORMS.items()}


def monitor_key(m: dict) -> str:
    return "|".join(str(m.get(k) or "").strip() for k in ("vendor", "product", "serial"))


class DisplayManager:
    def __init__(self, app):
        self.app = app
        self._cache: dict | None = None
        self._cache_ts = 0.0
        self._lock = threading.Lock()
        self._listeners = []
        self._last_apply = 0.0

    # ============================================================ detect
    def _proxy(self):
        if Gio is None:
            raise RuntimeError("PyGObject (python3-gi) is not installed")
        return Gio.DBusProxy.new_for_bus_sync(Gio.BusType.SESSION, Gio.DBusProxyFlags.DO_NOT_LOAD_PROPERTIES
                                              | Gio.DBusProxyFlags.DO_NOT_CONNECT_SIGNALS, None, BUS, PATH, BUS, None)

    def _mutter_state(self) -> dict:
        res = self._proxy().call_sync("GetCurrentState", None, Gio.DBusCallFlags.NONE, 4000, None)
        serial, monitors, logical, props = res.unpack()
        layout_mode = int(props.get("layout-mode", 1))
        out_mon = []
        for (conn, vendor, product, mserial), modes, mprops in monitors:
            ml = []
            current = None
            for mid, w, h, refresh, pref_scale, scales, mp in modes:
                md = {"id": mid, "width": w, "height": h, "refresh": round(refresh, 3),
                      "preferred_scale": pref_scale, "scales": [round(s, 4) for s in scales],
                      "current": bool(mp.get("is-current")), "preferred": bool(mp.get("is-preferred")),
                      "interlaced": bool(mp.get("is-interlaced"))}
                ml.append(md)
                if md["current"]:
                    current = md
            out_mon.append({
                "connector": conn, "vendor": vendor, "product": product, "serial": mserial.strip(),
                "display_name": mprops.get("display-name") or f"{vendor} {product}",
                "builtin": bool(mprops.get("is-builtin")), "modes": ml, "current_mode": current,
                "enabled": current is not None, "logical": None,
                "min_refresh": mprops.get("min-refresh-rate"),
            })
        by_conn = {m["connector"]: m for m in out_mon}
        out_lm = []
        for x, y, scale, transform, primary, mons, _p in logical:
            conns = [c[0] for c in mons]
            first = by_conn.get(conns[0]) if conns else None
            w = h = 0
            if first and first["current_mode"]:
                w, h = first["current_mode"]["width"], first["current_mode"]["height"]
                if transform in (1, 3, 5, 7):
                    w, h = h, w
                if layout_mode == 1:
                    w, h = round(w / scale), round(h / scale)
            lm = {"x": x, "y": y, "scale": round(scale, 4), "transform": TRANSFORMS.get(transform, "normal"),
                  "primary": bool(primary), "monitors": conns, "width": w, "height": h}
            out_lm.append(lm)
            for c in conns:
                if c in by_conn:
                    by_conn[c]["logical"] = lm
                    by_conn[c]["primary"] = bool(primary)
        for m in out_mon:
            m.setdefault("primary", False)
            m["key"] = monitor_key(m)
        return {"backend": "mutter", "serial": serial, "layout_mode": "logical" if layout_mode == 1 else "physical",
                "supports_layout_change": bool(props.get("supports-changing-layout-mode")),
                "monitors": out_mon, "logical_monitors": out_lm,
                "mirrored": any(len(lm["monitors"]) > 1 for lm in out_lm)}

    def _xrandr_state(self) -> dict:
        out = subprocess.run(["xrandr", "--query"], capture_output=True, text=True, timeout=5,
                             env={**os.environ, "DISPLAY": os.environ.get("DISPLAY", ":0")})
        if out.returncode != 0:
            raise RuntimeError(out.stderr.strip() or "xrandr failed")
        mons, cur = [], None
        for line in out.stdout.splitlines():
            m = re.match(r"^(\S+) (connected|disconnected)( primary)?\s*(\d+x\d+\+\d+\+\d+)?\s*(\w+)?", line)
            if m:
                cur = None
                if m.group(2) != "connected":
                    continue
                geo = m.group(4)
                cur = {"connector": m.group(1), "vendor": "", "product": "", "serial": "",
                       "display_name": m.group(1), "builtin": m.group(1).startswith(("eDP", "LVDS")),
                       "modes": [], "current_mode": None, "enabled": bool(geo), "primary": bool(m.group(3)),
                       "logical": None}
                if geo:
                    w, h, x, y = map(int, re.match(r"(\d+)x(\d+)\+(\d+)\+(\d+)", geo).groups())
                    rot = m.group(5) if m.group(5) in ("left", "right", "inverted") else "normal"
                    cur["logical"] = {"x": x, "y": y, "width": w, "height": h, "scale": 1.0,
                                      "transform": {"left": "90", "right": "270", "inverted": "180"}.get(rot, "normal"),
                                      "primary": bool(m.group(3)), "monitors": [m.group(1)]}
                mons.append(cur)
                continue
            mm = re.match(r"^\s+(\d+)x(\d+)i?\s+(.*)$", line)
            if mm and cur is not None:
                w, h = int(mm.group(1)), int(mm.group(2))
                for rate in re.finditer(r"([\d.]+)([ *+]*)", mm.group(3)):
                    flags = rate.group(2)
                    md = {"id": f"{w}x{h}@{rate.group(1)}", "width": w, "height": h,
                          "refresh": float(rate.group(1)), "scales": [1.0], "preferred_scale": 1.0,
                          "current": "*" in flags, "preferred": "+" in flags, "interlaced": False}
                    cur["modes"].append(md)
                    if md["current"]:
                        cur["current_mode"] = md
        for m in mons:
            m["key"] = monitor_key(m) if m["vendor"] else m["connector"]
        lms = [m["logical"] for m in mons if m["logical"]]
        return {"backend": "xrandr", "serial": 0, "layout_mode": "physical", "supports_layout_change": False,
                "monitors": mons, "logical_monitors": lms, "mirrored": False, "read_only": True}

    def _drm_state(self) -> dict:
        mons = []
        for st in sorted(Path("/sys/class/drm").glob("card*-*/status")):
            try:
                if st.read_text().strip() != "connected":
                    continue
                conn = st.parent.name.split("-", 1)[1]
                modes = (st.parent / "modes").read_text().split()
                ml = []
                for i, md in enumerate(dict.fromkeys(modes)):
                    w, h = md.rstrip("i").split("x")
                    ml.append({"id": md, "width": int(w), "height": int(h), "refresh": None, "scales": [1.0],
                               "preferred_scale": 1.0, "current": False, "preferred": i == 0, "interlaced": False})
                mons.append({"connector": conn, "vendor": "", "product": "", "serial": "", "display_name": conn,
                             "builtin": conn.startswith("eDP"), "modes": ml, "current_mode": None,
                             "enabled": (st.parent / "enabled").read_text().strip() == "enabled",
                             "primary": False, "logical": None, "key": conn})
            except OSError:
                continue
        return {"backend": "drm", "serial": 0, "layout_mode": "physical", "supports_layout_change": False,
                "monitors": mons, "logical_monitors": [], "mirrored": False, "read_only": True,
                "note": "No graphical session detected; showing kernel connector status only."}

    def state(self, max_age: float = 3.0) -> dict:
        with self._lock:
            if self._cache and time.time() - self._cache_ts < max_age:
                return self._cache
            errors = []
            st = None
            for fn in (self._mutter_state, self._xrandr_state, self._drm_state):
                try:
                    st = fn()
                    break
                except Exception as e:
                    errors.append(f"{fn.__name__.strip('_').replace('_state', '')}: {e}")
            if st is None:
                st = {"backend": "none", "monitors": [], "logical_monitors": [], "mirrored": False}
            st["errors"] = errors
            st["detected_at"] = time.time()
            self._cache, self._cache_ts = st, time.time()
            return st

    def invalidate(self):
        with self._lock:
            self._cache = None

    # =========================================================== resolve
    def resolve_target(self, screen: dict) -> dict:
        """Find the physical display a screen should use, applying the fallback policy."""
        st = self.state(max_age=1)
        target = screen.get("target") or {}
        fallback = screen["settings"].get("fallback", "primary")
        enabled = [m for m in st["monitors"] if m.get("enabled") and m.get("logical")]
        chosen, reason = None, ""
        if target.get("connector") or target.get("serial"):
            key = monitor_key(target)
            chosen = next((m for m in enabled if key.strip("|") and m["key"] == key), None)
            if chosen:
                reason = "matched by EDID identity"
            else:
                chosen = next((m for m in enabled if m["connector"] == target.get("connector")), None)
                reason = "matched by connector" if chosen else ""
        else:
            fallback, reason = "primary", "no display selected, using primary"
        used_fallback = False
        if not chosen:
            used_fallback = bool(target.get("connector"))
            if fallback == "primary":
                chosen = next((m for m in enabled if m.get("primary")), enabled[0] if enabled else None)
            elif fallback == "any":
                chosen = next((m for m in enabled if not m.get("primary")), enabled[0] if enabled else None)
            if used_fallback:
                reason = f"selected display unavailable, fallback '{fallback}'"
        if not chosen:
            return {"ok": False, "reason": "No usable display found" if fallback != "none" else
                    "Selected display is unavailable and fallback is 'wait'", "backend": st["backend"]}
        lm = chosen["logical"]
        return {"ok": True, "connector": chosen["connector"], "name": chosen["display_name"],
                "x": lm["x"], "y": lm["y"], "width": lm["width"], "height": lm["height"], "scale": lm["scale"],
                "mode": chosen["current_mode"], "mirrored": len(lm["monitors"]) > 1,
                "used_fallback": used_fallback, "reason": reason, "backend": st["backend"]}

    # ============================================================= apply
    def apply(self, cfg: dict, save_profile: bool = True) -> dict:
        """cfg: {layout: extend|mirror, persistent: bool, monitors: [{connector, enabled, mode, scale,
        transform, primary, x, y}]}"""
        st = self.state(max_age=0)
        if st["backend"] != "mutter":
            raise HTTPError(400, f"Changing display settings needs GNOME/Mutter (current backend: {st['backend']})")
        mons = {m["connector"]: m for m in st["monitors"]}
        want = [m for m in cfg.get("monitors", []) if m.get("enabled", True)]
        if not want:
            raise HTTPError(400, "At least one display must stay enabled")
        for m in want:
            if m["connector"] not in mons:
                raise HTTPError(400, f"Display {m['connector']} is not connected")
            modes = {md["id"]: md for md in mons[m["connector"]]["modes"]}
            if not m.get("mode"):
                cur = mons[m["connector"]]["current_mode"] or next((md for md in modes.values() if md["preferred"]),
                                                                    None) or next(iter(modes.values()))
                m["mode"] = cur["id"]
            if m["mode"] not in modes:
                raise HTTPError(400, f"Mode {m['mode']} is not supported by {m['connector']}")
            scales = modes[m["mode"]]["scales"]
            want_scale = float(m.get("scale") or 1.0)
            m["scale"] = min(scales, key=lambda s: abs(s - want_scale))
            m["_mode"] = modes[m["mode"]]
            if (m.get("transform") or "normal") not in TRANSFORM_IDS:
                raise HTTPError(400, "Unknown orientation")
        primaries = [m for m in want if m.get("primary")]
        if len(primaries) != 1:
            for m in want:
                m["primary"] = False
            want[0]["primary"] = True
        logical = []
        if cfg.get("layout") == "mirror":
            sizes = {(m["_mode"]["width"], m["_mode"]["height"]) for m in want}
            if len(sizes) > 1:
                raise HTTPError(400, "Mirrored displays must use the same resolution")
            first = want[0]
            logical.append((0, 0, float(first["scale"]), TRANSFORM_IDS[first.get("transform") or "normal"], True,
                            [(m["connector"], m["mode"], {}) for m in want]))
        else:
            x_cursor = 0
            explicit = all(m.get("x") is not None and m.get("y") is not None for m in want)
            for m in sorted(want, key=lambda m: (not explicit and not m["primary"], m.get("x") or 0)):
                w, h = m["_mode"]["width"], m["_mode"]["height"]
                tr = TRANSFORM_IDS[m.get("transform") or "normal"]
                if tr in (1, 3, 5, 7):
                    w, h = h, w
                lw = round(w / m["scale"]) if st["layout_mode"] == "logical" else w
                x, y = (int(m["x"]), int(m["y"])) if explicit else (x_cursor, 0)
                x_cursor = x + lw
                logical.append((x, y, float(m["scale"]), tr, bool(m["primary"]), [(m["connector"], m["mode"], {})]))
        method = 2 if cfg.get("persistent") else 1
        variant_type = "(uua(iiduba(ssa{sv}))a{sv})"
        proxy = self._proxy()

        def call(meth):
            proxy.call_sync("ApplyMonitorsConfig", GLib.Variant(variant_type, (st["serial"], meth, logical, {})),
                            Gio.DBusCallFlags.NONE, 8000, None)
        try:
            call(0)  # verify only
            call(method)
        except GLib.Error as e:
            raise HTTPError(400, f"Display configuration rejected: {e.message}")
        self._last_apply = time.time()
        self.invalidate()
        if save_profile:
            prof = {"layout": cfg.get("layout") or "extend", "auto_apply": bool(cfg.get("auto_apply", True)),
                    "monitors": [{"key": mons[m["connector"]]["key"], "connector": m["connector"],
                                  "mode": m["mode"], "scale": m["scale"], "transform": m.get("transform") or "normal",
                                  "primary": bool(m["primary"]), "enabled": True} for m in want]
                    + [{"key": mons[c]["key"], "connector": c, "enabled": False}
                       for c in mons if c not in {m["connector"] for m in want}]}
            self.app.db.set_setting("display_profile", prof)
        self.app.events.info("displays", "Display configuration applied"
                             + (" (persistent — confirm on the PC within 20 s)" if method == 2 else ""),
                             {"layout": cfg.get("layout"), "monitors": [m["connector"] for m in want]})
        time.sleep(0.8)
        return self.state(max_age=0)

    def reapply_profile(self, reason: str) -> bool:
        """Re-apply the saved KPCC display profile if the current layout drifted from it."""
        prof = self.app.db.get_setting("display_profile")
        if not prof or not prof.get("auto_apply", True) or time.time() - self._last_apply < 20:
            return False
        try:
            st = self.state(max_age=0)
        except Exception:
            return False
        if st["backend"] != "mutter":
            return False
        by_key = {m["key"]: m for m in st["monitors"]}
        by_conn = {m["connector"]: m for m in st["monitors"]}
        if len(st["monitors"]) < len(prof["monitors"]):
            return False  # a profiled display is unplugged: leave layout to GNOME until it is back
        cfg_mons, drift = [], False
        for pm in prof["monitors"]:
            # same display, or a different one on the same port (e.g. the TV now behind an HDMI extender)
            m = by_key.get(pm["key"]) or by_conn.get(pm["connector"])
            if not m:
                return False
            if not pm.get("enabled", True):
                drift |= m["enabled"]
                continue
            cur = m["current_mode"]
            lm = m["logical"] or {}
            if (not cur or cur["id"] != pm["mode"] or abs((lm.get("scale") or 1) - pm["scale"]) > 0.01
                    or lm.get("transform") != pm["transform"] or bool(m.get("primary")) != pm["primary"]):
                drift = True
            cfg_mons.append({**pm, "connector": m["connector"]})
        if prof["layout"] != "mirror" and st["mirrored"]:
            drift = True
        if not drift:
            return False
        try:
            self.apply({"layout": prof["layout"], "monitors": cfg_mons, "persistent": False}, save_profile=False)
            self.app.events.info("displays", f"Re-applied saved display profile ({reason})")
            return True
        except Exception as e:
            self.app.events.warning("displays", f"Could not re-apply display profile: {e}")
            return False

    # ========================================================== watcher
    def watch(self, stop: threading.Event):
        """Follow Mutter's MonitorsChanged signal via `gdbus monitor` (no polling)."""
        gdbus = shutil.which("gdbus")
        last_sig = None
        while not stop.is_set():
            if not gdbus or Gio is None:
                stop.wait(30)
                self._poll_change()
                continue
            try:
                proc = subprocess.Popen([gdbus, "monitor", "--session", "--dest", BUS, "--object-path", PATH],
                                        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
            except OSError:
                stop.wait(30)
                continue
            try:
                for line in proc.stdout:
                    if stop.is_set():
                        break
                    if "MonitorsChanged" in line:
                        time.sleep(1.5)  # let mutter settle
                        self._on_change()
            finally:
                proc.kill()
            if not stop.is_set():
                # Mutter not running yet (boot, logged out) — detect via sysfs meanwhile
                sig = self._drm_signature()
                if sig != last_sig:
                    last_sig = sig
                    self._on_change()
                stop.wait(10)

    @staticmethod
    def _drm_signature():
        try:
            return tuple((p.parent.name, p.read_text().strip()) for p in sorted(Path("/sys/class/drm").glob("card*-*/status")))
        except OSError:
            return None

    def _poll_change(self):
        self._on_change()

    def _on_change(self):
        old = self._cache
        self.invalidate()
        try:
            new = self.state(max_age=0)
        except Exception:
            return
        def sig(s):
            return [(m["connector"], m["key"], (m.get("current_mode") or {}).get("id"), m.get("enabled"),
                     (m.get("logical") or {}).get("x"), (m.get("logical") or {}).get("y")) for m in s["monitors"]] if s else None
        if sig(old) == sig(new):
            return
        self.app.events.info("displays", "Display configuration changed: " + ", ".join(
            f"{m['connector']} ({m['display_name']})" for m in new["monitors"] if m.get("enabled")) or "none")
        self.app.hub.publish("admin", "displays", {"changed": True})
        self.reapply_profile("hot-plug")
        for fn in self._listeners:
            try:
                fn(new)
            except Exception as e:
                log.warning("display listener failed: %s", e)

    def on_change(self, fn):
        self._listeners.append(fn)
