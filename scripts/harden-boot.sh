#!/usr/bin/env bash
# KPCC Signage — make an unattended reboot after a power cut finish on its own.
#   sudo bash scripts/harden-boot.sh
# Safe to run more than once. It changes only boot behaviour, never KPCC data.
#  1. GRUB: after an unclean shutdown Ubuntu shows the boot menu for 30 s; shorten it to 3 s.
#  2. Disk check: let the boot-time fsck repair ext4 problems itself (fsck.repair=yes) instead of
#     stopping at a maintenance shell that needs a keyboard.
#  3. Watchdog: let systemd reboot the PC if the kernel hangs completely (hardware watchdog, if present).
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Run with sudo: sudo bash $0"; exit 1; }

CFG=/etc/default/grub.d/90-kpcc-signage.cfg
cat > "$CFG" <<'EOF'
# Added by KPCC Signage (scripts/harden-boot.sh)
# Boot on by itself after a power cut: short menu after an unclean shutdown, automatic disk repair.
GRUB_RECORDFAIL_TIMEOUT=3
GRUB_CMDLINE_LINUX_DEFAULT="$GRUB_CMDLINE_LINUX_DEFAULT fsck.repair=yes"
EOF
echo "wrote $CFG"
update-grub 2>&1 | tail -2

# Hardware watchdog: if the whole system freezes, the chipset timer reboots it.
if ls /dev/watchdog* >/dev/null 2>&1; then
  mkdir -p /etc/systemd/system.conf.d
  cat > /etc/systemd/system.conf.d/90-kpcc-watchdog.conf <<'EOF'
# Added by KPCC Signage: reboot automatically if the kernel stops responding.
[Manager]
RuntimeWatchdogSec=60s
RebootWatchdogSec=5min
EOF
  systemctl daemon-reexec
  echo "hardware watchdog enabled ($(ls /dev/watchdog* | tr '\n' ' '))"
else
  echo "no hardware watchdog device found; skipped"
fi

echo
echo "Done. Remaining step that only the BIOS can do (Lenovo ThinkCentre M900):"
echo "  Restart, press F1 → Power → After Power Loss → Power On → F10 to save."
