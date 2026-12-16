import { html, useState, useEffect, useBus, useApi, POST, Icon, Button, Card, Badge, PageHead, Spinner, Sparkline, Meter,
  PlayerFrame, bytes, dur, ago, dateTime, TYPE_META, playbackBadge, toast } from "../lib.js";

export function Overview() {
  const { data, error, reload, setData } = useApi("/api/overview");
  const [hist, setHist] = useState([]);
  const [tick, setTick] = useState(0);
  useEffect(() => { if (data) setHist(data.history || []); }, [data]);
  useEffect(() => { const t = setInterval(() => setTick((x) => x + 1), 1000); return () => clearInterval(t); }, []);
  useBus("metrics", (m) => { setHist((h) => [...h.slice(-59), m.point]); setData((d) => d && { ...d, metrics: m }); });
  useBus("player", (p) => setData((d) => d && { ...d, screens: d.screens.map((s) => s.screen.id === p.screen_id
    ? { ...s, status: { ...s.status, ...p, service: p.service || s.status.service } } : s) }));
  useBus("log", (e) => setData((d) => d && { ...d, events: [e, ...d.events].slice(0, 12) }));
  useBus("manifest", () => reload());
  useBus("net", (n) => setData((d) => d && { ...d, net: n }));
  if (error) return html`<div class="callout danger"><${Icon} name="alert"/>${error}</div>`;
  if (!data) return html`<${Spinner} label="Loading overview"/>`;
  const m = data.metrics || {};
  const st = data.storage;
  const s0 = data.screens[0];
  const [pk, pl] = playbackBadge(s0?.status?.playback);
  const diskPct = st.disk_total ? (st.disk_used / st.disk_total) * 100 : 0;
  return html`
    <${PageHead} title="Overview" subtitle=${`${data.app.system_name} · version ${data.app.version} · backend up ${dur(data.app.uptime + tick)}`}>
      <${Button} icon="preview" onClick=${() => (location.hash = "#/preview")}>Live preview</${Button}>
      <${Button} kind="primary" icon="playlist" onClick=${() => (location.hash = "#/playlists")}>Manage playlists</${Button}>
    </${PageHead}>
    <div class="grid g4" style="margin-bottom:18px">
      <div class="card stat"><div class="k"><${Icon} name="play" size=${15}/>Playback</div>
        <div class="v" style="font-size:20px"><${Badge} kind=${pk} dot>${pl}</${Badge}></div>
        <div class="s">${s0?.status?.heartbeat?.item?.title || "—"}</div>
        <div class="s row" style="gap:6px"><${Icon} name="wifi" size=${14}/>${data.net?.online == null ? "Internet: checking…"
          : data.net.online ? html`<span class="ok-t">Internet connected</span>` : html`<span class="warn-t">No internet — YouTube slides skipped</span>`}</div></div>
      <div class="card stat"><div class="k"><${Icon} name="media" size=${15}/>Media library</div>
        <div class="v">${st.media_count}<small>files</small></div>
        <div class="s">${st.images} images · ${st.videos} videos${st.audio ? ` · ${st.audio} audio` : ""}${st.missing ? html` · <span class="danger-t">${st.missing} missing</span>` : ""}</div></div>
      <div class="card stat"><div class="k"><${Icon} name="hdd" size=${15}/>Storage</div>
        <div class="v">${bytes(st.media_bytes)}<small>media</small></div>
        <${Meter} value=${diskPct}/><div class="s">${bytes(st.disk_free)} free of ${bytes(st.disk_total)}</div></div>
      <div class="card stat"><div class="k"><${Icon} name="cpu" size=${15}/>System load</div>
        <div class="v">${Math.round(m.cpu ?? 0)}%<small>CPU</small> ${Math.round(m.mem?.percent ?? 0)}%<small>RAM</small></div>
        <${Sparkline} points=${hist.map((p) => p?.cpu)} height=${30}/></div>
    </div>
    <div class="grid g-main">
      <div class="stack">
        ${data.screens.map((s) => html`<${ScreenCard} key=${s.screen.id} s=${s} reload=${reload}/>`)}
        <${Card} title="Recent activity" actions=${html`<a class="btn btn-ghost btn-sm" href="#/logs">View all</a>`}>
          <div class="events">${data.events.length ? data.events.map((e) => html`<div class="event" key=${e.id}><i class="lv ${e.level}"/>
            <div><span class="src">${e.source}</span>${e.message}</div><span class="tiny faint">${ago(e.ts)}</span></div>`)
            : html`<p class="muted">No events yet.</p>`}</div></${Card}>
      </div>
      <div class="stack">
        <${Card} title="Quick actions">
          <div class="quick">
            <${QuickPlayer} sid=${s0?.screen.id || 1}/>
            <a class="btn" href="#/preview"><${Icon} name="eye" size=${16}/>Preview signage</a>
            <a class="btn" href="#/media"><${Icon} name="media" size=${16}/>Open media library</a>
            <a class="btn" href="#/playlists"><${Icon} name="playlist" size=${16}/>Manage playlists</a>
            <a class="btn" href="#/displays"><${Icon} name="display" size=${16}/>Configure displays</a>
            <a class="btn" href="#/clocks"><${Icon} name="clock" size=${16}/>World clocks</a>
          </div></${Card}>
        <${Card} title="System" subtitle="Signage PC health">
          <dl class="kv">
            <dt>CPU</dt><dd>${(m.cpu ?? 0).toFixed(0)}% · load ${(m.load || []).map((x) => x.toFixed(2)).join(" ")}</dd>
            <dt>Memory</dt><dd>${bytes(m.mem?.used)} / ${bytes(m.mem?.total)}</dd>
            <dt>CPU temperature</dt><dd>${m.temp != null ? `${m.temp} °C` : "—"}</dd>
            <dt>GPU clock</dt><dd>${m.gpu?.freq_mhz ? `${m.gpu.freq_mhz} MHz` : "—"}</dd>
            <dt>Player memory</dt><dd>${bytes(Object.values(m.players || {}).reduce((a, p) => a + (p.rss || 0), 0))}</dd>
            <dt>Displays</dt><dd>${data.displays.count} detected via ${data.displays.backend}</dd>
          </dl>
          <div style="margin-top:14px"><div class="row between small muted"><span>Memory</span><span>${Math.round(m.mem?.percent ?? 0)}%</span></div>
            <${Sparkline} points=${hist.map((p) => p?.mem)} color="var(--accent-2)" height=${34}/></div>
          ${data.displays.mirrored ? html`<div class="callout warn" style="margin-top:12px"><${Icon} name="alert"/><div>
            <b>Displays are mirrored.</b> Signage will appear on every mirrored screen. <a href="#/displays">Switch to extended layout</a>.</div></div>` : null}
        </${Card}>
      </div>
    </div>`;
}

function QuickPlayer({ sid }) {
  const act = async (a) => { await POST(`/api/screens/${sid}/player/${a}`); toast(`Player ${a === "stop" ? "stopped" : a + "ed"}`); };
  return html`<${Button} icon="play" onClick=${() => act("start")}>Start player</${Button}>
    <${Button} icon="stop" onClick=${() => act("stop")}>Stop player</${Button}>
    <${Button} icon="restart" onClick=${() => act("restart")}>Restart player</${Button}>
    <${Button} icon="refresh" onClick=${() => act("reload")}>Reload content</${Button}>`;
}

function ScreenCard({ s }) {
  const st = s.status || {};
  const hb = st.heartbeat;
  const [pk, pl] = playbackBadge(st.playback);
  const item = hb?.item;
  const [, force] = useState(0);
  useEffect(() => { const t = setInterval(() => force((x) => x + 1), 1000); return () => clearInterval(t); }, []);
  const elapsed = item?.started_at ? (Date.now() - item.started_at) / 1000 : 0;
  const pct = item?.duration ? Math.min(100, (elapsed / item.duration) * 100) : 0;
  const t = s.target || {};
  const vp = hb?.viewport;
  return html`<${Card} title=${s.screen.name} subtitle=${`Screen ${s.screen.id} · ${t.ok ? `${t.connector} — ${t.name}` : t.reason || "no display"}`}
    actions=${html`${s.override ? html`<${Badge} kind="danger" dot>On air: ${s.override.playlist_name}</${Badge}>` : null}<${Badge} kind=${pk} dot>${pl}</${Badge}>`}>
    <div class="cq"><div class="screen-card">
      <div class="tv"><${PlayerFrame} src=${`/player/?screen=${s.screen.id}&preview=1&follow=1`}/></div>
      <div class="stack" style="gap:14px">
        <div class="now"><div class="th" style=${item?.media_id ? `background-image:url(/api/media/${item.media_id}/thumbnail)` : ""}>
          ${item?.media_id ? null : html`<${Icon} name=${TYPE_META[item?.type]?.icon || "display"}/>`}</div>
          <div style="min-width:0;flex:1"><span class="nowrap">Now showing${item ? ` · ${item.index + 1} of ${item.count}` : ""}</span>
            <b>${item?.title || (st.playback === "stopped" ? "Player stopped" : "Waiting for player…")}</b>
            ${item?.duration ? html`<div class="progress"><i style=${`width:${pct}%`}/></div>` : null}</div></div>
        <div class="facts">
          <div><span>Playlist</span><b>${hb?.playlist?.fallback_for ? html`${hb.playlist.name} <span class="muted small">(instead of ${hb.playlist.fallback_for}, which cannot play now)</span>` : s.playlist?.name || "—"}</b></div>
          <div><span>Why it plays</span><b>${{ override: "Switched manually", schedule: `Time slot “${s.source?.schedule?.name}”`, "screen-default": "Screen default", "global-default": "Global default", none: "Nothing assigned" }[s.source?.reason] || "—"}</b></div>
          <div><span>Display output</span><b>${t.ok ? `${t.width}×${t.height} · ${t.mode?.refresh ? Math.round(t.mode.refresh) : "?"} Hz` : "—"}</b></div>
          <div><span>Player viewport</span><b>${vp ? `${vp.w}×${vp.h}${vp.dpr !== 1 ? ` (×${vp.dpr})` : ""}` : "—"}</b></div>
          <div><span>Last heartbeat</span><b class=${st.heartbeat_age > 60 ? "warn-t" : ""}>${st.heartbeat_age != null ? (st.heartbeat_age < 5 ? "Just now" : `${Math.round(st.heartbeat_age)} s ago`) : "—"}</b></div>
          <div><span>Last restart</span><b>${st.service?.last_restart ? ago(st.service.last_restart.ts) : st.service?.since || "—"}</b></div>
        </div>
        ${t.mirrored ? html`<div class="callout warn"><${Icon} name="alert"/><div>This output is mirrored with another display.</div></div>` : null}
        ${t.used_fallback ? html`<div class="callout warn"><${Icon} name="alert"/><div>${t.reason}</div></div>` : null}
      </div>
    </div></div></${Card}>`;
}
