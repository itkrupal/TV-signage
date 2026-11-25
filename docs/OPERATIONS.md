# Operations guide

## Install

```bash
cd "/path/to/kpcc sinage"
sudo bash install.sh                  # default: snap Chromium, auto-login for the invoking user
sudo bash install.sh --browser chrome # use Google Chrome (.deb) instead
sudo bash install.sh --no-autologin --port 8090 --user signage
```

The installer:
- Installs Ubuntu packages: `python3 python3-gi python3-pil ffmpeg vainfo intel-gpu-tools intel-media-va-driver(-non-free) fonts-noto-color-emoji fonts-lato x11-xserver-utils pciutils`, plus `chromium` (snap).
- Copies the application to `/opt/kpcc-signage/app` and creates the data folders.
- Installs the systemd user units, enables *linger* so the backend starts at boot, and enables desktop auto-login in GDM.
- Adds the user to the `video` and `render` groups, disables Apport crash pop-ups, and moves snap refreshes to Sunday 03:00–05:00.

Reboot once afterwards. The PC then boots straight into the signage.

No pip, virtualenv or Node.js is needed. The backend uses only the Python standard library plus Pillow and PyGObject from Ubuntu.

## Services

| Unit (systemd **user** units of the kiosk user) | Role | Starts |
|---|---|---|
| `kpcc-signage.service` | Backend: API, admin, scheduler, watchdog, display watcher, backups | At boot (linger) |
| `kpcc-signage-player@1.service` | Launcher plus Chromium kiosk for screen 1 | With the desktop session |

Both units use `Restart=always`. Run these commands as the kiosk user, or use `kpcc-signage start|stop|restart|status|logs`:

```bash
systemctl --user status kpcc-signage kpcc-signage-player@1
journalctl --user -u kpcc-signage -u 'kpcc-signage-player@*' -f
```

## Recovery layers

1. **In the page.** A failed or corrupt item is skipped and logged, then quarantined for 10 minutes. A video stalled for
   more than 12 s is skipped. If every item fails, the idle screen shows (a clock or your brand) and playback retries
   after 30 s. The page reloads at the next item boundary when the JS heap passes 1.2 GB, and every day at the
   configured *Daily page refresh* time (default 04:00).
2. **Backend watchdog.** If no heartbeat arrives within the watchdog timeout (default 90 s), the backend restarts the
   player unit. An optional *Daily browser restart* is also available.
3. **systemd.** A crashed Chromium, launcher or backend is restarted within 3–5 s.
4. **Displays.** On hot-plug, the player moves to the fallback display and returns when the target reconnects. The
   saved KPCC display profile is re-applied automatically.
5. **Offline.** The player keeps the last manifest in `localStorage`, and the clocks need no network. If the backend
   is unreachable, a small amber dot appears in the corner of the TV and playback continues.

Many TVs disconnect HDMI completely in standby (the kernel reports `disconnected`). KPCC treats that as an unplug: the
player waits, then relaunches when the TV wakes. If you would rather keep the picture alive, turn off the TV's
"HDMI power sync" or standby options.

## Content model (what plays when)

The TV follows three rules; the first one that applies wins:

1. **Switch channel now** (Live Preview or Schedule page): a playlist or a pasted YouTube link goes on air at once,
   for a chosen time or until you switch back. It expires on its own.
2. **Time slots** (Schedule page): repeating weekly slots such as *Lunch, Mon–Fri 12:00–14:00*. Higher priority wins when
   slots overlap. A slot whose start and end are equal runs all day.
3. **Default playlist**: the screen's default (Displays) or the global default (Playlists → Set default). It fills every gap.

**Queues:** add **Another playlist** in a playlist's Content tab to play a whole playlist at that point. A playlist made
only of such items plays them one after another and repeats, e.g. *KPCC* → *Krupal Anand* → *KPCC* … Each part keeps its
own screen design, durations and transitions (one level deep: playlists inside a queued playlist are skipped).

**Image duration:** images without their own duration use the playlist's *Image duration* (Settings tab);
*Use for all images* clears individual durations so every image follows it.

Each playlist has three tabs:
- **Content**: images, videos, YouTube / stream links, world clocks, clock + banner and info screens.
- **Screen design**: the frame shown around the content, like TV channel graphics. Options are *Full screen*,
  *Side panel* (rotating ads, a world clock or text), *Ticker* (scrolling messages and a clock), *L-band* (panel and
  ticker together) and an optional logo overlay. Any single item can be set to *Full screen* to hide the frame while it plays.
- **Settings**: transition, image duration, shuffle.

### YouTube and streams
- Supported links: YouTube videos, Shorts, `youtube.com/live/…` live streams, playlists and `channel/UC…/live`, plus
  direct `.mp4`/`.webm` URLs. `@channel` page links cannot be embedded; use the Share link of the video or stream instead.
- With no duration set, a video plays to its end and a live stream stays on air. Set a duration to rotate.
- YouTube needs internet access. If a link fails (offline, private, embedding disabled) the player skips it, logs it, and
  retries after 10 minutes. Sound follows the item or screen setting; previews in the admin are always muted.
- `.m3u8` (HLS) URLs play only if the installed Chromium supports HLS natively; otherwise the item is skipped with a
  clear log message. This was not verified on this PC.

## Sound

- **Settings → Audio → Play video sound** switches sound on for videos and YouTube slides (each item can still
  override it). It is on by default since this version.
- **Sound output:** *Follow the signage display* (default) sends sound to the HDMI port of the screen the player is on.
  KPCC matches the HDMI audio device to the display connector (via the ELD/EDID name) and re-checks every 30 s, so the
  routing survives reboots and the TV being switched off and on. *Play test sound* plays a chime on the current output.
- **Background music** (admin → Music): one continuous soundtrack per screen, independent of playlists and schedules.
  Library audio files (MP3, M4A, AAC, OGG, WAV, FLAC) and/or YouTube links. It pauses while a video or YouTube slide with
  sound plays and remembers its track and position, so a page reload, update or restart continues where it was.
  A YouTube music track shows a small player in a corner, because YouTube requires its player to stay visible.
- **No crackling:** `~/.config/pipewire/pipewire.conf.d/51-kpcc-signage.conf` and
  `~/.config/wireplumber/wireplumber.conf.d/51-kpcc-hdmi.conf` give the HDMI output larger buffers (2048-frame chunks,
  ~170 ms headroom) and stop it suspending when idle. Check for dropouts with `pw-top` (ERR column of the HDMI sink).

## YouTube without internet

The backend checks every 30 s (15 s while offline) whether YouTube is reachable from this PC. While it is not, the
player skips YouTube slides and YouTube music tracks immediately (logged once, not as errors) and tries them again
as soon as the connection is back. A playlist containing only YouTube slides shows the idle screen with "Waiting for internet".

## Previews

Overview and Live Preview mirror the TV: they show the same item at the same position (videos are seeked to the
TV's position) and change when the TV changes. When the TV player is not running they play the playlist on their own
and say so in the corner badge. The eye button on a playlist item previews exactly that saved item.

## Power cuts and unattended boot

The chain after power returns: **BIOS powers the PC on → GRUB → Ubuntu → GDM auto-login → backend (linger, starts at
boot) → player (starts with the desktop session) → TV shows the playlist**. Everything from Ubuntu onwards is
automatic. Two settings live outside Linux and must be set by hand once:

1. **BIOS (Lenovo ThinkCentre M900):** power on, press **F1** → **Power** → **After Power Loss** → **Power On** → **F10**
   to save. Without this the PC stays off after a power cut until someone presses the button.
2. **TV:** set its power-on behaviour to *Always on* / *Last state* (often under Settings → General → Power), so it does
   not wait in standby when power returns. KPCC waits for the HDMI signal and starts playback when the TV appears.

`sudo bash scripts/harden-boot.sh` (also run by `install.sh`) makes the Linux side robust:
- after an unclean shutdown GRUB shows its menu for 3 s instead of 30 s;
- `fsck.repair=yes` lets the boot-time disk check fix errors itself instead of stopping at a maintenance prompt;
- the hardware watchdog (when the chipset exposes one) reboots the PC if the kernel freezes completely.

After any reboot or power cut, run `bash scripts/boot-check.sh` (no sudo). It reports whether the last shutdown was
clean, the desktop session, auto-login, linger, both KPCC services and how many seconds after boot they started, the
player launch, any watchdog restarts since boot, and the boot-hardening state.

## Network & security

- The admin panel is at `http://<pc-ip>:8080/admin/`. Only private, loopback and link-local client addresses are
  accepted (*Settings → Network & security → Allowed client networks*). `0.0.0.0/0` is refused.
- To restrict access to the PC itself, set the listen address to `127.0.0.1`.
- Passwords use scrypt. Sessions are server-side; the cookie is HttpOnly and `SameSite=Strict`. Mutating requests must
  be JSON with a same-origin `Origin`. Login attempts are throttled to 8 failures per 5 minutes per IP.
- Media is only ever served by database id from inside the media folder. Uploads are checked by magic bytes and by
  Pillow or ffprobe decoding.
- Forgot the password? Run `kpcc-signage reset-password` on the PC.
- If you need HTTPS on the LAN, put a reverse proxy (Caddy or nginx) in front and enable *Secure cookies*.

## Backups

- A daily automatic backup runs at 02:30 and keeps 14 copies. Manual backups are available in *Settings → Backups*
  or with `bash scripts/backup.sh`.
- A backup contains the SQLite database, `kpcc.json` and the playlist JSON exports. Media files are **not** included.
  Use `bash scripts/backup.sh --with-media /media/usb` to copy them as well.
- Restore from *Settings → Backups*, or with `bash scripts/restore.sh <name>`. A safety backup is taken first.

## Update / uninstall

```bash
sudo bash update.sh        # keeps data, migrates the schema, rolls back automatically if the new version fails to start
sudo bash uninstall.sh     # keeps /opt/kpcc-signage data;  --purge deletes everything
```

## Paths

| Path | Contents |
|---|---|
| `/opt/kpcc-signage/app` | Code (replaced on update) |
| `/opt/kpcc-signage/config/kpcc.json` | Bind address, port, allowed networks, media root, player token |
| `/opt/kpcc-signage/database/kpcc.db` | SQLite (WAL) |
| `/opt/kpcc-signage/media/{images,videos,banners,backgrounds}` | Media root (configurable) |
| `/opt/kpcc-signage/thumbnails` | Generated on demand; safe to delete |
| `/opt/kpcc-signage/playlists` | Readable JSON copy of each playlist |
| `/opt/kpcc-signage/logs/kpcc.log` | Rotating log, 5 × 5 MB. Service output also goes to journald |
| `/opt/kpcc-signage/backups` | Backups |
| `~/snap/chromium/common/kpcc-player-N` | Chromium profile for the snap browser (the snap sandbox cannot use `/opt`) |
