#!/usr/bin/env bash
# KPCC Signage — verify that everything came up by itself after the last boot. No sudo needed.
#   bash scripts/boot-check.sh
# Run it a couple of minutes after a reboot or power cut, from a terminal on the PC or over SSH.
BASE=${KPCC_BASE:-/opt/kpcc-signage}
PORT=$(python3 -c "import json;print(json.load(open('$BASE/config/kpcc.json')).get('port',8080))" 2>/dev/null || echo 8080)
pass=0; fail=0; warn=0
ok()   { printf '  \e[32mOK\e[0m    %s\n' "$*"; pass=$((pass+1)); }
bad()  { printf '  \e[31mFAIL\e[0m  %s\n' "$*"; fail=$((fail+1)); }
note() { printf '  \e[33mWARN\e[0m  %s\n' "$*"; warn=$((warn+1)); }

boot=$(uptime -s); boot_ts=$(date -d "$boot" +%s)
echo "KPCC boot check — booted $boot (up $(uptime -p | sed 's/up //'))"

echo "Previous shutdown"
if journalctl -b -1 -n 200 --no-pager -q 2>/dev/null | grep -qE "Reached target (System Power Off|System Reboot)|systemd-shutdown|Shutting down"; then
  ok "last shutdown was clean"
elif journalctl --list-boots --no-pager 2>/dev/null | grep -q -- "-1 "; then
  note "last shutdown was NOT clean (power cut or forced off) — the boot still has to finish on its own"
else
  note "no previous boot in the journal to compare"
fi

echo "Desktop session"
[[ "$(systemctl get-default)" == graphical.target ]] && ok "boots to the graphical desktop" || bad "default target is $(systemctl get-default)"
systemctl is-active -q display-manager && ok "display manager (GDM) running" || bad "display manager not running"
grep -qiE "^\s*AutomaticLoginEnable\s*=\s*true" /etc/gdm3/custom.conf 2>/dev/null && ok "auto-login enabled for $(grep -iE '^\s*AutomaticLogin\s*=' /etc/gdm3/custom.conf | cut -d= -f2)" || bad "GDM auto-login is off"
if loginctl list-sessions --no-legend 2>/dev/null | grep -q "$USER.*seat0"; then ok "$USER is logged in on the screen"; else bad "no desktop session for $USER on seat0"; fi
[[ "$(loginctl show-user "$USER" -p Linger --value 2>/dev/null)" == yes ]] && ok "linger on (backend starts at boot)" || bad "linger is off"
[[ "$(gsettings get org.gnome.desktop.screensaver lock-enabled 2>/dev/null)" == false ]] && ok "screen lock disabled" || note "screen lock is enabled"
[[ "$(gsettings get org.gnome.desktop.session idle-delay 2>/dev/null)" == "uint32 0" ]] && ok "screen blanking disabled" || note "screen blanks when idle"

echo "KPCC services"
for u in kpcc-signage.service kpcc-signage-player@1.service; do
  en=$(systemctl --user is-enabled "$u" 2>/dev/null); ac=$(systemctl --user is-active "$u" 2>/dev/null)
  since=$(systemctl --user show "$u" -p ActiveEnterTimestamp --value 2>/dev/null)
  if [[ $ac == active ]]; then
    t=$(( $(date -d "$since" +%s 2>/dev/null || echo "$boot_ts") - boot_ts ))
    ok "$u active (started ${t}s after boot), enabled=$en"
  else bad "$u is $ac (enabled=$en)"; fi
  n=$(systemctl --user show "$u" -p NRestarts --value 2>/dev/null)
  [[ ${n:-0} -gt 3 ]] && note "$u restarted $n times since boot"
done
if python3 -c "import urllib.request,sys;sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:$PORT/api/health',timeout=5).status==200 else 1)" 2>/dev/null; then
  ok "backend answers on port $PORT"; else bad "backend does not answer on port $PORT"; fi
pgrep -f "kpcc-player-1" >/dev/null && ok "Chromium kiosk process running" || bad "Chromium kiosk is not running"

echo "Player activity since boot (event log)"
python3 - "$BASE/database/kpcc.db" "$boot_ts" <<'PY'
import sqlite3, sys, time
db, boot = sys.argv[1], float(sys.argv[2])
c = sqlite3.connect(f"file:{db}?mode=ro", uri=True)
rows = c.execute("SELECT ts, level, source, message FROM event_log WHERE ts >= ? ORDER BY id", (boot,)).fetchall()
launch = [r for r in rows if r[2] == "player" and "launching on" in r[3]]
probs = [r for r in rows if r[1] in ("WARNING", "ERROR")]
G, Y, R, Z = "\033[32m", "\033[33m", "\033[31m", "\033[0m"
if launch:
    r = launch[-1]; print(f"  {G}OK{Z}    {r[3]} ({int(r[0]-boot)}s after boot)")
else:
    print(f"  {R}FAIL{Z}  no 'player launching' event since boot")
if probs:
    print(f"  {Y}WARN{Z}  {len(probs)} warning/error event(s) since boot; latest:")
    for r in probs[-5:]:
        print(f"          {time.strftime('%H:%M:%S', time.localtime(r[0]))} [{r[2]}] {r[3][:110]}")
else:
    print(f"  {G}OK{Z}    no warnings or errors since boot (watchdog never had to restart the player)")
PY

echo "Boot robustness"
if grep -qs "GRUB_RECORDFAIL_TIMEOUT" /etc/default/grub.d/*.cfg /etc/default/grub; then ok "short GRUB menu after power cut"; else note "after a power cut GRUB waits 30 s (run: sudo bash scripts/harden-boot.sh)"; fi
grep -q "fsck.repair=yes" /proc/cmdline && ok "automatic disk repair at boot" || note "disk errors could stop boot at a maintenance prompt (run: sudo bash scripts/harden-boot.sh)"

echo
echo "Result: $pass OK, $warn warnings, $fail failures"
echo "Not checkable from Linux: BIOS 'After Power Loss' (must be 'Power On') and the TV's own power-on setting."
[[ $fail -eq 0 ]]
