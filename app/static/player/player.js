// KPCC Signage — playback engine.
// Runs unattended for weeks: every timer and media element is owned by the current
// item and released on dispose; failures skip forward; manifests apply at item boundaries.

import { renderItem, renderIdle, captureDevices, pickCapture } from "/static/shared/render.js";
import { mountFrame } from "/static/shared/design.js";
import { mountMusic } from "/static/shared/music.js";

const qs = new URLSearchParams(location.search);
const SCREEN = parseInt(qs.get("screen") || "1", 10);
const TOKEN = qs.get("token") || "";
const PREVIEW = qs.get("preview") === "1";
const PLAYLIST_OVERRIDE = qs.get("playlist");
const START_ITEM = qs.get("item"); // preview: start at this index
const HOLD = PREVIEW && qs.get("hold") === "1"; // preview: stay on one item
const START_ID = qs.get("item_id"); // preview: show this playlist item (by id)
const FOLLOW = PREVIEW && qs.get("follow") === "1"; // preview: mirror exactly what the TV shows
const CACHE_KEY = `kpcc-manifest-${SCREEN}`;
const stage = document.getElementById("stage");
const frame = mountFrame(stage); // persistent design zones; items play in frame.main
const zone = frame.main;
const music = mountMusic(stage);

const ctx = { token: TOKEN, preview: PREVIEW, boards: {}, report, online: isOnline,
  // the admin's Capture page may be previewing the card: the TV comes first
  freeCapture: () => postJSON(`/api/player/${SCREEN}/capture-release`, {}) };
const state = {
  manifest: null, pending: null, items: [], index: -1, current: null, layerSeq: 0,
  failures: 0, startedAt: Date.now(), itemStartedAt: 0, timer: null, advancing: false,
  errors: 0, lastError: null, videoStats: [], caps: null, connected: false, reloadAtBoundary: false,
  idle: false, history: [], following: false, followSeq: 0,
  bad: new Map(), // item id -> time it failed; skipped quietly for BAD_RETRY_MS, then retried
};
const BAD_RETRY_MS = 10 * 60 * 1000;
const CAPTURE_RETRY_MS = 60 * 1000; // a dark capture input (source off) is checked again every minute

let captureWarned = false;
const darkCaptures = new Set();
async function captureReady(item) {
  let devs = [];
  try { devs = await captureDevices(); } catch {}
  const named = devs.some((d) => d.label);
  const ok = devs.length > 0 && (!named || !!pickCapture(devs, item.options?.device));
  if (!ok && !captureWarned) { captureWarned = true; report("warning", `Capture card not connected: '${item.title}' is skipped until it is plugged in`); }
  if (ok) captureWarned = false;
  return ok;
}
if (PREVIEW) window.__kpcc = state; // lets UI tests read what the preview shows

function api(path) {
  const sep = path.includes("?") ? "&" : "?";
  return `${path}${sep}${TOKEN ? `token=${encodeURIComponent(TOKEN)}&` : ""}${PREVIEW ? "preview=1" : ""}`;
}

async function postJSON(path, body) {
  try {
    const r = await fetch(api(path), { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), keepalive: true });
    return await r.json().catch(() => null);
  } catch { return null; /* backend may be restarting — playback continues */ }
}

// After an update of the player files, reload at the next item boundary (never mid-video).
let assetsSeen = null;
function noteAssets(v) {
  if (!v) return;
  if (assetsSeen == null) { assetsSeen = v; return; }
  if (v !== assetsSeen && !state.reloadAtBoundary) { state.reloadAtBoundary = true; report("info", "KPCC was updated — reloading the player at the next item"); }
}

let reportBudget = 20;
setInterval(() => { reportBudget = 20; }, 60000);
function report(level, message, extra = {}) {
  state.errors += level === "error" ? 1 : 0;
  if (level !== "info") state.lastError = { level, message, ts: Date.now() };
  console[level === "error" ? "error" : "warn"]("[kpcc]", message);
  if (reportBudget-- > 0) postJSON(`/api/player/${SCREEN}/error`, { level, message, ...extra });
}
window.addEventListener("error", (e) => report("error", `Script error: ${e.message} (${e.filename}:${e.lineno})`));
window.addEventListener("unhandledrejection", (e) => report("error", `Unhandled: ${e.reason?.message || e.reason}`));

// ------------------------------------------------------------- manifest
async function fetchManifest() {
  const url = api(`/api/player/${SCREEN}/manifest${PLAYLIST_OVERRIDE ? `?playlist=${PLAYLIST_OVERRIDE}` : ""}`);
  const r = await fetch(url, { cache: "no-store" });
  if (!r.ok) throw new Error(`Manifest HTTP ${r.status}`);
  const m = await r.json();
  if (!PREVIEW) try { localStorage.setItem(CACHE_KEY, JSON.stringify(m)); } catch {}
  return m;
}

function applyTheme(m) {
  const scr = m.screen || {};
  stage.className = `kp-stage theme-${scr.theme || "corporate-dark"}`;
  const bg = scr.background || {};
  if (bg.type === "color" && bg.color) stage.style.setProperty("--bg", bg.color);
  else stage.style.removeProperty("--bg");
  document.body.classList.toggle("hide-cursor", !PREVIEW && scr.hide_cursor !== false);
}

function adopt(m) {
  state.bad.clear(); // new content: give every item a fresh chance
  const prevId = state.current?.item?.id;
  const samePlaylist = state.manifest?.playlist?.id === m.playlist?.id;
  state.manifest = m;
  ctx.boards = m.boards || {};
  let items = (m.items || []).slice();
  if (m.playlist?.shuffle) items = shuffle(items);
  state.items = items;
  // continue after the item currently on screen when the playlist was only edited
  const pos = samePlaylist && prevId != null ? items.findIndex((i) => i.id === prevId) : -1;
  state.index = pos >= 0 ? pos : -1;
  state.failures = 0;
  if (state.fb && state.fb.id !== m.fallback?.playlist?.id) state.fb = null;
  applyTheme(m);
  frame.apply(ctx.designOverride || m.design, ctx);
  music.apply(ctx.musicOverride !== undefined ? ctx.musicOverride : m.music, ctx);
}

// ------------------------------------------------------------- internet
// The backend checks from the signage PC whether YouTube is reachable. Cached for 20 s.
const net = { online: true, at: 0, pending: null, announced: false };
async function isOnline() {
  if (!navigator.onLine) return false;
  if (Date.now() - net.at < 20000) return net.online;
  if (!net.pending) {
    net.pending = fetch(api(`/api/player/${SCREEN}/net`), { cache: "no-store" })
      .then((r) => r.json()).then((d) => { net.online = d.online !== false; })
      .catch(() => {}) // backend unreachable: keep the last answer
      .finally(() => { net.at = Date.now(); net.pending = null; });
  }
  await net.pending;
  return net.online;
}

function shuffle(a) {
  for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; }
  return a;
}

async function onManifestEvent(version) {
  if (state.manifest && state.manifest.version === version) return;
  try {
    const m = await fetchManifest();
    if (state.manifest && m.version === state.manifest.version) return;
    if (!state.manifest || state.idle || !state.current) { adopt(m); if (state.idle) advance(); return; }
    state.pending = m; // apply at the next item boundary — never cut an item short
  } catch (e) { report("warning", `Could not fetch updated manifest: ${e.message}`); }
}

// ----------------------------------------------------------------- engine
function clearTimer() { if (state.timer) { clearTimeout(state.timer); state.timer = null; } }

function scheduleEnd(ms) {
  clearTimer();
  if (HOLD || state.following) return;
  state.timer = setTimeout(() => advance(), ms);
}

/** Tries the items of `list` from `pos.index` on; shows the first that can play. */
async function tryItems(list, pos, direction) {
  const n = list.length;
  const res = { ok: false, offlineSkips: 0, captureSkips: 0 };
  for (let attempt = 0; attempt < n; attempt++) {
    pos.index = ((pos.index + direction) % n + n) % n;
    direction = 1;
    const item = list[pos.index];
    const failedAt = state.bad.get(item.id);
    if (failedAt && Date.now() - failedAt < (item.type === "capture" ? CAPTURE_RETRY_MS : BAD_RETRY_MS)) continue; // quarantined
    if (item.type === "capture" && !PREVIEW && !(await captureReady(item))) { res.captureSkips++; continue; } // card unplugged: skip quietly
    if (item.type === "youtube" && !(await isOnline())) { // no internet: skip at once, no error, retry next loop
      res.offlineSkips++;
      if (!net.announced) { net.announced = true; report("warning", "No internet: YouTube slides are skipped until the connection returns"); }
      continue;
    }
    if (item.type === "youtube") net.announced = false;
    const ok = await show(item);
    if (ok && item.type === "capture") darkCaptures.delete(item.id);
    if (ok) { state.failures = 0; state.bad.delete(item.id); res.ok = true; return res; }
    state.bad.set(item.id, Date.now());
    state.failures++;
  }
  return res;
}

async function advance(direction = 1) {
  if (state.advancing) return;
  state.advancing = true;
  clearTimer();
  try {
    if (state.reloadAtBoundary && !PREVIEW) { location.reload(); return; }
    if (state.pending) { adopt(state.pending); state.pending = null; }
    const n = state.items.length;
    // the playlist on air is always tried first, so the TV returns to it as soon as it can play again
    const main = n ? await tryItems(state.items, state, direction) : { ok: false, offlineSkips: 0, captureSkips: 0 };
    if (main.ok) {
      if (state.fb) { report("info", `Back to '${state.manifest?.playlist?.name || "the playlist"}'`); state.fb = null; }
      return;
    }
    // nothing in it can play (capture card unplugged or dark, no internet for YouTube…): play what the
    // schedule would play without it — the time slot under an override, or the screen's default playlist
    const fb = state.manifest?.fallback;
    if (fb?.items?.length && !PREVIEW && !state.following) {
      if (!state.fb) {
        state.fb = { index: -1, id: fb.playlist?.id };
        report("info", `Nothing in '${state.manifest?.playlist?.name || "the playlist"}' can play right now: showing '${fb.playlist?.name}' until it can`);
      }
      const r = await tryItems(fb.items, state.fb, 1);
      if (r.ok) return;
    }
    if (!n) { showIdle("No content scheduled"); return; }
    const waitingCapture = main.captureSkips || state.items.every((x) => x.type === "capture");
    showIdle(main.offlineSkips ? "Waiting for internet" : waitingCapture ? "Waiting for the capture input" : "All items failed — retrying shortly");
    if (!state.following) state.timer = setTimeout(() => advance(), main.offlineSkips ? 20000 : waitingCapture ? 15000 : 30000);
  } finally {
    state.advancing = false;
  }
}

function transitionOf(item) {
  return { name: item?.transition || "fade", ms: Math.max(0, item?.transition_ms ?? 900) };
}

async function show(item) {
  let r;
  try {
    r = renderItem(item, ctx);
  } catch (e) {
    report("error", `Cannot render item '${item.title}': ${e.message}`, { item_id: item.id });
    return false;
  }
  const layer = document.createElement("div");
  const tr = transitionOf(item);
  layer.className = `kp-layer tr-${tr.name} kp-enter`;
  layer.style.setProperty("--tr-ms", `${tr.ms}ms`);
  layer.style.zIndex = String(++state.layerSeq % 1000 + 1);
  layer.appendChild(r.el);
  layer.style.visibility = "hidden";
  zone.appendChild(layer);
  try {
    await r.ready;
  } catch (e) {
    if (item.type === "capture" && /^No picture/.test(e.message)) { // source off: normal, say so once
      if (!darkCaptures.has(item.id)) { darkCaptures.add(item.id); report("info", e.message, { item_id: item.id }); }
    }
    else report("error", e.message, { item_id: item.id, media_id: item.media?.id });
    r.dispose();
    layer.remove();
    return false;
  }
  const prev = state.current;
  state.current = { item, r, layer };
  state.idle = false;
  state.itemStartedAt = Date.now();
  layer.style.visibility = "";
  void layer.offsetWidth; // commit the enter state before animating
  layer.classList.add("kp-active");
  frame.apply(ctx.designOverride || state.manifest?.designs?.[item.design_ref] || state.manifest?.design, ctx); // queued playlists keep their own design
  frame.takeover(item.options?.frame === "full", item.type === "qr");
  music.duck(((item.type === "video" || item.type === "youtube") && item.options?.muted === false) || !!r.hasSound?.());
  r.start?.();
  if (prev) retire(prev, tr);
  const isVideo = item.type === "video";
  const isStream = item.type === "youtube" || item.type === "capture";
  r.onError = (e) => {
    report("error", e.message, { item_id: item.id, media_id: item.media?.id });
    state.bad.set(item.id, Date.now());
    recordVideo(r);
    if (state.current?.r === r && !state.following && !HOLD) advance();
  };
  r.onEnded = () => { recordVideo(r); if (state.current?.r === r && !state.following && !HOLD) advance(); };
  let ms = null;
  if (isStream) ms = item.duration ? item.duration * 1000 : null; // empty = until the video ends; live keeps playing
  else if (!isVideo) ms = (item.duration || 10) * 1000;
  else {
    const cap = item.options?.max_seconds || 0;
    const fixed = item.duration || 0;
    const lim = [fixed, cap].filter((x) => x > 0);
    if (lim.length) ms = Math.min(...lim) * 1000;
    else ms = null; // play to the end; stall watchdog + safety timer below
    const dur = item.media?.duration || 0;
    const safety = ((dur || 600) * (item.options?.plays || 1) + 30) * 1000;
    if (ms == null && !state.following && !HOLD) state.timer = setTimeout(() => { report("warning", `Video exceeded expected length, skipping: ${item.title}`); recordVideo(r); advance(); }, safety);
  }
  if (ms != null) scheduleEnd(ms);
  preloadNext();
  heartbeat();
  return true;
}

function retire(prev, tr) {
  prev.layer.classList.remove("kp-enter");
  prev.layer.classList.add("kp-leave", `tr-${tr.name}`);
  prev.layer.style.setProperty("--tr-ms", `${tr.ms}ms`);
  void prev.layer.offsetWidth;
  prev.layer.classList.add("kp-active");
  if (prev.item?.type === "video") recordVideo(prev.r);
  setTimeout(() => { prev.r.dispose(); prev.layer.remove(); }, tr.ms + 80);
}

function recordVideo(r) {
  if (!r?.stats || r._recorded) return;
  r._recorded = true;
  const s = r.stats();
  s.ts = Date.now();
  state.videoStats.unshift(s);
  state.videoStats.length = Math.min(state.videoStats.length, 10);
}

const preloaded = new Map();
function preloadNext() {
  // Warm the cache for the next image only. Videos are never preloaded: decoding two
  // 4K streams at once would exceed what HD Graphics 530 can do smoothly.
  const n = state.items.length;
  if (n < 2) return;
  const next = state.items[(state.index + 1) % n];
  for (const [k, img] of preloaded) { if (k !== next.id) { img.src = ""; preloaded.delete(k); } }
  const media = next.type === "image" || (next.media && next.media.kind === "image") ? next.media : null;
  if (!media || preloaded.has(next.id)) return;
  const img = new Image();
  img.decoding = "async";
  img.src = TOKEN ? `${media.url}?token=${encodeURIComponent(TOKEN)}` : media.url;
  img.decode?.().catch(() => {});
  preloaded.set(next.id, img);
}

function showIdle(reason) {
  const m = state.manifest || {};
  const r = renderIdle(m, ctx);
  const layer = document.createElement("div");
  layer.className = "kp-layer tr-fade kp-enter";
  layer.style.setProperty("--tr-ms", "800ms");
  layer.style.zIndex = String(++state.layerSeq % 1000 + 1);
  layer.appendChild(r.el);
  zone.appendChild(layer);
  void layer.offsetWidth;
  layer.classList.add("kp-active");
  const prev = state.current;
  state.current = { item: { id: null, type: "idle", title: reason }, r, layer };
  state.idle = true;
  frame.takeover(true);
  music.duck(false);
  if (prev) retire(prev, { name: "fade", ms: 800 });
  heartbeat();
}

// -------------------------------------------------------------- commands
function identify() {
  const m = state.manifest || {};
  const box = document.createElement("div");
  box.className = "kp-identify";
  box.innerHTML = `<b>${SCREEN}</b><span>${(m.screen?.name || "Screen").replace(/[<>&]/g, "")}</span>`;
  stage.appendChild(box);
  setTimeout(() => box.remove(), 8000);
}

async function onCommand(c) {
  if (PREVIEW) return;
  switch (c.cmd) {
    case "reload": location.reload(); break;
    case "next": advance(1); break;
    case "previous": advance(-1); break;
    case "identify": identify(); break;
    case "apply_now":
      try { adopt(await fetchManifest()); state.index = -1; state.pending = null; advance(); } catch (e) { report("error", e.message); }
      break;
  }
}

// ------------------------------------------------------------- telemetry
async function capabilities() {
  if (state.caps || !navigator.mediaCapabilities) return state.caps;
  const tests = {
    "H.264 1080p30": ['video/mp4; codecs="avc1.640028"', 1920, 1080, 30, 8e6],
    "H.264 4K30": ['video/mp4; codecs="avc1.640033"', 3840, 2160, 30, 40e6],
    "H.264 4K60": ['video/mp4; codecs="avc1.640034"', 3840, 2160, 60, 60e6],
    "HEVC 4K30": ['video/mp4; codecs="hvc1.1.6.L150.B0"', 3840, 2160, 30, 30e6],
    "VP9 1080p30": ['video/webm; codecs="vp09.00.40.08"', 1920, 1080, 30, 8e6],
    "VP9 4K30": ['video/webm; codecs="vp09.00.51.08"', 3840, 2160, 30, 30e6],
    "AV1 4K30": ['video/mp4; codecs="av01.0.12M.08"', 3840, 2160, 30, 20e6],
  };
  const out = {};
  for (const [k, [contentType, width, height, framerate, bitrate]] of Object.entries(tests)) {
    try {
      const r = await navigator.mediaCapabilities.decodingInfo({ type: "file", video: { contentType, width, height, framerate, bitrate } });
      out[k] = { supported: r.supported, smooth: r.smooth, powerEfficient: r.powerEfficient };
    } catch { out[k] = { supported: false }; }
  }
  state.caps = out;
  return out;
}

let hbTimer = null;
function heartbeat() {
  if (PREVIEW) return;
  clearTimeout(hbTimer);
  hbTimer = setTimeout(heartbeat, 15000);
  const c = state.current;
  const mem = performance.memory ? { used: performance.memory.usedJSHeapSize, total: performance.memory.totalJSHeapSize, limit: performance.memory.jsHeapSizeLimit } : null;
  if (mem && mem.used > 1.2e9 && !state.reloadAtBoundary) {
    state.reloadAtBoundary = true;
    report("warning", `JS heap at ${(mem.used / 1e6) | 0} MB — reloading at next item`);
  }
  postJSON(`/api/player/${SCREEN}/heartbeat`, {
    state: state.idle ? "idle" : c ? "playing" : "starting",
    item: c ? { id: c.item.id, type: c.item.type, title: c.item.title, index: state.index, count: state.items.length,
      started_at: state.itemStartedAt, duration: c.item.duration, media_id: c.item.media?.id } : null,
    // while the playlist on air cannot play, the TV shows the schedule's fallback: report that one
    playlist: state.fb && state.manifest?.fallback?.playlist
      ? { ...state.manifest.fallback.playlist, fallback_for: state.manifest?.playlist?.name || null }
      : state.manifest?.playlist || null,
    manifest_version: state.manifest?.version,
    pending_update: !!state.pending, uptime: (Date.now() - state.startedAt) / 1000,
    memory: mem, viewport: { w: innerWidth, h: innerHeight, dpr: devicePixelRatio },
    screen: { w: screen.width, h: screen.height, left: screen.availLeft, top: screen.availTop },
    errors: state.errors, last_error: state.lastError, video_stats: state.videoStats.slice(0, 5),
    connected: state.connected, capabilities: state.caps, user_agent: navigator.userAgent, music: music.current(),
    timezone: Intl.DateTimeFormat().resolvedOptions().timeZone, visibility: document.visibilityState,
  }).then((r) => noteAssets(r?.assets));
}

// --------------------------------------------------------- maintenance
function dailyChecks() {
  const r = state.manifest?.screen?.restart || {};
  const now = new Date();
  const hm = `${String(now.getHours()).padStart(2, "0")}:${String(now.getMinutes()).padStart(2, "0")}`;
  if (!PREVIEW && r.daily_reload && hm === r.daily_reload && Date.now() - state.startedAt > 10 * 60000) {
    state.reloadAtBoundary = true;
  }
}
setInterval(dailyChecks, 30000);

let cursorTimer;
addEventListener("mousemove", () => {
  if (PREVIEW || state.manifest?.screen?.hide_cursor === false) return;
  document.body.classList.remove("hide-cursor");
  clearTimeout(cursorTimer);
  cursorTimer = setTimeout(() => document.body.classList.add("hide-cursor"), 3000);
});
addEventListener("contextmenu", (e) => e.preventDefault());
// If the browser ever marks the signage page hidden, timers get throttled: make it visible in the logs.
document.addEventListener("visibilitychange", () => {
  if (!PREVIEW && document.visibilityState === "hidden") report("warning", "Player page was marked hidden by the browser (window covered or minimised)");
  heartbeat();
});

// ------------------------------------------------------------ events
function connect() {
  const es = new EventSource(api(`/api/player/${SCREEN}/events`));
  let offline = null;
  es.addEventListener("hello", () => {
    state.connected = true;
    offline?.remove();
    if (state.manifest) onManifestEvent("__resync__");
    heartbeat();
  });
  es.addEventListener("manifest", (e) => { if (!PLAYLIST_OVERRIDE && !state.following) onManifestEvent(JSON.parse(e.data).version); });
  es.addEventListener("command", (e) => onCommand(JSON.parse(e.data)));
  es.addEventListener("now", (e) => followTo(JSON.parse(e.data)));
  es.onerror = () => {
    state.connected = false;
    if (!offline && !PREVIEW) {
      offline = document.createElement("div");
      offline.className = "kp-offline";
      offline.title = "Backend unreachable — playing cached content";
      stage.appendChild(offline);
    }
  };
}

// ---------------------------------------------------------- follow the TV
// Overview / Live Preview: show the item the TV shows, at the same position, instead of an own loop.
async function followTo(now) {
  if (!FOLLOW || !now) return;
  if (!now.live || now.item_id == null) {
    if (state.following) { state.following = false; setBadge(); advance(); }
    return;
  }
  const seq = ++state.followSeq;
  const wasFollowing = state.following;
  state.following = true;
  setBadge();
  if (!state.manifest || state.manifest.version !== now.manifest_version) {
    try { const m = await fetchManifest(); if (seq !== state.followSeq) return; adopt(m); state.pending = null; } catch { /* keep the old one */ }
  }
  const idx = state.items.findIndex((i) => i.id === now.item_id);
  if (idx < 0) return;
  const elapsed = Math.max(0, now.elapsed || 0);
  const cur = state.current;
  if (wasFollowing && cur?.item?.id === now.item_id) { // same item: only correct a drifting video
    const v = cur.r?.video;
    if (v && Math.abs(v.currentTime - elapsed) > 2 && elapsed < (v.duration || Infinity)) v.currentTime = elapsed;
    return;
  }
  let item = state.items[idx];
  if (item.type === "youtube") item = { ...item, options: { ...item.options, start: (item.options?.start || 0) + Math.floor(elapsed) } };
  while (state.advancing) await new Promise((r) => setTimeout(r, 50));
  if (seq !== state.followSeq) return;
  state.advancing = true;
  clearTimer();
  try {
    state.index = idx;
    const ok = await show(item);
    const v = ok && state.current?.r?.video;
    if (v && elapsed > 0.5) { const seek = () => { try { v.currentTime = Math.min(elapsed + 0.3, (v.duration || elapsed + 1) - 0.2); } catch {} }; v.readyState >= 1 ? seek() : v.addEventListener("loadedmetadata", seek, { once: true }); }
  } finally { state.advancing = false; }
}

let badgeEl = null;
function setBadge() {
  if (!badgeEl) return;
  badgeEl.textContent = !FOLLOW ? (PLAYLIST_OVERRIDE ? "PLAYLIST PREVIEW" : "LIVE PREVIEW")
    : state.following ? "LIVE · IN SYNC WITH TV" : "PREVIEW · TV NOT PLAYING";
  badgeEl.classList.toggle("sync", FOLLOW && state.following);
}

// Admin design editor: apply an unsaved design to this preview without saving it.
if (PREVIEW) {
  addEventListener("message", (e) => {
    if (e.origin !== location.origin || !e.data) return;
    if (e.data.type === "kpcc-music") { ctx.musicOverride = e.data.music; music.apply(e.data.music, ctx); return; }
    if (e.data.type !== "kpcc-design") return;
    Object.assign(ctx.boards, e.data.boards || {});
    ctx.designOverride = e.data.design;
    frame.apply(e.data.design, ctx);
  });
}

// ------------------------------------------------------------------ boot
async function boot() {
  if (PREVIEW) {
    badgeEl = document.createElement("div");
    badgeEl.className = "kp-preview-badge";
    document.body.appendChild(badgeEl);
    setBadge();
  }
  let m = null;
  for (let attempt = 0; !m; attempt++) {
    try { m = await fetchManifest(); }
    catch (e) {
      const cached = !PREVIEW && localStorage.getItem(CACHE_KEY);
      if (cached) { m = JSON.parse(cached); report("warning", "Backend unreachable at start — using cached playlist"); break; }
      if (attempt === 0) showIdle("Waiting for server");
      await new Promise((r) => setTimeout(r, Math.min(10000, 1000 * 2 ** attempt)));
    }
  }
  try { await document.fonts.ready; } catch {}
  adopt(m);
  connect();
  if (START_ID != null) { // preview one item by its id (indexes shift when items are disabled or missing)
    const idx = state.items.findIndex((i) => String(i.id) === START_ID || String(i.id).startsWith(`${START_ID}:`));
    if (idx < 0) showIdle("This item is not in the saved playlist (save first, or it is disabled)");
    else { state.index = idx; state.advancing = true; try { if (!(await show(state.items[idx]))) showIdle(`This item cannot be shown: ${state.lastError?.message || "see System Logs"}`); } finally { state.advancing = false; } }
  } else if (FOLLOW) {
    let now = null;
    try { now = await (await fetch(api(`/api/player/${SCREEN}/now`), { cache: "no-store" })).json(); } catch {}
    if (now?.live) await followTo(now); else { setBadge(); state.index = -1; advance(); }
  } else {
    state.index = START_ITEM != null ? parseInt(START_ITEM, 10) - 1 : -1;
    advance();
  }
  capabilities().then(() => heartbeat());
}

boot();
