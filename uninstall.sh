#!/usr/bin/env bash
# Remove KPCC Signage.
#   sudo bash uninstall.sh            remove the application, keep media/database/config/backups
#   sudo bash uninstall.sh --purge    also delete /opt/kpcc-signage entirely (media included!)
set -euo pipefail
BASE=/opt/kpcc-signage
PURGE=0
[[ "${1:-}" == "--purge" ]] && PURGE=1
[[ $EUID -eq 0 ]] || { echo "Run with sudo" >&2; exit 1; }
OWNER=$(stat -c %U "$BASE" 2>/dev/null || echo "${SUDO_USER:-}")
if [[ -n "$OWNER" ]] && id "$OWNER" >/dev/null 2>&1; then
  UID_=$(id -u "$OWNER")
  HOME_=$(getent passwd "$OWNER" | cut -d: -f6)
  if [[ -S /run/user/$UID_/bus ]]; then
    sudo -u "$OWNER" XDG_RUNTIME_DIR=/run/user/$UID_ systemctl --user stop 'kpcc-signage-player@*.service' kpcc-signage.service 2>/dev/null || true
  fi
  rm -f "$HOME_/.config/systemd/user/default.target.wants/kpcc-signage.service" \
        "$HOME_"/.config/systemd/user/graphical-session.target.wants/kpcc-signage-player@*.service
  rm -rf "$HOME_"/snap/chromium/common/kpcc-player-*
  loginctl disable-linger "$OWNER" 2>/dev/null || true
fi
rm -f /etc/systemd/user/kpcc-signage.service /etc/systemd/user/kpcc-signage-player@.service /usr/local/bin/kpcc-signage
if [[ -f /etc/gdm3/custom.conf.kpcc-orig ]]; then
  mv /etc/gdm3/custom.conf.kpcc-orig /etc/gdm3/custom.conf
  echo "• Restored original GDM login settings (automatic login disabled)"
fi
if [[ $PURGE -eq 1 ]]; then
  rm -rf "$BASE"
  echo "✔ KPCC Signage and ALL its data were removed."
else
  rm -rf "$BASE/app" "$BASE/cache"
  echo "✔ KPCC Signage removed. Data kept in $BASE (media, database, config, backups)."
  echo "  Reinstalling later with install.sh picks it up again. Use --purge to delete everything."
fi
