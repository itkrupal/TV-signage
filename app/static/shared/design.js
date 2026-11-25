// KPCC Signage — persistent screen design ("frame") drawn around the playlist, like TV channel graphics.
// Layouts: full | side (ad/clock/text panel) | bar (ticker) | lband (side + bar). A logo can sit on top.
// Zones live for as long as the design is unchanged; playlist items play inside the main zone.

import { renderClockBoard, renderMiniClock } from "./clock.js";
import { qrSvg, qrPayload, qrDefaultCaption } from "./qr.js";

const esc = (t) => String(t ?? "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const tok = (url, ctx) => (url && ctx.token ? `${url}${url.includes("?") ? "&" : "?"}token=${encodeURIComponent(ctx.token)}` : url);

function div(cls, html) {
  const e = document.createElement("div");
  e.className = cls;
  if (html != null) e.innerHTML = html;
  return e;
}

// ------------------------------------------------------------- ad rotator
function adRotator(host, side, ctx) {
  const list = side.media || [];
  let i = -1, cur = null, timer = null, dead = false;
  if (!list.length) {
    if (ctx.preview) host.appendChild(div("kd-empty", "<b>Ad panel</b><span>Choose images or videos for this panel</span>"));
    return { dispose() {} };
  }
  const next = () => {
    if (dead) return;
    clearTimeout(timer);
    i = (i + 1) % list.length;
    const m = list[i];
    const slide = div(`kd-slide fit-${side.fit || "cover"}`);
    let media;
    const done = () => { timer = setTimeout(next, 0); };
    if (m.kind === "video") {
      media = document.createElement("video");
      media.muted = true; media.playsInline = true; media.preload = "auto";
      media.src = tok(m.url, ctx);
      media.addEventListener("ended", done, { once: true });
      media.addEventListener("error", () => { ctx.report?.("warning", `Ad video failed: ${m.title}`); timer = setTimeout(next, 1000); }, { once: true });
      media.play().catch(() => {});
      timer = setTimeout(next, Math.min(120, Math.max(side.seconds, m.duration || side.seconds)) * 1000 + 500);
    } else {
      media = new Image();
      media.decoding = "async";
      media.src = tok(m.url, ctx);
      media.onerror = () => { ctx.report?.("warning", `Ad image failed: ${m.title}`); };
      timer = setTimeout(next, side.seconds * 1000);
    }
    media.className = "kd-media";
    slide.appendChild(media);
    host.appendChild(slide);
    requestAnimationFrame(() => slide.classList.add("on"));
    const prev = cur;
    cur = { slide, media };
    if (prev) setTimeout(() => release(prev), 900);
  };
  const release = (c) => {
    if (c.media.tagName === "VIDEO") { try { c.media.pause(); } catch {} c.media.removeAttribute("src"); try { c.media.load(); } catch {} }
    else c.media.src = "";
    c.slide.remove();
  };
  next();
  return { dispose() { dead = true; clearTimeout(timer); if (cur) release(cur); } };
}

// ---------------------------------------------------------------- ticker
function ticker(host, bar, ctx) {
  const lines = String(bar.text || "").split("\n").map((l) => l.trim()).filter(Boolean);
  host.className = `kp-zone kp-zone-bar bar-${bar.style || "accent"}`;
  if (bar.label) host.appendChild(div("kd-label", esc(bar.label)));
  const vp = div("kd-ticker");
  const run = lines.length ? lines : ctx.preview ? ["Your scrolling message appears here"] : [];
  if (run.length) {
    const copy = run.map((l) => `<span>${esc(l)}</span><i></i>`).join("");
    const track = div("kd-track", copy + copy); // two copies => seamless loop at -50%
    const chars = run.join("").length + run.length * 6;
    track.style.animationDuration = `${Math.max(12, (chars * 0.22) / (bar.speed || 1))}s`;
    vp.appendChild(track);
  }
  host.appendChild(vp);
  let clock = null;
  if (bar.show_clock) {
    const box = div("kd-barclock");
    host.appendChild(box);
    clock = renderMiniClock(box, null, false);
  }
  return { dispose() { clock?.dispose(); host.innerHTML = ""; } };
}

// ------------------------------------------------------------ side panel
function sidePanel(host, side, ctx) {
  if (side.mode === "clock") {
    const board = side.board != null ? ctx.boards[String(side.board)] : null;
    if (!board) { host.appendChild(div("kd-empty", "<b>Clock panel</b><span>Create a world clock board first</span>")); return { dispose() {} }; }
    const c = renderClockBoard(host, board, { panel: true, maxCities: 4 });
    return { dispose() { c.dispose(); } };
  }
  if (side.mode === "text") {
    const lines = String(side.text || "").split("\n").map((l) => l.trim()).filter(Boolean);
    host.appendChild(div("kd-text", `${side.title ? `<h3>${esc(side.title)}</h3>` : ""}${lines.length ? `<ul>${lines.map((l) => `<li>${esc(l)}</li>`).join("")}</ul>` : ""}`));
    return { dispose() {} };
  }
  return adRotator(host, side, ctx);
}

// ----------------------------------------------------------------- frame
function qrBlock(q, cls, ctx) {
  const b = div(`${cls} qs-${q.style || "auto"}`);
  b.style.setProperty("--qr-a", `${Math.round((q.opacity ?? 0.85) * 100)}%`);
  try { b.appendChild(qrSvg(qrPayload(q))); }
  catch (e) { ctx.report?.("warning", `QR code: ${e.message}`); }
  const cap = q.caption || qrDefaultCaption(q.kind);
  if (cap) b.appendChild(div("kd-qr-cap", esc(cap)));
  return b;
}

export function mountFrame(stage) {
  const frame = div("kp-frame");
  const main = div("kp-zone kp-zone-main");
  const side = div("kp-zone kp-zone-side");
  const bar = div("kp-zone kp-zone-bar");
  frame.append(main, side, bar);
  stage.appendChild(frame);
  let logo = null, qr = null, qrHide = true, qrOnly = false, parts = [], key = "";

  const clear = () => { parts.forEach((p) => { try { p.dispose(); } catch {} }); parts = []; side.innerHTML = ""; side.className = "kp-zone kp-zone-side"; side.style.removeProperty("--qr-a");
    bar.innerHTML = ""; logo?.remove(); logo = null; qr?.remove(); qr = null; qrOnly = false; };

  return {
    main,
    apply(design, ctx, force = false) {
      const d = design || { layout: "full" };
      const k = JSON.stringify(d);
      if (k === key && !force) return;
      key = k;
      clear();
      const q = d.qr?.enabled ? d.qr : null;
      const qrZone = q && q.placement !== "corner"; // QR gets its own space in the layout, like the ticker
      const layoutSide = d.layout === "side" || d.layout === "lband";
      const hasSide = layoutSide || !!qrZone;
      const hasBar = d.layout === "bar" || d.layout === "lband";
      qrOnly = !!qrZone && !layoutSide; // a slim column that holds only the QR code
      frame.classList.toggle("has-side", hasSide);
      frame.classList.toggle("has-bar", hasBar);
      frame.classList.toggle("side-left", layoutSide ? d.side?.position === "left" : q?.column_side === "left");
      // QR-only column: wide enough for the code (size = share of screen height) plus padding
      const sideW = layoutSide ? (d.side?.size || 0.26) : Math.min(0.3, (q?.size || 0.18) * 9 / 16 + 0.045);
      frame.style.setProperty("--side-w", `${Math.round(sideW * 1000) / 10}%`);
      frame.style.setProperty("--bar-h", `${Math.round((d.bar?.size || 0.09) * 1000) / 10}%`);
      if (layoutSide && qrZone) {
        side.classList.add("with-qr", q.zone_pos === "top" ? "qr-top" : "qr-bottom");
        const inner = div("kd-side-main");
        side.appendChild(inner);
        parts.push(sidePanel(inner, d.side, ctx));
      } else if (layoutSide) parts.push(sidePanel(side, d.side, ctx));
      if (qrZone) {
        side.classList.add(qrOnly ? "qr-only" : "with-qr");
        if (qrOnly) { side.classList.add(`qcol-${q.style || "auto"}`); side.style.setProperty("--qr-a", `${Math.round((q.opacity ?? 0.85) * 100)}%`); }
        qr = qrBlock(q, "kd-qrz", ctx);
        qr.style.setProperty("--qr-s", `${(q.size || 0.18) * 100}`);
        if (q.zone_pos === "top" && !qrOnly) side.prepend(qr); else side.appendChild(qr);
      }
      if (hasBar) parts.push(ticker(bar, d.bar, ctx));
      const lg = d.logo?.media;
      if (lg) {
        logo = new Image();
        logo.className = `kd-logo pos-${d.logo.position || "tr"}`;
        logo.src = tok(lg.url, ctx);
        logo.style.setProperty("--logo-h", `${(d.logo.size || 0.09) * 100}cqh`);
        logo.style.opacity = String(d.logo.opacity ?? 0.92);
        stage.appendChild(logo);
      }
      if (q && !qrZone) { // floating corner overlay
        qr = qrBlock(q, `kd-qr pos-${q.position || "br"}`, ctx);
        qr.style.setProperty("--qr-h", `${(q.size || 0.16) * 100}cqh`);
        if (hasBar && (q.position || "br")[0] === "b") qr.style.bottom = `calc(${(d.bar?.size || 0.09) * 100}cqh + 3cqh)`; // sit above the ticker
        stage.appendChild(qr);
      }
      qrHide = !q || q.hide_on_full !== false;
    },
    // full-screen items hide the frame; a "Scan me" slide hides the frame's code so only one code is on screen
    takeover(on, ownQr = false) {
      frame.classList.toggle("takeover", !!on || (ownQr && qrOnly));
      logo?.classList.toggle("hidden", !!on);
      qr?.classList.toggle("hidden", (!!on && qrHide) || ownQr);
    },
    dispose() { clear(); frame.remove(); },
  };
}
