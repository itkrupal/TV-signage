#!/usr/bin/env bash
# KPCC Signage — sign the kiosk user back in automatically if someone signs out.
#   sudo bash scripts/auto-relogin.sh [user] [seconds]      (defaults: the sudo user, 10 s)
#   sudo bash scripts/auto-relogin.sh --off                  (remove it again)
# GDM's AutomaticLogin only acts once at boot. TimedLogin makes the login screen log the user in after
# a delay every time it is shown, so the desktop session (and with it the signage) comes back by itself.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Run with sudo: sudo bash $0"; exit 1; }
GDM=/etc/gdm3/custom.conf
[[ -f $GDM ]] || { echo "GDM config $GDM not found"; exit 1; }
[[ -f "$GDM.kpcc-orig" ]] || cp "$GDM" "$GDM.kpcc-orig"
OFF=0; [[ "${1:-}" == "--off" ]] && OFF=1
USER_NAME="${1:-${SUDO_USER:-}}"; [[ $OFF -eq 1 ]] && USER_NAME="${SUDO_USER:-x}"
DELAY="${2:-10}"
[[ -n "$USER_NAME" ]] && id "$USER_NAME" >/dev/null || { echo "Unknown user '$USER_NAME'"; exit 1; }
[[ "$DELAY" =~ ^[0-9]+$ && $DELAY -ge 5 ]] || { echo "Delay must be a number of seconds (5 or more)"; exit 1; }
python3 - "$GDM" "$USER_NAME" "$DELAY" "$OFF" <<'EOF'
import re, sys
p, user, delay, off = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4] == "1"
s = open(p).read()
if "[daemon]" not in s:
    s = "[daemon]\n" + s
def setkey(s, k, v):
    if re.search(rf"^\s*#?\s*{k}\s*=.*$", s, re.M):
        return re.sub(rf"^\s*#?\s*{k}\s*=.*$", f"{k}={v}", s, count=1, flags=re.M)
    return s.replace("[daemon]", f"[daemon]\n{k}={v}", 1)
if off:
    s = setkey(s, "TimedLoginEnable", "false")
else:
    s = setkey(s, "TimedLoginEnable", "true")
    s = setkey(s, "TimedLogin", user)
    s = setkey(s, "TimedLoginDelay", delay)
open(p, "w").write(s)
EOF
if [[ $OFF -eq 1 ]]; then
  echo "Automatic sign-in after sign-out is OFF (takes effect at the next login screen)."
else
  echo "If $USER_NAME signs out, the login screen signs them back in after ${DELAY} s (takes effect at the next login screen)."
fi
grep -E "^(AutomaticLogin|TimedLogin)" "$GDM"
