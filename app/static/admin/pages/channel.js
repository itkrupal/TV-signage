// "Switch channel now": override what a screen plays, for a while or until stopped — like changing TV channel.
import { html, useState, useEffect, useBus, useApi, POST, DEL, Icon, Button, Card, Badge, Select, Field, Toggle, toast } from "../lib.js";

const DURATIONS = [["15", "15 minutes"], ["30", "30 minutes"], ["60", "1 hour"], ["120", "2 hours"], ["240", "4 hours"], ["", "Until I switch back"]];

function untilText(ov) {
  if (!ov?.until) return "until you switch back";
  const t = new Date(ov.until * 1000);
  const mins = Math.max(0, Math.round((ov.until * 1000 - Date.now()) / 60000));
  return `until ${t.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })} (${mins} min left)`;
}

export function ChannelSwitcher({ screenId = 1, compact = false, onChange }) {
  const playlists = useApi("/api/playlists");
  const sched = useApi("/api/schedules");
  const [mode, setMode] = useState("playlist");
  const [pid, setPid] = useState("");
  const [url, setUrl] = useState("");
  const [sound, setSound] = useState(false);
  const [mins, setMins] = useState("60");
  const [, tick] = useState(0);
  useEffect(() => { const t = setInterval(() => tick((x) => x + 1), 30000); return () => clearInterval(t); }, []);
  useBus("manifest", () => sched.reload(), []);
  useEffect(() => { if (!pid && playlists.data?.items?.length) setPid(String(playlists.data.items[0].id)); }, [playlists.data]);
  const ov = sched.data?.active?.[screenId]?.override;
  const go = async () => {
    const body = mode === "link" ? { url, muted: !sound, minutes: mins ? Number(mins) : null } : { playlist_id: Number(pid), minutes: mins ? Number(mins) : null };
    if (mode === "link" && !url.trim()) return toast("Paste a YouTube link first", "warn");
    await POST(`/api/screens/${screenId}/override`, body);
    toast("Switched — the TV changes now");
    await sched.reload(); await playlists.reload(); onChange?.();
  };
  const stop = async () => { await DEL(`/api/screens/${screenId}/override`); toast("Back to the normal schedule"); await sched.reload(); onChange?.(); };
  const items = (playlists.data?.items || []);
  return html`<${Card} title=${html`<span class="row" style="gap:8px"><${Icon} name="broadcast" size=${16}/>Switch channel now</span>`}
      subtitle="Put something on the TV immediately. It overrides schedules, then returns automatically.">
    ${ov ? html`<div class="onair"><span class="live-dot"/><div style="flex:1;min-width:0"><b>${ov.playlist_name}</b><span>On air ${untilText(ov)}</span></div>
      <${Button} small icon="x" onClick=${stop}>Back to schedule</${Button}></div>` : null}
    <div class="form" style=${ov ? "margin-top:14px" : ""}>
      <div class="seg wide"><button class=${mode === "playlist" ? "on" : ""} onClick=${() => setMode("playlist")}><${Icon} name="playlist" size=${14}/>A playlist</button>
        <button class=${mode === "link" ? "on" : ""} onClick=${() => setMode("link")}><${Icon} name="youtube" size=${14}/>YouTube link</button></div>
      ${mode === "playlist" ? html`<${Field} label="Playlist"><${Select} value=${pid} onChange=${setPid} options=${items.map((p) => [p.id, p.name])}/></${Field}>`
        : html`<${Field} label="YouTube or stream link" hint="Video, live stream or playlist link"><input class="input" placeholder="https://youtu.be/…" value=${url} onInput=${(e) => setUrl(e.target.value)}/></${Field}>
          <${Toggle} checked=${sound} label="Play with sound" onChange=${setSound}/>`}
      <div class=${compact ? "form" : "form cols2"} style="align-items:end">
        <${Field} label="For how long"><${Select} value=${mins} onChange=${setMins} options=${DURATIONS}/></${Field}>
        <${Button} kind="primary" icon="broadcast" onClick=${go}>Put on air</${Button}>
      </div>
    </div>
  </${Card}>`;
}
