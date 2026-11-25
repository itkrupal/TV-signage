import { html, useState, useEffect, useRef, useApi, GET, POST, PATCH, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select,
  Field, Input, Modal, Empty, Tabs, toast, confirmDialog, bytes, dur, dateTime } from "../lib.js";

const CATS = [["", "All categories"], ["images", "Images"], ["videos", "Videos"], ["banners", "Banners"], ["backgrounds", "Backgrounds"], ["audio", "Audio / music"]];

// Click toggles one tile; Shift+click selects every tile between the last clicked one and this one
// (like a file manager). Works on the visible (filtered/sorted) order.
function useRangeSelect(items, isOn, setMany) {
  const anchor = useRef(null);
  return (m, e) => {
    const i = items.findIndex((x) => x.id === m.id);
    const a = items.findIndex((x) => x.id === anchor.current);
    if (e?.shiftKey && a >= 0 && i >= 0) {
      const [lo, hi] = a < i ? [a, i] : [i, a];
      setMany(items.slice(lo, hi + 1), true);
    } else setMany([m], !isOn(m));
    anchor.current = m.id;
  };
}

export function MediaLibrary({ route }) {
  const [tab, setTab] = useState("library");
  return html`
    <${PageHead} title="Media Library" subtitle="Images, videos and music stored on this PC. Files never leave the local network."/>
    <${Tabs} value=${tab} onChange=${setTab} tabs=${[["library", "Library", "media"], ["browse", "Browse folders", "folder"]]}/>
    ${tab === "library" ? html`<${Library}/>` : html`<${Browser}/>`}`;
}

function Library() {
  const [q, setQ] = useState({ search: "", kind: "", category: "", status: "", sort: "" });
  const qs = new URLSearchParams(Object.entries(q).filter(([, v]) => v)).toString();
  const { data, reload } = useApi(`/api/media?${qs}`, []);
  const [detail, setDetail] = useState(null);
  const [showUpload, setShowUpload] = useState(false);
  const [selecting, setSelecting] = useState(false);
  const [sel, setSel] = useState(new Set());
  const [toPlaylist, setToPlaylist] = useState(false);
  const items = data?.items || [];
  const pick = useRangeSelect(items, (m) => sel.has(m.id),
    (ms, on) => setSel((s) => { const n = new Set(s); ms.forEach((m) => on ? n.add(m.id) : n.delete(m.id)); return n; }));
  const endSelect = () => { setSelecting(false); setSel(new Set()); };
  const allOn = items.length > 0 && items.every((m) => sel.has(m.id));
  const tileClick = (m, e) => {
    if (selecting) return pick(m, e);
    if (e.shiftKey || e.ctrlKey || e.metaKey) { setSelecting(true); return pick(m, {}); } // Ctrl/Shift+click starts selecting
    setDetail(m.id);
  };
  useEffect(() => {
    if (!selecting) return;
    const onKey = (e) => {
      if (e.target.closest?.("input,textarea,select,.modal")) return;
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "a") { e.preventDefault(); setSel(new Set(items.map((m) => m.id))); }
      if (e.key === "Escape") endSelect();
    };
    addEventListener("keydown", onKey);
    return () => removeEventListener("keydown", onKey);
  }, [selecting, items]);
  const slideIds = items.filter((m) => sel.has(m.id) && (m.kind === "image" || m.kind === "video")).map((m) => m.id);
  const bulkDelete = async () => {
    const chosen = items.filter((m) => sel.has(m.id));
    const used = chosen.filter((m) => m.used_in);
    const ok = await confirmDialog({ title: `Delete ${chosen.length} file${chosen.length > 1 ? "s" : ""}?`, danger: true, confirm: "Delete files",
      message: `${chosen.length} file${chosen.length > 1 ? "s" : ""} will be permanently deleted from disk.` + (used.length
        ? ` ${used.length} of them ${used.length > 1 ? "are" : "is"} used in playlists (${used.map((m) => m.title).slice(0, 4).join(", ")}${used.length > 4 ? "…" : ""}); those playlist items are removed too.` : "") });
    if (!ok) return;
    const r = await POST("/api/media/delete", { ids: [...sel], force: true });
    toast(`Deleted ${r.deleted.length} file${r.deleted.length === 1 ? "" : "s"}`);
    endSelect(); reload();
  };
  const scan = async () => {
    const r = await POST("/api/media/scan");
    toast(`Scan complete: ${r.added} added, ${r.missing} missing${r.invalid.length ? `, ${r.invalid.length} invalid` : ""}`, r.invalid.length ? "warn" : "ok");
    reload();
  };
  return html`
    <div class="toolbar">
      <div class="search"><${Icon} name="search" size=${16}/><input class="input" placeholder="Search title, file name or tag" value=${q.search}
        onInput=${(e) => setQ({ ...q, search: e.target.value })}/></div>
      <div style="width:140px"><${Select} value=${q.kind} onChange=${(v) => setQ({ ...q, kind: v })} options=${[["", "All types"], ["image", "Images"], ["video", "Videos"], ["audio", "Audio"]]}/></div>
      <div style="width:160px"><${Select} value=${q.category} onChange=${(v) => setQ({ ...q, category: v })} options=${CATS}/></div>
      <div style="width:140px"><${Select} value=${q.status} onChange=${(v) => setQ({ ...q, status: v })} options=${[["", "Any status"], ["ok", "Available"], ["missing", "Missing"]]}/></div>
      <div style="width:140px"><${Select} value=${q.sort} onChange=${(v) => setQ({ ...q, sort: v })} options=${[["", "Newest"], ["oldest", "Oldest"], ["name", "Name"], ["size", "Largest"]]}/></div>
      <div class="spacer"/>
      ${selecting ? html`<${Button} onClick=${endSelect}>Cancel</${Button}>`
        : html`<${Button} icon="check" onClick=${() => setSelecting(true)} disabled=${!items.length}>Select</${Button}>
          <${Button} icon="refresh" onClick=${scan}>Rescan folders</${Button}>
          <${Button} kind="primary" icon="upload" onClick=${() => setShowUpload(true)}>Upload media</${Button}>`}
    </div>
    ${selecting ? html`<div class="select-bar"><b>${sel.size} selected</b>
      <button class="link" onClick=${() => setSel(allOn ? new Set() : new Set(items.map((m) => m.id)))}>${allOn ? "Deselect all" : `Select all ${items.length}`}</button>
      ${sel.size && !allOn ? html`<button class="link" onClick=${() => setSel(new Set())}>Clear</button>` : null}
      <span class="muted small hide-m">Tip: Shift+click selects a range · Ctrl+A selects all</span>
      <div class="spacer"/>
      <${Button} icon="playlist" disabled=${!slideIds.length} onClick=${() => setToPlaylist(true)}>Add${slideIds.length ? ` ${slideIds.length}` : ""} to playlist</${Button}>
      <${Button} kind="danger" icon="trash" disabled=${!sel.size} onClick=${bulkDelete}>Delete${sel.size ? ` ${sel.size}` : ""}</${Button}></div>` : null}
    ${!data ? html`<${Spinner}/>` : items.length === 0 ? html`<div class="card"><${Empty} icon="media" title="No media found"
      action=${html`<${Button} kind="primary" icon="upload" onClick=${() => setShowUpload(true)}>Upload media</${Button}>`}>
      Upload images or videos, or copy files into the media folders and press “Rescan folders”.</${Empty}></div>`
    : html`<div class="media-grid ${selecting ? "selecting" : ""}">${items.map((m) => html`<${Tile} key=${m.id} m=${m} selectable=${selecting}
        selected=${sel.has(m.id)} onClick=${(e) => tileClick(m, e)}/>`)}</div>`}
    ${toPlaylist ? html`<${AddToPlaylist} ids=${slideIds} onClose=${(done) => { setToPlaylist(false); if (done) { endSelect(); reload(); } }}/>` : null}
    ${showUpload ? html`<${UploadModal} onClose=${(changed) => { setShowUpload(false); if (changed) reload(); }}/>` : null}
    ${detail ? html`<${MediaDetail} id=${detail} onClose=${(changed) => { setDetail(null); if (changed) reload(); }}/>` : null}`;
}

// Add selected library images/videos to the end of an existing or new playlist.
function AddToPlaylist({ ids, onClose }) {
  const { data } = useApi("/api/playlists", []);
  const [target, setTarget] = useState("");
  const [name, setName] = useState("");
  const list = data?.items || [];
  useEffect(() => { if (!target && list.length) setTarget(String(list[0].id)); }, [list.length]);
  const go = async () => {
    let pid = Number(target);
    if (target === "new") {
      if (!name.trim()) { toast("Give the new playlist a name", "error"); return; }
      pid = (await POST("/api/playlists", { name: name.trim(), settings: {} })).id;
    }
    const p = await POST(`/api/playlists/${pid}/append`, { media_ids: ids });
    toast(`Added ${p.added} to playlist “${p.name}”`);
    onClose(true);
  };
  return html`<${Modal} title=${`Add ${ids.length} file${ids.length === 1 ? "" : "s"} to a playlist`} onClose=${() => onClose(false)}
    footer=${html`<${Button} onClick=${() => onClose(false)}>Cancel</${Button}><${Button} kind="primary" disabled=${!target} onClick=${go}>Add to playlist</${Button}>`}>
    <div class="form">
      <${Field} label="Playlist" hint="Added at the end, in the order shown in the library · audio files are skipped">
        <${Select} value=${target} onChange=${setTarget} options=${[...list.map((p) => [String(p.id), `${p.name} (${p.items} item${p.items === 1 ? "" : "s"})`]), ["new", "+ Create a new playlist…"]]}/></${Field}>
      ${target === "new" ? html`<${Field} label="New playlist name"><${Input} value=${name} placeholder="e.g. Diwali offers" onInput=${setName}/></${Field}>` : null}
    </div></${Modal}>`;
}

export function Tile({ m, onClick, selected, selectable }) {
  return html`<div class="tile ${selected ? "sel" : ""}" onClick=${onClick}>
    ${selectable ? html`<span class="tick ${selected ? "on" : ""}">${selected ? html`<${Icon} name="check" size=${14}/>` : null}</span>` : null}
    <div class="th"><img src=${m.thumb} loading="lazy" alt=""/>
      <span class="kind"><${Icon} name=${m.kind} size=${12}/>${m.format}</span>
      ${(m.kind === "video" || m.kind === "audio") && m.duration ? html`<span class="dur">${dur(m.duration)}</span>` : null}
      ${m.status === "missing" ? html`<span class="flag"><${Badge} kind="danger">Missing</${Badge}></span>`
        : m.warnings?.length ? html`<span class="flag" title=${m.warnings.join("\n")}><${Badge} kind="warn">Check</${Badge}></span>` : null}
      ${selected && !selectable ? html`<span class="check"><${Icon} name="check" size=${14}/></span>` : null}</div>
    <div class="meta"><b title=${m.title}>${m.title}</b>
      <span>${m.width && m.height ? `${m.width}×${m.height}` : m.kind === "audio" ? (m.codec || "audio").toUpperCase() : "—"} · ${bytes(m.size)}${m.used_in ? ` · in ${m.used_in} playlist item${m.used_in > 1 ? "s" : ""}` : ""}</span></div></div>`;
}

// Upload window. Images and videos can go straight into a playlist: an existing one, or a new one that is only
// created once the first file has uploaded (so cancelling never leaves an empty playlist behind).
function UploadModal({ onClose }) {
  const [over, setOver] = useState(false);
  const [category, setCategory] = useState("");
  const [rows, setRows] = useState([]);
  const [changed, setChanged] = useState(false);
  const { data: pls } = useApi("/api/playlists", []);
  const [target, setTarget] = useState(""); // "" none | "new" | playlist id
  const [newName, setNewName] = useState("");
  const [added, setAdded] = useState(null); // { id, name, count }
  const input = useRef(null);
  const created = useRef(null); // id of the playlist made by this window, once it exists
  const busy = rows.some((r) => r.state === "uploading");
  const upload = (file) => new Promise((resolve) => {
    const id = Math.random().toString(36).slice(2);
    setRows((r) => [...r, { id, name: file.name, size: file.size, pct: 0, state: "uploading" }]);
    const xhr = new XMLHttpRequest();
    const qs = new URLSearchParams({ filename: file.name, ...(category ? { category } : {}) });
    xhr.open("PUT", `/api/media/upload?${qs}`);
    xhr.setRequestHeader("Content-Type", "application/octet-stream");
    xhr.upload.onprogress = (e) => setRows((r) => r.map((x) => x.id === id ? { ...x, pct: e.loaded / e.total * 100 } : x));
    xhr.onload = () => {
      let d = {};
      try { d = JSON.parse(xhr.responseText); } catch {}
      const ok = xhr.status >= 200 && xhr.status < 300;
      setRows((r) => r.map((x) => x.id === id ? { ...x, pct: 100, state: ok ? "done" : "error", error: d.error || "", kind: d.kind } : x));
      if (ok) setChanged(true);
      resolve(ok ? d : null);
    };
    xhr.onerror = () => { setRows((r) => r.map((x) => x.id === id ? { ...x, state: "error", error: "Network error" } : x)); resolve(null); };
    xhr.send(file);
  });
  const addToPlaylist = async (m) => {
    if (!target || !m || (m.kind !== "image" && m.kind !== "video")) return;
    try {
      let pid = target === "new" ? created.current : Number(target);
      if (!pid) {
        const p = await POST("/api/playlists", { name: newName.trim() || "New playlist", settings: {} });
        pid = created.current = p.id;
      }
      const p = await POST(`/api/playlists/${pid}/append`, { media_ids: [m.id] });
      setAdded((a) => ({ id: pid, name: p.name, count: (a?.id === pid ? a.count : 0) + p.added }));
    } catch (e) { toast(`Uploaded, but not added to the playlist: ${e.message}`, "error"); }
  };
  const handle = async (files) => { // sequential keeps disk + CPU calm
    if (target === "new" && !newName.trim()) { toast("Give the new playlist a name first", "error"); return; }
    for (const f of files) await addToPlaylist(await upload(f));
  };
  const list = pls?.items || [];
  const locked = !!created.current; // the new playlist exists now; keep adding to it
  return html`<${Modal} title="Upload media" wide onClose=${() => !busy && onClose(changed)} footer=${html`
      ${added ? html`<a class="btn btn-ghost" href=${`#/playlists/${added.id}`} onClick=${() => onClose(changed)}>Open “${added.name}”</a>` : null}
      <${Button} kind="primary" disabled=${busy} onClick=${() => onClose(changed)}>${busy ? "Uploading…" : "Done"}</${Button}>`}>
    <div class="form cols2" style="margin-bottom:14px">
      <${Field} label="Category" hint="Leave on automatic to sort images and videos"><${Select} value=${category} onChange=${setCategory}
        options=${[["", "Automatic"], ["images", "Images"], ["videos", "Videos"], ["banners", "Banners"], ["backgrounds", "Backgrounds"], ["audio", "Audio / music"]]}/></${Field}>
      <${Field} label="Also add to playlist" hint=${target === "new" ? "Created when the first image or video finishes uploading" : "Images and videos are added at the end · audio is not"}>
        <${Select} value=${locked ? "new" : target} disabled=${locked || busy} onChange=${(v) => setTarget(v)}
          options=${[["", "Don't add — library only"], ...list.map((p) => [String(p.id), `${p.name} (${p.items} item${p.items === 1 ? "" : "s"})`]), ["new", "+ Create a new playlist…"]]}/></${Field}>
      ${target === "new" ? html`<${Field} label="New playlist name"><${Input} value=${newName} disabled=${locked} placeholder="e.g. Diwali offers"
        onInput=${setNewName}/></${Field}>` : null}
      <div class="callout info small"><${Icon} name="info"/><div>Best results: <b>JPG/PNG/WebP</b> images at 3840×2160 and <b>MP4 (H.264)</b> video up to 4K 30 fps.</div></div>
    </div>
    ${added ? html`<div class="callout ok small" style="margin-bottom:12px"><${Icon} name="check"/><div><b>${added.count}</b> file${added.count === 1 ? "" : "s"} added to playlist <b>${added.name}</b>. Screens playing it update at the next slide.</div></div>` : null}
    <div class="dropzone ${over ? "over" : ""}" onDragOver=${(e) => { e.preventDefault(); setOver(true); }} onDragLeave=${() => setOver(false)}
      onDrop=${(e) => { e.preventDefault(); setOver(false); handle([...e.dataTransfer.files]); }}>
      <${Icon} name="upload" size=${28}/><p><b>Drop files here</b> or <a href="#" onClick=${(e) => { e.preventDefault(); input.current.click(); }}>browse</a></p>
      <p class="small">JPG, PNG, WebP, GIF, MP4, WebM, MOV, MP3, M4A, AAC, OGG, WAV, FLAC · files are checked for type and integrity on upload</p>
      <input ref=${input} type="file" multiple accept=".jpg,.jpeg,.png,.webp,.gif,.mp4,.m4v,.webm,.mov,.mkv,.mp3,.m4a,.aac,.ogg,.oga,.opus,.wav,.flac" style="display:none"
        onChange=${(e) => { handle([...e.target.files]); e.target.value = ""; }}/></div>
    <div class="uploads">${rows.map((r) => html`<div class="upload-row" key=${r.id}><div><b>${r.name}</b> <span class="muted">${bytes(r.size)}</span>
      ${r.error ? html`<div class="danger-t small">${r.error}</div>` : null}</div>
      <div class="meter ${r.state === "error" ? "danger" : "ok"}"><i style=${`width:${r.pct}%`}/></div>
      <span class="small ${r.state === "done" ? "ok-t" : r.state === "error" ? "danger-t" : "muted"}">${r.state === "done" ? "Done" : r.state === "error" ? "Failed" : `${Math.round(r.pct)}%`}</span></div>`)}</div>
  </${Modal}>`;
}

function MediaDetail({ id, onClose }) {
  const [m, setM] = useState(null);
  const [form, setForm] = useState(null);
  const [changed, setChanged] = useState(false);
  useEffect(() => { GET(`/api/media/${id}`).then((d) => { setM(d); setForm({ title: d.title, category: d.category, tags: (d.tags || []).join(", ") }); }); }, [id]);
  if (!m) return html`<${Modal} title="Media" onClose=${() => onClose(false)}><${Spinner}/></${Modal}>`;
  const save = async () => {
    const d = await PATCH(`/api/media/${id}`, { title: form.title, category: form.category, tags: form.tags.split(",").map((t) => t.trim()).filter(Boolean) });
    setM(d); setChanged(true); toast("Saved");
  };
  const remove = async () => {
    const used = m.used_in;
    const ok = await confirmDialog({ title: "Delete media file?", danger: true, confirm: "Delete file",
      message: used ? `“${m.title}” is used ${used} time(s) in: ${m.playlists.map((p) => p.name).join(", ")}. Those items will be removed. The file is deleted from disk.`
        : `“${m.title}” will be permanently deleted from disk.` });
    if (!ok) return;
    await DEL(`/api/media/${id}?force=1`);
    toast("Media deleted");
    onClose(true);
  };
  return html`<${Modal} title=${m.title} xl onClose=${() => onClose(changed)} footer=${html`
    <${Button} kind="danger" icon="trash" onClick=${remove}>Delete</${Button}><div class="spacer"/>
    <${Button} onClick=${() => onClose(changed)}>Close</${Button}><${Button} kind="primary" onClick=${save}>Save changes</${Button}>`}>
    <div class="detail-grid">
      <div class="stack">
        <div class="detail-preview">${m.status === "missing" ? html`<${Empty} icon="alert" title="File missing on disk">${m.path}</${Empty}>`
          : m.kind === "video" ? html`<video src=${m.url} controls muted preload="metadata"/>`
          : m.kind === "audio" ? html`<div class="audio-preview"><img src=${m.thumb} alt=""/><audio src=${m.url} controls preload="metadata"/></div>`
          : html`<img src=${m.url} alt=""/>`}</div>
        ${m.warnings?.map((w) => html`<div class="callout warn"><${Icon} name="alert"/><div>${w}</div></div>`)}
      </div>
      <div class="stack">
        <div class="form">
          <${Field} label="Title"><${Input} value=${form.title} onInput=${(v) => setForm({ ...form, title: v })}/></${Field}>
          <${Field} label="Category" hint="Moves the file into that folder"><${Select} value=${form.category} onChange=${(v) => setForm({ ...form, category: v })}
            options=${CATS.slice(1)}/></${Field}>
          <${Field} label="Tags" hint="Comma separated"><${Input} value=${form.tags} onInput=${(v) => setForm({ ...form, tags: v })}/></${Field}>
        </div>
        <dl class="kv">
          <dt>Format</dt><dd>${m.format} · ${m.mime}</dd>
          <dt>Resolution</dt><dd>${m.width && m.height ? `${m.width} × ${m.height}${m.height > m.width ? " (portrait)" : ""}` : "—"}</dd>
          <dt>File size</dt><dd>${bytes(m.size)}</dd>
          ${m.kind === "audio" ? html`<dt>Duration</dt><dd>${dur(m.duration)}</dd><dt>Codec</dt><dd>${m.codec || "—"}</dd>
            <dt>Bitrate</dt><dd>${m.bitrate ? `${Math.round(m.bitrate / 1000)} kbit/s` : "—"}</dd>` : null}
          ${m.kind === "video" ? html`<dt>Duration</dt><dd>${dur(m.duration)}</dd><dt>Codec</dt><dd>${m.codec || "—"}</dd>
            <dt>Frame rate</dt><dd>${m.fps ? `${m.fps} fps` : "—"}</dd><dt>Bitrate</dt><dd>${m.bitrate ? `${(m.bitrate / 1e6).toFixed(1)} Mbit/s` : "—"}</dd>` : null}
          <dt>Status</dt><dd>${m.status === "ok" ? html`<${Badge} kind="ok">Available</${Badge}>` : html`<${Badge} kind="danger">${m.status}</${Badge}>`}</dd>
          <dt>Used in</dt><dd>${m.playlists.length ? m.playlists.map((p) => p.name).join(", ") : "Not used"}</dd>
          <dt>Original name</dt><dd title=${m.original_name}>${m.original_name}</dd>
          <dt>Location</dt><dd class="mono tiny" title=${m.path}>${m.path}</dd>
          <dt>Added</dt><dd>${dateTime(m.created_at)}</dd>
        </dl>
      </div>
    </div></${Modal}>`;
}

function Browser() {
  const [path, setPath] = useState("");
  const { data, reload } = useApi(`/api/media/browse?path=${encodeURIComponent(path)}`, [path]);
  const scan = async () => { const r = await POST("/api/media/scan"); toast(`Imported ${r.added} new file(s)`); reload(); };
  if (!data) return html`<${Spinner}/>`;
  const parts = data.path ? data.path.split("/") : [];
  const unregistered = data.files.filter((f) => !f.media_id).length;
  return html`<${Card} title=${html`<div class="crumbs"><${Icon} name="folder" size=${15}/><button onClick=${() => setPath("")}>${data.root}</button>
      ${parts.map((p, i) => html`<span class="faint">/</span><button onClick=${() => setPath(parts.slice(0, i + 1).join("/"))}>${p}</button>`)}</div>`}
    actions=${html`${unregistered ? html`<${Badge} kind="warn">${unregistered} not imported</${Badge}>` : null}<${Button} small icon="refresh" onClick=${scan}>Import new files</${Button}>`} pad=${false}>
    <div class="table-wrap"><table class="table"><thead><tr><th>Name</th><th>Status</th><th class="num">Size</th><th>Modified</th></tr></thead><tbody>
      ${data.dirs.map((d) => html`<tr class="click" onClick=${() => setPath(d.path)}><td><span class="row"><${Icon} name="folder" size=${16}/><b>${d.name}</b></span></td><td/><td/><td/></tr>`)}
      ${data.files.map((f) => html`<tr><td><span class="row"><${Icon} name=${/\.(mp4|m4v|webm|mov|mkv)$/i.test(f.name) ? "video" : /\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)$/i.test(f.name) ? "music" : "image"} size=${16}/>${f.name}</span></td>
        <td>${f.media_id ? html`<${Badge} kind="ok">In library</${Badge}>` : html`<${Badge} kind="warn">Not imported</${Badge}>`}</td>
        <td class="num">${bytes(f.size)}</td><td class="muted small">${dateTime(f.mtime)}</td></tr>`)}
      ${!data.dirs.length && !data.files.length ? html`<tr><td colspan="4" class="muted">This folder is empty.</td></tr>` : null}
    </tbody></table></div>
    <div class="card-body small muted" style="border-top:1px solid var(--line-2)">Files copied into <code>images/</code>, <code>videos/</code>, <code>banners/</code>, <code>backgrounds/</code> or <code>audio/</code> (for example from a USB drive) appear here; press “Import new files” to add them to the library.</div>
  </${Card}>`;
}

export function MediaPicker({ kind, multi = false, onPick, onClose, action = "Add {n} to playlist", initial = [] }) {
  const [search, setSearch] = useState("");
  const [sel, setSel] = useState(initial);
  const { data } = useApi(`/api/media?${new URLSearchParams({ ...(kind ? { kind } : {}), ...(search ? { search } : {}), status: "ok" })}`, []);
  const list = data?.items || [];
  const range = useRangeSelect(list, (m) => sel.some((x) => x.id === m.id),
    (ms, on) => setSel((s) => on ? [...s, ...ms.filter((m) => !s.some((x) => x.id === m.id))] : s.filter((x) => !ms.some((m) => m.id === x.id))));
  const toggle = (m, e) => multi ? range(m, e) : onPick([m]);
  const allOn = list.length > 0 && list.every((m) => sel.some((x) => x.id === m.id));
  return html`<${Modal} title=${`Choose ${kind === "video" ? "videos" : kind === "image" ? "images" : kind === "audio" ? "audio files" : "media"}`} xl onClose=${onClose}
    footer=${multi ? html`<span class="muted small">${sel.length} selected</span>
      ${list.length ? html`<button class="link-btn" onClick=${() => setSel(allOn ? [] : [...sel, ...list.filter((m) => !sel.some((x) => x.id === m.id))])}>${allOn ? "Deselect all" : `Select all ${list.length}`}</button>` : null}
      <span class="muted small hide-m">Shift+click selects a range</span><div class="spacer"/><${Button} onClick=${onClose}>Cancel</${Button}>
      <${Button} kind="primary" disabled=${!sel.length && !initial.length} onClick=${() => onPick(sel)}>${action.replace("{n}", sel.length || "")}</${Button}>` : null}>
    <div class="toolbar"><div class="search"><${Icon} name="search" size=${16}/><input class="input" placeholder="Search" value=${search} onInput=${(e) => setSearch(e.target.value)}/></div></div>
    ${!data ? html`<${Spinner}/>` : data.items.length ? html`<div class="media-grid">${data.items.map((m) => html`<${Tile} key=${m.id} m=${m}
      selected=${sel.some((x) => x.id === m.id)} onClick=${(e) => toggle(m, e)}/>`)}</div>` : html`<${Empty} icon=${kind === "audio" ? "music" : "media"} title="Nothing here yet">${kind === "audio" ? "Upload MP3 or other audio files in the Media Library first." : "Upload media in the Media Library first."}</${Empty}>`}
  </${Modal}>`;
}
