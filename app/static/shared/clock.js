// KPCC Signage — world clock renderer (shared by the player and admin previews).
// Uses Intl with IANA zones: works offline, DST handled by the browser's tz database.

const fmtCache = new Map();
function fmt(tz, opts) {
  const key = tz + JSON.stringify(opts);
  let f = fmtCache.get(key);
  if (!f) {
    f = new Intl.DateTimeFormat("en-GB", { timeZone: tz, ...opts });
    fmtCache.set(key, f);
  }
  return f;
}

export function flagEmoji(cc) {
  if (!cc || cc.length !== 2) return "";
  return String.fromCodePoint(...[...cc.toUpperCase()].map((c) => 0x1f1e6 + c.charCodeAt(0) - 65));
}

export function zoneParts(date, tz) {
  const parts = {};
  for (const p of fmt(tz, { year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit",
    second: "2-digit", hourCycle: "h23", weekday: "short" }).formatToParts(date)) parts[p.type] = p.value;
  return { y: +parts.year, mo: +parts.month, d: +parts.day, h: +parts.hour % 24, mi: +parts.minute, s: +parts.second };
}

export function offsetMinutes(date, tz) {
  const p = zoneParts(date, tz);
  const asUtc = Date.UTC(p.y, p.mo - 1, p.d, p.h, p.mi, p.s);
  return Math.round((asUtc - Math.floor(date.getTime() / 1000) * 1000) / 60000);
}

export function formatDate(date, tz, style) {
  const o = { timeZone: tz };
  switch (style) {
    case "none": return "";
    case "iso": { const p = zoneParts(date, tz); return `${p.y}-${String(p.mo).padStart(2, "0")}-${String(p.d).padStart(2, "0")}`; }
    case "short": return fmt(tz, { day: "2-digit", month: "2-digit", year: "numeric" }).format(date);
    case "us": return new Intl.DateTimeFormat("en-US", { ...o, weekday: "short", month: "2-digit", day: "2-digit", year: "numeric" }).format(date);
    case "medium": return fmt(tz, { weekday: "short", day: "numeric", month: "short", year: "numeric" }).format(date);
    default: return fmt(tz, { weekday: "long", day: "numeric", month: "long", year: "numeric" }).format(date);
  }
}

export function weekdayShort(date, tz) {
  return fmt(tz, { weekday: "long" }).format(date);
}

function fmtOffset(mins) {
  const sign = mins < 0 ? "−" : "+";
  const a = Math.abs(mins), h = Math.floor(a / 60), m = a % 60;
  return `${sign}${h}${m ? `:${String(m).padStart(2, "0")}` : ""}h`;
}

function timeHTML(p, s) {
  let h = p.h, ap = "";
  if (s.hour12) { ap = h < 12 ? "AM" : "PM"; h = h % 12 || 12; }
  const hh = s.hour12 ? String(h) : String(h).padStart(2, "0");
  return `${hh}<span class="colon">:</span>${String(p.mi).padStart(2, "0")}` +
    (s.show_seconds ? `<span class="sec">${String(p.s).padStart(2, "0")}</span>` : "") +
    (ap ? `<span class="ap">${ap}</span>` : "");
}

const esc = (t) => String(t ?? "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));

function relDay(p, home) {
  const a = Date.UTC(p.y, p.mo - 1, p.d), b = Date.UTC(home.y, home.mo - 1, home.d);
  const diff = Math.round((a - b) / 86400000);
  return diff === 0 ? "Today" : diff === 1 ? "Tomorrow" : diff === -1 ? "Yesterday" : "";
}

function gridCols(n, w, h) {
  const landscape = w >= h;
  if (n <= 1) return 1;
  if (!landscape) return n <= 4 ? 1 : 2;
  if (n <= 3) return n;
  if (n === 4) return 2;
  if (n <= 6) return 3;
  if (n <= 8) return 4;
  return 4;
}

function analogSVG() {
  let ticks = "";
  for (let i = 0; i < 60; i++) {
    const major = i % 5 === 0;
    const a = (i * 6 * Math.PI) / 180, r1 = major ? 84 : 89, r2 = 94;
    ticks += `<line class="tick${major ? " major" : ""}" x1="${100 + r1 * Math.sin(a)}" y1="${100 - r1 * Math.cos(a)}" x2="${100 + r2 * Math.sin(a)}" y2="${100 - r2 * Math.cos(a)}"/>`;
  }
  return `<svg viewBox="0 0 200 200"><circle class="face" cx="100" cy="100" r="98"/>${ticks}
    <line class="h" x1="100" y1="100" x2="100" y2="52"/><line class="m" x1="100" y1="100" x2="100" y2="24"/>
    <line class="s" x1="100" y1="114" x2="100" y2="18"/><circle class="hub" cx="100" cy="100" r="4"/></svg>`;
}

/**
 * Render a clock board into `host`. Returns { dispose() }.
 * opts: { panel: bool (compact list for split layout), maxCities, theme, bgUrl }
 */
export function renderClockBoard(host, board, opts = {}) {
  const s = { ...board.settings };
  const cities = (board.cities || []).slice(0, opts.maxCities || 24);
  const root = document.createElement("div");
  const themeCls = s.theme && s.theme !== "inherit" ? `theme-${s.theme}` : "";
  const bg = s.background || {};
  const bgCls = bg.type === "gradient" && bg.gradient ? `bg-${bg.gradient}` : "";
  root.className = `kc kc--${opts.panel ? "panel" : s.layout || "grid"} ${themeCls} ${bgCls}`;
  root.style.setProperty("--fs", s.font_scale || 1);
  if (bg.type === "color" && bg.color) root.style.setProperty("--bg", bg.color);
  const bgMedia = opts.bgUrl || (bg.type === "media" && s.background_media && s.background_media.url);
  const homeIdx = Math.min(s.home_index || 0, Math.max(0, cities.length - 1));
  const layout = opts.panel ? "panel" : s.layout || "grid";
  const now = new Date();
  const localTz = cities[homeIdx]?.tz || Intl.DateTimeFormat().resolvedOptions().timeZone;

  let html = bgMedia ? `<img class="kc-bgimg" src="${esc(bgMedia)}" alt=""><div class="kc-shade"></div>` : "";
  const showHead = !!(s.title || s.subtitle) || layout === "grid" || layout === "analog";
  if (showHead && layout !== "hero") {
    html += `<div class="kc-head"><div>${s.title ? `<div class="kc-title">${esc(s.title)}</div>` : ""}
      ${s.subtitle ? `<div class="kc-sub">${esc(s.subtitle)}</div>` : ""}</div>
      ${layout !== "panel" && s.date_format !== "none" ? `<div class="kc-headdate"><b data-k="hd-w"></b><span data-k="hd-d"></span></div>` : ""}</div>`;
  }
  const cityName = (c) => `${s.show_flags !== false && c.cc ? `<span class="kc-flag">${flagEmoji(c.cc)}</span>` : ""}<span>${esc(c.name)}</span>`;
  const cols = gridCols(cities.length, host.clientWidth || 16, host.clientHeight || 9);
  if (layout === "grid") {
    const tsize = { 1: 26, 2: 19, 3: 13.5, 4: 10.5 }[cols] || 10;
    const rows = Math.ceil(cities.length / cols);
    root.style.setProperty("--cols", cols);
    root.style.setProperty("--tsize", `${rows > 2 ? tsize * 0.8 : tsize}em`);
    html += `<div class="kc-grid">${cities.map((c, i) => `<div class="kc-card${i === homeIdx && cities.length > 1 ? " home" : ""}">
      <div><div class="city">${cityName(c)}${c.label ? `<span class="label">${esc(c.label)}</span>` : ""}</div>
      <div class="country">${esc(c.country)}</div></div>
      <div class="kc-time" data-t="${i}"></div>
      <div class="meta"><span data-d="${i}"></span><span>${s.show_offset ? `<span class="off" data-o="${i}"></span>` : ""}
      ${s.show_daynight ? ` <span class="kc-dn" data-n="${i}"><i></i></span>` : ""}</span></div></div>`).join("")}</div>`;
  } else if (layout === "list" || layout === "panel") {
    html += `<div class="kc-list">${cities.map((c, i) => `<div class="kc-row"><div><div class="city">${cityName(c)}</div>
      <div class="sub"><span data-d="${i}"></span>${s.show_offset && layout !== "panel" ? `<span class="off" data-o="${i}"></span>` : ""}</div></div>
      <div class="kc-time" data-t="${i}"></div></div>`).join("")}</div>`;
  } else if (layout === "hero") {
    const home = cities[homeIdx];
    const others = cities.filter((_, i) => i !== homeIdx).slice(0, 5);
    html += `<div class="kc-hero"><div class="kc-hero-main">${s.title ? `<div class="kc-title" style="margin-bottom:3cqh">${esc(s.title)}</div>` : ""}
      ${home ? `<div class="city">${cityName(home)}</div><div class="kc-time" data-t="${homeIdx}"></div><div class="date" data-d="${homeIdx}"></div>` : ""}</div>
      <div class="kc-hero-side">${others.map((c) => { const i = cities.indexOf(c); return `<div class="kc-row"><div><div class="city">${cityName(c)}</div>
      <div class="sub"><span data-d="${i}"></span>${s.show_offset ? `<span class="off" data-o="${i}"></span>` : ""}</div></div>
      <div class="kc-time" data-t="${i}"></div></div>`; }).join("")}</div></div>`;
  } else if (layout === "analog") {
    const acols = cities.length <= 4 ? cities.length : Math.ceil(cities.length / 2);
    root.style.setProperty("--cols", Math.max(1, acols));
    root.style.setProperty("--dial", cities.length <= 4 ? "38cqmin" : "30cqmin");
    html += `<div class="kc-analog">${cities.map((c, i) => `<div class="kc-dial" data-a="${i}">${analogSVG()}
      <div class="city">${cityName(c)}</div><div class="digi"><span data-t="${i}"></span> · <span data-d="${i}"></span></div></div>`).join("")}</div>`;
  }
  root.innerHTML = html;
  host.appendChild(root);

  const q = (sel) => root.querySelectorAll(sel);
  const nodes = { t: [...q("[data-t]")], d: [...q("[data-d]")], o: [...q("[data-o]")], n: [...q("[data-n]")], a: [...q("[data-a]")] };
  const hdW = root.querySelector('[data-k="hd-w"]'), hdD = root.querySelector('[data-k="hd-d"]');
  const prev = new Map();
  const set = (el, key, v, html = false) => {
    if (prev.get(el) === v) return;
    prev.set(el, v);
    if (html) el.innerHTML = v; else el.textContent = v;
  };
  const compactDate = layout === "analog" ? "medium" : s.date_format;

  function tick() {
    const d = new Date();
    const home = zoneParts(d, localTz);
    const homeOff = offsetMinutes(d, localTz);
    if (hdW) { set(hdW, "w", weekdayShort(d, localTz)); set(hdD, "d", formatDate(d, localTz, s.date_format === "none" ? "long" : s.date_format).replace(/^\w+,\s*/, "")); }
    const parts = cities.map((c) => zoneParts(d, c.tz));
    for (const el of nodes.t) {
      const i = +el.dataset.t, p = parts[i];
      if (layout === "analog" && el.closest(".digi")) {
        set(el, "t", timeHTML(p, { ...s, show_seconds: false }), true);
      } else set(el, "t", timeHTML(p, s), true);
    }
    for (const el of nodes.d) {
      const i = +el.dataset.d, p = parts[i];
      const rd = relDay(p, home);
      const txt = layout === "grid" || layout === "list" || layout === "panel"
        ? (s.date_format === "none" ? rd : `${formatDate(d, cities[i].tz, compactDate === "long" ? "medium" : compactDate)}`)
        : formatDate(d, cities[i].tz, compactDate);
      set(el, "d", txt);
    }
    for (const el of nodes.o) {
      const i = +el.dataset.o;
      const diff = offsetMinutes(d, cities[i].tz) - homeOff;
      set(el, "o", i === homeIdx ? "Local" : diff === 0 ? "Same time" : fmtOffset(diff));
    }
    for (const el of nodes.n) {
      const p = parts[+el.dataset.n];
      const day = p.h >= 6 && p.h < 18;
      if (prev.get(el) !== day) { prev.set(el, day); el.className = `kc-dn ${day ? "day" : "night"}`; }
    }
    for (const el of nodes.a) {
      const p = parts[+el.dataset.a];
      const sec = p.s, min = p.mi + sec / 60, hr = (p.h % 12) + min / 60;
      el.querySelector(".h").setAttribute("transform", `rotate(${hr * 30} 100 100)`);
      el.querySelector(".m").setAttribute("transform", `rotate(${min * 6} 100 100)`);
      const sh = el.querySelector(".s");
      if (s.show_seconds === false && layout === "analog") sh.style.display = "none";
      sh.setAttribute("transform", `rotate(${sec * 6} 100 100)`);
    }
  }

  tick();
  let timer = null;
  const schedule = () => {
    const ms = 1000 - (Date.now() % 1000) + 5;
    timer = setTimeout(() => { tick(); schedule(); }, ms);
  };
  schedule();
  return {
    el: root,
    dispose() { clearTimeout(timer); timer = null; root.remove(); prev.clear(); },
  };
}

/** Small local clock used inside the promo layout. */
export function renderMiniClock(host, tz, hour12) {
  const el = document.createElement("div");
  el.className = "kp-promo-clock";
  el.innerHTML = `<div class="t"></div><div class="d"></div>`;
  host.appendChild(el);
  const [t, d] = el.children;
  const zone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone;
  let timer;
  const tick = () => {
    const now = new Date();
    const p = zoneParts(now, zone);
    let h = p.h, ap = "";
    if (hour12) { ap = h < 12 ? " AM" : " PM"; h = h % 12 || 12; }
    t.textContent = `${hour12 ? h : String(h).padStart(2, "0")}:${String(p.mi).padStart(2, "0")}${ap}`;
    d.textContent = formatDate(now, zone, "long");
    timer = setTimeout(tick, 1000 - (Date.now() % 1000) + 5);
  };
  tick();
  return { dispose() { clearTimeout(timer); el.remove(); } };
}
