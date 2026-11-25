import { html, useState, useEffect, useApi, POST, PUT, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select, Field, Input,
  Toggle, Modal, Empty, toast, confirmDialog } from "../lib.js";
import { ChannelSwitcher } from "./channel.js";

const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const COLORS = ["#4f5dff", "#0ea5e9", "#10b981", "#f59e0b", "#ef4444", "#8b5cf6", "#ec4899", "#14b8a6"];
const toMin = (t) => { const [h, m] = t.split(":").map(Number); return h * 60 + m; };

// mirrors Content.schedule_matches on the server
function matches(s, at) {
  if (!s.enabled) return false;
  const hm = `${String(at.getHours()).padStart(2, "0")}:${String(at.getMinutes()).padStart(2, "0")}`;
  const wd = (at.getDay() + 6) % 7;
  let day = wd, date = new Date(at);
  let inWin;
  if (s.start_time === s.end_time) inWin = true; // whole day
  else if (s.start_time < s.end_time) inWin = s.start_time <= hm && hm < s.end_time;
  else {
    inWin = hm >= s.start_time || hm < s.end_time;
    if (hm < s.end_time) { day = (wd + 6) % 7; date = new Date(at.getTime() - 86400000); }
  }
  if (!inWin || s.days[day] !== "1") return false;
  const iso = `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
  if (s.start_date && iso < s.start_date) return false;
  if (s.end_date && iso > s.end_date) return false;
  return true;
}
function slotAt(list, sid, at) {
  return list.filter((s) => !s.screen_id || s.screen_id === sid)
    .sort((a, b) => b.priority - a.priority || (a.screen_id ? 0 : 1) - (b.screen_id ? 0 : 1) || b.id - a.id)
    .find((s) => matches(s, at)) || null;
}
function nextChange(list, sid) {
  const now = new Date(); now.setSeconds(0, 0);
  const cur = slotAt(list, sid, now)?.id ?? null;
  for (let i = 1; i <= 7 * 1440; i++) {
    const t = new Date(now.getTime() + i * 60000);
    const s = slotAt(list, sid, t);
    if ((s?.id ?? null) !== cur) return { at: t, slot: s };
  }
  return null;
}
const when = (d) => {
  const today = new Date(); const tmr = new Date(Date.now() + 86400000);
  const hm = d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  if (d.toDateString() === today.toDateString()) return `today ${hm}`;
  if (d.toDateString() === tmr.toDateString()) return `tomorrow ${hm}`;
  return `${d.toLocaleDateString([], { weekday: "long" })} ${hm}`;
};

export function Scheduling() {
  const { data, reload } = useApi("/api/schedules");
  const playlists = useApi("/api/playlists");
  const screens = useApi("/api/screens");
  const [edit, setEdit] = useState(null);
  const [, tick] = useState(0);
  useEffect(() => { const t = setInterval(() => tick((x) => x + 1), 60000); return () => clearInterval(t); }, []);
  if (!data || !playlists.data || !screens.data) return html`<${Spinner}/>`;
  const color = (pid) => COLORS[playlists.data.items.findIndex((p) => p.id === pid) % COLORS.length];
  const plName = (id) => playlists.data.items.find((p) => p.id === id)?.name || "—";
  const now = new Date();
  const today = (now.getDay() + 6) % 7;
  const nowPct = ((now.getHours() * 60 + now.getMinutes()) / 1440) * 100;
  const blocks = (day) => data.items.filter((s) => s.enabled).flatMap((s) => {
    const st = toMin(s.start_time), en = toMin(s.end_time), out = [];
    if (st === en) { if (s.days[day] === "1") out.push([0, 1440, s]); }
    else if (st < en) { if (s.days[day] === "1") out.push([st, en, s]); }
    else {
      if (s.days[day] === "1") out.push([st, 1440, s]);
      if (s.days[(day + 6) % 7] === "1") out.push([0, en, s]);
    }
    return out;
  });
  const def = playlists.data.items.find((p) => p.is_default);
  const first = screens.data.items[0];
  const a1 = data.active[first?.screen.id] || {};
  const level = a1.reason === "override" ? 1 : a1.reason === "schedule" ? 2 : 3;
  const newSlot = (preset = {}) => setEdit({ name: "", playlist_id: playlists.data.items[0]?.id, screen_id: null, days: "1111100",
    start_time: "09:00", end_time: "18:00", start_date: "", end_date: "", priority: 10, enabled: true, ...preset });
  const screenDefault = (s) => s.screen.default_playlist_id ? plName(s.screen.default_playlist_id) : def?.name || "—";
  return html`
    <${PageHead} title="Schedule" subtitle="Your programme guide: choose which playlist plays at which time of the week, like a TV channel.">
      <${Button} kind="primary" icon="plus" onClick=${() => newSlot()}>Add time slot</${Button}>
    </${PageHead}>
    <div class="card ladder-card"><div class="card-head"><div><h3>How the TV decides what to play</h3><p>The first rule that applies wins. The highlighted rule is in control right now${screens.data.items.length > 1 ? ` on ${first.screen.name}` : ""}.</p></div></div>
      <div class="ladder">
        <div class="rung ${level === 1 ? "on" : ""}"><span class="no">1</span><div><b><${Icon} name="broadcast" size=${15}/> Switch channel now</b>
          <p>A manual, temporary override from Live Preview or below. Ends by itself after the time you pick.</p>
          <span class="st">${a1.override ? html`<${Badge} kind="danger" dot>On air · ${a1.override.playlist_name}</${Badge}>` : html`<${Badge}>Not used</${Badge}>`}</span></div></div>
        <div class="rung ${level === 2 ? "on" : ""}"><span class="no">2</span><div><b><${Icon} name="calendar" size=${15}/> Time slots</b>
          <p>Repeating weekly slots, e.g. <i>Lunch menu, Mon–Fri 12:00–14:00</i>. If slots overlap, higher priority wins.</p>
          <span class="st">${a1.reason === "schedule" ? html`<${Badge} kind="accent" dot>Now · ${data.items.find((x) => x.id === a1.schedule_id)?.name}</${Badge}>`
            : html`<${Badge}>${data.items.filter((x) => x.enabled).length} slot${data.items.filter((x) => x.enabled).length === 1 ? "" : "s"}, none right now</${Badge}>`}</span></div></div>
        <div class="rung ${level === 3 ? "on" : ""}"><span class="no">3</span><div><b><${Icon} name="star" size=${15}/> Default playlist</b>
          <p>Fills every gap, day and night. Change it on the Playlists page (Set default) or per screen on Displays.</p>
          <span class="st"><${Badge} kind=${level === 3 ? "ok" : "neutral"} dot>${first ? screenDefault(first) : def?.name || "—"}</${Badge}></span></div></div>
      </div>
    </div>
    <div class="grid g-main" style="margin:18px 0">
      <div class="stack">
        ${screens.data.items.map((s) => { const a = data.active[s.screen.id] || {}; const nx = nextChange(data.items, s.screen.id);
          return html`<div class="card onair-card"><div class="onair big"><span class="live-dot"/><div style="flex:1;min-width:0">
            <span class="muted small">${s.screen.name} · on air now</span><b>${plName(a.playlist_id)}</b>
            <span class="small muted">${a.reason === "override" ? "Switched manually" : a.reason === "schedule" ? `Time slot “${data.items.find((x) => x.id === a.schedule_id)?.name}”` : "Default playlist"}</span></div>
            <div class="next"><span class="muted small">Next change</span><b>${a.reason === "override" ? (a.override.until ? when(new Date(a.override.until * 1000)) : "when you switch back")
              : nx ? when(nx.at) : "none this week"}</b>
              <span class="small muted">${a.reason === "override" ? "back to schedule" : nx ? `→ ${nx.slot ? nx.slot.playlist_name : screenDefault(s)}` : ""}</span></div></div></div>`; })}
        <${Card} title="Weekly programme guide" subtitle="Coloured blocks are time slots; empty time plays the default playlist. Click a block to edit it." pad=${false}>
          <div class="week-wrap"><div class="week">
            <div class="hd"/>${DAYS.map((d, i) => html`<div class="hd ${i === today ? "today" : ""}">${d}</div>`)}
            <div class="hours">${[0, 3, 6, 9, 12, 15, 18, 21].map((h) => html`<span style=${`top:${(h / 24) * 100}%`}>${String(h).padStart(2, "0")}:00</span>`)}</div>
            ${DAYS.map((_, d) => html`<div class="col">${d === today ? html`<div class="now-line" style=${`top:${nowPct}%`}/>` : null}
              ${blocks(d).map(([st, en, s]) => html`<div class="blk" title=${`${s.name}: ${s.start_time}–${s.end_time} → ${s.playlist_name}`}
                style=${`top:${(st / 1440) * 100}%;height:${Math.max(2.2, ((en - st) / 1440) * 100)}%;background:${color(s.playlist_id)};z-index:${s.priority}`}
                onClick=${() => setEdit(s)}>${s.name}<br/><span style="opacity:.8;font-weight:500">${s.playlist_name}</span></div>`)}</div>`)}
          </div></div>
        </${Card}>
      </div>
      <div class="stack">
        <${ChannelSwitcher} screenId=${first?.screen.id || 1} compact onChange=${reload}/>
        <${Card} title="Quick start" subtitle="Common time slots — pick one, then choose its playlist">
          <div class="presets">${PRESETS.map((p) => html`<button class="preset" onClick=${() => newSlot(p.v)}><b>${p.name}</b><span>${p.sub}</span></button>`)}</div>
        </${Card}>
      </div>
    </div>
    <${Card} title="Time slots" pad=${false}>
      ${data.items.length ? html`<div class="table-wrap"><table class="table"><thead><tr><th>Name</th><th>Plays</th><th>Screen</th><th>Days</th><th>Time</th><th>Dates</th><th class="num">Priority</th><th>Status</th></tr></thead>
        <tbody>${data.items.map((s) => html`<tr class="click" onClick=${() => setEdit(s)}>
          <td><span class="row"><i style=${`width:10px;height:10px;border-radius:3px;background:${color(s.playlist_id)}`}/><b>${s.name}</b></span></td>
          <td>${s.playlist_name}</td><td>${s.screen_name || "All screens"}</td>
          <td class="small">${daysText(s.days)}</td>
          <td class="mono small">${s.start_time}–${s.end_time}</td>
          <td class="small muted">${s.start_date || s.end_date ? `${s.start_date || "…"} → ${s.end_date || "…"}` : "Every week"}</td>
          <td class="num">${s.priority}</td>
          <td>${s.enabled ? html`<${Badge} kind="ok">Active</${Badge}>` : html`<${Badge}>Paused</${Badge}>`}</td></tr>`)}</tbody></table></div>`
        : html`<${Empty} icon="calendar" title="No time slots yet">Right now the default playlist plays around the clock. Add a slot to play, for example, a lunch menu at noon or a welcome loop in the morning.</${Empty}>`}
    </${Card}>
    ${edit ? html`<${ScheduleModal} s=${edit} playlists=${playlists.data.items} screens=${screens.data.items} onClose=${(ch) => { setEdit(null); if (ch) reload(); }}/>` : null}`;
}

const PRESETS = [
  { name: "Business hours", sub: "Mon–Fri · 09:00–18:00", v: { name: "Business hours", days: "1111100", start_time: "09:00", end_time: "18:00" } },
  { name: "Morning welcome", sub: "Every day · 07:00–10:00", v: { name: "Morning welcome", days: "1111111", start_time: "07:00", end_time: "10:00" } },
  { name: "Lunch time", sub: "Mon–Fri · 12:00–14:00", v: { name: "Lunch time", days: "1111100", start_time: "12:00", end_time: "14:00", priority: 20 } },
  { name: "After hours", sub: "Every day · 20:00–07:00", v: { name: "After hours", days: "1111111", start_time: "20:00", end_time: "07:00" } },
  { name: "Weekend", sub: "Sat–Sun · all day", v: { name: "Weekend", days: "0000011", start_time: "00:00", end_time: "00:00" } },
  { name: "One-off event", sub: "A single date", v: { name: "Event", days: "1111111", start_time: "09:00", end_time: "17:00", priority: 50,
    start_date: new Date().toISOString().slice(0, 10), end_date: new Date().toISOString().slice(0, 10) } },
];

function daysText(d) {
  if (d === "1111111") return "Every day";
  if (d === "1111100") return "Mon–Fri";
  if (d === "0000011") return "Sat–Sun";
  return DAYS.filter((_, i) => d[i] === "1").join(" ");
}

function ScheduleModal({ s, playlists, screens, onClose }) {
  const [f, setF] = useState({ ...s, start_date: s.start_date || "", end_date: s.end_date || "" });
  const set = (p) => setF({ ...f, ...p });
  const save = async () => {
    const body = { name: f.name || "Schedule", playlist_id: Number(f.playlist_id), screen_id: f.screen_id ? Number(f.screen_id) : null, days: f.days,
      start_time: f.start_time, end_time: f.end_time, start_date: f.start_date || null, end_date: f.end_date || null, priority: Number(f.priority) || 0, enabled: f.enabled };
    if (s.id) await PUT(`/api/schedules/${s.id}`, body); else await POST("/api/schedules", body);
    toast("Time slot saved"); onClose(true);
  };
  const del = async () => {
    if (!(await confirmDialog({ title: "Delete time slot?", danger: true, confirm: "Delete", message: `“${s.name}” will be removed.` }))) return;
    await DEL(`/api/schedules/${s.id}`); toast("Time slot deleted"); onClose(true);
  };
  const overnight = f.start_time > f.end_time;
  const allDay = f.start_time === f.end_time;
  const pl = playlists.find((p) => String(p.id) === String(f.playlist_id));
  const scr = screens.find((x) => String(x.screen.id) === String(f.screen_id));
  const sentence = `“${pl?.name || "—"}” plays on ${scr ? scr.screen.name : "all screens"} ${daysText(f.days).toLowerCase().replace("mon–fri", "Monday to Friday").replace("sat–sun", "Saturday and Sunday")} ${allDay ? "all day" : `from ${f.start_time} to ${f.end_time}${overnight ? " (next morning)" : ""}`}${f.start_date ? `, starting ${f.start_date}` : ""}${f.end_date ? `, until ${f.end_date}` : ""}. Outside this slot the default playlist plays.`;
  return html`<${Modal} title=${s.id ? "Edit time slot" : "New time slot"} wide onClose=${() => onClose(false)} footer=${html`
    ${s.id ? html`<${Button} kind="danger" icon="trash" onClick=${del}>Delete</${Button}>` : null}<div class="spacer"/>
    <${Button} onClick=${() => onClose(false)}>Cancel</${Button}><${Button} kind="primary" onClick=${save}>Save time slot</${Button}>`}>
    <div class="callout info" style="margin-bottom:16px"><${Icon} name="calendar"/><div>${sentence}</div></div>
    <div class="form cols2">
      <${Field} label="Name"><${Input} value=${f.name} placeholder="e.g. Lunch menu" onInput=${(v) => set({ name: v })}/></${Field}>
      <${Field} label="Playlist to play"><${Select} value=${f.playlist_id} options=${playlists.map((p) => [p.id, p.name])} onChange=${(v) => set({ playlist_id: v })}/></${Field}>
      <${Field} label="Screen"><${Select} value=${f.screen_id || ""} options=${[["", "All screens"], ...screens.map((x) => [x.screen.id, x.screen.name])]} onChange=${(v) => set({ screen_id: v })}/></${Field}>
      <${Field} label="Priority" hint="Higher wins when schedules overlap"><${Input} type="number" value=${f.priority} onInput=${(v) => set({ priority: v })}/></${Field}>
      <div class="full"><${Field} label="Days"><div class="days">${DAYS.map((d, i) => html`<button class=${f.days[i] === "1" ? "on" : ""}
        onClick=${(e) => { e.preventDefault(); const a = f.days.split(""); a[i] = a[i] === "1" ? "0" : "1"; set({ days: a.join("") }); }}>${d}</button>`)}
        <button onClick=${(e) => { e.preventDefault(); set({ days: "1111100" }); }}>Wk</button><button onClick=${(e) => { e.preventDefault(); set({ days: "1111111" }); }}>All</button></div></${Field}></div>
      <${Field} label="Start time"><input class="input" type="time" value=${f.start_time} onInput=${(e) => set({ start_time: e.target.value })}/></${Field}>
      <${Field} label="End time" hint=${allDay ? "Same as start = all day" : overnight ? "Ends the next morning (overnight)" : "Same as start = all day"}><input class="input" type="time" value=${f.end_time} onInput=${(e) => set({ end_time: e.target.value })}/></${Field}>
      <${Field} label="From date (optional)"><input class="input" type="date" value=${f.start_date} onInput=${(e) => set({ start_date: e.target.value })}/></${Field}>
      <${Field} label="Until date (optional)"><input class="input" type="date" value=${f.end_date} onInput=${(e) => set({ end_date: e.target.value })}/></${Field}>
      <div class="full"><${Toggle} checked=${f.enabled} label="Time slot is active" onChange=${(v) => set({ enabled: v })}/></div>
    </div></${Modal}>`;
}
