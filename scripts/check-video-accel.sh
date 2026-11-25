#!/usr/bin/env bash
# Verify Intel VA-API hardware video decoding on this PC, step by step.
set -uo pipefail
ok() { printf '\033[1;32m[ OK ]\033[0m %s\n' "$*"; }; bad() { printf '\033[1;31m[FAIL]\033[0m %s\n' "$*"; }; note() { printf '\033[1;33m[NOTE]\033[0m %s\n' "$*"; }
echo "== GPU"; lspci -nn | grep -Ei 'vga|display'
echo "== Render node"
[[ -e /dev/dri/renderD128 ]] && ok "/dev/dri/renderD128 exists" || bad "no render node (i915 driver not loaded?)"
[[ -r /dev/dri/renderD128 && -w /dev/dri/renderD128 ]] && ok "$(id -un) can open it" || bad "$(id -un) lacks access: sudo usermod -aG render,video $(id -un) && reboot"
echo "== VA-API driver (vainfo)"
if command -v vainfo >/dev/null; then
  out=$(LIBVA_DRIVER_NAME=iHD vainfo --display drm --device /dev/dri/renderD128 2>&1)
  echo "$out" | grep -E 'Driver version|VAProfile(H264High|HEVCMain|HEVCMain10|VP9Profile0|AV1).*VLD' || true
  echo "$out" | grep -q 'VAProfileH264High.*VAEntrypointVLD' && ok "H.264 hardware decode available" || bad "H.264 decode NOT reported — install intel-media-va-driver-non-free"
  echo "$out" | grep -q 'VAProfileVP9Profile0.*VAEntrypointVLD' || note "No VP9 hardware decode (expected on Skylake/HD 530) — use H.264 for 4K"
else bad "vainfo missing: sudo apt install vainfo"; fi
echo "== Browser"
for b in google-chrome-stable chromium /snap/bin/chromium; do command -v $b >/dev/null && { echo "$($b --version 2>/dev/null)"; break; }; done
cat <<'TXT'
== Manual confirmation (do this once, with a 4K H.264 test video playing on the TV)
 1. In another terminal:   sudo intel_gpu_top
    -> the "Video" engine row must show load (e.g. 10-40%). If it stays at 0% the browser decodes in software.
 2. KPCC admin -> Diagnostics: player "power efficient (HW)" = Yes for H.264 4K30; dropped frames < 1%.
 3. Optional: launch Chromium with the same profile and open chrome://media-internals while a video plays:
    kVideoDecoderName must be "VaapiVideoDecoder" (not FFmpegVideoDecoder / VpxVideoDecoder).
    chrome://gpu -> "Video Decode: Hardware accelerated".
Troubleshooting
 * Wrong driver picked:     export LIBVA_DRIVER_NAME=iHD (the launcher already sets this)
 * Snap Chromium sandbox:   snap connections chromium | grep -E 'opengl|hardware-observe'  (opengl must be connected)
 * Still software decode:   Settings -> Player browser -> install Google Chrome (.deb): sudo bash install.sh --browser chrome
 * GPU blocklisted:         the launcher passes --ignore-gpu-blocklist; check chrome://gpu for "Problems detected"
TXT
