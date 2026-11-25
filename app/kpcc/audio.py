"""Audio output: route the signage sound to the HDMI port of the display the player runs on.

Intel HDA exposes one ALSA PCM per HDMI/DP pipe; PipeWire offers one card profile per PCM
(output:hdmi-stereo = PCM 3, -extra1 = PCM 7, -extra2 = PCM 8, -extra3 = PCM 9). Each PCM carries the
ELD of the sink plugged into it, and the ELD monitor name matches the EDID of the DRM connector,
which is how a profile is tied to a connector such as HDMI-1."""
from __future__ import annotations

import json
import math
import os
import re
import shutil
import struct
import subprocess
import tempfile
import threading
import time
import wave
from pathlib import Path

HDMI_PCM = {"output:hdmi-stereo": 3, "output:hdmi-stereo-extra1": 7, "output:hdmi-stereo-extra2": 8,
            "output:hdmi-stereo-extra3": 9}


def _run(args, timeout=10):
    return subprocess.run(args, capture_output=True, text=True, timeout=timeout)


def _edid_name(edid: bytes) -> str:
    for i in range(54, 126, 18):
        d = edid[i:i + 18]
        if len(d) == 18 and d[:3] == b"\0\0\0" and d[3] == 0xFC:
            return d[5:18].split(b"\n")[0].decode(errors="ignore").strip()
    return ""


def drm_connectors() -> dict[str, str]:
    """connector name (HDMI-1, DP-2 ...) -> EDID monitor name, for connected outputs."""
    out = {}
    for c in Path("/sys/class/drm").glob("card*-*"):
        try:
            if (c / "status").read_text().strip() != "connected":
                continue
            name = _edid_name((c / "edid").read_bytes())
        except OSError:
            continue
        conn = re.sub(r"^card\d+-", "", c.name).replace("HDMI-A-", "HDMI-")
        out[conn] = name
    return out


def pcm_eld_names() -> dict[int, str]:
    """ALSA PCM device -> monitor name from its ELD (Intel HDA, card 0)."""
    names = {}
    if not shutil.which("amixer"):
        return names
    try:
        txt = _run(["amixer", "-c0", "contents"]).stdout
    except Exception:
        return names
    for m in re.finditer(r"name='ELD',device=(\d+)\n.*?\n\s*: values=([0-9a-fx,]*)", txt):
        dev, vals = int(m.group(1)), m.group(2)
        if not vals:
            continue
        b = bytes(int(x, 16) for x in vals.split(",") if x)
        if len(b) < 20:
            continue
        mnl = b[4] & 0x1F
        names[dev] = b[20:20 + mnl].decode(errors="ignore").strip()
    return names


class AudioService:
    def __init__(self, app):
        self.app = app
        self._lock = threading.Lock()
        self.last_error = None

    # ------------------------------------------------------------ discovery
    def _pw_cards(self) -> list[dict]:
        if not shutil.which("pw-dump"):
            return []
        try:
            data = json.loads(_run(["pw-dump"], timeout=10).stdout or "[]")
        except Exception:
            return []
        cards = []
        for o in data:
            info = o.get("info") or {}
            props = info.get("props") or {}
            if props.get("media.class") != "Audio/Device":
                continue
            params = info.get("params") or {}
            active = (params.get("Profile") or [{}])[0]
            cards.append({"id": o.get("id"), "name": props.get("device.name"),
                          "description": props.get("device.description") or props.get("device.nick"),
                          "profiles": params.get("EnumProfile") or [], "active": active.get("name")})
        return cards

    def outputs(self) -> dict:
        """Everything the admin needs to pick an output."""
        conns = drm_connectors()
        elds = pcm_eld_names()
        by_name = {}
        for conn, nm in conns.items():
            if nm:
                by_name.setdefault(nm, []).append(conn)
        outs = []
        for card in self._pw_cards():
            for p in card["profiles"]:
                name = p.get("name") or ""
                if not name.startswith("output:") or "+input" in name or "surround" in name:
                    continue
                pcm = HDMI_PCM.get(name)
                monitor = elds.get(pcm) if pcm is not None else None
                connectors = by_name.get(monitor or "", [])
                outs.append({"card": card["id"], "card_name": card["name"], "profile": name, "index": p.get("index"),
                             "description": p.get("description"), "available": p.get("available") != "no",
                             "active": (card["active"] or "").split("+")[0] == name, "hdmi": pcm is not None, "monitor": monitor,
                             "connectors": connectors})
        s = self.settings()
        return {"outputs": outs, "mode": s["mode"], "profile": s["profile"], "follow_connector": self.signage_connector(),
                "available": bool(outs), "last_error": self.last_error}

    def settings(self) -> dict:
        s = self.app.db.get_setting("audio_output") or {}
        return {"mode": s.get("mode", "follow"), "profile": s.get("profile")}

    def signage_connector(self) -> str | None:
        try:
            t = self.app.displays.resolve_target(self.app.content.screen(1))
            return t.get("connector") if t.get("ok") else None
        except Exception:
            return None

    def wanted(self, outs: list[dict]) -> dict | None:
        s = self.settings()
        if s["mode"] == "manual":
            return next((o for o in outs if o["profile"] == s["profile"] and o["available"]), None)
        if s["mode"] == "off":
            return None
        conn = self.signage_connector()
        return next((o for o in outs if conn and conn in o["connectors"] and o["available"]), None)

    # --------------------------------------------------------------- apply
    def ensure(self, reason: str = "check") -> dict | None:
        """Switch the card profile to the wanted output if it is not active yet. Cheap when nothing changes."""
        with self._lock:
            try:
                outs = self.outputs()["outputs"]
            except Exception as e:
                self.last_error = str(e)
                return None
            w = self.wanted(outs)
            if not w or w["active"]:
                return w
            r = _run(["wpctl", "set-profile", str(w["card"]), str(w["index"])])
            if r.returncode:
                self.last_error = (r.stderr or "wpctl failed").strip()
                self.app.events.warning("audio", f"Could not switch sound to {w['description']}: {self.last_error}")
                return None
            time.sleep(0.8)
            _run(["wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "0"])
            self.last_error = None
            where = f" ({', '.join(w['connectors'])})" if w["connectors"] else ""
            self.app.events.info("audio", f"Sound output set to {w['description']}{where} — {reason}")
            return w

    def set_mode(self, mode: str, profile: str | None) -> dict:
        if mode not in ("follow", "manual", "off"):
            raise ValueError("Unknown audio mode")
        self.app.db.set_setting("audio_output", {"mode": mode, "profile": profile if mode == "manual" else None})
        self.ensure("admin change")
        return self.outputs()

    def volume(self) -> dict:
        try:
            out = _run(["wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@"]).stdout
        except Exception:
            return {"volume": None, "muted": None}
        m = re.search(r"Volume:\s*([\d.]+)", out)
        return {"volume": float(m.group(1)) if m else None, "muted": "MUTED" in out}

    def set_volume(self, v: float) -> dict:
        v = max(0.0, min(1.0, float(v)))
        _run(["wpctl", "set-volume", "@DEFAULT_AUDIO_SINK@", f"{v:.2f}"])
        _run(["wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "0"])
        return self.volume()

    def test_tone(self) -> None:
        """Plays a short two-note chime on the current output (lets the admin hear which screen it is)."""
        player = shutil.which("pw-play") or shutil.which("paplay") or shutil.which("aplay")
        if not player:
            raise RuntimeError("No audio player (pw-play) found")
        rate = 48000
        f = tempfile.NamedTemporaryFile(suffix=".wav", delete=False)
        with wave.open(f, "wb") as w:
            w.setnchannels(2); w.setsampwidth(2); w.setframerate(rate)
            frames = bytearray()
            for freq, dur in ((660, 0.35), (880, 0.55)):
                n = int(rate * dur)
                for i in range(n):
                    env = min(1, i / 800) * min(1, (n - i) / 4000)
                    v = int(9000 * env * math.sin(2 * math.pi * freq * i / rate))
                    frames += struct.pack("<hh", v, v)
            w.writeframes(bytes(frames))
        f.close()
        threading.Thread(target=lambda: (_run([player, f.name], timeout=15), Path(f.name).unlink(missing_ok=True)),
                         daemon=True).start()

    def run(self, stop: threading.Event):
        if os.environ.get("KPCC_NO_AUTOSTART"):  # development copy: never touch the PC's real sound routing
            return
        stop.wait(8)
        while not stop.is_set():
            try:
                self.ensure("automatic")
            except Exception:
                pass
            stop.wait(30)
