// KPCC Signage admin — shared UI primitives, API client and live event bus.
import { h, html, render, useState, useEffect, useRef, useMemo, useCallback } from "/static/vendor/preact-htm.mjs";
export { h, html, render, useState, useEffect, useRef, useMemo, useCallback };

// ------------------------------------------------------------------ bus
const listeners = new Map();
export const bus = {
  on(ev, fn) { if (!listeners.has(ev)) listeners.set(ev, new Set()); listeners.get(ev).add(fn); return () => listeners.get(ev).delete(fn); },
  emit(ev, data) { listeners.get(ev)?.forEach((fn) => { try { fn(data); } catch (e) { console.error(e); } }); },
};
export function useBus(ev, fn, deps = []) { useEffect(() => bus.on(ev, fn), deps); }

// ------------------------------------------------------------------ api
export class ApiError extends Error { constructor(msg, status, data) { super(msg); this.status = status; this.data = data; } }

export async function api(method, path, body, { quiet = false } = {}) {
  const opts = { method, headers: {}, credentials: "same-origin" };
  if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
  let r;
  try { r = await fetch(path, opts); }
  catch (e) { if (!quiet) toast("Cannot reach the KPCC server", "error"); throw new ApiError("Network error", 0); }
  let data = null;
  try { data = await r.json(); } catch {}
  if (r.status === 401 && !path.startsWith("/api/auth/")) { bus.emit("unauthorized"); throw new ApiError("Signed out", 401); }
  if (!r.ok) {
    const msg = data?.error || `Request failed (${r.status})`;
    if (data?.must_change) bus.emit("must-change");
    if (!quiet) toast(msg, "error");
    throw new ApiError(msg, r.status, data);
  }
  return data;
}
export const GET = (p, o) => api("GET", p, undefined, o);
export const POST = (p, b, o) => api("POST", p, b ?? {}, o);
export const PUT = (p, b, o) => api("PUT", p, b, o);
export const PATCH = (p, b, o) => api("PATCH", p, b, o);
export const DEL = (p, o) => api("DELETE", p, undefined, o);

export function useApi(path, deps = []) {
  const [state, set] = useState({ data: null, error: null, loading: true });
  const load = useCallback(async () => {
    if (!path) return;
    try { const data = await GET(path, { quiet: true }); set({ data, error: null, loading: false }); }
    catch (e) { set((s) => ({ ...s, error: e.message, loading: false })); }
  }, [path]);
  useEffect(() => { load(); }, [path, ...deps]);
  return { ...state, reload: load, setData: (fn) => set((s) => ({ ...s, data: typeof fn === "function" ? fn(s.data) : fn })) };
}

// --------------------------------------------------------------- toasts
let toastSeq = 0;
export function toast(message, kind = "ok", ms = 3800) { bus.emit("toast", { id: ++toastSeq, message, kind, ms }); }
export function Toasts() {
  const [items, setItems] = useState([]);
  useBus("toast", (t) => {
    setItems((a) => [...a.slice(-3), t]);
    setTimeout(() => setItems((a) => a.filter((x) => x.id !== t.id)), t.ms);
  });
  return html`<div class="toasts">${items.map((t) => html`<div key=${t.id} class="toast ${t.kind}">
    <${Icon} name=${t.kind === "error" ? "alert" : t.kind === "warn" ? "alert" : "check"} size=${16}/><span>${t.message}</span></div>`)}</div>`;
}

// ---------------------------------------------------------------- icons
const P = {
  overview: "M3 13h8V3H3zm0 8h8v-6H3zm10 0h8V11h-8zm0-18v6h8V3z",
  preview: "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z|c12,12,3",
  display: "M3 4h18v12H3z|M8 20h8|M12 16v4",
  media: "M3 5h18v14H3z|M3 16l5-5 4 4 3-3 6 6|c8.5,9,1.5",
  playlist: "M4 6h12|M4 12h12|M4 18h8|M18 15v6l4-3z",
  clock: "c12,12,9|M12 7v5l3 2",
  calendar: "M4 5h16v16H4z|M4 10h16|M9 3v4|M15 3v4",
  settings: "c12,12,3|M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
  logs: "M5 4h14v16H5z|M8 8h8|M8 12h8|M8 16h5",
  pulse: "M3 12h4l3-8 4 16 3-8h4",
  play: "M7 4l13 8-13 8z",
  stop: "M6 6h12v12H6z",
  restart: "M3 12a9 9 0 1 0 3-6.7|M3 4v5h5",
  plus: "M12 5v14|M5 12h14",
  trash: "M4 7h16|M10 11v6|M14 11v6|M6 7l1 13h10l1-13|M9 7V4h6v3",
  edit: "M4 20h4L19 9l-4-4L4 16z|M14 6l4 4",
  copy: "M8 8h12v12H8z|M4 16V4h12",
  upload: "M12 16V4|M7 9l5-5 5 5|M4 20h16",
  download: "M12 4v12|M7 11l5 5 5-5|M4 20h16",
  search: "c11,11,7|M20 20l-4-4",
  grip: "c9,6,1|c15,6,1|c9,12,1|c15,12,1|c9,18,1|c15,18,1",
  check: "M4 12l5 5L20 6",
  x: "M6 6l12 12|M18 6L6 18",
  alert: "M12 3l10 18H2z|M12 10v5|M12 18v.01",
  info: "c12,12,9|M12 11v6|M12 7v.01",
  star: "M12 3l2.8 5.8 6.2.9-4.5 4.4 1 6.3L12 17.5 6.5 20.4l1-6.3L3 9.7l6.2-.9z",
  image: "M3 5h18v14H3z|c8.5,9.5,1.5|M21 15l-5-5L5 19",
  video: "M3 6h13v12H3z|M16 10l5-3v10l-5-3z",
  split: "M3 4h18v16H3z|M14 4v16",
  promo: "M3 4h18v16H3z|M12 4v16|M15 9h3|M15 12h3",
  folder: "M3 6h6l2 2h10v11H3z",
  refresh: "M20 11a8 8 0 0 0-14.9-3.5|M4 4v4h4|M4 13a8 8 0 0 0 14.9 3.5|M20 20v-4h-4",
  logout: "M15 4h4v16h-4|M10 17l5-5-5-5|M15 12H3",
  key: "c8,15,4|M11 12l9-9|M17 6l3 3",
  menu: "M4 6h16|M4 12h16|M4 18h16",
  skip: "M5 5l10 7-10 7z|M19 5v14",
  back: "M19 5L9 12l10 7z|M5 5v14",
  eye: "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z|c12,12,3",
  cpu: "M6 6h12v12H6z|M9 9h6v6H9z|M9 2v4|M15 2v4|M9 18v4|M15 18v4|M2 9h4|M2 15h4|M18 9h4|M18 15h4",
  hdd: "M3 13h18v6H3z|M5 13l3-8h8l3 8|M17 16v.01",
  shield: "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z",
  globe: "c12,12,9|M3 12h18|M12 3a14 14 0 0 1 0 18|M12 3a14 14 0 0 0 0 18",
  layers: "M12 3l9 5-9 5-9-5z|M3 13l9 5 9-5",
  zap: "M13 2L4 14h7l-1 8 9-12h-7z",
  target: "c12,12,9|c12,12,5|c12,12,1",
  chevron: "M9 6l6 6-6 6",
  chevdown: "M6 9l6 6 6-6",
  archive: "M3 4h18v5H3z|M5 9v11h14V9|M10 13h4",
  pause: "M7 5h3v14H7z|M14 5h3v14h-3z",
  youtube: "M2.5 8a3 3 0 0 1 3-3h13a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3h-13a3 3 0 0 1-3-3z|M10 9.2l5 2.8-5 2.8z",
  broadcast: "c12,12,2|M7.8 7.8a6 6 0 0 0 0 8.4|M16.2 7.8a6 6 0 0 1 0 8.4|M4.9 4.9a10 10 0 0 0 0 14.2|M19.1 4.9a10 10 0 0 1 0 14.2",
  more: "c5,12,1|c12,12,1|c19,12,1",
  link: "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1|M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1",
  frame: "M3 4h18v16H3z|M15 4v12|M3 16h18",
  music: "M9 18V6l11-2v12|c6,18,3|c17,16,3",
  volume: "M4 9h4l5-4v14l-5-4H4z|M16.5 9a4 4 0 0 1 0 6|M19 6a8 8 0 0 1 0 12",
  hdmi: "M3 7h18v8l-3 3H6l-3-3z|M7 11h10",
  qr: "M4 4h6v6H4z|M14 4h6v6h-6z|M4 14h6v6H4z|M14 14h2v2h-2z|M18 14h2|M14 18h2v2|M18 18h2v2h-2z|M6.5 6.5h1v1h-1z|M16.5 6.5h1v1h-1z|M6.5 16.5h1v1h-1z",
  audio: "M9 18V6l11-2v12|c6,18,3|c17,16,3",
  wifi: "M2 9a15 15 0 0 1 20 0|M5 12.5a10 10 0 0 1 14 0|M8.5 16a5 5 0 0 1 7 0|M12 19.5v.01",
};
export function Icon({ name, size = 18, cls = "" }) {
  const d = P[name] || P.info;
  return html`<svg class="ico ${cls}" width=${size} height=${size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    ${d.split("|").map((seg) => {
      if (seg.startsWith("c")) { const [cx, cy, r] = seg.slice(1).split(","); return html`<circle cx=${cx} cy=${cy} r=${r}/>`; }
      return html`<path d=${seg}/>`;
    })}</svg>`;
}

// ------------------------------------------------------------ primitives
export function Button({ kind = "secondary", icon, children, onClick, disabled, busy, type = "button", title, small, cls = "" }) {
  const [running, setRunning] = useState(false);
  const click = async (e) => {
    if (!onClick) return;
    const r = onClick(e);
    if (r && typeof r.then === "function") { setRunning(true); try { await r; } catch {} finally { setRunning(false); } }
  };
  const isBusy = busy || running;
  return html`<button type=${type} class="btn btn-${kind} ${small ? "btn-sm" : ""} ${cls}" onClick=${click} disabled=${disabled || isBusy} title=${title}>
    ${isBusy ? html`<span class="spin"/>` : icon ? html`<${Icon} name=${icon} size=${small ? 14 : 16}/>` : null}${children ? html`<span>${children}</span>` : null}</button>`;
}

export function Field({ label, hint, children, error, inline }) {
  return html`<label class="field ${inline ? "inline" : ""}"><span class="field-label">${label}</span>${children}
    ${hint && !error ? html`<span class="field-hint">${hint}</span>` : null}${error ? html`<span class="field-err">${error}</span>` : null}</label>`;
}

export function Toggle({ checked, onChange, label, disabled }) {
  return html`<label class="toggle ${disabled ? "disabled" : ""}"><input type="checkbox" checked=${!!checked} disabled=${disabled}
    onChange=${(e) => onChange(e.target.checked)}/><span class="track"><span class="thumb"/></span>${label ? html`<span>${label}</span>` : null}</label>`;
}

export function Select({ value, onChange, options, disabled }) {
  return html`<select class="input" value=${value ?? ""} disabled=${disabled} onChange=${(e) => onChange(e.target.value)}>
    ${options.map((o) => { const [v, l] = Array.isArray(o) ? o : [o, o]; return html`<option value=${v} selected=${String(v) === String(value ?? "")}>${l}</option>`; })}</select>`;
}

export function Input(props) {
  const { value, onInput, type = "text", ...rest } = props;
  return html`<input class="input" type=${type} value=${value ?? ""} onInput=${(e) => onInput(type === "number" ? (e.target.value === "" ? "" : Number(e.target.value)) : e.target.value)} ...${rest}/>`;
}

export function Badge({ kind = "neutral", children, dot }) {
  return html`<span class="badge badge-${kind}">${dot ? html`<i class="dot"/>` : null}${children}</span>`;
}

export function Card({ title, subtitle, actions, children, cls = "", pad = true }) {
  return html`<section class="card ${cls}">
    ${title || actions ? html`<header class="card-head"><div><h3>${title}</h3>${subtitle ? html`<p>${subtitle}</p>` : null}</div><div class="card-actions">${actions}</div></header>` : null}
    <div class=${pad ? "card-body" : ""}>${children}</div></section>`;
}

export function Empty({ icon = "info", title, children, action }) {
  return html`<div class="empty"><div class="empty-ico"><${Icon} name=${icon} size=${26}/></div><h4>${title}</h4>
    ${children ? html`<p>${children}</p>` : null}${action}</div>`;
}

export function Spinner({ label }) { return html`<div class="loading"><span class="spin lg"/>${label ? html`<span>${label}</span>` : null}</div>`; }

export function Tabs({ tabs, value, onChange }) {
  return html`<div class="tabs" role="tablist">${tabs.map(([k, l, ic]) => html`<button role="tab" class="tab ${value === k ? "on" : ""}"
    onClick=${() => onChange(k)}>${ic ? html`<${Icon} name=${ic} size=${15}/>` : null}${l}</button>`)}</div>`;
}

export function Modal({ title, onClose, children, footer, wide, xl }) {
  useEffect(() => {
    const k = (e) => e.key === "Escape" && onClose?.();
    addEventListener("keydown", k);
    return () => removeEventListener("keydown", k);
  }, []);
  return html`<div class="modal-back" onMouseDown=${(e) => e.target === e.currentTarget && onClose?.()}>
    <div class="modal ${wide ? "wide" : ""} ${xl ? "xl" : ""}" role="dialog" aria-modal="true">
      <header class="modal-head"><h3>${title}</h3><button class="icon-btn" onClick=${onClose} aria-label="Close"><${Icon} name="x"/></button></header>
      <div class="modal-body">${children}</div>${footer ? html`<footer class="modal-foot">${footer}</footer>` : null}</div></div>`;
}

let confirmResolve = null;
export function confirmDialog(opts) {
  return new Promise((res) => { confirmResolve = res; bus.emit("confirm", opts); });
}
export function ConfirmHost() {
  const [o, setO] = useState(null);
  useBus("confirm", setO);
  if (!o) return null;
  const done = (v) => { setO(null); confirmResolve?.(v); };
  return html`<${Modal} title=${o.title || "Are you sure?"} onClose=${() => done(false)} footer=${html`
    <${Button} onClick=${() => done(false)}>Cancel</${Button}>
    <${Button} kind=${o.danger ? "danger" : "primary"} onClick=${() => done(true)}>${o.confirm || "Confirm"}</${Button}>`}>
    <p class="confirm-text">${o.message}</p></${Modal}>`;
}

export function PageHead({ title, subtitle, children }) {
  return html`<div class="page-head"><div><h1>${title}</h1>${subtitle ? html`<p>${subtitle}</p>` : null}</div><div class="page-actions">${children}</div></div>`;
}

export function Sparkline({ points, max = 100, height = 44, color = "var(--accent)", fill = true }) {
  const w = 240;
  if (!points || points.length < 2) return html`<svg class="spark" viewBox="0 0 ${w} ${height}" preserveAspectRatio="none"></svg>`;
  const n = points.length;
  const xy = points.map((v, i) => [(i / (n - 1)) * w, height - 2 - (Math.min(max, v ?? 0) / max) * (height - 4)]);
  const d = xy.map(([x, y], i) => `${i ? "L" : "M"}${x.toFixed(1)},${y.toFixed(1)}`).join("");
  return html`<svg class="spark" viewBox="0 0 ${w} ${height}" preserveAspectRatio="none">
    ${fill ? html`<path d=${`${d}L${w},${height}L0,${height}Z`} fill=${color} opacity=".12"/>` : null}
    <path d=${d} fill="none" stroke=${color} stroke-width="1.8" vector-effect="non-scaling-stroke"/></svg>`;
}

export function Meter({ value, max = 100, kind }) {
  const pct = Math.max(0, Math.min(100, (value / max) * 100));
  const k = kind || (pct > 90 ? "danger" : pct > 75 ? "warn" : "ok");
  return html`<div class="meter ${k}"><i style=${`width:${pct}%`}/></div>`;
}

// ------------------------------------------------------------ formatting
export function bytes(n) {
  if (n == null) return "—";
  const u = ["B", "KB", "MB", "GB", "TB"]; let i = 0;
  while (n >= 1024 && i < u.length - 1) { n /= 1024; i++; }
  return `${n.toFixed(n >= 100 || i === 0 ? 0 : 1)} ${u[i]}`;
}
export function dur(s) {
  if (s == null || isNaN(s)) return "—";
  s = Math.round(s);
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), r = s % 60;
  return h ? `${h}h ${m}m` : m ? `${m}m ${String(r).padStart(2, "0")}s` : `${r}s`;
}
export function ago(ts) {
  if (!ts) return "never";
  const d = Date.now() / 1000 - ts;
  if (d < 5) return "just now";
  if (d < 60) return `${Math.floor(d)}s ago`;
  if (d < 3600) return `${Math.floor(d / 60)}m ago`;
  if (d < 86400) return `${Math.floor(d / 3600)}h ago`;
  return `${Math.floor(d / 86400)}d ago`;
}
export function dateTime(ts) {
  return ts ? new Date(ts * 1000).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" }) : "—";
}

export const TYPE_META = {
  image: { icon: "image", label: "Image" }, video: { icon: "video", label: "Video" }, clock: { icon: "clock", label: "World clock" },
  split: { icon: "split", label: "Clock + banner" }, promo: { icon: "promo", label: "Info / promo" }, idle: { icon: "pause", label: "Idle screen" },
  youtube: { icon: "youtube", label: "YouTube / stream" },
  qr: { icon: "qr", label: "Scan me (QR code)" },
  playlist: { icon: "playlist", label: "Playlist (queued)" },
  capture: { icon: "hdmi", label: "Capture input (HDMI)" },
};

// Client-side YouTube link reader (the server validates again). Returns { id, kind } or null.
export function ytInfo(url) {
  const m = String(url || "").match(/(?:youtu\.be\/|[?&]v=|\/(?:shorts|live|embed|v)\/)([A-Za-z0-9_-]{11})/);
  if (m) return { id: m[1], kind: /\/live\//.test(url) ? "live" : "video" };
  if (/[?&]list=/.test(url || "")) return { id: null, kind: "playlist" };
  if (/\/channel\/UC[\w-]{22}\/live/.test(url || "")) return { id: null, kind: "channel-live" };
  return null;
}
export const ytThumb = (url) => { const i = ytInfo(url); return i?.id ? `https://i.ytimg.com/vi/${i.id}/mqdefault.jpg` : null; };

export const playbackBadge = (p) => ({
  playing: ["ok", "Playing"], idle: ["warn", "Idle screen"], starting: ["info", "Starting"], stopped: ["neutral", "Stopped"],
  unresponsive: ["danger", "Unresponsive"],
}[p] || ["neutral", p || "Unknown"]);

// Scaled live preview of the player page (16:9 box)
export function PlayerFrame({ src, ratio = 16 / 9, label, iref, onLoad }) {
  const box = useRef(null);
  const [scale, setScale] = useState(0.25);
  const W = 1920, H = Math.round(1920 / ratio);
  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setScale(e.contentRect.width / W));
    ro.observe(box.current);
    return () => ro.disconnect();
  }, []);
  return html`<div class="frame" ref=${box} style=${`aspect-ratio:${W}/${H}`}>
    ${src ? html`<iframe ref=${iref} onLoad=${onLoad} src=${src} title=${label || "Signage preview"} allow="autoplay; encrypted-media"
      style=${`width:${W}px;height:${H}px;transform:scale(${scale})`} tabindex="-1"/>` : null}</div>`;
}
