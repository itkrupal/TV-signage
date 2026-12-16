// Capture-card picture fixes shared by the TV player and the admin preview: rotate a sideways source
// (phones often send their screen turned 90°) and trim the black bars around it.
//
// mountCaptureView(box, source, { rotate, crop, fit }) draws `source` (a <video> or an MJPEG <img>) into a canvas
// that fills `box`. Without rotation or trimming nothing is drawn here: the caller shows the source directly.

export const ROTATIONS = [0, 90, 180, 270];

export function needsCanvas(o) {
  return ROTATIONS.includes(Number(o?.rotate)) && Number(o.rotate) !== 0 || o?.crop === "auto";
}

const srcSize = (s) => s instanceof HTMLVideoElement ? [s.videoWidth, s.videoHeight] : [s.naturalWidth, s.naturalHeight];

/** The area of the source that is not black bars, as fractions { x, y, w, h } (whole frame when no bars). */
export function detectContent(source, scratch) {
  const [sw, sh] = srcSize(source);
  if (!sw || !sh) return null;
  const W = 160, H = Math.max(1, Math.round(160 * sh / sw));
  scratch.width = W; scratch.height = H;
  const g = scratch.getContext("2d", { willReadFrequently: true });
  try { g.drawImage(source, 0, 0, W, H); } catch { return null; }
  const d = g.getImageData(0, 0, W, H).data;
  const lit = (x, y) => { const k = (y * W + x) * 4; return d[k] + d[k + 1] + d[k + 2] > 3 * 28; };
  const rowOn = (y) => { let n = 0; for (let x = 0; x < W; x++) n += lit(x, y); return n > W * 0.02; };
  const colOn = (x) => { let n = 0; for (let y = 0; y < H; y++) n += lit(x, y); return n > H * 0.02; };
  let top = 0, bottom = H - 1, left = 0, right = W - 1;
  while (top < bottom && !rowOn(top)) top++;
  while (bottom > top && !rowOn(bottom)) bottom--;
  while (left < right && !colOn(left)) left++;
  while (right > left && !colOn(right)) right--;
  if (bottom - top < H * 0.15 || right - left < W * 0.15) return null; // (almost) all black: keep the last box
  return { x: left / W, y: top / H, w: (right - left + 1) / W, h: (bottom - top + 1) / H };
}

export function mountCaptureView(box, source, opts = {}) {
  const rot = ((Number(opts.rotate) || 0) % 360 + 360) % 360;
  const canvas = document.createElement("canvas");
  canvas.className = "kp-media-fill";
  box.appendChild(canvas);
  const g = canvas.getContext("2d");
  const scratch = document.createElement("canvas");
  let crop = { x: 0, y: 0, w: 1, h: 1 }, lastDetect = 0, raf = 0, alive = true;
  const fit = opts.fit || "contain";
  const draw = (now) => {
    if (!alive) return;
    raf = requestAnimationFrame(draw);
    const [sw, sh] = srcSize(source);
    if (!sw || !sh) return;
    if (opts.crop === "auto" && now - lastDetect > 1500) {
      lastDetect = now;
      const c = detectContent(source, scratch);
      if (c && (Math.abs(c.x - crop.x) > 0.01 || Math.abs(c.y - crop.y) > 0.01 || Math.abs(c.w - crop.w) > 0.01 || Math.abs(c.h - crop.h) > 0.01)) crop = c;
    }
    const dpr = Math.min(2, devicePixelRatio || 1);
    const W = Math.round(box.clientWidth * dpr), H = Math.round(box.clientHeight * dpr);
    if (!W || !H) return;
    if (canvas.width !== W || canvas.height !== H) { canvas.width = W; canvas.height = H; }
    const cx = crop.x * sw, cy = crop.y * sh, cw = crop.w * sw, ch = crop.h * sh;
    const side = rot === 90 || rot === 270;
    const iw = side ? ch : cw, ih = side ? cw : ch; // the picture's size once turned
    const scale = fit === "cover" ? Math.max(W / iw, H / ih) : Math.min(W / iw, H / ih);
    // size of the source rectangle on screen, measured along its own (unrotated) axes
    let w = cw * scale, h = ch * scale;
    if (fit === "stretch") { w = side ? H : W; h = side ? W : H; }
    g.setTransform(1, 0, 0, 1, 0, 0);
    g.fillStyle = "#000"; g.fillRect(0, 0, W, H);
    g.translate(W / 2, H / 2);
    g.rotate(rot * Math.PI / 180);
    try { g.drawImage(source, cx, cy, cw, ch, -w / 2, -h / 2, w, h); } catch {}
  };
  raf = requestAnimationFrame(draw);
  return { canvas, stop() { alive = false; cancelAnimationFrame(raf); canvas.remove(); } };
}
