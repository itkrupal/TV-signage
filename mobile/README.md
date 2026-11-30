# KPCC Signage — Android admin app

A native Android app (Kotlin + Jetpack Compose + Material 3) for administering KPCC Signage servers on the
local network. It is **not** a WebView: every screen is built in Compose and talks to the same REST API as
the web admin (`app/static/admin/pages/*.js`). It is a separate project from the web admin.

```
mobile/
  core/   pure-Kotlin/JVM: API client (OkHttp + cookie session + SSE), LAN discovery, schedule math,
          QR payloads, defaults — plus integration tests that run against a real server
  app/    the Android app (Compose UI, secure login profiles, adaptive layouts)
```

## What it does

| Module | Native features |
|---|---|
| **Servers** (start screen) | Subnet scan, manual add (`IP`, `IP:port`, host name), online/offline, version, per-screen playback state, forget |
| **Login profiles** | Named username/password sets, encrypted with an Android Keystore key; pick one at sign-in; the app remembers which profile each server uses and signs back in with it when the session expires |
| Overview | Stat tiles, live CPU/RAM sparklines, per-screen card with a **native follow-mode mirror of the TV** ("now playing", progress, why it plays), recent activity, player controls. Updated live from `/api/admin/events` |
| Live Preview | Screen output (follows the TV item by item) or a playlist preview, "On the TV now", **Switch channel now** (playlist or YouTube link, duration), remote control (previous/next/apply now/identify/reload/restart) |
| Media Library | Filterable grid, detail pane (image/video/audio preview, title/category/tags, delete), **upload with "add to playlist"** (existing or new playlist, created once the first file uploads), **multi-select with range select** (long-press, or Shift+tap and Ctrl+A with a keyboard), bulk delete, bulk add to playlist, rescan, folder browser |
| Playlists | List-detail editor: items (enable, reorder, edit, remove, per-item preview), all 8 item types incl. **queued playlists**, per-item **volume** for video/YouTube (or the playlist default), settings (transition, image duration, shuffle, **video volume**), **screen design** (full / side panel / ticker / L-band, ads, logo, **QR zone or corner**) with a live native preview, **Save** and **Save & apply now** |
| World Clocks | Board list, live native clock preview, cities (search, custom, label, reference city, reorder), all board settings |
| Music | Per-screen background music: library tracks + YouTube links, volume, ducking, shuffle, mini-player corner, now playing |
| Schedule | Decision ladder, on-air + next change per screen, weekly programme guide, presets, time-slot editor with time/date pickers, channel switcher |
| Displays | Signage screens (start/stop/restart/identify, full 4-tab screen configuration, add/delete) and physical displays (layout map, resolution/refresh/orientation/scale/primary, extend/mirror, apply, profile) |
| Settings | General, Audio (sound on/off, volume, output, test chime), Storage, Network & security (incl. player token, backend restart), Backups (create/download/restore/delete, schedule), About |
| System Logs | Filters, search, live tail, load older, download `kpcc.log` |
| Diagnostics | Live tiles, VA-API check, per-player health/decoder capabilities/video stats, host info |

The TV preview is rendered natively from the player manifest (`/api/player/{id}/manifest`): images, muted
videos, YouTube thumbnails, clocks, info and QR slides, side panel, ticker, logo and QR overlay. It is a
faithful preview, not a pixel copy of the Chromium player.

## Adaptive layouts

Layout follows Material window size classes (`material3-window-size-class`) plus `androidx.window` for hinges:

| Window | Navigation | Content |
|---|---|---|
| Compact width (phones, **Galaxy Z Fold folded** ~21:9, flip phones) | Bottom bar + "More" sheet | One pane; detail opens over the list, system back returns |
| Compact height (phone landscape, flip cover screens) | Navigation rail | Two panes where width allows |
| Medium / expanded (**Fold unfolded** ~4:3 portrait and landscape, tablets 4:3 and 16:9) | Navigation rail | List-detail side by side; dashboards in two columns |
| ≥ 1200 dp wide | Permanent drawer with sections | As above |
| Book posture (half-open foldable with a vertical hinge) | — | List and detail are split exactly at the hinge |

**Fold/unfold keeps state.** The activity declares `configChanges` for size/orientation/layout, so it is
never recreated; Compose just re-lays out. Selections, unsaved playlist/clock/music edits and running
uploads live above the list-detail layout (in the session, or in a `ViewModel`), so folding mid-edit or
mid-upload loses nothing.

## How discovery works

1. The app reads the IPv4 address and prefix of the phone's Wi-Fi/Ethernet networks (`ConnectivityManager`
   → `LinkProperties`). Networks larger than /22 are narrowed to the phone's own /24.
2. Every host address is probed on the admin port (default **8080**; the scan card accepts several,
   e.g. `8080, 8099`), 96 at a time, nearest addresses first, with a 450 ms connect timeout. A /24 takes about
   2 seconds. Saved servers are always included.
3. Each answer is confirmed with the unauthenticated identity endpoint **`GET /api/discover`**:

   ```json
   {"service": "kpcc-signage", "name": "KPCC Signage", "version": "1.0.0", "port": 8080, "time": …,
    "screens": [{"id": 1, "name": "Reception TV", "enabled": true, "playback": "playing"}]}
   ```

   Only `service == "kpcc-signage"` counts as a hit. `/api/health` now also carries `"service": "kpcc-signage"`.
4. **Older servers** without `/api/discover` answer 404 with the HTTP header `Server: KPCC-Signage`. The app
   then confirms through `/api/health` and reads the public system name from `/api/auth/me`; screen status
   appears after signing in.
5. A server that refuses the phone's network (`403` and `Server: KPCC-Signage`) is listed with a hint to
   add the network under Settings → Network & security → Allowed client networks.

If the scan finds nothing (guest Wi-Fi with client isolation, VPN, emulator), use **Add by address**.

## Connecting with a USB cable (no Wi-Fi)

The phone or tablet can reach the signage PC over its USB cable in two ways. The server list shows which
link each entry uses: **Wi-Fi**, **USB cable** or **USB tethering**. The app also explains both options under
*Connect with a USB cable instead* on the start screen.

**1. USB cable with `adb reverse` (recommended).** It works with Wi-Fi off and needs no network settings.

* Phone: Settings → About phone → tap *Build number* 7 times → Developer options → **USB debugging** on.
* Signage PC, once (as the desktop user, from the repo):

  ```bash
  scripts/usb-connect.sh install
  ```

  ```bash
  sudo scripts/usb-connect.sh install-udev
  ```

  The first command installs a systemd **user** service that watches for authorised Android devices and runs
  `adb reverse tcp:8080 tcp:8080` for each one (port: `KPCC_PORT`). The second (sudo) adds a udev rule so the
  desktop user may talk to any Android device's adb interface. It needs `adb`: either `sudo apt install adb`
  or the SDK's `~/Android/Sdk/platform-tools/adb`.
* Plug in and tap **Allow** on the phone's USB debugging prompt (tick *Always allow from this computer*).
* In the app: **Scan**, or *Connect with a USB cable instead* → **Check USB cable**. The server shows up as
  `127.0.0.1:8080 · Connected via USB cable`.

`scripts/usb-connect.sh status` lists devices and their reverse ports; `uninstall` removes the service. The
server sees these requests as coming from `127.0.0.1`, which is always allowed.

**2. USB tethering.** Plug in, then on the phone: Settings → Network → Hotspot & tethering → **USB tethering**.
The PC gets an address on the phone's tether network (often `192.168.42.x`). The app scans that interface
(`rndis0`/`usb0`/`ncm0`) along with Wi-Fi and labels the server *USB tethering*. The PC's tether network must be
in *Allowed client networks*; the private ranges are allowed by default. On the PC, NetworkManager may prefer
the phone's link for internet traffic, so method 1 is the cleaner choice for a signage PC.

## Security notes

* Profiles are AES-256-GCM encrypted with a non-exportable key in the Android Keystore (hardware-backed
  where available) and excluded from cloud backup and device transfer.
* The session cookie is kept in memory only. Writes send `Origin: http://host:port`, matching the server's
  cross-origin check.
* Cleartext HTTP is allowed because LAN server addresses are not known in advance
  (`res/xml/network_security_config.xml`).
* The app targets SDK 35. If you raise it to 36+, add Android's local-network permission (the platform
  will start gating LAN access behind it).

## Building

Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35). Nothing system-wide is needed:

```bash
# one-time, user-local install (what was done on the signage PC — no sudo)
mkdir -p ~/.local/opt ~/Android/Sdk/cmdline-tools
# JDK 17 (Temurin) → ~/.local/opt/jdk ; Android command-line tools → ~/Android/Sdk/cmdline-tools/latest
yes | ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```

Then, from `mobile/`:

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
```

```bash
JAVA_HOME=~/.local/opt/jdk ./gradlew :app:assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. `./gradlew :app:assembleRelease` gives a minified
release APK (signed with the debug key so it installs directly; use your own key for distribution).

GitHub Actions (`.github/workflows/android.yml`) builds the debug APK and runs the offline tests on every
push that touches `mobile/`. Download the APK from the run's artifacts.

## Installing

* **USB:** enable Developer options → USB debugging, then
  `~/Android/Sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk`
* **Without a cable:** copy the APK to the phone (or download the CI artifact) and open it; allow
  "Install unknown apps" for the file manager or browser when asked.

The phone must be on the same network as the signage PC, and that network must be in the server's
*Allowed client networks* (private ranges are allowed by default).

## Tests

```bash
# offline unit tests (discovery maths, schedule rules, QR payloads, JSON helpers)
./gradlew :core:test

# every admin call against a real server (creates and removes "mobile-test …" items)
./gradlew :core:test -Dkpcc.url=http://127.0.0.1:8099 -Dkpcc.pass=YOUR_DEV_PASSWORD

# + a real scan of this machine's LAN on port 8080
./gradlew :core:test -Dkpcc.url=… -Dkpcc.pass=… -Dkpcc.scan=1

# render every module with live data at 9 window sizes (phone, Fold folded/unfolded/book posture,
# 4:3 and 16:9 tablets, phone landscape, flip cover) → app/build/outputs/roborazzi/<device>/*.png
./gradlew :app:testDebugUnitTest -Dkpcc.url=http://127.0.0.1:8099 -Dkpcc.pass=YOUR_DEV_PASSWORD
```

Use the dev server for the write tests, not the live install:
`KPCC_BASE=/tmp/kpcc-dev KPCC_PLAYER_MODE=direct KPCC_NO_AUTOSTART=1 python3 -m kpcc serve --port 8099` (from `app/`).
