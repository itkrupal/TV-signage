# Testing and acceptance

Everything in the "Verified" column was run on the target PC itself (i5‑6500, HD 530, Ubuntu 26.04, GNOME/Wayland)
during development, but **without** root access. That means without Chromium, ffmpeg, vainfo or the installed
systemd units, which `install.sh` provides. Items marked **On site** must be checked after `sudo bash install.sh`, using
the procedure given.

## Automated

```bash
cd app && python3 -m unittest discover -s ../tests -v      # 22 backend tests
```

The suite covers:
- Authentication: wrong and right passwords, HttpOnly/SameSite cookie, scrypt hash.
- Request hardening: Origin check, JSON-only mutations, the public-IP filter, the `0.0.0.0/0` guard.
- Path traversal: static files, the folder browser, the media root and the backup names.
- Upload validation: fake content, wrong extension, script files, a sanitised filename.
- HTTP Range (206) and thumbnails.
- Library scanning: new and missing files.
- Playlist CRUD, duplicate and default, plus wrong media type for an item.
- The manifest skips missing and disabled items, and its version changes after an edit.
- Overnight and weekday schedules.
- SSE pushes the manifest after an edit.
- Heartbeats, backup and restore, screen settings validation.

`tests/browser.py` is a stdlib Marionette client. It drives the Firefox that ships with Ubuntu headlessly, and was used
for the UI checks below.

## Acceptance matrix

| Area | Test | Status | How it was checked / how to check |
|---|---|---|---|
| Display | Detect connected monitors | **Verified** | Mutter D-Bus returned HDMI‑1 "OPS 55" (OnePlus TV)" and HDMI‑2 "LG FHD 21"", with EDID serial, every mode and the mirrored logical layout |
| Display | Hot-plug / monitor disconnected | **Verified** | When the monitors went to standby, the kernel reported every connector `disconnected`. KPCC logged it, resolved "No usable display" and parked the player until a display returned |
| Display | Launch fullscreen on the selected monitor | On site | Switch to *Extended* on Displays → Physical, set the screen target to HDMI‑1, then check that the TV shows the signage and the desk monitor does not. Run *Identify* on the screen card to confirm |
| Display | Apply resolution / refresh / orientation | On site | The code verifies with `ApplyMonitorsConfig` method 0 before applying. It was not run during development so as not to change the developer's live screens |
| Display | 4K output | On site | Requires the 4K TV. Over HDMI 1.4 expect 3840×2160@30 |
| Media | High-resolution images (4K, portrait) | **Verified** | Demo 3840×2160 banners and a 2160×3840 poster rendered in contain/cover with a blurred backdrop, Ken Burns zoom and the split layout |
| Media | Mixed playlist, continuous loop | **Verified** | 75 s endurance run with a 1.5 s cadence through image, corrupt image, clock, promo and image items, around 8 full loops |
| Media | Invalid media skipped | **Verified** | A file corrupted on disk after import was skipped, logged once and quarantined. Uploads of fake or mismatched files are rejected (unit test) |
| Media | 1080p / 4K H.264 video, HEVC | **Verified** | 4K H.264: 600 frames, ≤1 dropped, about 19% CPU (HW). HEVC 4K failed to decode in Chromium and was skipped automatically. | Run `bash scripts/make-test-media.sh`, rescan, add the files to a playlist, then follow docs/HARDWARE-VIDEO.md (Diagnostics shows dropped frames and HW capability) |
| Media | Corrupt video skipped | **Verified** | Rejected at import ("Invalid data found"). | `test-corrupt-video.mp4` from the same script is rejected at import. If it is forced into the folder, it is skipped at playback |
| Memory | No leaks over repeated transitions | **Verified (short)** | During the endurance run, layers stayed ≤ 2 and DOM nodes ≤ 111, with no growth in `<img>` elements across loops. Leave it running for 24 h on site and watch *Diagnostics → Player browser* memory |
| Clock | Multiple time zones, live update, DST | **Verified** | Six cities rendered with correct offsets (India +5:30, US Central −11:30 h on 24 Nov). Uses IANA zones through Intl, so DST is automatic |
| Clock | 12/24 h, date formats, layouts, themes | **Verified** | Through the live preview in the clock editor |
| Clock | Works offline | **Verified by design** | No network calls; fonts and flags are bundled or system-provided |
| Admin | Manage media / folders | **Verified** | Upload, scan, browse, detail and delete through the API; every page rendered without JS errors |
| Admin | Create playlists, configure clocks, target display, preview | **Verified** | Every page loaded in a real browser. A playlist edit during playback was applied at the next item boundary |
| Admin | Restart the player remotely from the LAN | Partly verified | The API and command path were tested. The systemd restart is On site: Overview → *Restart player* from a laptop |
| Reliability | Start after reboot, recover after crash | On site | `sudo reboot`, which should come up straight into the playlist. Then `pkill -f kpcc-player-1` and expect Chromium back within about 5 s. `systemctl --user kill kpcc-signage` brings the backend back within about 3 s |
| Reliability | Settings persist | **Verified** | All state is in SQLite and kpcc.json; restarts were exercised during development |
| Reliability | Works without internet | **Verified by design** | No CDN, fonts or packages are fetched at runtime (YouTube items naturally need internet and are skipped offline) |
| Content | YouTube video / end detection / broken link | **Verified (headless Firefox, dev server)** | A 19 s video played and the player advanced when it ended; an invalid video id was skipped; a 40 s duration cut a long video on time. Not yet watched on the TV's Chromium |
| Content | Screen design (side ads, ticker, logo, L-band, full-screen item) | **Verified (headless Firefox)** | Ads rotated in the side panel, ticker scrolled with clock, a full-screen item collapsed the frame |
| Content | Switch channel now / expiry / quick YouTube link | **Verified (unit tests)** | `test_override_and_all_day_slot` |
| Admin | Live Preview, playlist preview pop-up, mobile layout | **Verified** | Screenshots at 1440×900, 1366×768 and phone width; modals stay inside the viewport above the sidebar and bottom bar |
| Audio | Video sound on the TV (HDMI-1), automatic output routing | **Verified on site** | Chromium's stream went to the TV's HDMI sink; confirmed audible by the user on 24 Nov 2026 |
| Content | YouTube skipped instantly when offline; background music; synced previews; preview by item id | **Verified (dev copy, headless Firefox)** | Offline simulated with `KPCC_NET_TARGETS=127.0.0.1:9`; follow mode matched the TV item and video position |
| Database | Schema v1 → v2 upgrade | **Verified** | Unit test plus the live database on this PC (7 items kept, integrity ok) |

## On-site checklist (about 20 minutes)

1. `sudo bash install.sh`, then `sudo reboot`.
2. The PC logs in automatically and the TV shows the demo playlist.
3. On a laptop, open `http://<pc-ip>:8080/admin/`, sign in with the password from `config/initial-admin-password.txt`
   and set a new one.
4. Displays → Physical: choose **Extended**, apply, then Signage screens → Configure → Target = the TV.
5. `kpcc-signage check` should report all OK.
6. Run `bash /opt/kpcc-signage/app/scripts/check-video-accel.sh`.
7. Run `bash /opt/kpcc-signage/app/scripts/make-test-media.sh`, then Media → Rescan, then add the test videos to a
   playlist and check *Diagnostics*.
8. Pull the TV's HDMI cable for 30 s and plug it back in: the signage returns.
9. `pkill -f kpcc-player-1`: Chromium is back within about 5 s.
10. Reboot again and confirm the configured playlist resumes.
