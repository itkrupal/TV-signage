import { html, useState, useEffect, useBus, useApi, POST, Icon, Button, Card, Badge, PageHead, Spinner, Select,
  PlayerFrame, TYPE_META, playbackBadge, toast, dur } from "../lib.js";
import { ChannelSwitcher } from "./channel.js";

export function LivePreview({ route }) {
  const screens = useApi("/api/screens");
  const playlists = useApi("/api/playlists");
  const [sid, setSid] = useState(Number(route.query.get("screen")) || 1);
  const [mode, setMode] = useState(route.query.get("playlist") ? "playlist" : "live");
  const [plId, setPlId] = useState(route.query.get("playlist") || "");
  const [nonce, setNonce] = useState(0);
  const [status, setStatus] = useState(null);
  useEffect(() => { if (screens.data) setStatus(screens.data.items.find((s) => s.screen.id === sid)?.status); }, [screens.data, sid]);
  useBus("player", (p) => { if (p.screen_id === sid) setStatus((s) => ({ ...(s || {}), ...p })); }, [sid]);
  useEffect(() => { if (!plId && playlists.data?.items?.length) setPlId(String(playlists.data.items[0].id)); }, [playlists.data]);
  if (!screens.data) return html`<${Spinner}/>`;
  const src = mode === "live" ? `/player/?screen=${sid}&preview=1&follow=1&n=${nonce}` : `/player/?screen=${sid}&preview=1&playlist=${plId}&n=${nonce}`;
  const cmd = async (a, label) => { await POST(`/api/screens/${sid}/player/${a}`); toast(label); };
  const hb = status?.heartbeat;
  const [pk, pl] = playbackBadge(status?.playback);
  return html`
    <${PageHead} title="Live Preview" subtitle="Mirrors what the TV shows right now, item by item. Previewing never affects the TV; sound is muted here.">
      <div class="seg"><button class=${mode === "live" ? "on" : ""} onClick=${() => setMode("live")}><${Icon} name="display" size=${14}/>Screen output</button>
        <button class=${mode === "playlist" ? "on" : ""} onClick=${() => setMode("playlist")}><${Icon} name="playlist" size=${14}/>Preview a playlist</button></div>
    </${PageHead}>
    <div class="grid g-main">
      <div class="stack">
        <div class="tv"><${PlayerFrame} src=${src}/></div><div class="tv-stand"/>
        <div class="row wrap preview-tools">
          ${screens.data.items.length > 1 ? html`<div style="width:220px"><${Select} value=${sid} onChange=${(v) => setSid(Number(v))}
            options=${screens.data.items.map((s) => [s.screen.id, s.screen.name])}/></div>` : null}
          ${mode === "playlist" && playlists.data ? html`<div style="width:260px"><${Select} value=${plId} onChange=${setPlId}
            options=${playlists.data.items.map((p) => [p.id, p.name])}/></div>` : null}
          <div class="spacer"/>
          <${Button} small icon="refresh" onClick=${() => setNonce(nonce + 1)}>Restart preview</${Button}>
          <a class="btn btn-sm" href=${src.replace("&preview=1", "&preview=1")} target="_blank" rel="noopener"><${Icon} name="eye" size=${14}/>Open full size</a>
        </div>
      </div>
      <div class="stack">
        <${Card} title="On the TV now" actions=${html`<${Badge} kind=${pk} dot>${pl}</${Badge}>`}>
          ${hb ? html`<dl class="kv">
            <dt>Item</dt><dd>${hb.item ? `${hb.item.index + 1}/${hb.item.count} · ${hb.item.title}` : "—"}</dd>
            <dt>Type</dt><dd>${TYPE_META[hb.item?.type]?.label || "—"}</dd>
            <dt>Playlist</dt><dd>${hb.playlist?.name || "—"}${hb.playlist?.fallback_for ? html` <span class="muted small">(instead of ${hb.playlist.fallback_for}, which cannot play now)</span>` : null}</dd>
            <dt>Update pending</dt><dd>${hb.pending_update ? "Yes — applies after current item" : "No"}</dd>
            <dt>Player uptime</dt><dd>${dur(hb.uptime)}</dd>
            <dt>Errors since start</dt><dd>${hb.errors || 0}</dd></dl>`
            : html`<p class="muted" style="margin:0">No heartbeat from the TV player yet. Start the player from the Overview page.</p>`}
        </${Card}>
        <${ChannelSwitcher} screenId=${sid} compact onChange=${() => setNonce((n) => n + 1)}/>
        <${Card} title="Remote control" subtitle="Commands are sent to the TV over the local network">
          <div class="quick">
            <${Button} icon="back" onClick=${() => cmd("previous", "Previous item")}>Previous</${Button}>
            <${Button} icon="skip" onClick=${() => cmd("next", "Skipping to next item")}>Next item</${Button}>
            <${Button} icon="zap" onClick=${() => cmd("apply_now", "Restarting playlist with latest content")}>Apply changes now</${Button}>
            <${Button} icon="target" onClick=${() => cmd("identify", "Showing screen number on the TV")}>Identify screen</${Button}>
            <${Button} icon="refresh" onClick=${() => cmd("reload", "Reloading player page")}>Reload page</${Button}>
            <${Button} icon="restart" onClick=${() => cmd("restart", "Restarting player")}>Restart player</${Button}>
          </div>
          <p class="small muted" style="margin:12px 0 0">Normal edits are applied automatically at the next item boundary, so a video is never cut off mid-play.</p>
        </${Card}>
      </div>
    </div>`;
}
