// Background music: one continuous soundtrack per screen, independent of playlists and schedules.
import { html, useState, useEffect, useBus, useApi, GET, POST, PUT, Icon, Button, Card, Badge, PageHead, Spinner, Select,
  Field, Toggle, Empty, toast, dur } from "../lib.js";
import { MediaPicker } from "./media.js";

export function Music({ route }) {
  const screens = useApi("/api/screens");
  const [sid, setSid] = useState(Number(route.query.get("screen")) || 1);
  const [m, setM] = useState(null);
  const [dirty, setDirty] = useState(false);
  const [now, setNow] = useState(null);
  const scr = screens.data?.items.find((x) => x.screen.id === sid);
  useEffect(() => { if (scr) { setM({ ...MUSIC_DEFAULT, ...(scr.screen.settings.music || {}) }); setDirty(false); setNow(scr.status?.heartbeat?.music || null); } }, [scr?.screen.id, screens.data]);
  useBus("player", (p) => { if (p.screen_id === sid) setNow(p.heartbeat?.music || null); }, [sid]);
  if (!screens.data || !m) return html`<${Spinner}/>`;
  const save = async () => {
    await PUT(`/api/screens/${sid}`, { settings: { ...scr.screen.settings, music: m } });
    toast(m.enabled ? "Music saved — the TV starts it within a few seconds" : "Music saved"); setDirty(false); screens.reload();
  };
  return html`
    <${PageHead} title="Background music" subtitle="One continuous soundtrack for the TV. It keeps playing across slides, playlists and schedules, and pauses while a video with sound plays.">
      ${screens.data.items.length > 1 ? html`<div style="width:220px"><${Select} value=${sid} onChange=${(v) => setSid(Number(v))} options=${screens.data.items.map((x) => [x.screen.id, x.screen.name])}/></div>` : null}
    </${PageHead}>
    <div class="card onair-card" style="margin-bottom:18px"><div class="onair big"><span class=${now && !now.ducked ? "live-dot" : "live-dot off"}/>
      <div style="flex:1;min-width:0"><span class="muted small">${scr.screen.name} · now playing</span>
        <b>${now ? now.title : m.enabled ? "Waiting for the TV…" : "Music is off"}</b>
        <span class="small muted">${now ? (now.ducked ? "Paused while a video with sound plays" : `At ${dur(now.position)}`) : ""}</span></div></div></div>
    <${MusicEditor} music=${m} onChange=${(x) => { setM(x); setDirty(true); }}/>
    ${dirty ? html`<div class="dirty-bar"><${Icon} name="info" size=${16}/><span>Unsaved changes</span><div class="spacer"/>
      <${Button} small onClick=${() => { setM({ ...MUSIC_DEFAULT, ...(scr.screen.settings.music || {}) }); setDirty(false); }}>Discard</${Button}>
      <${Button} small kind="primary" icon="check" onClick=${save}>Save</${Button}></div>` : null}`;
}

// --------------------------------------------------------------- music editor
const MUSIC_DEFAULT = { enabled: false, tracks: [], volume: 0.6, shuffle: false, duck: true, player_position: "bl" };

export function MusicEditor({ music, onChange }) {
  const m = music;
  const [pick, setPick] = useState(false);
  const [url, setUrl] = useState("");
  const [info, setInfo] = useState({});
  const set = (p) => onChange({ ...m, ...p });
  useEffect(() => { // titles for library tracks
    const ids = m.tracks.filter((t) => t.media_id && !info[t.media_id]).map((t) => t.media_id);
    if (ids.length) GET("/api/media?kind=audio").then((r) => { const o = { ...info }; for (const x of r.items) o[x.id] = x; setInfo(o); }).catch(() => {});
  }, [m.tracks.length]);
  const addUrl = async () => {
    try { const r = await POST("/api/stream/check", { url }, { quiet: true });
      if (r.source !== "youtube") return toast("Use a YouTube link here, or upload MP3 files to the Media Library", "warn");
      set({ tracks: [...m.tracks, { url: r.url, title: r.kind === "playlist" ? "YouTube playlist" : r.kind.includes("live") ? "YouTube live" : "YouTube" }], enabled: true }); setUrl("");
    } catch (e) { toast(e.message, "error"); }
  };
  const move = (i, d) => { const a = [...m.tracks]; const j = i + d; if (j < 0 || j >= a.length) return; [a[i], a[j]] = [a[j], a[i]]; set({ tracks: a }); };
  const hasYT = m.tracks.some((t) => t.url);
  return html`<div class="grid g-main">
    <${Card} title="Background music" subtitle="Plays on the TV continuously — it keeps going when slides, playlists or schedules change"
      actions=${html`<${Toggle} checked=${m.enabled} label=${m.enabled ? "On" : "Off"} onChange=${(v) => set({ enabled: v })}/>`}>
      <div class="stack" style="gap:10px">
        ${m.tracks.map((t, i) => html`<div class="track" key=${i}>
          <span class="ti ${t.url ? "yt" : ""}"><${Icon} name=${t.url ? "youtube" : "music"} size=${16}/></span>
          <div style="flex:1;min-width:0"><b>${t.url ? (t.title || "YouTube") : info[t.media_id]?.title || `Audio #${t.media_id}`}</b>
            <span>${t.url ? t.url : info[t.media_id] ? `${dur(info[t.media_id].duration)} · ${info[t.media_id].format}` : "Library file"}</span></div>
          <button class="icon-btn" title="Move up" disabled=${i === 0} onClick=${() => move(i, -1)}><${Icon} name="chevdown" size=${16} cls="flip"/></button>
          <button class="icon-btn danger" title="Remove" onClick=${() => set({ tracks: m.tracks.filter((_, j) => j !== i) })}><${Icon} name="x" size=${16}/></button></div>`)}
        ${!m.tracks.length ? html`<${Empty} icon="music" title="No music yet">Add MP3 files from the Media Library, or YouTube links.</${Empty}>` : null}
        <div class="row wrap" style="margin-top:4px">
          <${Button} icon="music" onClick=${() => setPick(true)}>Add audio files</${Button}>
          <div class="input-group" style="flex:1;min-width:240px"><input class="input" placeholder="…or paste a YouTube link" value=${url} onInput=${(e) => setUrl(e.target.value)}
            onKeyDown=${(e) => e.key === "Enter" && url && addUrl()}/><button class="addon btn-addon" onClick=${addUrl} disabled=${!url}>Add</button></div>
        </div>
      </div>
    </${Card}>
    <div class="stack">
      <${Card} title="How it plays">
        <div class="form">
          <${Field} label=${`Music volume · ${Math.round(m.volume * 100)}%`} hint="Relative to the TV's volume"><input type="range" min="0" max="1" step="0.05" value=${m.volume} onInput=${(e) => set({ volume: Number(e.target.value) })}/></${Field}>
          <${Toggle} checked=${m.duck} label="Pause music while a video or YouTube slide plays with sound" onChange=${(v) => set({ duck: v })}/>
          <${Toggle} checked=${m.shuffle} label="Shuffle the track order" onChange=${(v) => set({ shuffle: v })}/>
          ${hasYT ? html`<${Field} label="YouTube mini player corner" hint="YouTube requires its player to stay visible, so a small player shows while a YouTube track plays">
            <div class="seg wide">${[["tl", "↖"], ["tr", "↗"], ["bl", "↙"], ["br", "↘"]].map(([k, l]) => html`<button class=${m.player_position === k ? "on" : ""} onClick=${() => set({ player_position: k })}>${l}</button>`)}</div></${Field}>` : null}
        </div></${Card}>
      <div class="callout info"><${Icon} name="info"/><div>Videos have their own sound, so the music pauses while they play (if the option above is on).
        Without internet, YouTube tracks are skipped and library files keep playing. Sound goes to the TV's HDMI output — see <a href="#/settings">Settings → Audio</a>.</div></div>
    </div>
    ${pick ? html`<${MediaPicker} kind="audio" multi action="Add {n} to music" onClose=${() => setPick(false)}
      onPick=${(ms) => { const o = { ...info }; ms.forEach((x) => { o[x.id] = x; }); setInfo(o); set({ tracks: [...m.tracks, ...ms.map((x) => ({ media_id: x.id }))], enabled: true }); setPick(false); }}/>` : null}
  </div>`;
}

