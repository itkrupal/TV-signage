#!/usr/bin/env bash
# Update an existing KPCC Signage installation from this source folder.
# Data, media, configuration and the database are preserved; the database schema is
# migrated automatically when the backend starts. The previous app is kept in backups/.
#   sudo bash update.sh
set -euo pipefail
BASE=/opt/kpcc-signage
SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
[[ $EUID -eq 0 ]] || { echo "Run with sudo: sudo bash update.sh" >&2; exit 1; }
[[ -d "$BASE/app/kpcc" ]] || { echo "KPCC Signage is not installed — run install.sh" >&2; exit 1; }
OWNER=$(stat -c %U "$BASE")
UID_=$(id -u "$OWNER")
as_user() { sudo -u "$OWNER" XDG_RUNTIME_DIR=/run/user/$UID_ DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$UID_/bus "$@"; }
stamp=$(date +%Y%m%d-%H%M%S)

echo "• Backing up current application and database"
tar -C "$BASE" -czf "$BASE/backups/app-before-update-$stamp.tar.gz" app
as_user env KPCC_BASE=$BASE bash -c "cd $BASE/app && python3 -m kpcc backup create" >/dev/null || echo "! database backup failed (continuing)"

echo "• Installing new application files"
rm -rf "$BASE/app.new" && mkdir -p "$BASE/app.new"
cp -a "$SRC/app/kpcc" "$SRC/app/static" "$BASE/app.new/"
cp -a "$SRC/deploy" "$SRC/scripts" "$SRC/docs" "$SRC/install.sh" "$SRC/update.sh" "$SRC/uninstall.sh" "$SRC/README.md" "$BASE/app.new/" 2>/dev/null || true
find "$BASE/app.new" -name '__pycache__' -prune -exec rm -rf {} +
rm -rf "$BASE/app.old" && mv "$BASE/app" "$BASE/app.old" && mv "$BASE/app.new" "$BASE/app"
chown -R "$OWNER:$OWNER" "$BASE/app"
install -m 644 "$SRC/deploy/systemd/kpcc-signage.service" /etc/systemd/user/kpcc-signage.service
install -m 644 "$SRC/deploy/systemd/kpcc-signage-player@.service" /etc/systemd/user/kpcc-signage-player@.service
install -m 755 "$SRC/deploy/bin/kpcc-signage" /usr/local/bin/kpcc-signage

echo "• Restarting services"
if [[ -S /run/user/$UID_/bus ]]; then
  as_user systemctl --user daemon-reload
  as_user systemctl --user restart kpcc-signage.service
  sleep 3
  if ! as_user systemctl --user is-active --quiet kpcc-signage.service; then
    echo "✘ New version failed to start — rolling back" >&2
    rm -rf "$BASE/app" && mv "$BASE/app.old" "$BASE/app"
    as_user systemctl --user restart kpcc-signage.service
    exit 1
  fi
  as_user systemctl --user restart 'kpcc-signage-player@*.service' 2>/dev/null || true
fi
rm -rf "$BASE/app.old"
echo "✔ Updated. Previous version saved as backups/app-before-update-$stamp.tar.gz"
