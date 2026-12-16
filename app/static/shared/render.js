// KPCC Signage — item renderers shared by the player and the admin previews.
import { needsCanvas, mountCaptureView } from "./capturefx.js";
// Every renderer returns { el, ready: Promise, start(), dispose(), onEnded, onError, stats() }.

import { renderClockBoard, renderMiniClock } from "./clock.js";
import { qrSvg, qrPayload, qrDefaultCaption } from "./qr.js";

const READY_TIMEOUT = { image: 20000, video: 25000 };

function withTimeout(p, ms, what) {
  return Promise.race([p, new Promise((_, rej) => setTimeout(() => rej(new Error(`${what} timed out after ${ms / 1000}s`)), ms))]);
}

function el(tag, cls, html) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (html != null) e.innerHTML = html;
  return e;
}

const esc = (t) => String(t ?? "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));

function withToken(url, ctx) {
  if (!url) return url;
  return ctx.token ? `${url}${url.includes("?") ? "&" : "?"}token=${encodeURIComponent(ctx.token)}` : url;
}

// ------------------------------------------------------------------ image
function loadImage(media, ctx, cls = "kp-main kp-media-fill") {
  const img = new Image();
  img.className = cls;
  img.decoding = "async";
  img.alt = "";
  img.draggable = false;
  img.src = withToken(media.url, ctx);
  const ready = withTimeout(img.decode().catch(() => {
    if (!img.complete || !img.naturalWidth) throw new Error(`Image failed to load: ${media.title || media.url}`);
  }), READY_TIMEOUT.image, "Image load");
  return { img, ready };
}

function releaseImage(img) {
  if (img) { img.removeAttribute("src"); img.src = ""; }
}

export function renderImage(item, ctx) {
  const o = item.options || {};
  const root = el("div", `kp-item fit-${o.fit || "contain"}`);
  let backdrop = null;
  if ((o.fit || "contain") === "contain" && o.backdrop === "blur" && item.media.thumb) {
    backdrop = new Image();
    backdrop.className = "kp-backdrop";
    backdrop.src = withToken(item.media.thumb, ctx);
    root.appendChild(backdrop);
  } else if (o.backdrop === "black") root.classList.add("kp-black");
  const { img, ready } = loadImage(item.media, ctx);
  if (o.zoom) { img.classList.add("kp-kenburns"); img.style.setProperty("--kb-dur", `${(item.duration || 15) + 2}s`); }
  root.appendChild(img);
  return {
    el: root, ready,
    start() { if (o.zoom) img.style.animationPlayState = "running"; },
    dispose() { releaseImage(img); releaseImage(backdrop); root.remove(); },
  };
}

// ------------------------------------------------------------------ video
function makeVideo(media, ctx, opts) {
  const v = document.createElement("video");
  v.className = "kp-main kp-media-fill";
  v.muted = ctx.preview ? true : opts.muted !== false;
  v.volume = Math.max(0, Math.min(1, opts.volume ?? 0.8));
  v.playsInline = true;
  v.preload = "auto";
  v.disablePictureInPicture = true;
  v.setAttribute("disableremoteplayback", "");
  v.src = withToken(media.url, ctx);
  return v;
}

function releaseVideo(v) {
  if (!v) return;
  try { v.pause(); } catch {}
  v.removeAttribute("src");
  try { v.load(); } catch {} // frees the decoder and its buffers immediately
}

export function renderVideo(item, ctx, { inline = false } = {}) {
  const o = item.options || {};
  const root = el("div", `kp-item fit-${o.fit || "contain"}`);
  if (o.backdrop === "black" || !inline) root.classList.add("kp-black");
  const v = makeVideo(item.media, ctx, o);
  v.loop = inline;
  root.appendChild(v);
  const api = { el: root, onEnded: null, onError: null, video: v };
  let plays = 0, lastT = -1, stallSince = 0, watch = null, failed = false;
  const maxPlays = Math.max(1, o.plays || 1);
  const fail = (msg) => {
    if (failed) return;
    failed = true;
    api.onError?.(new Error(msg));
  };
  api.ready = withTimeout(new Promise((res, rej) => {
    if (v.readyState >= 3) return res();
    v.addEventListener("canplay", () => res(), { once: true });
    v.addEventListener("error", () => rej(new Error(`Video cannot be played (${mediaErr(v)}): ${item.media.title}`)), { once: true });
  }), READY_TIMEOUT.video, "Video load");
  v.addEventListener("error", () => fail(`Video playback error (${mediaErr(v)}): ${item.media.title}`));
  v.addEventListener("ended", () => {
    plays += 1;
    if (plays < maxPlays) { v.currentTime = 0; v.play().catch(() => {}); return; }
    api.onEnded?.();
  });
  api.start = async () => {
    try { await v.play(); }
    catch (e) {
      if (e.name === "NotAllowedError" && !v.muted) { // autoplay with sound blocked: fall back to muted
        v.muted = true;
        ctx.report?.("warning", "Autoplay with sound was blocked; playing muted", { item_id: item.id });
        try { await v.play(); } catch (e2) { return fail(`Video play() failed: ${e2.message}`); }
      } else return fail(`Video play() failed: ${e.message}`);
    }
    watch = setInterval(() => { // stall watchdog
      if (v.paused || v.ended) return;
      if (v.currentTime !== lastT) { lastT = v.currentTime; stallSince = Date.now(); return; }
      if (stallSince && Date.now() - stallSince > 12000) fail(`Video stalled for 12 s: ${item.media.title}`);
    }, 2000);
    stallSince = Date.now();
  };
  api.stats = () => {
    const q = v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality() : {};
    return { media_id: item.media.id, title: item.media.title, width: v.videoWidth, height: v.videoHeight,
      codec: item.media.codec, decoded: q.totalVideoFrames || 0, dropped: q.droppedVideoFrames || 0,
      duration: v.duration || null, position: v.currentTime };
  };
  api.dispose = () => { clearInterval(watch); releaseVideo(v); root.remove(); };
  return api;
}

function mediaErr(v) {
  const e = v.error;
  if (!e) return "unknown";
  return ({ 1: "aborted", 2: "network error", 3: "decode error", 4: "format not supported" }[e.code] || `code ${e.code}`) +
    (e.message ? `: ${e.message}` : "");
}

// ------------------------------------------------------------------ clock
export function renderClock(item, ctx) {
  const root = el("div", "kp-item");
  const board = ctx.boards[String(item.board)];
  const api = { el: root, ready: Promise.resolve(), start() {} };
  let clock = null;
  api.ready = new Promise((res) => requestAnimationFrame(() => {
    if (board) clock = renderClockBoard(root, board, { bgUrl: board.settings.background_media ? withToken(board.settings.background_media.url, ctx) : null });
    else root.appendChild(el("div", "kp-idle", "<p>Clock board not found</p>"));
    res();
  }));
  api.dispose = () => { clock?.dispose(); root.remove(); };
  return api;
}

// ------------------------------------------------------------------ split
export function renderSplit(item, ctx) {
  const o = item.options || {};
  const ratio = Math.min(0.6, Math.max(0.2, o.ratio || 0.36));
  const root = el("div", `kp-item kp-split clock-${o.clock_side === "left" ? "left" : "right"}`);
  root.style.setProperty("--a", `${(1 - ratio) * 100}%`);
  root.style.setProperty("--b", `${ratio * 100}%`);
  const mediaBox = el("div", `kp-split-media fit-${o.fit || "contain"}`);
  const clockBox = el("div", "kp-split-clock");
  root.append(mediaBox, clockBox);
  let media = null, clock = null;
  const ready = [];
  if (item.media?.kind === "video") {
    media = renderVideo({ ...item, options: { ...o, muted: true } }, ctx, { inline: true });
    media.el.classList.remove("kp-black");
    mediaBox.appendChild(media.el);
    ready.push(media.ready);
  } else if (item.media) {
    let bd = null;
    if ((o.fit || "contain") === "contain" && item.media.thumb) {
      bd = new Image();
      bd.className = "kp-backdrop";
      bd.src = withToken(item.media.thumb, ctx);
      mediaBox.appendChild(bd);
    }
    const r = loadImage(item.media, ctx);
    mediaBox.appendChild(r.img);
    media = { dispose: () => { releaseImage(r.img); releaseImage(bd); } };
    ready.push(r.ready);
  }
  if (o.headline || o.caption) {
    mediaBox.appendChild(el("div", "kp-split-cap", `${o.headline ? `<h2>${esc(o.headline)}</h2>` : ""}${o.caption ? `<p>${esc(o.caption)}</p>` : ""}`));
  }
  const board = ctx.boards[String(item.board)];
  ready.push(new Promise((res) => requestAnimationFrame(() => {
    if (board) clock = renderClockBoard(clockBox, board, { panel: true, maxCities: o.max_cities || 4 });
    res();
  })));
  return {
    el: root, ready: Promise.all(ready),
    start() { media?.start?.(); },
    dispose() { media?.dispose?.(); clock?.dispose(); root.remove(); },
  };
}

// ------------------------------------------------------------------ promo
export function renderPromo(item, ctx) {
  const o = item.options || {};
  const side = item.media ? (o.media_side === "right" ? "right" : o.media_side === "none" ? "none" : "left") : "none";
  const root = el("div", `kp-item kp-promo media-${side}`);
  if (o.accent) root.style.setProperty("--pa", o.accent);
  let media = null, mini = null;
  const ready = [];
  if (side !== "none") {
    const box = el("div", `kp-promo-media fit-${o.fit || "cover"}`);
    if (item.media.kind === "video") {
      media = renderVideo({ ...item, options: { ...o, muted: true } }, ctx, { inline: true });
      media.el.classList.remove("kp-black");
      box.appendChild(media.el);
      ready.push(media.ready);
    } else {
      const r = loadImage(item.media, ctx);
      box.appendChild(r.img);
      media = { dispose: () => releaseImage(r.img) };
      ready.push(r.ready);
    }
    root.appendChild(box);
  }
  const lines = String(o.body || "").split("\n").map((l) => l.trim()).filter(Boolean);
  const info = el("div", `kp-promo-info${o.footer ? " has-footer" : ""}`,
    `${o.badge ? `<div class="badge">${esc(o.badge)}</div>` : ""}
     ${o.title ? `<h1>${esc(o.title)}</h1>` : ""}${o.subtitle ? `<h2>${esc(o.subtitle)}</h2>` : ""}
     ${lines.length ? `<ul>${lines.map((l) => `<li>${esc(l)}</li>`).join("")}</ul>` : ""}
     ${o.footer ? `<div class="footer">${esc(o.footer)}</div>` : ""}`);
  root.appendChild(info);
  if (o.show_clock) mini = renderMiniClock(side === "none" ? info : root, null, false);
  return {
    el: root, ready: Promise.all(ready),
    start() { media?.start?.(); },
    dispose() { media?.dispose?.(); mini?.dispose(); root.remove(); },
  };
}

// ------------------------------------------------------------------- idle
export function renderIdle(manifest, ctx) {
  const scr = manifest?.screen || {};
  const idle = scr.idle || { mode: "clock" };
  const root = el("div", "kp-item");
  let clock = null;
  if (idle.mode === "clock" && idle.clock_board_id && ctx.boards[String(idle.clock_board_id)]) {
    clock = renderClockBoard(root, ctx.boards[String(idle.clock_board_id)]);
  } else if (idle.mode !== "black") {
    const b = scr.brand || {};
    root.appendChild(el("div", "kp-idle", `${b.logo ? `<img class="logo" src="${esc(withToken(b.logo.url, ctx))}" alt="">` : ""}
      <h1>${esc(idle.message || b.name || "Welcome")}</h1>${b.tagline ? `<p>${esc(b.tagline)}</p>` : ""}`));
  } else root.classList.add("kp-black");
  return { el: root, ready: Promise.resolve(), start() {}, dispose() { clock?.dispose(); root.remove(); } };
}

// ---------------------------------------------------------------- youtube
// YouTube is embedded with the standard iframe player and driven over its postMessage
// protocol (no external script is loaded). Direct stream URLs use a <video> element.
const YT_ERRORS = { 2: "invalid video id", 5: "HTML5 player error", 100: "video not found or private",
  101: "the owner does not allow embedding", 150: "the owner does not allow embedding",
  152: "embedding not allowed", 153: "player configuration error (missing referrer)" };

export function youtubeEmbedUrl(stream, o, { muted, origin }) {
  const p = new URLSearchParams({ autoplay: "1", mute: muted ? "1" : "0", controls: "0", rel: "0", playsinline: "1",
    iv_load_policy: "3", disablekb: "1", fs: "0", modestbranding: "1", enablejsapi: "1", cc_load_policy: o.captions ? "1" : "0" });
  if (origin) p.set("origin", origin);
  const start = o.start || stream.start || 0;
  if (start) p.set("start", String(start));
  if (stream.kind === "playlist") { p.set("list", stream.list_id); p.set("listType", "playlist"); return `https://www.youtube-nocookie.com/embed/videoseries?${p}`; }
  if (stream.kind === "channel-live") { p.set("channel", stream.channel_id); return `https://www.youtube.com/embed/live_stream?${p}`; }
  return `https://www.youtube-nocookie.com/embed/${encodeURIComponent(stream.video_id)}?${p}`;
}

export function renderYouTube(item, ctx) {
  const o = item.options || {};
  const st = item.stream || {};
  if (st.source === "url") return renderStreamUrl(item, ctx);
  const root = el("div", "kp-item kp-black kp-yt");
  const muted = ctx.preview ? true : !!o.muted;
  const f = document.createElement("iframe");
  f.className = "kp-media-fill";
  f.allow = "autoplay; encrypted-media; picture-in-picture";
  f.referrerPolicy = "strict-origin-when-cross-origin"; // YouTube refuses embeds without a referrer (error 153)
  f.setAttribute("frameborder", "0");
  f.src = youtubeEmbedUrl(st, o, { muted, origin: location.origin });
  root.appendChild(f);
  const api = { el: root, onEnded: null, onError: null };
  let state = null, ready = false, failed = false, poke = null, watch = null, playingSeen = false, endTimer = null;
  let resolveReady, rejectReady;
  const readyP = new Promise((res, rej) => { resolveReady = res; rejectReady = rej; });
  const fail = (msg) => {
    if (failed) return;
    failed = true;
    if (!ready) rejectReady(new Error(msg)); else api.onError?.(new Error(msg));
  };
  const send = (obj) => { try { f.contentWindow?.postMessage(JSON.stringify({ ...obj, id: 1, channel: "widget" }), "*"); } catch {} };
  const onMsg = (e) => {
    if (e.source !== f.contentWindow || !/(^|\.)youtube(-nocookie)?\.com$/.test(new URL(e.origin).hostname)) return;
    let d; try { d = typeof e.data === "string" ? JSON.parse(e.data) : e.data; } catch { return; }
    if (!d || !d.event) return;
    if (!ready && (d.event === "onReady" || d.event === "initialDelivery" || d.event === "infoDelivery")) {
      ready = true; clearInterval(poke);
      send({ event: "command", func: "addEventListener", args: ["onStateChange"] });
      send({ event: "command", func: "addEventListener", args: ["onError"] });
      if (o.volume != null) send({ event: "command", func: "setVolume", args: [Math.round(Math.max(0, Math.min(1, o.volume)) * 100)] });
      resolveReady();
    }
    if (d.event === "onError") fail(`YouTube: ${YT_ERRORS[d.info] || `error ${d.info}`} (${item.title})`);
    let ps = null;
    if (d.event === "onStateChange") ps = d.info;
    else if (d.event === "infoDelivery" && d.info && typeof d.info.playerState === "number") ps = d.info.playerState;
    if (ps == null || ps === state) return;
    state = ps;
    if (ps === 1) {
      clearTimeout(endTimer);
      if (!playingSeen && !o.captions) send({ event: "command", func: "unloadModule", args: ["captions"] }); // YouTube may auto-enable them
      playingSeen = true;
    }
    if (ps === 0) { // ended; a YouTube playlist briefly reports "ended" between its videos
      clearTimeout(endTimer);
      endTimer = setTimeout(() => { if (state === 0) api.onEnded?.(); }, st.kind === "playlist" ? 4000 : 300);
    }
  };
  addEventListener("message", onMsg);
  f.addEventListener("load", () => {
    send({ event: "listening" });
    poke = setInterval(() => send({ event: "listening" }), 400);
  });
  api.ready = withTimeout(readyP, 25000, "YouTube player (no internet connection?)");
  api.start = () => {
    let bufferingSince = 0;
    const t0 = Date.now();
    watch = setInterval(() => {
      if (!playingSeen && Date.now() - t0 > 20000) return fail(`YouTube video did not start within 20 s: ${item.title}`);
      if (state === 3) { bufferingSince ||= Date.now(); if (Date.now() - bufferingSince > 30000) fail(`YouTube buffering for 30 s: ${item.title}`); }
      else bufferingSince = 0;
    }, 2000);
  };
  api.dispose = () => {
    clearInterval(poke); clearInterval(watch); clearTimeout(endTimer);
    removeEventListener("message", onMsg);
    f.src = "about:blank"; root.remove();
  };
  return api;
}

function renderStreamUrl(item, ctx) {
  const st = item.stream || {};
  const probe = document.createElement("video");
  if (st.kind === "hls" && !probe.canPlayType("application/vnd.apple.mpegurl") && !probe.canPlayType("application/x-mpegURL")) {
    throw new Error(`This browser cannot play HLS (.m3u8) streams natively: ${item.title}`);
  }
  const media = { id: null, url: st.url, title: item.title, codec: null, duration: 0 };
  const r = renderVideo({ ...item, media }, { ...ctx, token: "" });
  return r;
}

// ------------------------------------------------------------- scan me
export function renderQrSlide(item, ctx) {
  const o = item.options || {};
  const root = el("div", "kp-item kp-qrs");
  if (o.accent) root.style.setProperty("--pa", o.accent);
  const code = el("div", "kp-qrs-code");
  code.appendChild(qrSvg(qrPayload(o), { ecc: "Q" })); // higher error correction: still scans at an angle / from afar
  const details = {
    link: o.url, text: "", contact: [o.name, o.phone, o.email, o.website].filter(Boolean).join("  ·  "),
    wifi: o.ssid ? `Network: ${o.ssid}${o.security !== "nopass" && o.password ? `   ·   Password: ${o.password}` : ""}` : "",
    whatsapp: o.wa_phone ? `WhatsApp ${o.wa_phone}` : "",
  }[o.kind] || "";
  const info = el("div", "kp-qrs-info", `${o.title ? `<h1>${esc(o.title)}</h1>` : ""}${o.subtitle ? `<h2>${esc(o.subtitle)}</h2>` : ""}
    <div class="cap"><span class="arrow"></span>${esc(o.caption || qrDefaultCaption(o.kind))}</div>
    ${details ? `<div class="det">${esc(details)}</div>` : ""}${o.kind === "text" && o.text ? `<p class="txt">${esc(o.text)}</p>` : ""}`);
  root.append(code, info);
  return { el: root, ready: Promise.resolve(), start() {}, dispose() { root.remove(); } };
}

// ---------------------------------------------------------------- capture card (HDMI input via USB, UVC)
/** Capture devices the browser can see. Labels are only filled in after camera permission (the kiosk grants it). */
export async function captureDevices() {
  if (!navigator.mediaDevices?.enumerateDevices) return [];
  return (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === "videoinput");
}

/** Linux and Chromium name the same card differently ("USB3. 0 capture: USB3. 0 captur" vs "USB3. 0 capture (534d:2109)"):
 *  compare the part before ":" or "(" only. */
export function captureKey(name) {
  return String(name || "").split(/[:(]/)[0].replace(/\s+/g, " ").trim().toLowerCase();
}

/** The device an item asks for (matched by name); an empty name means the first capture device. */
export function pickCapture(devices, want) {
  const w = captureKey(want);
  if (!w) return devices[0] || null;
  return devices.find((d) => { const k = captureKey(d.label); return k && (k === w || k.includes(w) || w.includes(k)); }) || null;
}

const CAPTURE_SIZE = { auto: [1920, 1080], "1080": [1920, 1080], "720": [1280, 720], "2160": [3840, 2160] };

export function renderCapture(item, ctx) {
  const fx = needsCanvas(item.options); // rotate a sideways source / trim black bars
  const o = item.options || {};
  const root = el("div", "kp-item kp-black kp-capture");
  if (ctx.preview) { // the admin's browser has no access to the TV's capture card
    root.innerHTML = `<div class="kp-capture-ph"><div class="ic">⎚</div><b>${esc(item.title || "Capture input")}</b>
      <span>Shows the live picture from ${esc(o.device || "the USB capture card")} on the TV</span></div>`;
    return { el: root, ready: Promise.resolve(), start() {}, dispose() { root.remove(); } };
  }
  const v = document.createElement("video");
  v.className = "kp-media-fill"; v.autoplay = true; v.playsInline = true;
  v.style.objectFit = o.fit === "cover" ? "cover" : o.fit === "stretch" ? "fill" : "contain";
  if (fx) v.style.opacity = "0"; // still decoding; the canvas shows the corrected picture
  root.appendChild(v);
  let view = null;
  const api = { el: root, onEnded: null, onError: null };
  let stream = null, watch = null, stall = null, disposed = false;
  const stop = () => { stream?.getTracks().forEach((t) => t.stop()); stream = null; };
  let failed = false;
  const fail = (msg) => { if (!disposed && !failed) { failed = true; api.onError?.(new Error(msg)); } };
  api.ready = (async () => {
    const devs = await captureDevices();
    const dev = pickCapture(devs, o.device);
    if (!dev) throw new Error(`Capture card not connected${o.device ? ` (${o.device})` : ""}: ${item.title}`);
    const [w, h] = CAPTURE_SIZE[o.resolution] || CAPTURE_SIZE.auto;
    const video = { deviceId: { exact: dev.deviceId }, width: { ideal: w }, height: { ideal: h }, frameRate: { ideal: 30 } };
    let audio = false;
    if (o.audio !== false) { // the card's own sound input belongs to the same physical device (same groupId)
      const all = (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === "audioinput");
      // same physical device: same groupId, or (PipeWire names it "<card> Analog Stereo") a label starting with the card's name
      const mics = all.filter((d) => d.groupId && d.groupId === dev.groupId);
      if (!mics.length && captureKey(dev.label)) mics.push(...all.filter((d) => d.deviceId !== "default" && captureKey(d.label).startsWith(captureKey(dev.label))));
      if (mics[0]) audio = { deviceId: { exact: mics[0].deviceId }, echoCancellation: false, noiseSuppression: false, autoGainControl: false };
    }
    const open = async () => {
      try { return await navigator.mediaDevices.getUserMedia({ video, audio }); }
      catch (e) {
        if (!audio || e.name === "NotReadableError") throw e;
        return await navigator.mediaDevices.getUserMedia({ video, audio: false }); // picture without sound beats nothing
      }
    };
    try { stream = await open(); }
    catch (e) {
      if (e.name !== "NotReadableError" || !ctx.freeCapture) throw new Error(`Cannot open the capture card (${e.name}): ${item.title}`);
      await ctx.freeCapture(); // busy: most likely the admin's live preview, which the server now stops
      await new Promise((r) => setTimeout(r, 1500));
      try { stream = await open(); }
      catch (e2) { throw new Error(`The capture card is in use by another program: ${item.title}`); }
    }
    if (disposed) { stop(); throw new Error("disposed"); }
    v.srcObject = stream;
    v.muted = !stream.getAudioTracks().length;
    v.volume = Math.max(0, Math.min(1, o.volume ?? 1));
    await withTimeout(new Promise((res) => v.readyState >= 2 ? res() : v.addEventListener("loadeddata", res, { once: true })), 8000, "capture card picture");
    try { await v.play(); } catch {}
    if (fx) view = mountCaptureView(root, v, o);
    if (o.skip_black !== false && await isBlack(v)) { stop(); throw new Error(`No picture on the capture input (nothing connected or switched off): ${item.title}`); }
  })();
  api.start = () => {
    const track = stream?.getVideoTracks()[0];
    track?.addEventListener("ended", () => fail(`Capture card disconnected: ${item.title}`));
    // frames stop arriving (card unplugged mid-stream, driver stalled): back to the playlist / schedule
    let lastFrame = Date.now();
    const onFrame = () => { lastFrame = Date.now(); if (!disposed) v.requestVideoFrameCallback(onFrame); };
    if (v.requestVideoFrameCallback) v.requestVideoFrameCallback(onFrame);
    stall = setInterval(() => { if (Date.now() - lastFrame > 8000) fail(`Capture video stopped: ${item.title}`); }, 2000);
    if (o.skip_black !== false) { // the source switched off while on air: go back to the playlist
      let blackSince = 0;
      watch = setInterval(async () => {
        if (await isBlack(v, 1)) { blackSince ||= Date.now(); if (Date.now() - blackSince > 10000) fail(`Capture input went dark: ${item.title}`); }
        else blackSince = 0;
      }, 3000);
    }
  };
  api.dispose = () => { disposed = true; clearInterval(watch); clearInterval(stall); view?.stop(); stop(); v.srcObject = null; root.remove(); };
  api.hasSound = () => !!stream?.getAudioTracks().length;
  return api;
}

/** True when the picture stays black or one flat colour (a card's blue/grey "no signal" screen), i.e. no source
 *  is sending a picture. */
async function isBlack(v, samples = 4) {
  const c = document.createElement("canvas"); c.width = 64; c.height = 36;
  const g = c.getContext("2d", { willReadFrequently: true });
  for (let i = 0; i < samples; i++) {
    if (i) await new Promise((r) => setTimeout(r, 700));
    try { g.drawImage(v, 0, 0, 64, 36); } catch { return false; }
    const d = g.getImageData(0, 0, 64, 36).data;
    let sum = 0, max = 0, min = 255;
    for (let k = 0; k < d.length; k += 4) { const y = (d[k] * 2 + d[k + 1] * 5 + d[k + 2]) >> 3; sum += y; if (y > max) max = y; if (y < min) min = y; }
    const dark = sum / (d.length / 4) <= 10 && max <= 40;
    const flat = max - min <= 12; // one colour over the whole frame: no real picture
    if (!dark && !flat) return false;
  }
  return true;
}

export function renderItem(item, ctx) {
  switch (item.type) {
    case "image": return renderImage(item, ctx);
    case "video": return renderVideo(item, ctx);
    case "clock": return renderClock(item, ctx);
    case "split": return renderSplit(item, ctx);
    case "promo": return renderPromo(item, ctx);
    case "youtube": return renderYouTube(item, ctx);
    case "qr": return renderQrSlide(item, ctx);
    case "capture": return renderCapture(item, ctx);
    default: throw new Error(`Unknown item type ${item.type}`);
  }
}
