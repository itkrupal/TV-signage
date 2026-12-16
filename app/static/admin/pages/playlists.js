import { html, useState, useEffect, useRef, useApi, GET, POST, PUT, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select,
  Field, Input, Toggle, Modal, Empty, Tabs, toast, confirmDialog, dur, TYPE_META, PlayerFrame, ytInfo, ytThumb } from "../lib.js";
import { MediaPicker } from "./media.js";
import { qrSvg, qrPayload, qrDefaultCaption } from "/static/shared/qr.js";

const TRANSITIONS = [["", "Default"], ["fade", "Fade"], ["crossfade", "Crossfade"], ["slide-left", "Slide left"], ["slide-up", "Slide up"],
  ["zoom", "Zoom"], ["blur", "Blur"], ["none", "Cut (none)"]];
const FITS = [["", "Screen default"], ["contain", "Contain — show whole image"], ["cover", "Cover — fill, may crop"], ["stretch", "Stretch — fill, may distort"]];

const ADD = [
  ["image", "image", "Images", "Photos, posters, banners"],
  ["video", "video", "Videos", "MP4 files from the library"],
  ["youtube", "youtube", "YouTube / stream", "Video, live or playlist link"],
  ["clock", "clock", "World clock", "Full-screen time zones"],
  ["split", "split", "Clock + banner", "Media beside a clock panel"],
  ["promo", "promo", "Info screen", "Title, bullet points, media"],
  ["qr", "qr", "Scan me (QR)", "Link, contact or Wi-Fi code"],
  ["playlist", "playlist", "Another playlist", "Queue a whole playlist here"],
  ["capture", "hdmi", "Capture input", "Live HDMI picture via a USB capture card"],
];

const LAYOUTS = [
  ["full", "Full screen", "Content uses the whole screen"],
  ["side", "Side panel", "Content + ads / clock panel"],
  ["bar", "Ticker", "Content + scrolling news bar"],
  ["lband", "L-band", "Panel + ticker, like TV news"],
];

const DESIGN_DEFAULT = {
  layout: "full",
  side: { position: "right", size: 0.26, mode: "ads", media_ids: [], seconds: 8, fit: "cover", clock_board_id: null, title: "", text: "" },
  bar: { size: 0.09, label: "NEWS", text: "", speed: 1, show_clock: true, style: "accent" },
  logo: { media_id: null, position: "tr", size: 0.09, opacity: 0.92 },
  qr: { enabled: false, kind: "contact", url: "", text: "", name: "", org: "", phone: "", email: "", website: "", address: "",
    ssid: "", password: "", security: "WPA", hidden: false, wa_phone: "", wa_message: "", caption: "",
    placement: "zone", zone_pos: "bottom", column_side: "right", position: "br", size: 0.18, style: "auto", opacity: 0.85, hide_on_full: true },
};
const mergeDesign = (d) => ({ ...DESIGN_DEFAULT, ...(d || {}), side: { ...DESIGN_DEFAULT.side, ...(d?.side || {}) },
  bar: { ...DESIGN_DEFAULT.bar, ...(d?.bar || {}) }, logo: { ...DESIGN_DEFAULT.logo, ...(d?.logo || {}) },
  qr: { ...DESIGN_DEFAULT.qr, ...(d?.qr || {}) } });

const blank = (type, extra = {}) => ({ type, title: "", media_id: null, clock_board_id: null, duration: null, enabled: true, transition: null, options: {}, ...extra });
const key = () => Math.random().toString(36).slice(2);

// Sound level 0..1, or null = inherit (shown as a checkbox + slider).
function VolumeField({ label, value, onChange, inherit, hint }) {
  const on = value != null;
  return html`<${Field} label=${label} hint=${hint}>
    <div class="vol-field">
      <label class="vol-inherit"><input type="checkbox" checked=${!on} onChange=${(e) => onChange(e.target.checked ? null : 0.8)}/> ${inherit}</label>
      <div class="row vol-row ${on ? "" : "off"}"><${Icon} name="volume" size=${16}/>
        <input type="range" min="0" max="100" step="5" disabled=${!on} value=${Math.round((value ?? 0.8) * 100)}
          onInput=${(e) => onChange(Number(e.target.value) / 100)}/>
        <b class="vol-val">${on ? `${Math.round(value * 100)}%` : "—"}</b></div></div></${Field}>`;
}

function itemThumb(it) { return it.type === "youtube" ? ytThumb(it.options?.url) : it.thumb; }
let PL_INDEX = {}; // playlist id -> summary, for queued playlist items
function itemTitle(it) {
  if (it.type === "playlist") return `Playlist: ${PL_INDEX[it.options?.playlist_id]?.name || "(deleted)"}`;
  return it.title || it.media_title || TYPE_META[it.type]?.label;
}
function itemSeconds(it, settings) {
  if (it.type === "playlist") return PL_INDEX[it.options?.playlist_id]?.total_seconds || null;
  if (it.duration) return it.duration;
  if (it.type === "video") return it.media_duration || 30;
  if (it.type === "image") return settings.image_duration || 12;
  if (it.type === "youtube" || it.type === "capture") return null;
  return it.type === "clock" ? 30 : 20;
}

export function Playlists({ route }) {
  const list = useApi("/api/playlists");
  const boards = useApi("/api/clocks");
  const sel = Number(route.rest[0]) || list.data?.items?.[0]?.id;
  if (!list.data) return html`<${Spinner}/>`;
  const create = async () => {
    const p = await POST("/api/playlists", { name: "New playlist" });
    await list.reload();
    location.hash = `#/playlists/${p.id}`;
  };
  const items = list.data.items;
  PL_INDEX = Object.fromEntries(items.map((p) => [p.id, p]));
  return html`
    <${PageHead} title="Playlists" subtitle="A playlist is a channel: content that loops, plus an optional screen design with ads, a ticker and your logo.">
      <${Button} kind="primary" icon="plus" onClick=${create}>New playlist</${Button}>
    </${PageHead}>
    <div class="pl-layout">
      <div class="card pl-side">
        <div class="pl-picker"><${Select} value=${sel} options=${items.map((p) => [p.id, `${p.name}${p.is_default ? " (default)" : ""}`])}
          onChange=${(v) => { location.hash = `#/playlists/${v}`; }}/></div>
        <div class="pl-list">${items.map((p) => html`<a class="pl-item ${p.id === sel ? "on" : ""}" href="#/playlists/${p.id}" style="color:inherit">
          <${Icon} name="playlist"/><div style="flex:1;min-width:0"><b>${p.name}</b><span>${p.enabled_items} items · ${dur(p.total_seconds)}</span></div>
          ${p.is_default ? html`<${Badge} kind="accent">Default</${Badge}>` : null}</a>`)}
          ${!items.length ? html`<${Empty} icon="playlist" title="No playlists"/>` : null}</div>
      </div>
      ${sel ? html`<${Editor} key=${sel} id=${sel} boards=${boards.data?.items || []} playlists=${items} onListChange=${list.reload}/>`
        : html`<div class="card"><${Empty} icon="playlist" title="Create your first playlist" action=${html`<${Button} kind="primary" icon="plus" onClick=${create}>New playlist</${Button}>`}/></div>`}
    </div>`;
}

function Editor({ id, boards, playlists, onListChange }) {
  const [p, setP] = useState(null);
  const [items, setItems] = useState([]);
  const [meta, setMeta] = useState(null);
  const [dirty, setDirty] = useState(false);
  const [tab, setTab] = useState("content");
  const [picker, setPicker] = useState(null);
  const [editing, setEditing] = useState(null);
  const [preview, setPreview] = useState(null);
  const [drag, setDrag] = useState(null);
  const [drop, setDrop] = useState(null);
  const load = async () => {
    const d = await GET(`/api/playlists/${id}`);
    setP(d); setItems(d.items.map((i) => ({ ...i, _k: key() })));
    setMeta({ name: d.name, description: d.description, settings: { ...(d.settings || {}), design: mergeDesign(d.settings?.design) } });
    setDirty(false);
  };
  useEffect(() => { load(); }, [id]);
  useEffect(() => {
    const warn = (e) => { if (dirty) { e.preventDefault(); e.returnValue = ""; } };
    addEventListener("beforeunload", warn);
    return () => removeEventListener("beforeunload", warn);
  }, [dirty]);
  if (!p) return html`<${Spinner}/>`;
  const change = (fn) => { setItems(fn); setDirty(true); };
  const setSettings = (patch) => { setMeta((m) => ({ ...m, settings: { ...m.settings, ...patch } })); setDirty(true); };
  const setDesign = (d) => setSettings({ design: d });
  const save = async (applyNow = false) => {
    const body = { ...meta, items: items.map(({ type, title, media_id, clock_board_id, duration, enabled, transition, options }) =>
      ({ type, title, media_id, clock_board_id, duration: duration || null, enabled, transition, options })) };
    await PUT(`/api/playlists/${id}`, body);
    if (!applyNow) toast("Saved — the TV switches over after the current item");
    else {
      // restart this playlist now on every screen that is playing it
      const scr = await GET("/api/screens", { quiet: true }).catch(() => ({ items: [] }));
      const onAir = scr.items.filter((x) => x.playlist?.id === id);
      for (const x of onAir) await POST(`/api/screens/${x.screen.id}/player/apply_now`, {}, { quiet: true }).catch(() => {});
      toast(onAir.length ? `Saved and applied — ${onAir.map((x) => x.screen.name).join(", ")} restarted with the new content`
        : "Saved — this playlist is not playing on any screen right now", onAir.length ? "ok" : "warn", 5000);
    }
    await load(); onListChange();
  };
  const onPick = (ms) => {
    change((it) => [...it, ...ms.map((m) => ({ ...blank(m.kind, { media_id: m.id, title: m.title }), _k: key(),
      thumb: m.thumb, media_title: m.title, media_kind: m.kind, media_duration: m.duration, media_width: m.width, media_height: m.height,
      duration: null }))]); // images follow the playlist's image duration unless given their own
    setPicker(null);
  };
  const add = (type) => {
    if (type === "image" || type === "video") return setPicker(type);
    if (type === "playlist") {
      const other = playlists.find((x) => x.id !== id);
      if (!other) return toast("Create another playlist first", "warn");
      const n = { ...blank("playlist", { title: "", options: { playlist_id: other.id } }), _k: key(), _new: true };
      return setEditing(n);
    }
    const b = boards[0];
    if ((type === "clock" || type === "split") && !b) return toast("Create a world clock board first", "warn");
    const n = type === "clock" ? { ...blank("clock", { clock_board_id: b.id, title: "World Clock", duration: 30 }), board_name: b.name }
      : type === "split" ? { ...blank("split", { clock_board_id: b.id, title: "Clock + Banner", duration: 20, options: { clock_side: "right", ratio: 0.36, max_cities: 4 } }), board_name: b.name }
      : type === "promo" ? blank("promo", { title: "Information screen", duration: 30, options: { badge: "RECEPTION", title: "Welcome", subtitle: "", body: "", footer: "", media_side: "left", show_clock: true } })
      : type === "qr" ? blank("qr", { title: "Scan me", duration: 20, options: { ...DESIGN_DEFAULT.qr, kind: "contact", title: "Scan me", subtitle: "", accent: "" } })
      : type === "capture" ? blank("capture", { title: "HDMI input", duration: null, options: { device: "", audio: true, volume: null, fit: "contain", resolution: "auto", skip_black: true, rotate: 0, crop: "none" } })
      : blank("youtube", { title: "", duration: null, options: { url: "", muted: null, start: 0, captions: false, volume: null } });
    n._k = key(); n._new = true;
    setEditing(n);
  };
  const onDrop = (target) => {
    if (drag == null || drag === target.k) return;
    change((it) => {
      const a = [...it];
      const from = a.findIndex((x) => x._k === drag);
      const [moved] = a.splice(from, 1);
      let to = a.findIndex((x) => x._k === target.k);
      if (target.after) to += 1;
      a.splice(to, 0, moved);
      return a;
    });
    setDrag(null); setDrop(null);
  };
  const move = (i, d) => change((it) => { const a = [...it]; const j = i + d; if (j < 0 || j >= a.length) return a; [a[i], a[j]] = [a[j], a[i]]; return a; });
  const upd = (k, patch) => change((it) => it.map((x) => x._k === k ? { ...x, ...patch } : x));
  const st = meta.settings;
  const total = items.filter((i) => i.enabled).reduce((s, i) => s + (itemSeconds(i, st) || 0), 0);
  const hasOpen = items.some((i) => i.enabled && i.type === "youtube" && !i.duration);
  const del = async () => {
    if (!(await confirmDialog({ title: "Delete playlist?", danger: true, confirm: "Delete", message: `“${p.name}” and its schedules will be deleted. Media files are kept.` }))) return;
    await DEL(`/api/playlists/${id}`); toast("Playlist deleted"); await onListChange(); location.hash = "#/playlists";
  };
  const dup = async () => { const n = await POST(`/api/playlists/${id}/duplicate`); toast("Playlist duplicated"); await onListChange(); location.hash = `#/playlists/${n.id}`; };
  const makeDefault = async () => { await POST(`/api/playlists/${id}/default`); toast("Set as default playlist"); load(); onListChange(); };
  const layout = LAYOUTS.find((l) => l[0] === st.design.layout);
  const previewItem = (it) => {
    if (!it.id) return toast("Save the playlist first to preview this new item", "warn");
    if (!it.enabled) return toast("This item is switched off — switch it on and save to preview it", "warn");
    setPreview({ item: it.id, title: itemTitle(it) });
  };
  return html`<div class="stack pl-editor">
    <div class="card"><div class="pl-head">
      <input class="input pl-name" value=${meta.name} aria-label="Playlist name" onInput=${(e) => { setMeta({ ...meta, name: e.target.value }); setDirty(true); }}/>
      <div class="pl-sum muted small">${items.filter((i) => i.enabled).length} items · ${hasOpen ? "open-ended (has a stream)" : `loop ≈ ${dur(total)}`} · ${layout?.[1] || "Full screen"}</div>
      <div class="pl-acts">
        ${p.is_default ? html`<${Badge} kind="accent">Default</${Badge}>` : html`<${Button} small icon="star" onClick=${makeDefault} title="Plays when nothing is scheduled">Set default</${Button}>`}
        <${Button} small kind="primary" icon="eye" onClick=${() => setPreview({ item: null })}>Preview</${Button}>
        <${Button} small icon="copy" onClick=${dup} title="Duplicate"/>
        <${Button} small kind="danger" icon="trash" onClick=${del} title="Delete playlist"/>
      </div></div>
      <div class="pl-tabs"><${Tabs} value=${tab} onChange=${setTab} tabs=${[["content", `Content (${items.length})`, "layers"], ["design", "Screen design", "frame"], ["settings", "Settings", "settings"]]}/></div>
    </div>

    ${tab === "content" ? html`
      <div class="items">${items.map((it, i) => html`<div key=${it._k} class="it ${it.enabled ? "" : "off"} ${drag === it._k ? "dragging" : ""} ${drop?.k === it._k ? (drop.after ? "drop-after" : "drop-before") : ""}"
          draggable="true" onDragStart=${(e) => { setDrag(it._k); e.dataTransfer.effectAllowed = "move"; }} onDragEnd=${() => { setDrag(null); setDrop(null); }}
          onDragOver=${(e) => { e.preventDefault(); const r = e.currentTarget.getBoundingClientRect(); setDrop({ k: it._k, after: e.clientY > r.top + r.height / 2 }); }}
          onDrop=${(e) => { e.preventDefault(); onDrop(drop || { k: it._k, after: false }); }}>
        <span class="grip" title="Drag to reorder"><${Icon} name="grip" size=${16}/></span>
        <div class="th ${it.type}" style=${itemThumb(it) ? `background-image:url(${itemThumb(it)})` : ""} onClick=${() => setEditing(it)}>
          ${itemThumb(it) ? null : html`<${Icon} name=${TYPE_META[it.type].icon} size=${20}/>`}<span class="n">${i + 1}</span></div>
        <div class="title" onClick=${() => setEditing(it)}><b>${itemTitle(it)}</b>
          <span><${Icon} name=${TYPE_META[it.type].icon} size=${12}/>${it.type === "playlist"
            ? `${PL_INDEX[it.options?.playlist_id]?.enabled_items ?? 0} items · ≈ ${dur(itemSeconds(it, st))} · plays with its own design`
            : `${TYPE_META[it.type].label} · ${itemSeconds(it, st) ? `${Math.round(itemSeconds(it, st))} s${it.type === "image" && !it.duration ? " (default)" : ""}` : it.type === "youtube" ? "until it ends" : it.type === "capture" ? "stays on air" : "auto"}${it.options?.volume != null && !it.options?.muted ? ` · vol ${Math.round(it.options.volume * 100)}%` : ""}`}
            ${it.options?.frame === "full" && st.design.layout !== "full" ? html` · <${Badge}>Full screen</${Badge}>` : null}
            ${it.media_status === "missing" ? html`<${Badge} kind="danger">File missing</${Badge}>` : null}</span></div>
        <div class="acts">
          <${Toggle} checked=${it.enabled} onChange=${(v) => upd(it._k, { enabled: v })}/>
          <button class="icon-btn hide-sm" title="Preview this item" onClick=${() => previewItem(it)}><${Icon} name="eye" size=${16}/></button>
          <button class="icon-btn" title="Edit" onClick=${() => setEditing(it)}><${Icon} name="edit" size=${16}/></button>
          <button class="icon-btn hide-sm" title="Move up" onClick=${() => move(i, -1)} disabled=${i === 0}><${Icon} name="chevdown" size=${16} cls="flip"/></button>
          <button class="icon-btn danger" title="Remove" onClick=${() => change((a) => a.filter((x) => x._k !== it._k))}><${Icon} name="x" size=${16}/></button>
        </div></div>`)}
        ${!items.length ? html`<div class="card"><${Empty} icon="layers" title="This playlist is empty">Add content below. Items play top to bottom and then loop.</${Empty}></div>` : null}
      </div>
      <div class="add-grid">${ADD.map(([t, ic, label, sub]) => html`<button class="add-tile" onClick=${() => add(t)}>
        <span class="ai ${t}"><${Icon} name=${ic} size=${20}/></span><b>${label}</b><span>${sub}</span></button>`)}</div>`
    : tab === "design" ? html`<${DesignEditor} design=${st.design} boards=${boards} playlistId=${id} onChange=${setDesign}/>`
    : html`<${Card} title="Playlist settings">
        <div class="form cols2">
          <div class="full"><${Field} label="Description"><${Input} value=${meta.description} placeholder="Optional note for other admins" onInput=${(v) => { setMeta({ ...meta, description: v }); setDirty(true); }}/></${Field}></div>
          <${Field} label="Transition between items"><${Select} value=${st.transition || ""} options=${TRANSITIONS} onChange=${(v) => setSettings({ transition: v || null })}/></${Field}>
          <${Field} label="Image duration" hint=${(() => { const own = items.filter((i) => i.type === "image" && i.duration).length;
              return own ? (own > 1 ? `${own} images have their own duration and ignore this` : "1 image has its own duration and ignores this") : "Every image in this playlist uses this"; })()}>
            <div class="row"><div class="input-group" style="max-width:180px"><${Input} type="number" min="1" value=${st.image_duration ?? ""} placeholder="12"
              onInput=${(v) => setSettings({ image_duration: v || null })}/><span class="addon">sec</span></div>
            ${items.some((i) => i.type === "image" && i.duration) ? html`<${Button} small onClick=${() => change((a) => a.map((x) => x.type === "image" ? { ...x, duration: null } : x))}
              title="Clears the images' own durations so they all use this value">Use for all images</${Button}>` : null}</div></${Field}>
          <${VolumeField} label="Video & YouTube volume" value=${st.video_volume ?? null} onChange=${(v) => setSettings({ video_volume: v })}
            inherit="Use the screen's default volume" hint=${(() => { const own = items.filter((i) => (i.type === "video" || i.type === "youtube") && i.options?.volume != null).length;
              return own ? `${own} item${own > 1 ? "s have their" : " has its"} own volume` : "Every video and YouTube item in this playlist uses this"; })()}/>
          ${items.some((i) => (i.type === "video" || i.type === "youtube") && i.options?.volume != null) ? html`<div class="row" style="align-self:end">
            <${Button} small onClick=${() => change((a) => a.map((x) => x.type === "video" || x.type === "youtube" ? { ...x, options: { ...x.options, volume: null } } : x))}
              title="Clears the items' own volume so they all use this value">Use for all videos</${Button}></div>` : null}
          <div class="full"><${Toggle} checked=${st.shuffle} label="Shuffle the order on every loop" onChange=${(v) => setSettings({ shuffle: v })}/></div>
        </div>
        <hr class="sep"/>
        <div class="callout info"><${Icon} name="info"/><div><b>When does this playlist play?</b> ${p.is_default
          ? "It is the default playlist: it plays whenever no schedule or override is active."
          : html`Only when a <a href="#/schedule">schedule</a> or <a href="#/preview">“Switch channel now”</a> selects it, or when it is a screen's default on the Displays page.`}</div></div>
      </${Card}>`}

    ${dirty ? html`<div class="dirty-bar"><${Icon} name="info" size=${16}/><span>Unsaved changes</span><div class="spacer"/>
      <${Button} small onClick=${load}>Discard</${Button}><${Button} small icon="check" cls="btn-save" onClick=${() => save(false)} title="The TV switches over after the current item">Save</${Button}>
      <${Button} small kind="primary" icon="zap" onClick=${() => save(true)} title="Save, then restart the playlist on the TV right away">Save & apply now</${Button}></div>` : null}
    ${picker ? html`<${MediaPicker} kind=${picker} multi onPick=${onPick} onClose=${() => setPicker(null)}/>` : null}
    ${editing ? html`<${ItemEditor} item=${editing} boards=${boards} playlistId=${id} design=${st.design} onClose=${() => setEditing(null)}
      onSave=${(patch) => { if (editing._new) change((a) => [...a, { ...patch, _new: false }]); else upd(editing._k, patch); setEditing(null); }}/>` : null}
    ${preview ? html`<${Modal} title=${`Preview · ${p.name}`} xl onClose=${() => setPreview(null)}>
      ${dirty ? html`<div class="callout warn" style="margin-bottom:12px"><${Icon} name="alert"/><div>The preview shows the last saved version. Save to see your changes.</div></div>` : null}
      <div class="tv tv-fit"><${PlayerFrame} src=${`/player/?screen=1&preview=1&playlist=${id}${preview.item != null ? `&item_id=${preview.item}&hold=1` : ""}`}/></div>
      <p class="small muted" style="margin:12px 0 0;text-align:center">${preview.item != null ? `Showing only “${preview.title}”.` : "Plays the whole playlist in a loop."} The TV is not affected. Sound is muted in previews.</p>
    </${Modal}>` : null}
  </div>`;
}

// ------------------------------------------------------------ design editor
function LayoutIcon({ k }) {
  return html`<svg viewBox="0 0 64 36" class="lay-ico" aria-hidden="true">
    <rect x="1" y="1" width="62" height="34" rx="3" class="l-bg"/>
    ${k === "full" ? html`<rect x="4" y="4" width="56" height="28" rx="2" class="l-main"/>` : null}
    ${k === "side" ? html`<rect x="4" y="4" width="40" height="28" rx="2" class="l-main"/><rect x="46" y="4" width="14" height="28" rx="2" class="l-ad"/>` : null}
    ${k === "bar" ? html`<rect x="4" y="4" width="56" height="21" rx="2" class="l-main"/><rect x="4" y="27" width="56" height="5" rx="1.5" class="l-bar"/>` : null}
    ${k === "lband" ? html`<rect x="4" y="4" width="40" height="21" rx="2" class="l-main"/><rect x="46" y="4" width="14" height="21" rx="2" class="l-ad"/><rect x="4" y="27" width="56" height="5" rx="1.5" class="l-bar"/>` : null}
  </svg>`;
}

function DesignEditor({ design, boards, playlistId, onChange }) {
  const d = design;
  const [pick, setPick] = useState(null);
  const [mediaInfo, setMediaInfo] = useState({});
  const [sec, setSec] = useState(d.qr.enabled ? "qr" : (d.layout === "side" || d.layout === "lband") ? "side" : d.layout === "bar" ? "bar" : "qr");
  const frame = useRef(null);
  const set = (patch) => onChange({ ...d, ...patch });
  const setSide = (patch) => set({ side: { ...d.side, ...patch } });
  const setBar = (patch) => set({ bar: { ...d.bar, ...patch } });
  const setLogo = (patch) => set({ logo: { ...d.logo, ...patch } });
  const setQr = (patch) => set({ qr: { ...d.qr, ...patch } });
  const hasSide = d.layout === "side" || d.layout === "lband";
  const hasBar = d.layout === "bar" || d.layout === "lband";
  // push the unsaved design into the preview player
  const push = async () => {
    try {
      const r = await POST("/api/playlists/design-preview", { design: d }, { quiet: true });
      frame.current?.contentWindow?.postMessage({ type: "kpcc-design", design: r.design, boards: r.boards }, location.origin);
      const info = {};
      for (const m of r.design.side.media || []) info[m.id] = m;
      if (r.design.logo.media) info[r.design.logo.media.id] = r.design.logo.media;
      setMediaInfo(info);
    } catch {}
  };
  useEffect(() => { const t = setTimeout(push, 250); return () => clearTimeout(t); }, [JSON.stringify(d)]);
  const thumb = (mid) => mediaInfo[mid]?.thumb;
  const seg = (value, opts, onPick) => html`<div class="seg wide">${opts.map(([k, l, ic]) =>
    html`<button class=${value === k ? "on" : ""} onClick=${() => onPick(k)}>${ic ? html`<${Icon} name=${ic} size=${14}/>` : null}${l}</button>`)}</div>`;
  const range = (label, value, min, max, step, onIn, hint, disabled) => html`<${Field} label=${label} hint=${hint}>
    <input type="range" min=${min} max=${max} step=${step} value=${value} disabled=${disabled} onInput=${(e) => onIn(Number(e.target.value))}/></${Field}>`;
  const SECTIONS = [
    ["side", "Side panel", "split", hasSide ? (d.side.mode === "ads" ? "Ads" : d.side.mode === "clock" ? "Clock" : "Text") : "Not in layout", hasSide],
    ["bar", "Ticker", "promo", hasBar ? "On" : "Not in layout", hasBar],
    ["logo", "Logo", "image", d.logo.media_id ? "On" : "Off", !!d.logo.media_id],
    ["qr", "QR code", "qr", d.qr.enabled ? (d.qr.placement === "corner" ? "Corner" : "Own space") : "Off", d.qr.enabled],
  ];
  const notInLayout = (what, layouts) => html`<div class="de-empty"><${Icon} name="frame" size=${22}/><div><b>The ${what} is not part of the current layout.</b>
    <span>Choose a layout that includes it:</span></div>
    <div class="row">${layouts.map(([k, l]) => html`<${Button} small onClick=${() => set({ layout: k })}>${l}</${Button}>`)}</div></div>`;

  const sideBody = !hasSide ? notInLayout("side panel", [["side", "Side panel"], ["lband", "L-band"]]) : html`<div class="de-cols">
    <div class="form">
      <${Field} label="Shows">${seg(d.side.mode, [["ads", "Ads / images", "media"], ["clock", "World clock", "clock"], ["text", "Text", "promo"]], (k) => setSide({ mode: k }))}</${Field}>
      ${d.side.mode === "ads" ? html`
        <${Field} label="Ads in rotation" hint="Images and videos rotate in order. Videos play muted.">
          <div class="ad-strip">${d.side.media_ids.map((mid, i) => html`<div class="ad-th" style=${thumb(mid) ? `background-image:url(${thumb(mid)})` : ""}>
              <button class="x" title="Remove" onClick=${() => setSide({ media_ids: d.side.media_ids.filter((_, j) => j !== i) })}><${Icon} name="x" size=${12}/></button></div>`)}
            <button class="ad-add" onClick=${() => setPick("ads")}><${Icon} name="plus" size=${18}/><span>Add</span></button></div></${Field}>` : null}
      ${d.side.mode === "clock" ? html`<${Field} label="Clock board"><${Select} value=${d.side.clock_board_id || boards[0]?.id || ""}
          options=${boards.map((b) => [b.id, b.name])} onChange=${(v) => setSide({ clock_board_id: Number(v) })}/></${Field}>` : null}
      ${d.side.mode === "text" ? html`
        <${Field} label="Heading"><${Input} value=${d.side.title} placeholder="Today at KPCC" onInput=${(v) => setSide({ title: v })}/></${Field}>
        <${Field} label="Lines" hint="One bullet per line"><textarea class="input" rows="4" value=${d.side.text} onInput=${(e) => setSide({ text: e.target.value })}/></${Field}>` : null}
    </div>
    <div class="form">
      <${Field} label="Side">${seg(d.side.position, [["left", "Left"], ["right", "Right"]], (k) => setSide({ position: k }))}</${Field}>
      ${range(`Width · ${Math.round(d.side.size * 100)}% of the screen`, d.side.size, 0.15, 0.5, 0.01, (v) => setSide({ size: v }))}
      ${d.side.mode === "ads" ? html`<div class="form cols2">
        <${Field} label="Seconds per image"><div class="input-group"><${Input} type="number" min="2" value=${d.side.seconds} onInput=${(v) => setSide({ seconds: v || 8 })}/><span class="addon">sec</span></div></${Field}>
        <${Field} label="Fit"><${Select} value=${d.side.fit} options=${FITS.slice(1)} onChange=${(v) => setSide({ fit: v })}/></${Field}></div>` : null}
    </div></div>`;

  const barBody = !hasBar ? notInLayout("ticker", [["bar", "Ticker"], ["lband", "L-band"]]) : html`<div class="de-cols">
    <div class="form">
      <${Field} label="Messages" hint="One message per line; they scroll continuously"><textarea class="input" rows="4" value=${d.bar.text}
        placeholder=${"Welcome to KPCC Headquarters\nVisitor Wi-Fi: KPCC-Guest"} onInput=${(e) => setBar({ text: e.target.value })}/></${Field}>
      <${Field} label="Label" hint="Short tag on the left, e.g. NEWS"><${Input} value=${d.bar.label} onInput=${(v) => setBar({ label: v })}/></${Field}>
    </div>
    <div class="form">
      <${Field} label="Style">${seg(d.bar.style, [["accent", "Brand"], ["dark", "Dark"], ["light", "Light"]], (k) => setBar({ style: k }))}</${Field}>
      ${range(`Speed · ${d.bar.speed}×`, d.bar.speed, 0.25, 3, 0.25, (v) => setBar({ speed: v }))}
      ${range(`Height · ${Math.round(d.bar.size * 100)}% of the screen`, d.bar.size, 0.05, 0.16, 0.01, (v) => setBar({ size: v }))}
      <${Toggle} checked=${d.bar.show_clock} label="Show the time at the right end" onChange=${(v) => setBar({ show_clock: v })}/>
    </div></div>`;

  const logoBody = html`<div class="de-cols">
    <div class="form">
      <p class="small muted" style="margin:0">Stays on top of everything, like a TV channel logo. A transparent PNG works best.</p>
      <div class="row">${d.logo.media_id ? html`<div class="ad-th logo" style=${thumb(d.logo.media_id) ? `background-image:url(${thumb(d.logo.media_id)})` : ""}/>
          <${Button} small onClick=${() => setPick("logo")}>Change</${Button}><${Button} small kind="ghost" onClick=${() => setLogo({ media_id: null })}>Remove</${Button}>`
        : html`<${Button} icon="image" onClick=${() => setPick("logo")}>Choose logo image</${Button}>`}</div>
    </div>
    ${d.logo.media_id ? html`<div class="form">
      <${Field} label="Corner">${seg(d.logo.position, [["tl", "↖ Top left"], ["tr", "↗ Top right"], ["bl", "↙ Bottom left"], ["br", "↘ Bottom right"]], (k) => setLogo({ position: k }))}</${Field}>
      ${range(`Size · ${Math.round(d.logo.size * 100)}% of screen height`, d.logo.size, 0.03, 0.25, 0.01, (v) => setLogo({ size: v }))}
      ${range(`Opacity · ${Math.round(d.logo.opacity * 100)}%`, d.logo.opacity, 0.1, 1, 0.05, (v) => setLogo({ opacity: v }))}
    </div>` : html`<div/>`}</div>`;

  const q = d.qr;
  const qrBody = html`
    <div class="row between" style="margin-bottom:14px"><div class="small muted">A code visitors scan with their phone: a link, contact card, Wi-Fi login or WhatsApp chat.</div>
      <${Toggle} checked=${q.enabled} label=${q.enabled ? "On" : "Off"} onChange=${(v) => setQr({ enabled: v })}/></div>
    ${q.enabled ? html`<div class="de-cols">
      <div><div class="de-h">Code content</div><${QrFields} q=${q} set=${setQr} noPreview/></div>
      <div class="form">
        <div class="de-h">Where and how it shows</div>
        <${Field} label="Placement" hint=${q.placement === "corner" ? "Floats over the content — may cover part of a slide or panel" : hasSide ? "A block in the side panel; the panel content uses the rest" : "Its own slim column beside the content, like the ticker"}>
          ${seg(q.placement || "zone", [["zone", "Own space", "frame"], ["corner", "Floating corner", "layers"]], (k) => setQr({ placement: k }))}</${Field}>
        ${q.placement === "corner"
          ? html`<${Field} label="Corner">${seg(q.position, [["tl", "↖ Top left"], ["tr", "↗ Top right"], ["bl", "↙ Bottom left"], ["br", "↘ Bottom right"]], (k) => setQr({ position: k }))}</${Field}>`
          : hasSide ? html`<${Field} label="In the side panel">${seg(q.zone_pos || "bottom", [["top", "Top"], ["bottom", "Bottom"]], (k) => setQr({ zone_pos: k }))}</${Field}>`
          : html`<${Field} label="Column side">${seg(q.column_side || "right", [["left", "Left"], ["right", "Right"]], (k) => setQr({ column_side: k }))}</${Field}>`}
        ${range(`Size · ${Math.round(q.size * 100)}% of screen height`, q.size, 0.08, 0.35, 0.01, (v) => setQr({ size: v }), "Bigger codes scan from further away")}
        <${Field} label="Background">${seg(q.style, [["auto", "Match theme"], ["light", "Light"], ["dark", "Dark"], ["none", "None"]], (k) => setQr({ style: k }))}</${Field}>
        ${range(`Background opacity · ${Math.round(q.opacity * 100)}%`, q.opacity, 0, 1, 0.05, (v) => setQr({ opacity: v }), q.style === "none" ? "No background in this style" : "Lower = more see-through", q.style === "none")}
        <${Toggle} checked=${q.hide_on_full} label="Hide on slides set to Full screen" onChange=${(v) => setQr({ hide_on_full: v })}/>
        <${QrPreview} q=${q}/>
      </div></div>` : null}`;

  return html`<div class="de">
    <div class="de-top">
      <div class="de-prev">
        <div class="tv"><${PlayerFrame} iref=${frame} onLoad=${() => setTimeout(push, 300)} src=${`/player/?screen=1&preview=1&playlist=${playlistId}`}/></div>
        <p class="small muted" style="margin:8px 4px 0">Live preview of your unsaved design. Slides set to <b>Full screen</b> hide the frame.</p>
      </div>
      <div class="card de-lay"><div class="de-h" style="padding:14px 16px 0">Layout</div>
        <div class="lay-grid">${LAYOUTS.map(([k, label, sub]) => html`<button class="lay ${d.layout === k ? "on" : ""}" onClick=${() => set({ layout: k })}>
          <${LayoutIcon} k=${k}/><b>${label}</b><span>${sub}</span></button>`)}</div></div>
    </div>
    <div class="card de-main">
      <div class="de-tabs">${SECTIONS.map(([k, label, ic, status, on]) => html`<button class=${sec === k ? "on" : ""} onClick=${() => setSec(k)}>
        <${Icon} name=${ic} size=${17}/><span><b>${label}</b><i class=${on ? "is-on" : ""}>${status}</i></span></button>`)}</div>
      <div class="de-body">${sec === "side" ? sideBody : sec === "bar" ? barBody : sec === "logo" ? logoBody : qrBody}</div>
    </div>
    ${pick ? html`<${MediaPicker} kind=${pick === "logo" ? "image" : null} multi=${pick === "ads"} action="Add {n} to the panel"
      onClose=${() => setPick(null)} onPick=${(ms) => {
        if (pick === "logo") setLogo({ media_id: ms[0].id });
        else setSide({ media_ids: [...d.side.media_ids, ...ms.map((m) => m.id)] });
        setPick(null);
      }}/>` : null}
  </div>`;
}

// --------------------------------------------------------------- QR fields
const QR_TYPES = [["link", "Link", "link"], ["text", "Text", "promo"], ["contact", "Contact card", "edit"], ["wifi", "Wi-Fi", "wifi"], ["whatsapp", "WhatsApp", "globe"]];

function QrPreview({ q }) {
  const box = useRef(null);
  const [err, setErr] = useState("");
  useEffect(() => {
    if (!box.current) return;
    box.current.innerHTML = "";
    try { box.current.appendChild(qrSvg(qrPayload(q))); setErr(""); } catch (e) { setErr(e.message); }
  }, [qrPayload(q)]);
  return html`<div class="qr-prev"><div ref=${box} class="qr-box"/>
    <div class="small"><b>${q.caption || qrDefaultCaption(q.kind)}</b>
      <span class="muted">${err || "Live preview — scan it with your phone to check"}</span></div></div>`;
}

function QrFields({ q, set, noPreview }) {
  const f = (label, key, ph, hint, type = "text") => html`<${Field} label=${label} hint=${hint}><input class="input" type=${type} value=${q[key] || ""} placeholder=${ph || ""}
    onInput=${(e) => set({ [key]: e.target.value })}/></${Field}>`;
  return html`<div class="stack" style="gap:12px">
    <${Field} label="What the code opens"><div class="seg wide">${QR_TYPES.map(([k, l, ic]) =>
      html`<button class=${q.kind === k ? "on" : ""} onClick=${() => set({ kind: k })}><${Icon} name=${ic} size=${14}/>${l}</button>`)}</div></${Field}>
    <div class="form cols2">
      ${q.kind === "link" ? html`<div class="full">${f("Web address", "url", "https://www.krupal.com", "A website, Google Maps link, form…")}</div>` : null}
      ${q.kind === "text" ? html`<div class="full"><${Field} label="Text"><textarea class="input" rows="3" value=${q.text || ""} onInput=${(e) => set({ text: e.target.value })}/></${Field}></div>` : null}
      ${q.kind === "contact" ? html`${f("Name", "name", "Krupal Projects")}${f("Company", "org", "Krupal")}
        ${f("Phone", "phone", "+91 90999 79977", "", "tel")}${f("Email", "email", "kp@krupal.com", "", "email")}
        ${f("Website", "website", "www.krupal.com")}${f("Address", "address", "Ashram Road, Ahmedabad")}` : null}
      ${q.kind === "wifi" ? html`${f("Wi-Fi name", "ssid", "KPCC-Guest")}
        ${q.security !== "nopass" ? f("Password", "password", "", "Guests join without typing it") : html`<div/>`}
        <${Field} label="Security"><${Select} value=${q.security || "WPA"} onChange=${(v) => set({ security: v })}
          options=${[["WPA", "WPA / WPA2 / WPA3"], ["WEP", "WEP (old)"], ["nopass", "Open (no password)"]]}/></${Field}>
        <div style="align-self:end;padding-bottom:8px"><${Toggle} checked=${q.hidden} label="Hidden network" onChange=${(v) => set({ hidden: v })}/></div>` : null}
      ${q.kind === "whatsapp" ? html`${f("WhatsApp number", "wa_phone", "+91 90999 79977", "With country code", "tel")}
        ${f("Starting message", "wa_message", "Hello, I'd like to know more", "Optional, pre-filled for the visitor")}` : null}
      <div class="full">${f("Caption", "caption", qrDefaultCaption(q.kind), "Short text under or next to the code")}</div>
    </div>
    ${noPreview ? null : html`<${QrPreview} q=${q}/>`}
  </div>`;
}

// Search a YouTube channel (@handle) and pick one of its live streams, or "always its main live stream".
function LiveFinder({ initial, current, onPick }) {
  const [q, setQ] = useState(initial || "");
  const [res, setRes] = useState(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);
  const search = async (text) => {
    const v = (text ?? q).trim(); if (!v) return;
    setBusy(true); setErr(null);
    try { setRes(await GET(`/api/youtube/lives?channel=${encodeURIComponent(v)}`, { quiet: true })); }
    catch (e) { setRes(null); setErr(e.message); }
    setBusy(false);
  };
  useEffect(() => { if (initial) search(initial); }, [initial]);
  const row = (key, thumb, title, sub, url, badge, disabled) => html`<div class=${`live-pick ${current === url ? "on" : ""}`} key=${key}>
    <div class="th" style=${thumb ? `background-image:url(${thumb})` : ""}>${thumb ? null : html`<${Icon} name="youtube"/>`}</div>
    <div style="flex:1;min-width:0"><b title=${title}>${title}</b><span>${sub}</span></div>${badge}
    <${Button} small kind=${current === url ? "primary" : "secondary"} disabled=${disabled} onClick=${() => onPick(url, title)}>${current === url ? "Selected" : "Use"}</${Button}></div>`;
  return html`<div class="live-finder">
    <${Field} label="Find live streams on a channel" error=${err}
      hint="Type a channel handle such as @cnbcbajar. Channels with several live streams list them all.">
      <div class="input-group"><span class="addon pre">@</span><input class="input" value=${q} placeholder="cnbcbajar"
        onInput=${(e) => setQ(e.target.value)} onKeyDown=${(e) => { if (e.key === "Enter") { e.preventDefault(); search(); } }}/>
        <${Button} icon="search" busy=${busy} onClick=${() => search()}>Search</${Button}></div></${Field}>
    ${res ? html`<div class="stack" style="gap:8px">
      ${row("auto", null, `Always ${res.name}'s current live stream`, "Recommended for daily schedules: keeps working when the channel starts a new broadcast", res.auto_url,
        html`<${Badge} kind="info">Auto</${Badge}>`)}
      ${res.streams.map((s) => row(s.video_id, s.thumbnail, s.title, [s.upcoming ? "Upcoming" : "Live now", s.info].filter(Boolean).join(" · "), s.url,
        s.embeddable === false ? html`<${Badge} kind="danger">Can't play on TV</${Badge}>` : s.live ? html`<${Badge} kind="ok">Live</${Badge}>` : html`<${Badge}>Upcoming</${Badge}>`,
        s.embeddable === false))}
      ${res.streams.length ? html`<div class="small muted">A specific stream stops when that broadcast ends. Daily shows usually get a new stream each day, so use the Auto option, or a 24×7 stream, for schedules.</div>`
        : html`<div class="small muted">${res.name} has no live streams right now. The Auto option still works: it plays the channel's next live stream when it starts.</div>`}
    </div>` : null}
  </div>`;
}

// Live HDMI picture from a USB capture card on the signage PC.
function CaptureFields({ o, setO }) {
  const devs = useApi("/api/capture/devices");
  const items = devs.data?.items || [];
  const opts = [["", items.length ? `First capture device (now: ${items[0].name})` : "First capture device"],
    ...items.map((d) => [d.name.split(":")[0].trim(), d.name.split(":")[0].trim()]), ...(o.device && !items.some((d) => d.name.split(":")[0].trim() === o.device) ? [[o.device, `${o.device} (not connected)`]] : [])];
  return html`
    <div class="full"><${Field} label="Capture device" hint=${items.length ? `${items.length} video device(s) connected to the signage PC` : "No capture card is connected right now. The item is skipped until one is plugged in."}>
      <div class="row"><div style="flex:1"><${Select} value=${o.device || ""} options=${opts} onChange=${(v) => setO({ device: v })}/></div>
        <${Button} small icon="refresh" onClick=${() => devs.reload()}>Re-check</${Button}></div></${Field}></div>
    <${Field} label="Picture fit"><${Select} value=${o.fit || "contain"} options=${FITS.slice(1)} onChange=${(v) => setO({ fit: v })}/></${Field}>
    <${Field} label="Resolution" hint="Auto asks the card for 1080p"><${Select} value=${o.resolution || "auto"} onChange=${(v) => setO({ resolution: v })}
      options=${[["auto", "Auto (1080p)"], ["720", "720p (lighter)"], ["1080", "1080p"], ["2160", "4K (if the card supports it)"]]}/></${Field}>
    <${Field} label="Rotate picture" hint="For sources that send their screen sideways, e.g. phones"><div class="seg wide">
      ${[0, 90, 180, 270].map((r) => html`<button class=${(o.rotate || 0) === r ? "on" : ""} onClick=${() => setO({ rotate: r })}>${r ? `${r}°` : "None"}</button>`)}</div></${Field}>
    <div style="align-self:end;padding-bottom:8px"><${Toggle} checked=${o.crop === "auto"} label="Trim black bars" onChange=${(v) => setO({ crop: v ? "auto" : "none" })}/></div>
    <div class="full"><${Toggle} checked=${o.audio !== false} label="Play the card's sound (pauses background music)" onChange=${(v) => setO({ audio: v })}/></div>
    ${o.audio !== false ? html`<${VolumeField} label="Volume" value=${o.volume ?? null} onChange=${(v) => setO({ volume: v })} inherit="Full volume" hint="Only for this item"/>` : null}
    <div class="full"><${Toggle} checked=${o.skip_black !== false} label="Only show when there is a picture" onChange=${(v) => setO({ skip_black: v })}/>
      <div class="small muted" style="margin-top:4px">When the source is off or nothing is connected, the item is skipped and checked again every minute. If the picture goes dark or stops for about 10 s while on air, the playlist moves on; when nothing else in the playlist can play, the TV shows what the schedule would play instead and comes back when the picture returns.</div></div>
    <div class="full callout info"><${Icon} name="info"/><div>Works with cameras, laptops, consoles and other HDMI sources. Copy-protected sources (most set-top boxes and streaming sticks playing paid apps) send a blank picture to capture cards.</div></div>`;
}

// -------------------------------------------------------------- item editor
function StreamField({ it, setIt }) {
  const o = it.options || {};
  const [check, setCheck] = useState(null);
  const run = async (url) => {
    if (!url) return setCheck(null);
    try { setCheck({ ok: true, ...(await POST("/api/stream/check", { url }, { quiet: true })) }); }
    catch (e) { setCheck({ ok: false, error: e.message }); }
  };
  useEffect(() => { if (o.url) run(o.url); }, []);
  const kindLabel = { video: "YouTube video", live: "YouTube live stream", playlist: "YouTube playlist", "channel-live": "YouTube channel live stream",
    file: "Direct video file", hls: "HLS live stream (.m3u8)" };
  const th = ytThumb(o.url);
  return html`<div class="full stack" style="gap:10px">
    <${Field} label="YouTube link or stream URL" error=${check && !check.ok ? check.error : null}
      hint="Paste a link from YouTube's Share button: a video, Short, live stream or playlist. Direct .mp4 / .m3u8 URLs also work.">
      <div class="input-group"><span class="addon pre"><${Icon} name="link" size=${15}/></span><input class="input" value=${o.url} placeholder="https://youtu.be/…"
        onInput=${(e) => setIt({ ...it, options: { ...o, url: e.target.value.trim() } })} onBlur=${(e) => run(e.target.value.trim())}/></div></${Field}>
    ${check?.ok ? html`<div class="now">${th ? html`<div class="th" style=${`background-image:url(${th})`}/>` : html`<div class="th"><${Icon} name="youtube"/></div>`}
      <div style="flex:1;min-width:0"><b>${kindLabel[check.kind] || "Stream"}</b><span>${check.kind === "live" || check.kind === "channel-live" || check.kind === "hls"
        ? "Live: plays until the item's duration ends — leave it empty to keep it on air" : check.kind === "playlist" ? "Plays the YouTube playlist — set a duration to move on"
        : "Plays to the end of the video, then the playlist continues"}</span></div><${Badge} kind="ok">Link OK</${Badge}></div>` : null}
    <${LiveFinder} initial=${check?.ok && check.channel ? check.channel : ""} current=${o.url}
      onPick=${(url, title) => { setIt({ ...it, title: it.title || title.slice(0, 120), options: { ...o, url } }); run(url); }}/>
    <div class="callout info"><${Icon} name="globe"/><div>YouTube needs an internet connection on the signage PC. If the link cannot play (offline, private or not embeddable) the player skips it and retries in 10 minutes.</div></div>
  </div>`;
}

function ItemEditor({ item, boards, design, onClose, onSave, playlistId }) {
  const [it, setIt] = useState(JSON.parse(JSON.stringify(item)));
  const [pick, setPick] = useState(false);
  const o = it.options || {};
  const setO = (patch) => setIt({ ...it, options: { ...o, ...patch } });
  const media = it.media_id ? html`<div class="now"><div class="th" style=${it.thumb ? `background-image:url(${it.thumb})` : ""}/>
    <div style="flex:1;min-width:0"><b>${it.media_title || `Media #${it.media_id}`}</b><span>${it.media_kind || ""}</span></div>
    <${Button} small onClick=${() => setPick(true)}>Change</${Button}>${it.type !== "image" && it.type !== "video" ? html`<${Button} small kind="ghost" onClick=${() => setIt({ ...it, media_id: null, thumb: null, media_title: null })}>Remove</${Button}>` : null}</div>`
    : html`<${Button} icon="media" onClick=${() => setPick(true)}>Choose image or video</${Button}>`;
  const boardSel = html`<${Field} label="World clock board"><${Select} value=${it.clock_board_id} onChange=${(v) => { const b = boards.find((x) => x.id === Number(v)); setIt({ ...it, clock_board_id: Number(v), board_name: b?.name }); }}
    options=${boards.map((b) => [b.id, `${b.name} (${b.cities.length} cities)`])}/></${Field}>`;
  const apply = () => {
    if (it.type === "youtube" && !o.url) return toast("Paste a YouTube link or stream URL", "warn");
    if (it.type === "youtube" && !it.title) { const i = ytInfo(o.url); it.title = i?.kind === "live" ? "Live stream" : i ? "YouTube video" : "Stream"; }
    onSave(it);
  };
  const durHint = it.type === "video" ? "Empty = play the whole video" : it.type === "youtube" ? "Empty = until the video ends (live: stays on air)"
    : it.type === "capture" ? "Empty = stays on air (until the schedule changes or the picture goes dark)" : "Empty = default";
  return html`<${Modal} title=${`${item._new ? "Add" : "Edit"} · ${TYPE_META[it.type].label}`} wide onClose=${onClose}
    footer=${html`<${Button} onClick=${onClose}>Cancel</${Button}><${Button} kind="primary" onClick=${apply}>${item._new ? "Add to playlist" : "Apply"}</${Button}>`}>
    <div class="form cols2">
      ${it.type === "youtube" ? html`<${StreamField} it=${it} setIt=${setIt}/>` : null}
      ${it.type === "playlist" ? null : html`
      <${Field} label="Name" hint="Shown in the admin and logs"><${Input} value=${it.title} placeholder=${it.media_title || ""} onInput=${(v) => setIt({ ...it, title: v })}/></${Field}>
      <${Field} label="Duration" hint=${durHint}>
        <div class="input-group"><${Input} type="number" min="1" value=${it.duration ?? ""} onInput=${(v) => setIt({ ...it, duration: v || null })}/><span class="addon">seconds</span></div></${Field}>
      <${Field} label="Transition in"><${Select} value=${it.transition || ""} options=${TRANSITIONS} onChange=${(v) => setIt({ ...it, transition: v || null })}/></${Field}>
      <${Field} label="Screen design" hint=${design?.layout === "full" ? "This playlist has no side panel or ticker yet" : "Full screen hides the ad panel and ticker for this item"}>
        <div class="seg wide"><button class=${o.frame !== "full" ? "on" : ""} onClick=${() => setO({ frame: "design" })}>With frame</button>
          <button class=${o.frame === "full" ? "on" : ""} onClick=${() => setO({ frame: "full" })}>Full screen</button></div></${Field}>`}
      ${it.type === "image" || it.type === "video" ? html`
        <div class="full">${media}</div>
        <${Field} label="Fit"><${Select} value=${o.fit || ""} options=${FITS} onChange=${(v) => setO({ fit: v || null })}/></${Field}>
        <${Field} label="Background behind contained media"><${Select} value=${o.backdrop || ""} onChange=${(v) => setO({ backdrop: v || null })}
          options=${[["", "Screen default"], ["blur", "Blurred copy of the image"], ["theme", "Theme background"], ["black", "Black"]]}/></${Field}>` : null}
      ${it.type === "image" ? html`<div class="full"><${Toggle} checked=${o.zoom} label="Slow zoom (Ken Burns effect)" onChange=${(v) => setO({ zoom: v })}/></div>` : null}
      ${it.type === "video" || it.type === "youtube" ? html`
        <${Field} label="Sound"><${Select} value=${o.muted == null ? "" : o.muted ? "1" : "0"} onChange=${(v) => setO({ muted: v === "" ? null : v === "1" })}
          options=${[["", "Screen default"], ["1", "Muted"], ["0", "With sound"]]}/></${Field}>
        <${VolumeField} label="Volume" value=${o.volume ?? null} onChange=${(v) => setO({ volume: v })} inherit="Use the playlist's video volume"
          hint=${o.muted ? "Muted — the volume applies when sound is on" : "Only for this item"}/>` : null}
      ${it.type === "video" ? html`<${Field} label="Play count" hint="Loop the video this many times"><${Input} type="number" min="1" max="20" value=${o.plays || 1} onInput=${(v) => setO({ plays: v || 1 })}/></${Field}>` : null}
      ${it.type === "youtube" ? html`
        <${Field} label="Start at" hint="Skip an intro"><div class="input-group"><${Input} type="number" min="0" value=${o.start || ""} placeholder="0" onInput=${(v) => setO({ start: v || 0 })}/><span class="addon">sec</span></div></${Field}>
        <div class="full"><${Toggle} checked=${o.captions} label="Show YouTube captions when available" onChange=${(v) => setO({ captions: v })}/></div>` : null}
      ${it.type === "capture" ? html`<${CaptureFields} o=${o} setO=${setO}/>` : null}
      ${it.type === "clock" ? html`<div class="full">${boardSel}</div>` : null}
      ${it.type === "playlist" ? html`<div class="full"><${Field} label="Playlist to play here" hint="Its slides play in this position with their own screen design, durations and transitions. Playlists inside it are skipped.">
          <${Select} value=${o.playlist_id} onChange=${(v) => setO({ playlist_id: Number(v) })}
            options=${Object.values(PL_INDEX).filter((x) => x.id !== playlistId).map((x) => [x.id, `${x.name} · ${x.enabled_items} items · ≈ ${dur(x.total_seconds)}`])}/></${Field}></div>` : null}
      ${it.type === "qr" ? html`<div class="full"><${QrFields} q=${o} set=${setO}/></div>
        <${Field} label="Heading"><${Input} value=${o.title} placeholder="Scan me" onInput=${(v) => setO({ title: v })}/></${Field}>
        <${Field} label="Sub-heading"><${Input} value=${o.subtitle} placeholder="Save our contact in one tap" onInput=${(v) => setO({ subtitle: v })}/></${Field}>
        <${Field} label="Accent colour"><div class="row"><input class="input" type="color" value=${o.accent || "#4f8dff"} onInput=${(e) => setO({ accent: e.target.value })}/>
          <${Button} small kind="ghost" onClick=${() => setO({ accent: "" })}>Theme default</${Button}></div></${Field}>` : null}
      ${it.type === "split" ? html`
        ${boardSel}
        <${Field} label="Clock panel side"><${Select} value=${o.clock_side || "right"} options=${[["right", "Right"], ["left", "Left"]]} onChange=${(v) => setO({ clock_side: v })}/></${Field}>
        <${Field} label=${`Clock panel width · ${Math.round((o.ratio || 0.36) * 100)}%`}><input type="range" min="0.2" max="0.6" step="0.01" value=${o.ratio || 0.36} onInput=${(e) => setO({ ratio: Number(e.target.value) })}/></${Field}>
        <${Field} label="Cities shown"><${Input} type="number" min="1" max="8" value=${o.max_cities || 4} onInput=${(v) => setO({ max_cities: v || 4 })}/></${Field}>
        <div class="full">${media}</div>
        <${Field} label="Media fit"><${Select} value=${o.fit || "contain"} options=${FITS.slice(1)} onChange=${(v) => setO({ fit: v })}/></${Field}>
        <${Field} label="Headline over media (optional)"><${Input} value=${o.headline} onInput=${(v) => setO({ headline: v })}/></${Field}>
        <${Field} label="Caption (optional)"><${Input} value=${o.caption} onInput=${(v) => setO({ caption: v })}/></${Field}>` : null}
      ${it.type === "promo" ? html`
        <${Field} label="Badge"><${Input} value=${o.badge} placeholder="e.g. RECEPTION" onInput=${(v) => setO({ badge: v })}/></${Field}>
        <${Field} label="Accent colour"><div class="row"><input class="input" type="color" value=${o.accent || "#4f8dff"} onInput=${(e) => setO({ accent: e.target.value })}/>
          <${Button} small kind="ghost" onClick=${() => setO({ accent: "" })}>Theme default</${Button}></div></${Field}>
        <${Field} label="Title"><${Input} value=${o.title} onInput=${(v) => setO({ title: v })}/></${Field}>
        <${Field} label="Subtitle"><${Input} value=${o.subtitle} onInput=${(v) => setO({ subtitle: v })}/></${Field}>
        <div class="full"><${Field} label="Information lines" hint="One bullet per line"><textarea class="input" rows="5" value=${o.body} onInput=${(e) => setO({ body: e.target.value })}/></${Field}></div>
        <${Field} label="Footer"><${Input} value=${o.footer} onInput=${(v) => setO({ footer: v })}/></${Field}>
        <${Field} label="Media position"><${Select} value=${it.media_id ? o.media_side || "left" : "none"} onChange=${(v) => setO({ media_side: v })}
          options=${[["left", "Media left"], ["right", "Media right"], ["none", "No media (full-width text)"]]}/></${Field}>
        <div class="full">${media}</div>
        <div class="full"><${Toggle} checked=${o.show_clock} label="Show local time and date" onChange=${(v) => setO({ show_clock: v })}/></div>` : null}
    </div>
    ${pick ? html`<${MediaPicker} kind=${it.type === "image" || it.type === "video" ? it.type : null} onClose=${() => setPick(false)}
      onPick=${([m]) => { setIt({ ...it, media_id: m.id, thumb: m.thumb, media_title: m.title, media_kind: m.kind, media_duration: m.duration }); setPick(false); }}/>` : null}
  </${Modal}>`;
}
