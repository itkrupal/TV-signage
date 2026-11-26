#!/bin/bash
# KPCC Signage — make the PC treat the desk-monitor port as always connected.
#
# Unplugging the desk monitor normally makes the TV the only (and therefore primary) screen, so GNOME moves
# its panel, pop-ups and login screen onto the TV. This script saves the desk monitor's EDID (its identity)
# and tells the kernel to keep that port enabled with that identity even when nothing is plugged in.
# Result: unplugging/replugging the desk monitor changes nothing for GNOME or the kiosk.
#
#   sudo scripts/desk-always-connected.sh install [CONNECTOR]   (default HDMI-A-2, the desk monitor)
#   sudo scripts/desk-always-connected.sh remove
#   scripts/desk-always-connected.sh status
# Needs a reboot to take effect. Any monitor plugged into that port is then treated as the saved one.
set -euo pipefail

FW_DIR=/lib/firmware/edid
FW_NAME=kpcc-desk.bin
GRUB_CFG=/etc/default/grub.d/91-kpcc-desk-edid.cfg
HOOK=/etc/initramfs-tools/hooks/kpcc-desk-edid
CMD=${1:-status}
CONN=${2:-HDMI-A-2}

status() {
  echo "Kernel command line: $(grep -oE '(drm\.edid_firmware|video)=[^ ]+' /proc/cmdline | tr '\n' ' ' || true)"
  [ -f "$FW_DIR/$FW_NAME" ] && echo "Saved EDID: $FW_DIR/$FW_NAME" || echo "Saved EDID: none"
  [ -f "$GRUB_CFG" ] && echo "Boot setting: $(grep CMDLINE "$GRUB_CFG")" || echo "Boot setting: not installed"
  for f in /sys/class/drm/card*-HDMI-A-*/status; do echo "  $(basename "$(dirname "$f")"): $(cat "$f")"; done
}

need_root() { [ "$(id -u)" = 0 ] || { echo "Run with sudo" >&2; exit 1; }; }

case "$CMD" in
  install)
    need_root
    src=$(ls /sys/class/drm/card*-"$CONN"/edid 2>/dev/null | head -1 || true)
    [ -n "$src" ] || { echo "No such connector: $CONN" >&2; exit 1; }
    [ "$(cat "$(dirname "$src")/status")" = connected ] || { echo "Plug the desk monitor into $CONN first" >&2; exit 1; }
    python3 - "$src" <<'EOF'
import sys
d = open(sys.argv[1], "rb").read()
assert len(d) >= 128 and len(d) % 128 == 0, "EDID has an odd size"
assert d[:8] == bytes.fromhex("00ffffffffffff00"), "not an EDID"
for i in range(0, len(d), 128):
    assert sum(d[i:i + 128]) % 256 == 0, f"EDID block {i // 128} checksum is wrong"
EOF
    mkdir -p "$FW_DIR"
    cp "$src" "$FW_DIR/$FW_NAME"
    chmod 644 "$FW_DIR/$FW_NAME"
    cat > "$HOOK" <<EOF
#!/bin/sh
# Added by KPCC Signage: the graphics driver may start before the disk is mounted, so ship the EDID in the initramfs.
[ "\$1" = prereqs ] && exit 0
. /usr/share/initramfs-tools/hook-functions
mkdir -p "\${DESTDIR}$FW_DIR"
cp "$FW_DIR/$FW_NAME" "\${DESTDIR}$FW_DIR/"
EOF
    chmod 755 "$HOOK"
    cat > "$GRUB_CFG" <<EOF
# Added by KPCC Signage (scripts/desk-always-connected.sh): keep the desk-monitor port ($CONN) connected
# even when the monitor is unplugged, so the TV kiosk never becomes the primary screen.
GRUB_CMDLINE_LINUX_DEFAULT="\$GRUB_CMDLINE_LINUX_DEFAULT drm.edid_firmware=$CONN:edid/$FW_NAME video=$CONN:e"
EOF
    update-initramfs -u
    update-grub
    echo
    echo "Installed. Reboot to take effect:  sudo reboot"
    ;;
  remove)
    need_root
    rm -f "$GRUB_CFG" "$HOOK" "$FW_DIR/$FW_NAME"
    update-initramfs -u
    update-grub
    echo "Removed. Reboot to take effect."
    ;;
  status) status ;;
  *) echo "usage: $0 install [CONNECTOR] | remove | status" >&2; exit 2 ;;
esac
