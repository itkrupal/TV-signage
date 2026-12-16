"""YouTube channel helpers: resolve @handles to channel ids and list a channel's live streams.

Reads YouTube's public channel pages (no API key). Used only when an administrator adds or searches a link,
never during playback, so the TV keeps working offline from YouTube's page format.
"""
from __future__ import annotations

import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request

from .web import HTTPError

UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Safari/537.36"
_IDS: dict[str, str] = {}
_LIVES: dict[str, tuple[float, dict]] = {}


def _get(url: str, what: str, timeout=10) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "en"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.read(6_000_000).decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        if e.code == 404:
            raise HTTPError(400, f"YouTube has no channel called {what}")
        raise HTTPError(502, f"YouTube did not answer for {what} (HTTP {e.code}). Try again in a minute.")
    except Exception:
        raise HTTPError(502, f"Could not reach YouTube to look up {what}. Check the signage PC's internet connection.")


def channel_path(text: str) -> str:
    """'@cnbcbajar', 'cnbcbajar', a youtube.com channel URL or a UC… id -> the channel's page path."""
    t = str(text or "").strip()
    if not t:
        raise HTTPError(400, "Type a YouTube channel handle, e.g. @cnbcbajar")
    if re.fullmatch(r"UC[\w-]{22}", t):
        return "channel/" + t
    if "youtube.com" in t or "youtu.be" in t:
        u = urllib.parse.urlsplit(t if "://" in t else "https://" + t)
        parts = [p for p in u.path.split("/") if p]
        if parts and parts[0].startswith("@"):
            return parts[0]
        if len(parts) >= 2 and parts[0] in ("channel", "c", "user"):
            return "/".join(parts[:2])
        raise HTTPError(400, "Paste a channel link (youtube.com/@name) or type its handle")
    t = t.lstrip("@").replace(" ", "")
    if not re.fullmatch(r"[\w.\-]{2,100}", t):
        raise HTTPError(400, "That is not a valid YouTube handle")
    return "@" + t


def _initial_data(html: str) -> dict:
    m = re.search(r"var ytInitialData = (\{.*?\});</script>", html, re.S)
    try:
        return json.loads(m.group(1)) if m else {}
    except ValueError:
        return {}


def resolve_channel(path: str) -> str:
    """Channel page path -> 'UC…' id."""
    if path.startswith("channel/"):
        return path.split("/", 1)[1]
    key = path.lower()
    if key not in _IDS:
        html = _get("https://www.youtube.com/" + urllib.parse.quote(path, safe="@/"), path)
        m = (re.search(r'<link rel="canonical" href="https://www\.youtube\.com/channel/(UC[\w-]{22})"', html)
             or re.search(r'"externalId":"(UC[\w-]{22})"', html) or re.search(r'"channelId":"(UC[\w-]{22})"', html))
        if not m:
            raise HTTPError(400, f"Could not find the YouTube channel {path}")
        _IDS[key] = m.group(1)
    return _IDS[key]


def _walk(o, key, out):
    if isinstance(o, dict):
        if key in o:
            out.append(o[key])
        for v in o.values():
            _walk(v, key, out)
    elif isinstance(o, list):
        for v in o:
            _walk(v, key, out)
    return out


def _embeddable(video_id: str) -> bool | None:
    """oEmbed answers 401 for videos whose owner disabled playback on other sites."""
    try:
        urllib.request.urlopen(urllib.request.Request(
            "https://www.youtube.com/oembed?format=json&url=" + urllib.parse.quote(f"https://www.youtube.com/watch?v={video_id}"),
            headers={"User-Agent": UA}), timeout=6).close()
        return True
    except urllib.error.HTTPError as e:
        return False if e.code in (401, 403) else None
    except Exception:
        return None


def live_streams(text: str) -> dict:
    """The channel's streams that are live right now (and upcoming ones), newest first."""
    path = channel_path(text)
    hit = _LIVES.get(path.lower())
    if hit and time.time() - hit[0] < 60:
        return hit[1]
    html = _get("https://www.youtube.com/" + urllib.parse.quote(path, safe="@/") + "/streams", path)
    cid = (re.search(r'<link rel="canonical" href="https://www\.youtube\.com/channel/(UC[\w-]{22})"', html)
           or re.search(r'"externalId":"(UC[\w-]{22})"', html))
    if not cid:
        raise HTTPError(400, f"Could not find the YouTube channel {path}")
    cid = cid.group(1)
    _IDS[path.lower()] = cid
    name = re.search(r'<meta property="og:title" content="([^"]*)"', html)
    handle = re.search(r'"canonicalBaseUrl":"/(@[^"]+)"', html)
    data = _initial_data(html)
    streams, seen = [], set()
    for lk in _walk(data, "lockupViewModel", []):
        vid = lk.get("contentId")
        if not vid or vid in seen or not re.fullmatch(r"[\w-]{11}", vid):
            continue
        seen.add(vid)
        meta = (lk.get("metadata") or {}).get("lockupMetadataViewModel") or {}
        title = ((meta.get("title") or {}).get("content") or "").strip()
        rows = re.findall(r'"content": "([^"]{1,80})"', json.dumps(meta.get("metadata") or {}))
        blob = json.dumps(lk)
        live = any("watching" in r for r in rows) or "BADGE_STYLE_LIVE" in blob
        upcoming = any(r.startswith(("Scheduled for", "Premieres")) or "waiting" in r for r in rows)
        if not (live or upcoming):
            continue
        streams.append({"video_id": vid, "title": title, "live": live, "upcoming": upcoming and not live,
                        "info": " · ".join(r for r in rows if r and r != title)[:120],
                        "url": f"https://www.youtube.com/watch?v={vid}",
                        "thumbnail": f"https://i.ytimg.com/vi/{vid}/mqdefault.jpg"})
    for s in streams[:8]:
        if s["live"]:
            s["embeddable"] = _embeddable(s["video_id"])
    res = {"channel_id": cid, "path": path, "name": (name.group(1) if name else path).replace("&amp;", "&"),
           "handle": handle.group(1) if handle else (path if path.startswith("@") else None),
           "auto_url": f"https://www.youtube.com/channel/{cid}/live", "streams": streams}
    _LIVES[path.lower()] = (time.time(), res)
    return res
