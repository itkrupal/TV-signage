# KPCC Signage — Architecture (Phase 1)

This document records the architecture and the technology decisions, along with the reason for each one.
It was written against the real target machine: Intel i5‑6500, HD Graphics 530 (Skylake GT2),
7.1 GiB usable RAM, Ubuntu 26.04 LTS, GNOME on Wayland, two HDMI displays.

---

## 1. Recommended architecture

```
                         ┌──────────────────────────── Ubuntu desktop (auto-login kiosk user) ───────────────────────────┐
                         │                                                                                               │
 LAN browser ──HTTPS?──► │  kpcc-signage.service (systemd --user, Restart=always)                                         │
 (admin, auth)   HTTP    │  ┌──────────────────────────────────────────────────────────────────────────────┐             │
                         │  │ Python backend  (stdlib HTTP server, threaded)                                │             │
                         │  │  • REST API  /api/*            • SSE event streams (admin + player)          │             │
                         │  │  • Static admin SPA /admin     • Static player /player                       │             │
                         │  │  • Media streaming /media/* (HTTP Range)                                     │             │
                         │  │  • Scheduler · Watchdog · Display watcher (Mutter D-Bus) · Metrics · Backups  │             │
                         │  │  • SQLite (WAL) ── /opt/kpcc-signage/database/kpcc.db                         │             │
                         │  └───────────────▲────────────────────────────────▲─────────────────────────────┘             │
                         │                  │ manifest + SSE commands         │ systemctl --user start/stop/restart       │
                         │                  │ heartbeat POST                  ▼                                           │
                         │  kpcc-signage-player@<screen>.service (Restart=always, PartOf=graphical-session)               │
                         │  ┌──────────────────────────────────────────────────────────────────────────────┐             │
                         │  │ kpcc launcher → Chromium --kiosk --ozone-platform=x11 --window-position=X,Y  │──► HDMI TV  │
                         │  │ player page: playback engine, renderers (image/video/clock/split/promo)      │             │
                         │  └──────────────────────────────────────────────────────────────────────────────┘             │
                         └───────────────────────────────────────────────────────────────────────────────────────────────┘
```

* **One backend process** owns state: the database, media files and display control.
* **The player is independent.** It is a static page running in its own Chromium process with its own
  profile. It keeps the last manifest in `localStorage`. If the backend restarts, playback continues,
  and the player reconnects with back-off.
* **The admin panel is a separate SPA.** It only talks to the REST API, so nothing it does touches the
  running player's DOM. Changes reach the player as a new *manifest version*, which the player applies
  **at the next item boundary**, so an edit never cuts a video in half.

## 2. Technology stack — decisions and trade-offs

| Area | Choice | Why / trade-off |
|---|---|---|
| Backend | **Python 3 standard library** (`http.server` threaded, `sqlite3`, `hashlib.scrypt`, `zoneinfo`) + **Pillow** (ships with Ubuntu as `python3-pil`) | No pip or virtualenv, and no network access needed at install. Nothing can break when PyPI wheels lag a new Python (Ubuntu 26.04 ships Python 3.14). FastAPI would give auto-docs and validation, but it adds about 15 transitive packages to a box that must run offline for years. The HTTP layer is small (`kpcc/web.py`) and covers routing, auth, Range streaming and SSE. |
| Push channel | **Server-Sent Events** (`EventSource`) + plain POST | The traffic is mostly one-way (server → player/admin). The browser reconnects automatically with no client code. It is plain HTTP and needs no extra library. WebSocket would add a framing implementation and buys nothing here. |
| Database | **SQLite, WAL mode** | Local, transactional and backed up with the online backup API. Media is **never** stored in the database, only relative paths. |
| Admin UI | **Preact + htm (vendored, 13 KB)**, hand-written CSS design system, ES modules, **no build step** | It is React-compatible (hooks, components), but nothing like Node/npm/Vite has to exist on the signage PC, and it can be patched in place. Tailwind and Framer Motion would need a build pipeline. CSS transitions do the same job here. |
| Player | **Chromium kiosk** (snap `chromium`, or `google-chrome-stable` when installed) | It has the best HTML/CSS rendering for typographic layouts, including the clocks, plus HTML5 video with VA-API. mpv would decode video more efficiently but cannot render the designed layouts. |
| Fonts | Inter, Outfit, Playfair Display, JetBrains Mono (OFL, bundled woff2) + Noto Color Emoji (system) for flags | Works offline and renders the same everywhere. |
| Services | **systemd user units** for the kiosk user, with linger enabled | The player must live inside the graphical session to reach Wayland/XWayland and Mutter's D-Bus API. Running the backend in the same user's manager lets it `systemctl --user restart` the player without root. |

## 3. Physical display detection and positioning

1. **Detection — Mutter D-Bus** (`org.gnome.Mutter.DisplayConfig.GetCurrentState`) through PyGObject.
   This returns the real connectors (`HDMI-1`, `DP-2`…), EDID vendor/product/serial, every mode with its
   refresh rate and supported scales, the current mode, and the *logical monitor* layout (position, scale,
   transform, primary). Browser window size is never used to identify a display.
   Fallbacks: `xrandr` (X11 sessions), then `/sys/class/drm/*/status` + EDID (headless/boot, status only).
2. **Identity.** A signage screen stores its target as `{connector, vendor, product, serial}`. On every
   launch the launcher resolves EDID identity first and connector second, so the TV is still found after
   its cable moves to a different port.
3. **Placement.** GNOME on Wayland does not let a native-Wayland client choose its output. The player
   therefore runs Chromium through **XWayland** (`--ozone-platform=x11`) with
   `--window-position=<logical x>,<logical y> --window-size=<w>,<h> --kiosk`. Mutter, acting as the X11
   window manager, honours the USPosition hint, and kiosk mode fullscreens on the output that contains
   the window.
4. **Hot-plug.** The backend subscribes to Mutter's `MonitorsChanged` signal. When the target disappears
   it relaunches the player on the configured **fallback** (primary, any other display, or wait). When the
   target returns it moves back.
5. **Configuration.** Resolution, refresh rate, scale, orientation, primary and enable/disable are applied
   through `ApplyMonitorsConfig` in *temporary* mode. A *persistent* apply makes GNOME Shell show a
   "Keep changes?" dialog that auto-reverts after 20 s, which is useless for a remote admin. KPCC saves the
   layout as its own profile and re-applies it when the session starts and on hot-plug. "Persist in GNOME"
   remains available for someone standing at the PC.
6. **Mirrored layouts.** If the TV is mirrored with another monitor (the case on this PC today), the
   admin panel shows a warning. Signage needs an *extended* layout to appear on one display only.

## 4. 4K video and hardware acceleration

What the HD Graphics 530 (Gen9, Skylake) supports in hardware, through the `iHD` VA-API driver from `intel-media-va-driver-non-free`:

| Codec | HW decode on HD 530 | Recommendation |
|---|---|---|
| H.264 High, up to 4096×2304 | **Yes** | **Primary format: MP4/H.264 3840×2160 @ 30 fps, ≤ 40 Mbit/s** |
| HEVC Main (8‑bit) | Yes | Fine if the browser enables HEVC |
| HEVC Main10 (10‑bit) | **No** (hybrid only) | Avoid; CPU decode stutters at 4K |
| VP9 | **No** fixed-function decode on Skylake | WebM/VP9 is software-decoded; 1080p is OK, 4K is marginal |
| AV1 | No | Avoid |

Display link limits: **HD 530 HDMI is HDMI 1.4 → 3840×2160 is limited to 30 Hz over HDMI.**
For 4K60 output use the **DisplayPort** output (DP 1.2), or a DP→HDMI 2.0 active adapter.
4K30 output with 4K30 content plays smoothly.

Chromium configuration (generated by the launcher, editable in Settings):
`--enable-features=AcceleratedVideoDecodeLinuxGL,AcceleratedVideoDecodeLinuxZeroCopyGL,VaapiVideoDecoder,VaapiIgnoreDriverChecks`
`--ignore-gpu-blocklist --enable-gpu-rasterization --ozone-platform=x11`, with `LIBVA_DRIVER_NAME=iHD`.

**Enabling a flag does not prove that hardware decode is working.** Verification is built in and documented
in `docs/HARDWARE-VIDEO.md`:
1. `vainfo` must list `VAProfileH264High : VAEntrypointVLD`. The admin panel's *Diagnostics → Hardware
   video* runs this check and parses the output.
2. The player reports `navigator.mediaCapabilities.decodingInfo()` for H.264/HEVC/VP9 at 1080p and 4K.
   `powerEfficient: true` means Chromium chose a hardware decoder.
3. The player reports `getVideoPlaybackQuality()` (decoded and dropped frames) for every video it plays.
4. Manual checks: `chrome://media-internals` (`kVideoDecoderName = VaapiVideoDecoder`, not
   `FFmpegVideoDecoder`/`VpxVideoDecoder`), and `sudo intel_gpu_top` showing load on the **Video** engine.
   CPU usage of the player process is also shown in Diagnostics.

## 5. Player ⇄ backend ⇄ admin communication

| Flow | Mechanism |
|---|---|
| Player gets content | `GET /api/player/{screen}/manifest` → screen settings + resolved playlist + clock boards + `version` hash |
| Backend → player | `GET /api/player/{screen}/events` (SSE): `manifest` (new version), `command` (`reload`, `next`, `previous`, `apply_now`) |
| Player → backend | `POST /api/player/{screen}/heartbeat` every 15 s and on every item change (current item, health, memory, dropped frames, viewport, decoder capabilities) |
| Admin live data | `GET /api/admin/events` (SSE): player heartbeats, metrics every 5 s, new log events, display changes |
| Admin → backend | REST JSON (session cookie, SameSite=Strict, JSON-only mutations, Origin check) |
| Backend → player process | `systemctl --user start/stop/restart kpcc-signage-player@N` (falls back to a managed subprocess in development) |

**Watchdog.** No heartbeat for 90 s (configurable) while the service should be running → restart the player
service and log the event. In the page itself: a video stalled for more than 12 s is skipped, failed media is
skipped, repeated failures show a branded idle screen and retry, and a daily reload (default 04:00) guards
against slow leaks.

**Scheduling.** The backend works out the active playlist for each screen (highest-priority matching
schedule → screen default → global default) every 20 s. It pushes only when the manifest hash changes, and
the player never polls.

## 6. Folder structure

Repository (this folder):

```
install.sh  update.sh  uninstall.sh         one-command deployment (sudo bash install.sh)
app/
  kpcc/                                     Python backend package (python3 -m kpcc …)
    __main__.py  cli: serve | launch-player | reset-password | backup | restore | demo | check
    config.py    paths + kpcc.json bootstrap config
    db.py        schema + migrations (PRAGMA user_version)
    web.py       HTTP server, router, Range files, SSE, security middleware
    auth.py      scrypt hashing, sessions, rate limiting
    events.py    SSE hub + event log
    media.py     import/validate/probe/thumbnail/scan/storage
    playlists.py clocks.py screens.py schedules.py   domain logic + API
    manifest.py  resolves what each screen should play
    displays.py  Mutter D-Bus / xrandr / DRM detection, apply, hot-plug watcher
    player.py    player service control, watchdog, launcher
    system.py    CPU/RAM/temp/GPU metrics, hardware video diagnostics
    backup.py    online SQLite backup, retention, restore
    demo.py      demo content generation
    data/cities.json
    server.py    route table
  static/
    admin/       admin SPA (index.html, app.js, pages/*.js, admin.css)
    player/      signage player (index.html, player.js, player.css)
    shared/      renderers shared by player and admin previews (clock, layouts, themes)
    vendor/      preact+htm
    fonts/
deploy/
  systemd/       kpcc-signage.service, kpcc-signage-player@.service
  bin/           kpcc-signage (CLI wrapper)
scripts/         backup.sh restore.sh make-test-media.sh check-video-accel.sh
docs/            ARCHITECTURE.md HARDWARE-VIDEO.md OPERATIONS.md TESTING.md
tests/           unittest suite (API, scheduling, security, manifest)
```

Runtime layout (created by the installer, all paths configurable):

```
/opt/kpcc-signage/
  app/        code (replaced by update.sh)
  config/     kpcc.json, initial-admin-password.txt (0600)
  database/   kpcc.db (+ WAL)
  media/      images/ videos/ banners/ backgrounds/   ← media root (configurable in admin)
  thumbnails/ generated lazily, safe to delete
  playlists/  human-readable JSON export of every playlist (written on save)
  logs/       kpcc.log (rotating 5 × 5 MB); services also log to journald
  backups/    kpcc-backup-YYYYmmdd-HHMMSS.tar.gz (daily, 14 kept)
  cache/      browser profile, temp uploads
```

## 7. Hardware-specific limitations (honest list)

* **4K60 over HDMI is not possible** from HD 530's native HDMI 1.4 port: the limit is 4K30. Use DisplayPort for 4K60.
* **VP9, HEVC 10‑bit and AV1 are not hardware-decoded** on Skylake. Transcode to H.264 (`scripts/make-test-media.sh`
  includes the ffmpeg command).
* Only one 4K video should be decoded at a time. The player never preloads two 4K videos at once, and split/promo
  layouts place video in a smaller region.
* **Wayland:** native-Wayland Chromium cannot be placed on a specific monitor, so XWayland is used. Scale must be
  1.0 on the signage output for pixel-exact 4K; fractional scaling makes XWayland upscale.
* Chromium uses its **own bundled ICU time-zone data**, not `/usr/share/zoneinfo`. The backend validates zones
  against the OS database, and Diagnostics shows any difference. Both work offline.
* The snap Chromium package refreshes itself. The installer sets the snap refresh window to 03:00–05:00 on Sunday
  so updates land overnight.
* 8 GB RAM: Chromium with one 4K video and the layouts uses about 500–900 MB, and the backend about 40 MB.
  Diagnostics shows both.
