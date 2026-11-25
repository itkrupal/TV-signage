# 4K video and hardware decoding on Intel HD Graphics 530

## What the hardware can do

| Item | HD Graphics 530 (Skylake GT2, Gen9) |
|---|---|
| H.264 (AVC) decode | Hardware, up to 4096×2304 |
| HEVC 8-bit decode | Hardware at driver level, **but failed in snap Chromium 158 on this PC** (decode error), so avoid it |
| HEVC 10-bit decode | **Not** in fixed-function hardware (hybrid/CPU) |
| VP9 decode | **Not** in fixed-function hardware on Skylake (needs Kaby Lake or newer) |
| AV1 decode | No |
| HDMI output | HDMI 1.4: **3840×2160 at 30 Hz maximum** |
| DisplayPort output | DP 1.2: 3840×2160 at 60 Hz |

**Recommended content format:** MP4, H.264 High profile, 3840×2160, 30 fps, 25–40 Mbit/s, yuv420p, `+faststart`.
For a 4K TV on HDMI, use 30 Hz content: the HDMI 1.4 link cannot carry 4K60.
Use the DisplayPort output (or an active DP→HDMI 2.0 adapter) for 4K60.

Re-encode any file to that format:

```bash
ffmpeg -i input.mov -c:v libx264 -preset slow -profile:v high -level 5.1 -pix_fmt yuv420p \
  -vf "scale=3840:2160:force_original_aspect_ratio=decrease,pad=3840:2160:(ow-iw)/2:(oh-ih)/2,fps=30" \
  -b:v 30M -maxrate 40M -bufsize 60M -movflags +faststart -c:a aac -b:a 160k output-4k.mp4
```

KPCC warns in the Media Library when an upload uses a codec or frame rate this GPU cannot decode in hardware.

## Measured on the target PC (24 Nov 2026, snap Chromium 158, iHD 26.1.2)

| Test file | Frames | Dropped | Player CPU | Verdict |
|---|---|---|---|---|
| 3840×2160 30 fps H.264 | 600 | 0–1 | ≈19% of 4 cores | Hardware decode works |
| 1920×1080 30 fps H.264 | 600 | 0 | low | OK |
| 1920×1080 30 fps VP9 | 600 | 1 | software | OK at 1080p |
| 3840×2160 30 fps HEVC 8-bit | — | — | — | PIPELINE_ERROR_DECODE: skipped automatically by the player |

`mediaCapabilities` reported powerEfficient = true for H.264 and HEVC, and false for VP9 and AV1.

## How KPCC configures Chromium

The launcher (`kpcc/player.py`) starts Chromium with:

```
LIBVA_DRIVER_NAME=iHD
--ozone-platform=x11                       (XWayland: lets KPCC place the window on a chosen monitor)
--enable-features=AcceleratedVideoDecodeLinuxGL,AcceleratedVideoDecodeLinuxZeroCopyGL,
                  VaapiVideoDecoder,VaapiIgnoreDriverChecks,PlatformHEVCDecoderSupport
--ignore-gpu-blocklist --enable-gpu-rasterization --enable-zero-copy
--autoplay-policy=no-user-gesture-required
```

You can switch these flags off, or add more, under *Settings → General → Player browser*.
Diagnostics shows the full command line.
Chromium renames its VA-API feature flags between releases. Unknown flags are ignored without an error, so the
checks below are what tell you whether hardware decoding is actually happening.

## Verification procedure (do not skip)

Run `bash /opt/kpcc-signage/app/scripts/check-video-accel.sh`, then do these checks:

1. **Driver level.** Run `vainfo`. It must list `VAProfileH264High : VAEntrypointVLD`. The *Diagnostics* page runs the
   same check and shows the result as a table.
2. **Browser level.** On *Diagnostics*, look at *Decoder capabilities reported by the player*. When **Power efficient =
   Yes** for *H.264 4K30*, Chromium has chosen a hardware decoder. The player gets this from
   `navigator.mediaCapabilities`.
3. **Playback level.** Play `test-2160p30-h264.mp4`, which `scripts/make-test-media.sh` generates. *Diagnostics →
   Recent video playback* should show dropped frames below 1%. The player browser should use well under 50% CPU.
4. **Ground truth.**
   - `sudo intel_gpu_top` shows load on the **Video** engine while the video plays.
   - In a Chromium window started with the same flags, `chrome://media-internals` shows
     `kVideoDecoderName: VaapiVideoDecoder`, not `FFmpegVideoDecoder`.
   - `chrome://gpu` reports *Video Decode: Hardware accelerated*.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `vainfo` reports no H.264 profiles | `sudo apt install intel-media-va-driver-non-free` (enable *multiverse*), then reboot |
| `vainfo` says the render node cannot be opened | `sudo usermod -aG render,video <user>`, then reboot |
| Hardware decoding fails only with the snap Chromium | `snap connections chromium` must show `opengl` connected. Alternatively install Google Chrome: `sudo bash install.sh --browser chrome` |
| Power efficient = No, but vainfo is OK | Check `chrome://gpu` for "Problems detected". Try a different set of flags in Settings. If Chromium still decodes in software, 4K30 H.264 is still feasible on the i5‑6500 at roughly 60–80% of the CPU |
| Stutter on 4K VP9 or HEVC 10-bit | Expected on this GPU. Re-encode to H.264 |
| Picture is 4K but motion is jerky | Check the display mode on the *Displays* page. On HDMI the mode is 30 Hz; use 30 fps content |
