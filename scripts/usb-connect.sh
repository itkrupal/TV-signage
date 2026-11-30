#!/usr/bin/env bash
# KPCC Signage — let the mobile admin app reach this PC over a USB cable (no Wi-Fi needed).
#
# How it works: for every Android phone/tablet plugged in with USB debugging allowed, this runs
#   adb reverse tcp:8080 tcp:8080
# so http://127.0.0.1:8080 on the phone is the KPCC admin on this PC. The app finds it automatically
# and labels it "USB cable".
#
#   scripts/usb-connect.sh install        install + start the watcher as a systemd *user* service (no sudo)
#   sudo scripts/usb-connect.sh install-udev   one-time: let this user talk to Android devices over USB
#   scripts/usb-connect.sh status         devices, reverse ports, service state
#   scripts/usb-connect.sh uninstall      stop and remove the user service
#   scripts/usb-connect.sh watch          run the watcher in the foreground (what the service runs)
#
# Port: KPCC_PORT (default 8080). adb: $ADB, then adb on PATH, then ~/Android/Sdk/platform-tools/adb.
set -euo pipefail

PORT="${KPCC_PORT:-8080}"
SERVICE=kpcc-usb-connect.service
BIN="$HOME/.local/bin/kpcc-usb-connect"
UNIT_DIR="$HOME/.config/systemd/user"
UDEV_RULE=/etc/udev/rules.d/51-kpcc-android-adb.rules

find_adb() {
    if [[ -n "${ADB:-}" && -x "${ADB}" ]]; then echo "$ADB"; return; fi
    if command -v adb >/dev/null 2>&1; then command -v adb; return; fi
    for c in "$HOME/Android/Sdk/platform-tools/adb" /usr/lib/android-sdk/platform-tools/adb; do
        [[ -x "$c" ]] && { echo "$c"; return; }
    done
    echo "adb not found. Install it with:  sudo apt install adb   (or set ADB=/path/to/adb)" >&2
    exit 1
}

log() { echo "$(date '+%F %T') $*"; }

# Sets up the reverse port on every authorised device that does not have it yet.
sync_devices() {
    local adb=$1 serial state
    while read -r serial state _; do
        [[ -z "$serial" || "$serial" == "List" ]] && continue
        case "$state" in
            device)
                if ! "$adb" -s "$serial" reverse --list 2>/dev/null | grep -q "tcp:$PORT tcp:$PORT"; then
                    if "$adb" -s "$serial" reverse "tcp:$PORT" "tcp:$PORT" >/dev/null 2>&1; then
                        log "USB: $serial → phone 127.0.0.1:$PORT now reaches this PC's port $PORT"
                    else
                        log "USB: $serial: adb reverse failed"
                    fi
                fi ;;
            unauthorized) [[ "${SEEN[$serial]:-}" == "$state" ]] || log "USB: $serial is waiting — tap 'Allow USB debugging' on the phone" ;;
            no*permissions*|"no") [[ "${SEEN[$serial]:-}" == "$state" ]] || log "USB: $serial: no permission — run once: sudo $0 install-udev" ;;
        esac
        SEEN[$serial]=$state
    done < <("$adb" devices 2>/dev/null | tail -n +2)
}

cmd_watch() {
    local adb; adb=$(find_adb)
    declare -gA SEEN=()
    log "Watching for Android devices (adb: $adb, port $PORT)"
    "$adb" start-server >/dev/null 2>&1 || true
    while true; do
        sync_devices "$adb"
        sleep 3
    done
}

cmd_install() {
    local adb; adb=$(find_adb)
    mkdir -p "$(dirname "$BIN")" "$UNIT_DIR"
    install -m 0755 "$0" "$BIN"
    cat > "$UNIT_DIR/$SERVICE" <<EOF
[Unit]
Description=KPCC Signage — USB cable link for the mobile admin app (adb reverse tcp:$PORT)
After=default.target

[Service]
Environment=KPCC_PORT=$PORT
Environment=ADB=$adb
ExecStart=$BIN watch
Restart=always
RestartSec=5

[Install]
WantedBy=default.target
EOF
    systemctl --user daemon-reload
    systemctl --user enable --now "$SERVICE"
    echo "Installed and started $SERVICE (port $PORT, adb $adb)."
    [[ -f "$UDEV_RULE" ]] || echo "Next, once:  sudo $0 install-udev   (lets this user access Android devices over USB)"
    echo "Then on the phone: Developer options → USB debugging ON, plug in, tap Allow."
}

cmd_install_udev() {
    if [[ $EUID -ne 0 ]]; then echo "Run with sudo: sudo $0 install-udev" >&2; exit 1; fi
    # Any device exposing the adb interface (class ff, subclass 42, protocol 01), whatever the vendor.
    cat > "$UDEV_RULE" <<'EOF'
# KPCC Signage: allow the logged-in user (and plugdev) to use adb with any Android device
SUBSYSTEM=="usb", ENV{DEVTYPE}=="usb_device", ENV{ID_USB_INTERFACES}=="*:ff4201:*", MODE="0660", GROUP="plugdev", TAG+="uaccess"
EOF
    udevadm control --reload-rules
    udevadm trigger --subsystem-match=usb
    echo "Installed $UDEV_RULE. Unplug and re-plug the phone."
}

cmd_status() {
    local adb; adb=$(find_adb)
    echo "Service: $(systemctl --user is-active "$SERVICE" 2>/dev/null || true)"
    echo "udev rule: $([[ -f "$UDEV_RULE" ]] && echo installed || echo "missing (sudo $0 install-udev)")"
    "$adb" devices -l
    "$adb" devices | tail -n +2 | awk '$2=="device"{print $1}' | while read -r s; do
        echo "$s reverse: $("$adb" -s "$s" reverse --list | tr '\n' ' ')"
    done
}

cmd_uninstall() {
    systemctl --user disable --now "$SERVICE" 2>/dev/null || true
    rm -f "$UNIT_DIR/$SERVICE" "$BIN"
    systemctl --user daemon-reload
    echo "Removed $SERVICE. (The udev rule, if installed, stays: sudo rm $UDEV_RULE)"
}

case "${1:-}" in
    watch) cmd_watch ;;
    install) cmd_install ;;
    install-udev) cmd_install_udev ;;
    status) cmd_status ;;
    uninstall) cmd_uninstall ;;
    *) sed -n '2,15p' "$0"; exit 1 ;;
esac
