#!/usr/bin/env bash
# Generate acceptance-test media (needs ffmpeg). Output: DEST (default /opt/kpcc-signage/media/videos/test)
# Produces: 1080p30 H.264, 4K30 H.264, 4K30 HEVC 8-bit, 1080p VP9 WebM, a 4K test image and a corrupt file.
# Then run "Rescan folders" in the Media Library (or: kpcc-signage) to import them.
#
# Re-encoding your own video for this hardware (Intel HD 530):
#   ffmpeg -i input.mov -c:v libx264 -preset slow -profile:v high -level 5.1 -pix_fmt yuv420p \
#          -vf "scale=3840:2160:force_original_aspect_ratio=decrease,pad=3840:2160:(ow-iw)/2:(oh-ih)/2,fps=30" \
#          -b:v 30M -maxrate 40M -bufsize 60M -movflags +faststart -c:a aac -b:a 160k output-4k-h264.mp4
set -euo pipefail
DEST="${1:-/opt/kpcc-signage/media/videos/test}"
SECS="${SECS:-20}"
mkdir -p "$DEST"
command -v ffmpeg >/dev/null || { echo "ffmpeg not installed: sudo apt install ffmpeg"; exit 1; }
src() { echo "testsrc2=size=$1:rate=30,drawtext=text='KPCC $2 %{pts\\:hms}':fontsize=$3:fontcolor=white:x=40:y=40:box=1:boxcolor=black@0.5"; }
gen() { # name size label fontsize codec-args...
  local name=$1 size=$2 label=$3 fs=$4; shift 4
  [[ -f "$DEST/$name" ]] && { echo "exists: $name"; return; }
  echo "• $name"
  ffmpeg -v error -y -f lavfi -i "$(src "$size" "$label" "$fs")" -f lavfi -i "sine=frequency=440:sample_rate=48000" \
    -t "$SECS" -pix_fmt yuv420p "$@" -shortest "$DEST/$name" || \
  ffmpeg -v error -y -f lavfi -i "testsrc2=size=$size:rate=30" -t "$SECS" -pix_fmt yuv420p "$@" "$DEST/$name"
}
gen test-1080p30-h264.mp4 1920x1080 "1080p H.264" 64 -c:v libx264 -preset veryfast -profile:v high -b:v 8M -c:a aac -movflags +faststart
gen test-2160p30-h264.mp4 3840x2160 "4K H.264" 128 -c:v libx264 -preset veryfast -profile:v high -level 5.1 -b:v 35M -c:a aac -movflags +faststart
gen test-2160p30-hevc.mp4 3840x2160 "4K HEVC" 128 -c:v libx265 -preset fast -tag:v hvc1 -b:v 20M -c:a aac -movflags +faststart
gen test-1080p30-vp9.webm 1920x1080 "1080p VP9" 64 -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 6M -c:a libopus
[[ -f "$DEST/test-4k-image.png" ]] || ffmpeg -v error -y -f lavfi -i "testsrc2=size=3840x2160" -frames:v 1 "$DEST/test-4k-image.png"
head -c 400000 /dev/urandom > "$DEST/test-corrupt-video.mp4"; printf '\x00\x00\x00\x18ftypmp42' | dd of="$DEST/test-corrupt-video.mp4" conv=notrunc 2>/dev/null
echo "Done. Files in $DEST — the corrupt file must be rejected at import (or skipped at playback)."
