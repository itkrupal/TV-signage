# KPCC Signage

KPCC Signage is a local digital signage system for reception TVs. It runs entirely on one Ubuntu PC and needs no cloud services.

- **Signage player.** Chromium runs in kiosk mode on the physical display you choose. It plays images, videos up to 4K,
  world clocks, split screens and information screens, with smooth transitions. It recovers from failures on its own.
- **Admin panel.** A local web app at `http://<pc>:8080/admin/`. It covers the overview, live preview, displays, media
  library, playlists (drag and drop), world clocks, scheduling, settings, logs and diagnostics.
- **Backend.** Python standard library + SQLite, with no pip packages. It is managed by systemd and starts automatically
  after boot.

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
