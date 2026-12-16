# KPCC Signage

KPCC Signage is a local digital signage system for reception TVs. It runs entirely on one Ubuntu PC and needs no cloud services.

- **Signage player.** Chromium runs in kiosk mode on the physical display you choose. It plays images, videos up to 4K,
  world clocks, split screens and information screens, with smooth transitions. It recovers from failures on its own.
- **Admin panel.** A local web app at `http://<pc>:8080/admin/`. It covers the overview, live preview, displays, media
  library, playlists (drag and drop), world clocks, scheduling, settings, logs and diagnostics.
- **Backend.** Python standard library + SQLite, with no pip packages. It is managed by systemd and starts automatically
  after boot.
- **Android app.** A native Kotlin/Compose admin app in [`mobile/`](mobile/README.md). It finds signage servers on the
  network on its own, or connects over a USB cable.

## Screenshots

All screenshots use demo content.

### On the TV

![World clocks with the Heritage analog face](docs/screenshots/tv-heritage-clocks.jpg)

| Cards grid world clock | Banner with a live clock panel |
|---|---|
| ![Global offices clock grid](docs/screenshots/tv-world-offices.jpg) | ![Split layout: banner and clocks](docs/screenshots/tv-split-clock-banner.jpg) |

Seven analog clock faces. Each one can show Roman numerals, 1–12, 12 · 3 · 6 · 9 or no numerals:

![Clock faces: Heritage, Classic, Midnight gold, Bold bars, Soft depth, Minimal, Modern](docs/screenshots/clock-faces.jpg)

### Admin panel

| Overview | Playlists |
|---|---|
| ![Overview](docs/screenshots/admin-overview.jpg) | ![Playlists](docs/screenshots/admin-playlists.jpg) |
| **Media library** | **Weekly schedule** |
| ![Media library](docs/screenshots/admin-media.jpg) | ![Schedule](docs/screenshots/admin-schedule.jpg) |
| **World clocks and the face picker** | **Background music** |
| ![World clocks](docs/screenshots/admin-clock-faces.jpg) | ![Background music](docs/screenshots/admin-music.jpg) |
| **Live preview and "switch channel now"** | **Full-screen banner** |
| ![Live preview](docs/screenshots/admin-live-preview.jpg) | ![Banner slide](docs/screenshots/tv-banner.jpg) |

### Multiple displays

The PC reads every connected monitor (connector, model, resolution) from the operating system. Each signage screen
can run its own playlist on its own HDMI output, and it keeps playing when other monitors are unplugged.

| Detected monitors | One signage screen per display |
|---|---|
| ![Two detected displays](docs/screenshots/admin-displays-detected.jpg) | ![Two signage screens](docs/screenshots/admin-displays-screens.jpg) |

### Android app

A native app, not a web view, covers every module of the admin panel. It can manage several signage PCs:
- **Finding servers:** it scans the network, or you add a server by address or over a USB cable.
- **Signing in:** saved login profiles are kept encrypted with the Android Keystore.
- **Server status:** the server list shows which sites are online and what each screen is doing.

![Server list with three signage servers](docs/screenshots/app-multi-server.jpg)

![Phone: overview, displays, playlists, media](docs/screenshots/app-phone-1.jpg)

![Phone: world clocks, schedule, background music](docs/screenshots/app-phone-2.jpg)

The layout adapts to tablets and to foldables such as the Galaxy Z Fold, folded or unfolded:

![Unfolded foldable: overview](docs/screenshots/app-foldable-overview.jpg)

## Quick start

```bash
sudo bash install.sh
sudo reboot
```

Open the admin panel at `http://<pc-ip>:8080/admin/`. The initial password is printed by the installer and saved in
`/opt/kpcc-signage/config/initial-admin-password.txt`. You will be asked to change it after the first login.

Development run, without installing anything:

```bash
cd app && KPCC_BASE=../runtime KPCC_PLAYER_MODE=direct python3 -m kpcc serve --port 8099
```

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): architecture, technology decisions, display positioning, folder layout, hardware limits
- [docs/HARDWARE-VIDEO.md](docs/HARDWARE-VIDEO.md): 4K/VA-API on HD Graphics 530, with a verification and troubleshooting procedure
- [docs/OPERATIONS.md](docs/OPERATIONS.md): services, recovery layers, security, backups, update and uninstall
- [docs/TESTING.md](docs/TESTING.md): what has been tested and what must be verified on site

## Command line

```
kpcc-signage check | start | stop | restart | status | logs
kpcc-signage reset-password | backup create|list|restore NAME | demo
```

## Third-party components

Bundled in `app/static/vendor/`, used offline: Preact + htm (MIT) for the admin UI, and
[qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) 1.4.4 by Kazuhiko Arase (MIT, see
`qrcode-generator.LICENSE.txt`) for QR codes. Fonts: Inter, Outfit, Playfair Display, JetBrains Mono (SIL OFL).
