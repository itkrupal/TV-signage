import { html, useState, useEffect, useRef, useMemo, useApi, GET, POST, PUT, DEL, Icon, Button, Card, Badge, PageHead, Spinner,
  Select, Field, Input, Toggle, Modal, Empty, toast, confirmDialog } from "../lib.js";
import { renderClockBoard, flagEmoji, offsetMinutes } from "/static/shared/clock.js";
import { MediaPicker } from "./media.js";
import { dialSVG, FACES, NUMERALS } from "/static/shared/dials.js";

const LAYOUTS = [["grid", "Cards grid"], ["hero", "Headquarters focus"], ["list", "Departure-board list"], ["analog", "Analog dials"]];
const DATE_FORMATS = [["long", "Monday, 24 November 2026"], ["medium", "Mon, 24 Nov 2026"], ["short", "24/11/2026"], ["us", "Mon, 11/24/2026"], ["iso", "2026-11-24"], ["none", "Don't show date"]];
const THEMES = [["elegant-clock", "Elegant (gold on black)"], ["corporate-dark", "Corporate dark"], ["premium-light", "Premium light"],
  ["minimal-black", "Minimal black"], ["modern-gradient", "Modern gradient"], ["inherit", "Same as screen theme"]];
const GRADIENTS = [["aurora", "Aurora"], ["midnight", "Midnight"], ["ocean", "Ocean"], ["sunset", "Sunset"], ["graphite", "Graphite"], ["ivory", "Ivory"]];

// Visual picker for the analog dial design: every face drawn at 10:10 in the board's theme.
function FacePicker({ value, numerals, theme, onChange }) {
  const box = useRef(null);
  // same markup for the same numerals, so re-renders don't replace the SVGs (and reset the hands)
  const svgs = useMemo(() => Object.fromEntries(FACES.map(([id]) => [id, dialSVG(id, numerals)])), [numerals]);
  useEffect(() => {
    box.current?.querySelectorAll(".face-tile").forEach((t) => {
      const set = (c, deg) => t.querySelector(c)?.setAttribute("transform", `rotate(${deg} 100 100)`);
      set(".h", 305); set(".m", 60); set(".s", 210);
      const dw = t.querySelector(".dw"); if (dw) dw.textContent = String(new Date().getDate());
    });
  });
  return html`<div class="face-picker kp-stage theme-${theme === "inherit" ? "corporate-dark" : theme}" ref=${box}>
    ${FACES.map(([id, label, hint]) => html`<button type="button" class="face-tile ${value === id ? "on" : ""}" title=${hint} onClick=${() => onChange(id)}>
      <span class="face-svg" dangerouslySetInnerHTML=${{ __html: svgs[id] }}/><b>${label}</b></button>`)}</div>`;
}

export function ClockPreview({ board, theme = "corporate-dark" }) {
  const host = useRef(null);
  const json = JSON.stringify(board);
  useEffect(() => {
    if (!host.current || !board) return;
    const b = JSON.parse(json);
    const mid = b.settings.background?.type === "media" && b.settings.background.media_id;
    if (mid) b.settings.background_media = { url: `/media/${mid}/background` };
    const r = renderClockBoard(host.current, b);
    return () => r.dispose();
  }, [json]);
  return html`<div class="clock-stage"><div class="kp-stage theme-${theme}" ref=${host}/></div>`;
}

export function WorldClocks() {
  const list = useApi("/api/clocks");
  const [sel, setSel] = useState(null);
  useEffect(() => { if (list.data && !sel && list.data.items[0]) setSel(list.data.items[0].id); }, [list.data]);
  if (!list.data) return html`<${Spinner}/>`;
  const create = async () => {
    const b = await POST("/api/clocks", { name: "New clock board", cities: [{ name: "London", country: "UK", cc: "GB", tz: "Europe/London" }] });
    await list.reload(); setSel(b.id);
  };
  return html`
    <${PageHead} title="World Clocks" subtitle="Clock boards are reusable: use them as full-screen items, in split layouts, or as the idle screen.">
      ${list.data.items.length > 1 ? html`<div style="width:240px"><${Select} value=${sel} onChange=${(v) => setSel(Number(v))} options=${list.data.items.map((b) => [b.id, b.name])}/></div>` : null}
      <${Button} kind="primary" icon="plus" onClick=${create}>New clock board</${Button}>
    </${PageHead}>
    ${sel ? html`<${BoardEditor} key=${sel} id=${sel} onChanged=${list.reload} onDeleted=${() => { setSel(null); list.reload(); }}/>`
      : html`<div class="card"><${Empty} icon="clock" title="No clock boards" action=${html`<${Button} kind="primary" onClick=${create}>Create one</${Button}>`}/></div>`}`;
}

function BoardEditor({ id, onChanged, onDeleted }) {
  const [b, setB] = useState(null);
  const [dirty, setDirty] = useState(false);
  const [cities, setCities] = useState(null);
  const [drag, setDrag] = useState(null);
  const [pickBg, setPickBg] = useState(false);
  useEffect(() => { GET(`/api/clocks/${id}`).then((d) => { setB(d); setDirty(false); }); GET("/api/clocks/cities").then(setCities); }, [id]);
  if (!b) return html`<${Spinner}/>`;
  const s = b.settings;
  const set = (patch) => { setB({ ...b, ...patch }); setDirty(true); };
  const setS = (patch) => set({ settings: { ...s, ...patch } });
  const save = async () => {
    const { background_media_url, ...settings } = s;
    const d = await PUT(`/api/clocks/${id}`, { name: b.name, cities: b.cities, settings });
    setB({ ...d, settings: { ...d.settings, background_media_url } }); setDirty(false); toast("Clock board saved"); onChanged();
  };
  const remove = async () => {
    if (!(await confirmDialog({ title: "Delete clock board?", danger: true, confirm: "Delete", message: `“${b.name}” will be removed.` }))) return;
    await DEL(`/api/clocks/${id}`); toast("Deleted"); onDeleted();
  };
  const moveCity = (from, to) => { const a = [...b.cities]; const [m] = a.splice(from, 1); a.splice(to, 0, m);
    let home = s.home_index || 0; if (home === from) home = to; else if (from < home && to >= home) home--; else if (from > home && to <= home) home++;
    set({ cities: a, settings: { ...s, home_index: home } }); };
  const now = new Date();
  return html`<div class="clock-layout">
    <div class="stack">
      <${Card} title="Live preview" subtitle="Rendered with the same engine as the TV, updating every second" actions=${html`<${Badge} kind="info">${b.cities.length} cities</${Badge}>`}>
        <${ClockPreview} board=${b} theme=${s.theme === "inherit" ? "corporate-dark" : "corporate-dark"}/>
      </${Card}>
      <${Card} title="Cities" subtitle="Drag to reorder · the starred city is the reference for time offsets">
        <div class="stack" style="gap:8px">
          ${b.cities.map((c, i) => html`<div class="city-row" key=${c.name + c.tz + i} draggable="true" onDragStart=${() => setDrag(i)}
              onDragOver=${(e) => e.preventDefault()} onDrop=${() => { if (drag != null && drag !== i) moveCity(drag, i); setDrag(null); }}>
            <span class="grip"><${Icon} name="grip" size=${16}/></span><span class="flag">${flagEmoji(c.cc)}</span>
            <div style="min-width:0"><b>${c.name}</b> <span class="muted small">${c.country}</span>
              <div class="tz">${c.tz} · UTC${fmtOff(offsetMinutes(now, c.tz))}</div></div>
            <input class="input" style="height:30px" placeholder="Label (optional)" value=${c.label || ""}
              onInput=${(e) => set({ cities: b.cities.map((x, j) => j === i ? { ...x, label: e.target.value } : x) })}/>
            <div class="row" style="gap:2px">
              <button class="icon-btn ${i === (s.home_index || 0) ? "home" : ""}" title="Reference (home) city" onClick=${() => setS({ home_index: i })}><${Icon} name="star" size=${16}/></button>
              <button class="icon-btn danger" title="Remove" onClick=${() => set({ cities: b.cities.filter((_, j) => j !== i), settings: { ...s, home_index: Math.max(0, (s.home_index || 0) - (i < (s.home_index || 0) ? 1 : 0)) } })}><${Icon} name="x" size=${16}/></button>
            </div></div>`)}
          ${cities ? html`<${CityAdder} db=${cities} onAdd=${(c) => set({ cities: [...b.cities, c] })}/>` : null}
        </div>
      </${Card}>
    </div>
    <div class="stack">
      <${Card} title="Board settings" actions=${html`<${Button} small kind="danger" icon="trash" onClick=${remove}/>`}>
        <div class="form">
          <${Field} label="Board name"><${Input} value=${b.name} onInput=${(v) => set({ name: v })}/></${Field}>
          <${Field} label="Title shown on screen"><${Input} value=${s.title} placeholder="e.g. Our Global Offices" onInput=${(v) => setS({ title: v })}/></${Field}>
          <${Field} label="Subtitle"><${Input} value=${s.subtitle} placeholder="Optional" onInput=${(v) => setS({ subtitle: v })}/></${Field}>
          <${Field} label="Layout"><${Select} value=${s.layout} options=${LAYOUTS} onChange=${(v) => setS({ layout: v })}/></${Field}>
          ${s.layout === "analog" ? html`
            <${Field} label="Clock face" hint=${(FACES.find((f) => f[0] === (s.face || "modern")) || FACES[0])[2]}>
              <${FacePicker} value=${s.face || "modern"} numerals=${s.numerals || "auto"} theme=${s.theme} onChange=${(v) => setS({ face: v })}/></${Field}>
            <${Field} label="Numerals"><${Select} value=${s.numerals || "auto"} options=${NUMERALS} onChange=${(v) => setS({ numerals: v })}/></${Field}>` : null}
          <div class="form cols2">
            <${Field} label="Time format"><div class="seg"><button class=${!s.hour12 ? "on" : ""} onClick=${() => setS({ hour12: false })}>24-hour</button>
              <button class=${s.hour12 ? "on" : ""} onClick=${() => setS({ hour12: true })}>12-hour</button></div></${Field}>
            <${Field} label="Seconds"><${Toggle} checked=${s.show_seconds} label="Show seconds" onChange=${(v) => setS({ show_seconds: v })}/></${Field}>
          </div>
          <${Field} label="Date format"><${Select} value=${s.date_format} options=${DATE_FORMATS} onChange=${(v) => setS({ date_format: v })}/></${Field}>
          <${Field} label="Theme"><${Select} value=${s.theme} options=${THEMES} onChange=${(v) => setS({ theme: v })}/></${Field}>
          <${Field} label="Background"><${Select} value=${s.background?.type || "theme"} onChange=${(v) => setS({ background: { ...s.background, type: v } })}
            options=${[["theme", "Theme default"], ["gradient", "Gradient preset"], ["color", "Solid colour"], ["media", "Image from library"]]}/></${Field}>
          ${s.background?.type === "gradient" ? html`<${Field} label="Gradient"><${Select} value=${s.background.gradient || "aurora"} options=${GRADIENTS}
            onChange=${(v) => setS({ background: { ...s.background, gradient: v } })}/></${Field}>` : null}
          ${s.background?.type === "color" ? html`<${Field} label="Colour"><input class="input" type="color" value=${s.background.color || "#06080f"}
            onInput=${(e) => setS({ background: { ...s.background, color: e.target.value } })}/></${Field}>` : null}
          ${s.background?.type === "media" ? html`<${Field} label="Background image">
            <${Button} icon="image" onClick=${() => setPickBg(true)}>${s.background.media_id ? `Image #${s.background.media_id} — change` : "Choose image"}</${Button}></${Field}>` : null}
          <${Field} label=${`Text size · ${Math.round((s.font_scale || 1) * 100)}%`}><input type="range" min="0.6" max="1.6" step="0.05" value=${s.font_scale || 1}
            onInput=${(e) => setS({ font_scale: Number(e.target.value) })}/></${Field}>
          <div class="stack" style="gap:10px">
            <${Toggle} checked=${s.show_flags} label="Show country flags" onChange=${(v) => setS({ show_flags: v })}/>
            <${Toggle} checked=${s.show_offset} label="Show time difference to reference city" onChange=${(v) => setS({ show_offset: v })}/>
            <${Toggle} checked=${s.show_daynight} label="Show day / night indicator" onChange=${(v) => setS({ show_daynight: v })}/>
          </div>
        </div>
      </${Card}>
      <div class="callout info small"><${Icon} name="globe"/><div>Clocks run entirely offline using the time-zone database built into the browser on the signage PC. Daylight-saving changes are applied automatically.</div></div>
      ${dirty ? html`<div class="dirty-bar"><span>Unsaved changes</span><div class="spacer"/><${Button} small kind="primary" icon="check" onClick=${save}>Save board</${Button}></div>` : null}
    </div>
    ${pickBg ? html`<${MediaPicker} kind="image" onClose=${() => setPickBg(false)} onPick=${([m]) => { setS({ background: { ...s.background, media_id: m.id }, background_media_url: m.url }); setPickBg(false); }}/>` : null}
  </div>`;
}

function fmtOff(m) { const sign = m < 0 ? "−" : "+"; const a = Math.abs(m); return `${sign}${Math.floor(a / 60)}${a % 60 ? ":" + String(a % 60).padStart(2, "0") : ""}`; }

function CityAdder({ db, onAdd }) {
  const [q, setQ] = useState("");
  const [open, setOpen] = useState(false);
  const [custom, setCustom] = useState(null);
  const res = useMemo(() => {
    if (!q) return [];
    const s = q.toLowerCase();
    return db.cities.filter((c) => c.name.toLowerCase().includes(s) || c.country.toLowerCase().includes(s) || c.tz.toLowerCase().includes(s)).slice(0, 12);
  }, [q]);
  return html`<div class="row" style="gap:8px;margin-top:4px">
    <div class="combo" style="flex:1"><div class="search" style="max-width:none"><${Icon} name="search" size=${16}/>
      <input class="input" placeholder="Add a city — e.g. Tokyo, Paris, Mumbai" value=${q} onInput=${(e) => { setQ(e.target.value); setOpen(true); }}
        onFocus=${() => setOpen(true)} onBlur=${() => setTimeout(() => setOpen(false), 150)}/></div>
      ${open && res.length ? html`<div class="combo-list">${res.map((c) => html`<button onMouseDown=${() => { onAdd({ ...c, label: "" }); setQ(""); }}>
        <span style="font-family:'Noto Color Emoji'">${flagEmoji(c.cc)}</span><b>${c.name}</b><span class="muted">${c.country}</span><span class="tz">${c.tz}</span></button>`)}</div>` : null}</div>
    <${Button} icon="plus" onClick=${() => setCustom({ name: q || "", country: "", cc: "", tz: "UTC" })}>Custom city</${Button}>
    ${custom ? html`<${Modal} title="Add a custom city" onClose=${() => setCustom(null)} footer=${html`<${Button} onClick=${() => setCustom(null)}>Cancel</${Button}>
      <${Button} kind="primary" disabled=${!custom.name} onClick=${() => { onAdd(custom); setCustom(null); setQ(""); }}>Add city</${Button}>`}>
      <div class="form">
        <${Field} label="City name"><${Input} value=${custom.name} onInput=${(v) => setCustom({ ...custom, name: v })}/></${Field}>
        <div class="form cols2"><${Field} label="Country"><${Input} value=${custom.country} onInput=${(v) => setCustom({ ...custom, country: v })}/></${Field}>
          <${Field} label="Country code (for flag)" hint="Two letters, e.g. IN"><${Input} value=${custom.cc} maxLength="2" onInput=${(v) => setCustom({ ...custom, cc: v.toUpperCase() })}/></${Field}></div>
        <${Field} label="Time zone"><${Select} value=${custom.tz} options=${db.timezones} onChange=${(v) => setCustom({ ...custom, tz: v })}/></${Field}>
      </div></${Modal}>` : null}
  </div>`;
}
