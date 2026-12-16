// KPCC Signage — analog clock faces for the world clock "Analog dials" layout.
// Every face is one SVG (viewBox 0 0 200 200, centre 100,100). The hands are groups with the classes
// h / m / s drawn pointing at 12; clock.js rotates them about the centre every second. A face may also
// hold a date window (class "dw") that clock.js fills with the day of the month.
// Drop shadows sit on a wrapper around each hand, so the light keeps coming from the same side while the
// hand turns.

export const FACES = [
  ["modern", "Modern", "Clean ticks that follow the theme colours"],
  ["heritage", "Heritage", "Roman numerals, ivory dial, brass bezel, blued-steel hands"],
  ["classic", "Classic", "Large 1–12 numerals on a white dial: easiest to read from afar"],
  ["midnight", "Midnight gold", "Navy sunburst dial, gold markers and faceted gold hands"],
  ["bold", "Bold bars", "Thick black bars and hands, high contrast for big rooms"],
  ["soft", "Soft depth", "Raised dial in the theme colour, gentle 3D shadows"],
  ["minimal", "Minimal", "Hairline ticks with 12 · 3 · 6 · 9"],
];
export const NUMERALS = [
  ["auto", "Face default"], ["roman", "Roman (I – XII)"], ["arabic", "Numbers (1 – 12)"],
  ["quarters", "12 · 3 · 6 · 9 only"], ["none", "No numerals"],
];

const ROMAN = ["XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI"];
const DEFAULT_NUMERALS = { modern: "none", heritage: "roman", classic: "arabic", midnight: "none", bold: "none", soft: "quarters", minimal: "quarters" };

let seq = 0;
const P = (r, i, n = 12) => { const a = (i / n) * 2 * Math.PI; return [100 + r * Math.sin(a), 100 - r * Math.cos(a)]; };
const f1 = (x) => Math.round(x * 100) / 100;

function ticks(n, rOut, len, cls, skipEvery = 0) {
  let s = "";
  for (let i = 0; i < n; i++) {
    if (skipEvery && i % skipEvery === 0) continue;
    const [x1, y1] = P(rOut - len, i, n), [x2, y2] = P(rOut, i, n);
    s += `<line class="${cls}" x1="${f1(x1)}" y1="${f1(y1)}" x2="${f1(x2)}" y2="${f1(y2)}"/>`;
  }
  return s;
}

// hour markers drawn as rotated rectangles (bars / batons)
function bars(r, len, w, attrs, { double12 = false, only = null } = {}) {
  let s = "";
  for (let i = 0; i < 12; i++) {
    if (only && !only.includes(i)) continue;
    const rot = i * 30;
    if (i === 0 && double12) {
      s += `<g transform="rotate(0 100 100)"><rect x="${100 - w * 1.35}" y="${100 - r}" width="${w}" height="${len}" ${attrs}/>
        <rect x="${100 + w * 0.35}" y="${100 - r}" width="${w}" height="${len}" ${attrs}/></g>`;
    } else s += `<rect transform="rotate(${rot} 100 100)" x="${100 - w / 2}" y="${100 - r}" width="${w}" height="${len}" ${attrs}/>`;
  }
  return s;
}

function numerals(kind, r, { font, size, weight = 500, fill, skip = [] } = {}) {
  if (kind === "none") return "";
  let s = "";
  for (let i = 0; i < 12; i++) {
    if (kind === "quarters" && i % 3) continue;
    if (skip.includes(i)) continue;
    const label = kind === "roman" ? ROMAN[i] : String(i || 12);
    const sz = kind === "roman" && label.length > 3 ? size * 0.86 : size;
    const [x, y] = P(r, i);
    s += `<text x="${f1(x)}" y="${f1(y)}" text-anchor="middle" dominant-baseline="central" font-family="${font}" font-size="${sz}"
      font-weight="${weight}" fill="${fill}" letter-spacing="${kind === "roman" ? -0.4 : 0}">${label}</text>`;
  }
  return s;
}

// Hands: { h, m, s } SVG strings drawn at 12 o'clock, then wrapped for rotation + shadow.
function handsSVG(h, m, s, shadow, cap) {
  const wrap = (cls, body) => `<g${shadow ? ` filter="url(#${shadow})"` : ""}><g class="${cls}">${body}</g></g>`;
  return wrap("h", h) + wrap("m", m) + (s ? wrap("s", s) : "") + cap;
}

const shadowDef = (id, dy = 1.6, blur = 1.4, op = 0.45) =>
  `<filter id="${id}" x="-50%" y="-50%" width="200%" height="200%"><feDropShadow dx="${dy * 0.6}" dy="${dy}" stdDeviation="${blur}" flood-color="#000" flood-opacity="${op}"/></filter>`;

const glass = (id) => `<radialGradient id="${id}" cx="32%" cy="22%" r="75%"><stop offset="0" stop-color="#fff" stop-opacity=".30"/>
  <stop offset=".35" stop-color="#fff" stop-opacity=".08"/><stop offset=".6" stop-color="#fff" stop-opacity="0"/></radialGradient>`;

function dateWindow(y, { fill, stroke, text, font }) {
  return `<rect x="88" y="${y}" width="24" height="14" rx="1.5" fill="${fill}" stroke="${stroke}" stroke-width="1.2"/>
    <text class="dw" x="100" y="${y + 7.4}" text-anchor="middle" dominant-baseline="central" font-family="${font}" font-size="10" font-weight="600" fill="${text}"></text>`;
}

// ------------------------------------------------------------------ faces
const FACE_FN = {
  modern(id, num) {
    let t = "";
    for (let i = 0; i < 60; i++) {
      const major = i % 5 === 0, [x1, y1] = P(major ? 84 : 89, i, 60), [x2, y2] = P(94, i, 60);
      t += `<line class="tick${major ? " major" : ""}" x1="${f1(x1)}" y1="${f1(y1)}" x2="${f1(x2)}" y2="${f1(y2)}"/>`;
    }
    return `<circle class="face" cx="100" cy="100" r="98"/>${t}
      ${numerals(num, 70, { font: "var(--font-display), Outfit, sans-serif", size: 15, weight: 400, fill: "var(--fg)" })}
      <g class="h"><line class="hl" x1="100" y1="100" x2="100" y2="52"/></g><g class="m"><line class="ml" x1="100" y1="100" x2="100" y2="24"/></g>
      <g class="s"><line class="sl" x1="100" y1="114" x2="100" y2="18"/></g><circle class="hub" cx="100" cy="100" r="4"/>`;
  },

  heritage(id, num) {
    const font = "'Playfair Display', Georgia, serif";
    const defs = `<defs>
      <linearGradient id="${id}b" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fbe9b0"/><stop offset=".28" stop-color="#d6a84a"/>
        <stop offset=".52" stop-color="#8a6420"/><stop offset=".74" stop-color="#e5c071"/><stop offset="1" stop-color="#7a5719"/></linearGradient>
      <linearGradient id="${id}bi" x1="1" y1="1" x2="0" y2="0"><stop offset="0" stop-color="#f6dc96"/><stop offset=".5" stop-color="#9c7426"/><stop offset="1" stop-color="#5e4212"/></linearGradient>
      <radialGradient id="${id}d" cx="50%" cy="44%" r="62%"><stop offset="0" stop-color="#fffaf0"/><stop offset=".62" stop-color="#f4ead3"/>
        <stop offset=".9" stop-color="#e3d3ad"/><stop offset="1" stop-color="#cdb98a"/></radialGradient>
      <linearGradient id="${id}h" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#2d4fa8"/><stop offset=".5" stop-color="#132d73"/><stop offset="1" stop-color="#0a1a47"/></linearGradient>
      ${glass(`${id}g`)}${shadowDef(`${id}s`, 1.8, 1.3, 0.4)}
      <filter id="${id}c" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="3" stdDeviation="3.5" flood-color="#000" flood-opacity=".55"/></filter></defs>`;
    // breguet-style hour hand (moon tip) and slim leaf minute hand
    // spade hour hand and leaf minute hand, each with an open "moon" ring, in blued steel
    const h = `<path d="M96.6 114 L96 100 L97.6 76 L100 72 L102.4 76 L104 100 L103.4 114 Z" fill="url(#${id}h)"/>
      <circle cx="100" cy="66" r="8" fill="url(#${id}h)"/><circle cx="100" cy="66" r="4.2" fill="#f4ead3"/>
      <path d="M96.4 60 L100 46 L103.6 60 Z" fill="url(#${id}h)"/>`;
    const m = `<path d="M97.5 116 L97 100 L98.6 60 L100 57 L101.4 60 L103 100 L102.5 116 Z" fill="url(#${id}h)"/>
      <circle cx="100" cy="51" r="5.6" fill="url(#${id}h)"/><circle cx="100" cy="51" r="2.8" fill="#f4ead3"/>
      <path d="M98.4 46.5 L99.4 20 L100 14 L100.6 20 L101.6 46.5 Z" fill="url(#${id}h)"/>`;
    const s = `<path d="M99.5 124 L99.6 100 L100 20 L100.4 100 L100.5 124 Z" fill="#8f1d1d"/><circle cx="100" cy="121" r="2.6" fill="#8f1d1d"/>`;
    const cap = `<circle cx="100" cy="100" r="5.4" fill="url(#${id}b)" stroke="#6e4f17" stroke-width=".6"/><circle cx="100" cy="100" r="1.6" fill="#3b2a0c"/>`;
    return `${defs}<g filter="url(#${id}c)"><circle cx="100" cy="100" r="99" fill="url(#${id}b)"/></g>
      <circle cx="100" cy="100" r="92.5" fill="url(#${id}bi)"/>
      <circle cx="100" cy="100" r="90" fill="url(#${id}d)"/>
      <circle cx="100" cy="100" r="85" fill="none" stroke="#3a2d1c" stroke-width=".7"/>
      <circle cx="100" cy="100" r="79" fill="none" stroke="#3a2d1c" stroke-width=".7"/>
      ${ticks(60, 85, 6, "", 0).replace(/<line /g, '<line stroke="#3a2d1c" stroke-width=".8" ')}
      ${ticks(12, 85, 6, "").replace(/<line /g, '<line stroke="#2a2016" stroke-width="2" ')}
      ${numerals(num, num === "roman" ? 63.5 : 64, { font, size: num === "roman" ? 15 : 18, weight: 600, fill: "#241b12" })}
      ${dateWindow(128, { fill: "#fffdf6", stroke: "#a98a4c", text: "#241b12", font })}
      ${handsSVG(h, m, s, `${id}s`, cap)}
      <circle cx="100" cy="100" r="90" fill="url(#${id}g)" pointer-events="none"/>`;
  },

  classic(id, num) {
    const font = "Outfit, Inter, sans-serif";
    const defs = `<defs>
      <linearGradient id="${id}b" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5b6270"/><stop offset=".45" stop-color="#1d2028"/>
        <stop offset=".55" stop-color="#2b2f38"/><stop offset="1" stop-color="#0b0c10"/></linearGradient>
      <radialGradient id="${id}d" cx="50%" cy="40%" r="65%"><stop offset="0" stop-color="#ffffff"/><stop offset=".8" stop-color="#f3f5f8"/><stop offset="1" stop-color="#d9dee6"/></radialGradient>
      ${glass(`${id}g`)}${shadowDef(`${id}s`, 1.6, 1.2, 0.35)}
      <filter id="${id}c" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="3" stdDeviation="3.5" flood-color="#000" flood-opacity=".5"/></filter></defs>`;
    const h = `<path d="M96 114 L95.6 100 L97.2 54 L100 48 L102.8 54 L104.4 100 L104 114 Z" fill="#111318"/>`;
    const m = `<path d="M97.4 116 L97 100 L98.6 26 L100 20 L101.4 26 L103 100 L102.6 116 Z" fill="#111318"/>`;
    const s = `<rect x="99.4" y="20" width="1.2" height="108" fill="#d92b2b"/><circle cx="100" cy="122" r="3.8" fill="#d92b2b"/>`;
    const cap = `<circle cx="100" cy="100" r="4.6" fill="#d92b2b"/><circle cx="100" cy="100" r="1.5" fill="#fff"/>`;
    return `${defs}<g filter="url(#${id}c)"><circle cx="100" cy="100" r="99" fill="url(#${id}b)"/></g>
      <circle cx="100" cy="100" r="91" fill="url(#${id}d)"/>
      ${ticks(60, 88, 4.5, "").replace(/<line /g, '<line stroke="#7d8594" stroke-width=".9" ')}
      ${ticks(12, 88, 8, "").replace(/<line /g, '<line stroke="#111318" stroke-width="2.6" ')}
      ${numerals(num, num === "roman" ? 62 : 64, { font: num === "roman" ? "'Playfair Display', serif" : font, size: num === "roman" ? 15 : 19.5, weight: 600, fill: "#111318" })}
      ${handsSVG(h, m, s, `${id}s`, cap)}
      <circle cx="100" cy="100" r="91" fill="url(#${id}g)" pointer-events="none"/>`;
  },

  midnight(id, num) {
    let sun = "";
    for (let i = 0; i < 120; i++) { const [x, y] = P(88, i, 120); sun += `<line x1="100" y1="100" x2="${f1(x)}" y2="${f1(y)}"/>`; }
    const defs = `<defs>
      <linearGradient id="${id}b" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#cfd5df"/><stop offset=".35" stop-color="#5d6676"/>
        <stop offset=".6" stop-color="#20252e"/><stop offset="1" stop-color="#9aa3b2"/></linearGradient>
      <radialGradient id="${id}d" cx="50%" cy="42%" r="62%"><stop offset="0" stop-color="#2a4272"/><stop offset=".55" stop-color="#14254a"/><stop offset="1" stop-color="#070e20"/></radialGradient>
      <linearGradient id="${id}gl" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#fff1c2"/><stop offset=".5" stop-color="#e0b54e"/><stop offset="1" stop-color="#a87a1e"/></linearGradient>
      <linearGradient id="${id}gd" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#b98a2a"/><stop offset="1" stop-color="#7a5612"/></linearGradient>
      ${glass(`${id}g`)}${shadowDef(`${id}s`, 2, 1.4, 0.6)}
      <filter id="${id}c" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="3" stdDeviation="4" flood-color="#000" flood-opacity=".6"/></filter></defs>`;
    const r = num === "none" ? 86 : 89, len = num === "none" ? 15 : 7;
    // dauphine hands: two facets in different shades read as a 3D ridge
    const h = `<path d="M100 112 L95 100 L100 50 Z" fill="url(#${id}gl)"/><path d="M100 112 L105 100 L100 50 Z" fill="url(#${id}gd)"/>`;
    const m = `<path d="M100 114 L96.2 100 L100 18 Z" fill="url(#${id}gl)"/><path d="M100 114 L103.8 100 L100 18 Z" fill="url(#${id}gd)"/>`;
    const s = `<rect x="99.45" y="22" width="1.1" height="104" fill="#f0c860"/><circle cx="100" cy="122" r="3" fill="#f0c860"/>`;
    const cap = `<circle cx="100" cy="100" r="4.6" fill="url(#${id}gl)"/><circle cx="100" cy="100" r="1.4" fill="#0a1224"/>`;
    return `${defs}<g filter="url(#${id}c)"><circle cx="100" cy="100" r="99" fill="url(#${id}b)"/></g>
      <circle cx="100" cy="100" r="92" fill="#0b1328" stroke="#d9ae4c" stroke-width=".8"/>
      <circle cx="100" cy="100" r="90" fill="url(#${id}d)"/>
      <g stroke="#ffffff" stroke-opacity=".045" stroke-width=".7">${sun}</g>
      ${ticks(60, 89, 3, "").replace(/<line /g, '<line stroke="#c9a14a" stroke-opacity=".7" stroke-width=".7" ')}
      <g filter="url(#${id}s)">${bars(r, len, 3.4, `fill="url(#${id}gl)"`, { double12: true, only: num === "quarters" ? [1, 2, 4, 5, 7, 8, 10, 11] : null })}</g>
      ${numerals(num, num === "roman" ? 64 : 66, { font: num === "roman" ? "'Playfair Display', serif" : "Outfit, sans-serif", size: num === "roman" ? 15.5 : 18, weight: 500, fill: "#e8c56c" })}
      ${handsSVG(h, m, s, `${id}s`, cap)}
      <circle cx="100" cy="100" r="90" fill="url(#${id}g)" pointer-events="none" opacity=".7"/>`;
  },

  bold(id, num) {
    const defs = `<defs>
      <linearGradient id="${id}b" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#f2f4f7"/><stop offset=".45" stop-color="#9aa1ab"/>
        <stop offset=".55" stop-color="#c9ced6"/><stop offset="1" stop-color="#6b727d"/></linearGradient>
      ${glass(`${id}g`)}${shadowDef(`${id}s`, 1.4, 1, 0.3)}
      <filter id="${id}c" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="3" stdDeviation="3.5" flood-color="#000" flood-opacity=".5"/></filter></defs>`;
    const showN = num !== "none";
    const h = `<rect x="95.3" y="44" width="9.4" height="70" fill="#0d0d0f"/>`;
    const m = `<rect x="96.4" y="16" width="7.2" height="98" fill="#0d0d0f"/>`;
    const s = `<rect x="99.2" y="20" width="1.6" height="106" fill="#e0421b"/>`;
    const cap = `<circle cx="100" cy="100" r="3.2" fill="#0d0d0f"/>`;
    return `${defs}<g filter="url(#${id}c)"><circle cx="100" cy="100" r="99" fill="url(#${id}b)"/></g>
      <circle cx="100" cy="100" r="94" fill="#ffffff"/>
      ${ticks(60, 91, 6, "", 5).replace(/<line /g, '<line stroke="#0d0d0f" stroke-width="2.2" ')}
      ${bars(91, showN ? 16 : 24, showN ? 5.4 : 6.8, 'fill="#0d0d0f"')}
      ${numerals(num, num === "roman" ? 58 : 60, { font: num === "roman" ? "'Playfair Display', serif" : "Outfit, sans-serif", size: num === "roman" ? 14 : 18, weight: 700, fill: "#0d0d0f" })}
      ${handsSVG(h, m, s, `${id}s`, cap)}
      <circle cx="100" cy="100" r="94" fill="url(#${id}g)" pointer-events="none" opacity=".6"/>`;
  },

  soft(id, num) {
    const defs = `<defs>
      <filter id="${id}o" x="-30%" y="-30%" width="160%" height="160%">
        <feDropShadow dx="-3.5" dy="-3.5" stdDeviation="4" flood-color="#fff" flood-opacity=".09"/>
        <feDropShadow dx="4" dy="5" stdDeviation="5" flood-color="#000" flood-opacity=".55"/></filter>
      <radialGradient id="${id}d" cx="35%" cy="30%" r="80%"><stop offset="0" stop-color="var(--fg)" stop-opacity=".10"/><stop offset="1" stop-color="var(--fg)" stop-opacity="0"/></radialGradient>
      <radialGradient id="${id}w" cx="50%" cy="50%" r="50%"><stop offset=".86" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".35"/></radialGradient>
      ${shadowDef(`${id}s`, 2, 1.6, 0.45)}</defs>`;
    let dots = "";
    for (let i = 0; i < 12; i++) {
      if ((num === "quarters" && i % 3 === 0) || num === "roman" || num === "arabic") continue;
      const [x, y] = P(num === "none" ? 80 : 82, i);
      dots += `<circle cx="${f1(x)}" cy="${f1(y)}" r="${i % 3 ? 2.6 : 3.6}" fill="var(--fg)" fill-opacity=".85"/>`;
    }
    const h = `<rect x="96.5" y="52" width="7" height="58" rx="3.5" fill="var(--fg)"/>`;
    const m = `<rect x="97.6" y="24" width="4.8" height="88" rx="2.4" fill="var(--fg)" fill-opacity=".92"/>`;
    const s = `<rect x="99.3" y="20" width="1.4" height="104" rx=".7" fill="var(--accent)"/><circle cx="100" cy="120" r="3" fill="var(--accent)"/>`;
    const cap = `<circle cx="100" cy="100" r="5" fill="var(--accent)"/><circle cx="100" cy="100" r="1.8" fill="var(--solid, #111)"/>`;
    return `${defs}<g filter="url(#${id}o)"><circle cx="100" cy="100" r="97" fill="var(--solid, #10131a)"/></g>
      <circle cx="100" cy="100" r="97" fill="url(#${id}d)"/>
      <circle cx="100" cy="100" r="88" fill="var(--solid, #10131a)"/><circle cx="100" cy="100" r="88" fill="url(#${id}w)"/>
      <circle cx="100" cy="100" r="88" fill="none" stroke="var(--fg)" stroke-opacity=".06" stroke-width="1"/>
      ${dots}
      ${numerals(num, num === "quarters" ? 70 : 72, { font: "var(--font-display), Outfit, sans-serif", size: num === "roman" ? 13.5 : 16, weight: 400, fill: "var(--fg)" })}
      ${handsSVG(h, m, s, `${id}s`, cap)}`;
  },

  minimal(id, num) {
    const h = `<rect x="98.4" y="52" width="3.2" height="52" rx="1.6" fill="var(--fg)"/>`;
    const m = `<rect x="99" y="22" width="2" height="82" rx="1" fill="var(--fg)"/>`;
    const s = `<rect x="99.5" y="18" width="1" height="98" fill="var(--accent)"/>`;
    const cap = `<circle cx="100" cy="100" r="3" fill="var(--accent)"/>`;
    return `<circle cx="100" cy="100" r="97" fill="none" stroke="var(--fg)" stroke-opacity=".18" stroke-width="1"/>
      ${ticks(60, 94, 3, "", 5).replace(/<line /g, '<line stroke="var(--fg)" stroke-opacity=".35" stroke-width=".6" ')}
      ${ticks(12, 94, 7, "").replace(/<line /g, '<line stroke="var(--fg)" stroke-width="1.3" ')}
      ${numerals(num, num === "roman" ? 72 : 74, { font: "var(--font-display), Outfit, sans-serif", size: num === "roman" ? 12 : 16, weight: 300, fill: "var(--fg)" })}
      ${handsSVG(h, m, s, null, cap)}`;
  },
};

// SVG presentation attributes cannot use CSS variables: move any attribute holding var(--…) into one style="".
function themeVars(svg) {
  return svg.replace(/<([a-zA-Z]+)([^<>]*?)(\/?)>/g, (m, tag, attrs, sc) => {
    const st = [];
    const rest = attrs.replace(/\s([a-z-]+)="([^"]*var\(--[^"]*)"/g, (_, k, v) => { st.push(`${k}:${v}`); return ""; });
    return st.length ? `<${tag}${rest} style="${st.join(";")}"${sc}>` : m;
  });
}

/** SVG markup for a clock face. face: one of FACES; numerals: one of NUMERALS. */
export function dialSVG(face = "modern", numeralsKind = "auto") {
  const f = FACE_FN[face] ? face : "modern";
  const num = numeralsKind && numeralsKind !== "auto" ? numeralsKind : DEFAULT_NUMERALS[f];
  const id = `kd${++seq}x`;
  return `<svg viewBox="0 0 200 200" class="dial dial-${f}" role="img" aria-label="Analog clock">${themeVars(FACE_FN[f](id, num))}</svg>`;
}
