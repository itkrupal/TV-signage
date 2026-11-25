// KPCC Signage — background music under the playlist.
// Tracks are library audio files (<audio>) or YouTube links. YouTube's terms require its player to stay
// visible, so a YouTube track shows a small player in a corner instead of playing hidden.
// While an item with its own sound plays (video / YouTube with sound) the music pauses ("ducks").

import { youtubeEmbedUrl } from "./render.js";

const tok = (url, ctx) => (url && ctx.token ? `${url}${url.includes("?") ? "&" : "?"}token=${encodeURIComponent(ctx.token)}` : url);
const YT_HOST = /(^|\.)youtube(-nocookie)?\.com$/;

// Where the music was, so a page reload (daily refresh, update, restart) continues instead of starting over.
const SAVE_KEY = "kpcc-music-position";
function loadPos(k) {
  try { const p = JSON.parse(localStorage.getItem(SAVE_KEY) || "null"); return p && p.key === k ? p : null; } catch { return null; }
}

export function mountMusic(stage) {
  let key = "", cfg = null, ctx = null, order = [], pos = -1, cur = null, ducked = false, gen = 0, retry = null, saver = null, resume = null;
  const savePos = () => {
    if (!cur || ctx?.preview) return;
    try { localStorage.setItem(SAVE_KEY, JSON.stringify({ key, track: cur.t.id, t: cur.time(), at: Date.now() })); } catch {}
  };
  addEventListener("pagehide", savePos);
  const badge = document.createElement("div");
  badge.className = "km-badge";

  function stopCurrent() {
    clearTimeout(retry);
    if (!cur) return;
    const c = cur; cur = null;
    c.dispose();
  }

  function fileTrack(t, g, startAt = 0) {
    const a = new Audio();
    a.preload = "auto";
    a.src = tok(t.url, ctx);
    a.volume = cfg.volume;
    a.muted = !!ctx.preview;
    if (startAt > 1) a.addEventListener("loadedmetadata", () => { if (startAt < (a.duration || Infinity) - 5) a.currentTime = startAt; }, { once: true });
    let fade = null;
    // smooth, small volume steps: big jumps in an audio element's volume can be heard as clicks
    const rampTo = (target, ms, then) => {
      clearInterval(fade);
      const from = a.volume, steps = Math.max(1, Math.round(ms / 20)); let i = 0;
      fade = setInterval(() => { i++; const x = i / steps; a.volume = Math.max(0, Math.min(1, from + (target - from) * (x * x * (3 - 2 * x))));
        if (i >= steps) { clearInterval(fade); then?.(); } }, 20);
    };
    const api = {
      t,
      time: () => a.currentTime || 0,
      play() { a.play().catch((e) => { if (e.name !== "AbortError") { ctx.report?.("warning", `Background music cannot play: ${t.title} (${e.message})`); setTimeout(() => g === gen && next(), 3000); } }); },
      duck(on) {
        if (on) rampTo(0, 900, () => a.pause());
        else { a.volume = 0; api.play(); rampTo(cfg.volume, 1500); }
      },
      dispose() { clearInterval(fade); try { a.pause(); } catch {} a.removeAttribute("src"); try { a.load(); } catch {} },
    };
    a.addEventListener("ended", () => g === gen && next());
    a.addEventListener("error", () => { ctx.report?.("warning", `Background music file failed: ${t.title}`); setTimeout(() => g === gen && next(), 1000); });
    return api;
  }

  function youtubeTrack(t, g, startAt = 0) {
    const box = document.createElement("div");
    box.className = `km-yt pos-${cfg.player_position || "bl"}`;
    const f = document.createElement("iframe");
    f.allow = "autoplay; encrypted-media";
    f.referrerPolicy = "strict-origin-when-cross-origin";
    const t0 = Date.now();
    f.src = youtubeEmbedUrl(t.stream, { start: Math.floor(startAt) }, { muted: !!ctx.preview, origin: location.origin }).replace("controls=0", "controls=0&loop=0");
    box.appendChild(f);
    stage.appendChild(box);
    let poke = null, state = null, started = false, watchdog = null;
    const send = (func, args = []) => { try { f.contentWindow?.postMessage(JSON.stringify({ event: "command", func, args, id: 7, channel: "widget" }), "*"); } catch {} };
    const onMsg = (e) => {
      if (e.source !== f.contentWindow) return;
      try { if (!YT_HOST.test(new URL(e.origin).hostname)) return; } catch { return; }
      let d; try { d = typeof e.data === "string" ? JSON.parse(e.data) : e.data; } catch { return; }
      if (!d?.event) return;
      if (!started && (d.event === "onReady" || d.event === "initialDelivery" || d.event === "infoDelivery")) {
        started = true; clearInterval(poke);
        send("addEventListener", ["onStateChange"]); send("addEventListener", ["onError"]);
        send("setVolume", [Math.round(cfg.volume * 100)]);
        if (ducked) send("pauseVideo");
      }
      if (d.event === "onError") { ctx.report?.("warning", `Background music (YouTube) cannot play: ${t.title}`); g === gen && next(); }
      const ps = d.event === "onStateChange" ? d.info : d.info?.playerState;
      if (typeof ps === "number" && ps !== state) {
        state = ps;
        if (ps === 0 && t.stream.kind !== "playlist") g === gen && next();
      }
    };
    addEventListener("message", onMsg);
    f.addEventListener("load", () => { poke = setInterval(() => { try { f.contentWindow?.postMessage(JSON.stringify({ event: "listening", id: 7, channel: "widget" }), "*"); } catch {} }, 400); });
    watchdog = setTimeout(() => { if (!started && g === gen) { ctx.report?.("warning", "Background music (YouTube) did not load — skipping"); next(); } }, 25000);
    return {
      t,
      time: () => startAt + (Date.now() - t0) / 1000,
      play() { send("playVideo"); },
      duck(on) { send(on ? "pauseVideo" : "playVideo"); box.classList.toggle("paused", on); },
      dispose() { clearInterval(poke); clearTimeout(watchdog); removeEventListener("message", onMsg); f.src = "about:blank"; box.remove(); },
    };
  }

  async function next(skipped = 0) {
    stopCurrent();
    if (!cfg) return;
    const g = gen;
    if (skipped >= order.length) { retry = setTimeout(() => g === gen && next(), 30000); return; } // nothing playable now
    pos = (pos + 1) % order.length;
    if (pos === 0 && cfg.shuffle) order.sort(() => Math.random() - 0.5);
    let t = order[pos], startAt = 0;
    if (resume) { // continue where the music was before the page reloaded
      const i = order.findIndex((x) => x.id === resume.track);
      if (i >= 0) { pos = i; t = order[i]; startAt = resume.t + (Date.now() - resume.at) / 1000; }
      resume = null;
    }
    if (t.kind === "youtube" && ctx.online && !(await ctx.online())) return next(skipped + 1);
    if (g !== gen) return;
    cur = t.kind === "youtube" ? youtubeTrack(t, g, startAt) : fileTrack(t, g, startAt);
    if (!ducked) cur.play();
    badge.textContent = `♪ ${t.title}`;
  }

  return {
    apply(music, c) {
      const k = JSON.stringify(music || null);
      if (k === key) return;
      key = k; gen++;
      stopCurrent();
      badge.remove();
      cfg = music && music.tracks?.length ? music : null;
      ctx = c;
      if (!cfg) return;
      order = cfg.tracks.slice();
      if (cfg.shuffle) order.sort(() => Math.random() - 0.5);
      pos = -1;
      const saved = !ctx.preview && loadPos(key);
      resume = saved && Date.now() - saved.at < 6 * 3600 * 1000 ? saved : null;
      clearInterval(saver);
      if (!ctx.preview) saver = setInterval(savePos, 5000);
      if (ctx.preview) stage.appendChild(badge); // previews are silent: show what would be playing
      next();
    },
    // pause the music while the slide on screen has its own sound
    duck(on) {
      on = !!on && cfg?.duck !== false;
      if (on === ducked) return;
      ducked = on;
      cur?.duck(on);
    },
    current() { return cur ? { title: cur.t.title, kind: cur.t.kind, ducked, position: Math.round(cur.time()) } : null; },
  };
}
