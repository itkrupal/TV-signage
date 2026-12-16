#!/usr/bin/env bash
# KPCC Signage installer for Ubuntu Desktop LTS.
#
#   sudo bash install.sh [--user NAME] [--no-autologin] [--browser chromium|chrome|none]
#                        [--port 8080] [--offline]
#
# Idempotent: re-running upgrades the application and keeps all data.
set -euo pipefail

BASE=/opt/kpcc-signage
SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KIOSK_USER="${SUDO_USER:-}"
AUTOLOGIN=1
BROWSER=chromium
PORT=""
OFFLINE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --user) KIOSK_USER="$2"; shift 2 ;;
    --no-autologin) AUTOLOGIN=0; shift ;;
    --browser) BROWSER="$2"; shift 2 ;;
    --port) PORT="$2"; shift 2 ;;
    --offline) OFFLINE=1; shift ;;
    -h|--help) sed -n '2,8p' "$0"; exit 0 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done

c_ok() { printf '\033[1;32m✔\033[0m %s\n' "$*"; }
c_info() { printf '\033[1;34m•\033[0m %s\n' "$*"; }
c_warn() { printf '\033[1;33m!\033[0m %s\n' "$*"; }
die() { printf '\033[1;31m✘ %s\033[0m\n' "$*" >&2; exit 1; }

[[ $EUID -eq 0 ]] || die "Run with sudo: sudo bash install.sh"
[[ -n "$KIOSK_USER" && "$KIOSK_USER" != root ]] || die "Run via sudo from the desktop user account, or pass --user NAME (not root)"
id "$KIOSK_USER" >/dev/null 2>&1 || die "User '$KIOSK_USER' does not exist"
KIOSK_UID=$(id -u "$KIOSK_USER")
KIOSK_HOME=$(getent passwd "$KIOSK_USER" | cut -d: -f6)
[[ -f "$SRC/app/kpcc/__init__.py" ]] || die "Run install.sh from the KPCC Signage source folder"
. /etc/os-release
[[ "${ID:-}" == ubuntu ]] || c_warn "This installer targets Ubuntu; detected ${PRETTY_NAME:-unknown}. Continuing."

mkdir -p "$BASE/logs"
exec > >(tee -a "$BASE/logs/install.log") 2>&1
echo "=== KPCC Signage install $(date -Is) — user $KIOSK_USER ==="

# ---------------------------------------------------------------- packages
PKGS=(python3 python3-gi gir1.2-glib-2.0 libglib2.0-bin python3-pil ffmpeg vainfo intel-gpu-tools
      fonts-noto-color-emoji fonts-lato x11-xserver-utils pciutils)
if [[ $OFFLINE -eq 0 ]]; then
  c_info "Installing Ubuntu packages (this can take a few minutes)…"
  apt-get update -qq || c_warn "apt-get update failed — continuing with cached package lists"
  DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "${PKGS[@]}"
  # Intel VA-API driver: the non-free build adds HEVC/encoders; fall back to the free one.
  if ! DEBIAN_FRONTEND=noninteractive apt-get install -y -qq intel-media-va-driver-non-free 2>/dev/null; then
    c_warn "intel-media-va-driver-non-free unavailable (enable the 'multiverse' component); installing intel-media-va-driver"
    DEBIAN_FRONTEND=noninteractive apt-get install -y -qq intel-media-va-driver || c_warn "No Intel VA-API driver installed"
  fi
  case "$BROWSER" in
    chromium)
      if ! command -v google-chrome-stable >/dev/null && ! snap list chromium >/dev/null 2>&1; then
        c_info "Installing Chromium (snap)…"
        snap install chromium
      fi ;;
    chrome)
      if ! command -v google-chrome-stable >/dev/null; then
        c_info "Installing Google Chrome (.deb)…"
        tmp=$(mktemp -d); wget -q -O "$tmp/chrome.deb" https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb
        DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "$tmp/chrome.deb"; rm -rf "$tmp"
      fi ;;
    none) c_warn "Skipping browser installation (--browser none)" ;;
    *) die "Unknown --browser '$BROWSER'" ;;
  esac
  # Snap refreshes restart Chromium: keep them in a quiet window.
  snap set system refresh.timer=sun,03:00-05:00 2>/dev/null || true
  # Capture-card playlist items: the Chromium snap may only open cameras and audio inputs with these plugs.
  if snap list chromium >/dev/null 2>&1; then
    snap connect chromium:camera 2>/dev/null || c_warn "Could not allow Chromium to use capture cards (snap connect chromium:camera)"
    snap connect chromium:audio-record 2>/dev/null || true
  fi
else
  c_warn "--offline: skipping package installation. Required: ${PKGS[*]} and chromium"
fi
c_ok "Packages ready"

# ---------------------------------------------------------- application files
c_info "Installing application to $BASE/app"
for d in app config database media/images media/videos media/banners media/backgrounds thumbnails playlists logs backups cache; do
  mkdir -p "$BASE/$d"
done
if [[ -d "$BASE/app/kpcc" ]]; then
  stamp=$(date +%Y%m%d-%H%M%S)
  tar -C "$BASE" -czf "$BASE/backups/app-before-install-$stamp.tar.gz" app 2>/dev/null || true
fi
rm -rf "$BASE/app.new" && mkdir -p "$BASE/app.new"
cp -a "$SRC/app/kpcc" "$SRC/app/static" "$BASE/app.new/"
cp -a "$SRC/deploy" "$SRC/scripts" "$SRC/docs" "$BASE/app.new/" 2>/dev/null || true
cp -a "$SRC/install.sh" "$SRC/update.sh" "$SRC/uninstall.sh" "$SRC/README.md" "$BASE/app.new/" 2>/dev/null || true
find "$BASE/app.new" -name '__pycache__' -prune -exec rm -rf {} +
rm -rf "$BASE/app.old"; [[ -d "$BASE/app" ]] && mv "$BASE/app" "$BASE/app.old"
mv "$BASE/app.new" "$BASE/app" && rm -rf "$BASE/app.old"
if [[ -n "$PORT" ]]; then
  python3 - "$BASE/config/kpcc.json" "$PORT" <<'EOF'
import json, sys, os
p, port = sys.argv[1], int(sys.argv[2])
d = json.load(open(p)) if os.path.exists(p) else {}
d["port"] = port
json.dump(d, open(p, "w"), indent=2)
EOF
fi
chown -R "$KIOSK_USER:$KIOSK_USER" "$BASE"
chmod 750 "$BASE" "$BASE/config" "$BASE/database" "$BASE/backups"
c_ok "Application installed"

# ------------------------------------------------------------- permissions
usermod -aG video,render "$KIOSK_USER" 2>/dev/null || usermod -aG video "$KIOSK_USER"
c_ok "$KIOSK_USER is in the video/render groups (GPU access for hardware decoding)"

# -------------------------------------------------------------- CLI wrapper
install -m 755 "$SRC/deploy/bin/kpcc-signage" /usr/local/bin/kpcc-signage
c_ok "Command line tool: kpcc-signage"

# --------------------------------------------------------- systemd user units
install -m 644 "$SRC/deploy/systemd/kpcc-signage.service" /etc/systemd/user/kpcc-signage.service
install -m 644 "$SRC/deploy/systemd/kpcc-signage-player@.service" /etc/systemd/user/kpcc-signage-player@.service
UDIR="$KIOSK_HOME/.config/systemd/user"
sudo -u "$KIOSK_USER" mkdir -p "$UDIR/default.target.wants" "$UDIR/graphical-session.target.wants"
sudo -u "$KIOSK_USER" ln -sf /etc/systemd/user/kpcc-signage.service "$UDIR/default.target.wants/kpcc-signage.service"
sudo -u "$KIOSK_USER" ln -sf /etc/systemd/user/kpcc-signage-player@.service "$UDIR/graphical-session.target.wants/kpcc-signage-player@1.service"
loginctl enable-linger "$KIOSK_USER"   # backend runs from boot, even before the desktop logs in
c_ok "systemd user services enabled (backend at boot, player with the desktop session)"

# ------------------------------------------------------------ auto-login
GDM=/etc/gdm3/custom.conf
if [[ $AUTOLOGIN -eq 1 && -f $GDM ]]; then
  [[ -f "$GDM.kpcc-orig" ]] || cp "$GDM" "$GDM.kpcc-orig"
  python3 - "$GDM" "$KIOSK_USER" <<'EOF'
import re, sys
p, user = sys.argv[1], sys.argv[2]
s = open(p).read()
if "[daemon]" not in s:
    s = "[daemon]\n" + s
def setkey(s, k, v):
    if re.search(rf"^\s*#?\s*{k}\s*=.*$", s, re.M):
        return re.sub(rf"^\s*#?\s*{k}\s*=.*$", f"{k}={v}", s, count=1, flags=re.M)
    return s.replace("[daemon]", f"[daemon]\n{k}={v}", 1)
s = setkey(s, "AutomaticLoginEnable", "True")
s = setkey(s, "AutomaticLogin", user)
# also sign back in automatically if someone signs out (GDM's AutomaticLogin only acts at boot)
s = setkey(s, "TimedLoginEnable", "true")
s = setkey(s, "TimedLogin", user)
s = setkey(s, "TimedLoginDelay", "10")
open(p, "w").write(s)
EOF
  c_ok "Automatic desktop login enabled for $KIOSK_USER, also 10 s after a sign-out (original saved as $GDM.kpcc-orig)"
elif [[ $AUTOLOGIN -eq 1 ]]; then
  c_warn "GDM not found — configure automatic login for $KIOSK_USER manually"
fi

# Crash-report dialogs must never cover the signage.
if [[ -f /etc/default/apport ]]; then sed -i 's/^enabled=1/enabled=0/' /etc/default/apport; fi
systemctl disable --now apport.service >/dev/null 2>&1 || true

# ------------------------------------------------------- unattended boot
# After a power cut: short GRUB menu, automatic disk repair, hardware watchdog (see scripts/harden-boot.sh).
bash "$SRC/scripts/harden-boot.sh" || echo "warning: boot hardening failed (run scripts/harden-boot.sh later)"

# --------------------------------------------------------------- start
c_info "Starting services…"
if [[ -S /run/user/$KIOSK_UID/bus ]]; then
  as_user() { sudo -u "$KIOSK_USER" XDG_RUNTIME_DIR=/run/user/$KIOSK_UID DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$KIOSK_UID/bus "$@"; }
  as_user systemctl --user daemon-reload
  as_user systemctl --user restart kpcc-signage.service
  for i in $(seq 1 30); do
    [[ -f "$BASE/config/initial-admin-password.txt" || -s "$BASE/database/kpcc.db" ]] && break; sleep 1
  done
  if as_user systemctl --user is-active graphical-session.target >/dev/null 2>&1; then
    as_user systemctl --user restart kpcc-signage-player@1.service || true
  else
    c_info "The player starts automatically when $KIOSK_USER's desktop session starts."
  fi
else
  c_info "User manager not running yet — services start at next boot/login."
fi

PORT_NOW=$(python3 -c "import json;print(json.load(open('$BASE/config/kpcc.json')).get('port',8080))" 2>/dev/null || echo 8080)
IP=$(hostname -I 2>/dev/null | awk '{print $1}')
echo
c_ok "KPCC Signage installed."
echo "   Admin panel (this PC):   http://localhost:${PORT_NOW}/admin/"
[[ -n "$IP" ]] && echo "   Admin panel (LAN):       http://${IP}:${PORT_NOW}/admin/"
if [[ -f "$BASE/config/initial-admin-password.txt" ]]; then
  echo; sed 's/^/   /' "$BASE/config/initial-admin-password.txt"
fi
echo
echo "   Self-test:  kpcc-signage check"
echo "   Logs:       journalctl --user -u kpcc-signage -u 'kpcc-signage-player@*' -f   (as $KIOSK_USER)"
echo "   A reboot is recommended so group membership and auto-login take effect."
