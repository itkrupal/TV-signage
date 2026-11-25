#!/usr/bin/env bash
# KPCC Signage — keep the kiosk desktop signed in, and show the login screen on the desk monitor.
#   sudo bash scripts/kiosk-login-guard.sh [user]        install / update   (default user: the one running sudo)
#   sudo bash scripts/kiosk-login-guard.sh --remove      uninstall
#
# 1. Login guard: GDM's AutomaticLogin only happens when the login manager starts, and GDM 50's TimedLogin does not
#    fire after a sign-out. A small root service (kpcc-relogin) watches seat0: when the kiosk user has had no desktop
#    session for `relogin_seconds` (KPCC Settings → General, default 10 s), it restarts the login manager, which signs
#    the kiosk user in again exactly like at boot. Pause it for maintenance: sudo systemctl stop kpcc-relogin
# 2. Login screen layout: the login screen gets the kiosk user's monitor layout (monitors.xml), so it appears on the
#    user's primary (desk) monitor instead of on the TV.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Run with sudo: sudo bash $0"; exit 1; }
UNIT=/etc/systemd/system/kpcc-relogin.service
WATCH=/usr/local/lib/kpcc-signage/relogin-watch.sh

if [[ "${1:-}" == "--remove" ]]; then
  systemctl disable --now kpcc-relogin.service 2>/dev/null || true
  rm -f "$UNIT" "$WATCH"; systemctl daemon-reload
  echo "Login guard removed."; exit 0
fi

KUSER="${1:-${SUDO_USER:-}}"
id "$KUSER" >/dev/null 2>&1 || { echo "Unknown user '$KUSER'"; exit 1; }
KHOME=$(getent passwd "$KUSER" | cut -d: -f6)
BASE=${KPCC_BASE:-/opt/kpcc-signage}

mkdir -p "$(dirname "$WATCH")"
cat > "$WATCH" <<'EOF'
#!/usr/bin/env bash
# kpcc-relogin: restart the login manager when the kiosk user has no desktop session on seat0.
USER_NAME="$1"; CFG="$2"
delay() { python3 -c "import json,sys
try: v=int(json.load(open(sys.argv[1])).get('relogin_seconds') or 10)
except Exception: v=10
print(min(600,max(5,v)))" "$CFG" 2>/dev/null || echo 10; }
has_session() { loginctl list-sessions --no-legend 2>/dev/null | awk -v u="$USER_NAME" '$3==u && $4=="seat0" {f=1} END {exit !f}'; }
sleep 60   # boot grace: let the normal auto-login happen first
missing=0; backoff=30
while true; do
  state=$(systemctl is-system-running 2>/dev/null)
  if [[ "$state" == "stopping" ]]; then exit 0; fi
  if has_session; then missing=0; backoff=30
  else missing=$((missing + 2)); fi
  d=$(delay)
  if (( missing >= d )); then
    echo "No desktop session for $USER_NAME on seat0 for ${missing}s — restarting the login manager to sign in again"
    systemctl restart display-manager.service
    sleep "$backoff"; backoff=$(( backoff < 300 ? backoff * 2 : 300 )); missing=0
  fi
  sleep 2
done
EOF
chmod 755 "$WATCH"

cat > "$UNIT" <<EOF
[Unit]
Description=KPCC Signage login guard (sign the kiosk user back in after a sign-out)
After=display-manager.service
Conflicts=shutdown.target
Before=shutdown.target

[Service]
ExecStart=$WATCH $KUSER $BASE/config/kpcc.json
Restart=always
RestartSec=5

[Install]
WantedBy=graphical.target
EOF
systemctl daemon-reload
systemctl enable kpcc-relogin.service >/dev/null
echo "Login guard installed for $KUSER (delay from $BASE/config/kpcc.json → relogin_seconds, default 10 s)."

# GDM 50 ignores TimedLogin after a sign-out; turn it off so it cannot interfere later.
GDM=/etc/gdm3/custom.conf
if [[ -f $GDM ]] && grep -q "^TimedLoginEnable=true" "$GDM"; then
  sed -i 's/^TimedLoginEnable=true/TimedLoginEnable=false/' "$GDM"; echo "Disabled GDM TimedLogin (not working on this GDM version)."
fi

# Login screen on the desk monitor: give the greeter the kiosk user's monitor layout.
if [[ -f "$KHOME/.config/monitors.xml" ]]; then
  install -m 644 "$KHOME/.config/monitors.xml" /etc/xdg/monitors.xml
  for d in /var/lib/gdm3/.config /var/lib/gdm3/seat0/config; do
    if [[ -d "$(dirname "$d")" ]]; then
      mkdir -p "$d"
      install -m 644 "$KHOME/.config/monitors.xml" "$d/monitors.xml"
      chown --reference="$(dirname "$d")" "$d" "$d/monitors.xml" 2>/dev/null || true
    fi
  done
  echo "Login screen now uses $KUSER's monitor layout, so it opens on the same primary (desk) monitor."
else
  echo "No $KHOME/.config/monitors.xml yet — set the layout in Settings → Displays first, then re-run this script."
fi

if loginctl list-sessions --no-legend | awk -v u="$KUSER" '$3==u && $4=="seat0" {f=1} END {exit !f}'; then
  systemctl restart kpcc-relogin.service
  echo "Desktop session is active; login guard running."
else
  echo "No desktop session right now — signing $KUSER in again (restarting the login manager)…"
  systemctl restart kpcc-relogin.service
  systemctl restart display-manager.service
fi
