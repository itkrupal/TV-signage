// Capture input: check a USB capture card (HDMI in) before using it in a playlist. Live picture and sound in the
// browser, signal check, and a short test on the TV.
import { needsCanvas, mountCaptureView } from "/static/shared/capturefx.js";
import { html, useState, useEffect, useRef, useApi, GET, POST, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select,
  Field, Toggle, Empty, toast } from "../lib.js";

export function Capture() {
  const devs = useApi("/api/capture/devices");
  const screens = useApi("/api/screens");
  const [node, setNode] = useState("");
  const [live, setLive] = useState(true);   // picture preview on/off
  const [listen, setListen] = useState(false);
  const [seq, setSeq] = useState(0);        // restarts the picture stream
  const [imgErr, setImgErr] = useState(false);
  const [sig, setSig] = useState(null);
  const [probing, setProbing] = useState(false);
  const [sid, setSid] = useState(1);
  const [minutes, setMinutes] = useState("5");
  const [tvSound, setTvSound] = useState(true);
  const [rotate, setRotate] = useState(0);
  const [crop, setCrop] = useState("none");
  const items = devs.data?.items || [];
  const dev = items.find((d) => d.node === node) || items[0];
  useEffect(() => { if (dev && dev.node !== node) setNode(dev.node); }, [devs.data]);
  useEffect(() => { setSig(null); setImgErr(false); setSeq((x) => x + 1); }, [node]);
  useEffect(() => () => { POST("/api/capture/stop", {}, { quiet: true }).catch(() => {}); }, []); // leaving the page frees the card
  useEffect(() => { const t = setInterval(() => devs.reload(), 8000); return () => clearInterval(t); }, []); // plug / unplug

  if (!devs.data || !screens.data) return html`<${Spinner}/>`;
  const head = html`<${PageHead} title="Capture input" subtitle="Check a USB capture card (HDMI in) before adding it to a playlist: live picture and sound, signal, and a test on the TV.">
    <${Button} icon="refresh" onClick=${() => devs.reload()}>Re-detect</${Button}></${PageHead}>`;
  if (!items.length) return html`${head}<div class="card"><${Empty} icon="hdmi" title="No capture card connected">
    Plug the USB capture card into the signage PC and connect your HDMI source (laptop, camera, console) to it. It appears here within a few seconds.</${Empty}></div>`;

  const tvBusy = dev.busy && dev.busy_by === "TV player";
  const src = `/api/capture/preview?node=${encodeURIComponent(dev.node)}&s=${seq}`;
  const probe = async () => {
    setProbing(true); setLive(false);
    try { setSig(await GET(`/api/capture/probe?node=${encodeURIComponent(dev.node)}`, { quiet: true })); }
    catch (e) { setSig({ error: e.message }); }
    setProbing(false); setImgErr(false); setSeq((x) => x + 1); setLive(true);
  };
  const show = async () => {
    setLive(false); setListen(false);
    await POST("/api/capture/show", { node: dev.node, screen_id: sid, minutes: Number(minutes), audio: tvSound, rotate, crop });
    toast(`On the TV for ${Number(minutes) >= 60 ? `${minutes / 60} h` : `${minutes} min`}. Stop it here or in Live Preview.`);
    setTimeout(() => devs.reload(), 4000);
  };
  const stopTv = async () => { await DEL(`/api/screens/${sid}/override`); toast("Back to the normal playlist"); setTimeout(() => { devs.reload(); setImgErr(false); setSeq((x) => x + 1); setLive(true); }, 4000); };

  return html`${head}
    ${items.length > 1 ? html`<div style="max-width:420px;margin-bottom:16px"><${Field} label="Capture device">
      <${Select} value=${dev.node} onChange=${setNode} options=${items.map((d) => [d.node, `${d.name}${d.busy ? ` (in use by ${d.busy_by})` : ""}`])}/></${Field}></div>` : null}
    <div class="grid g-main">
      <div class="stack">
        <${Card} title="Live picture" subtitle=${`${dev.name} · ${dev.node === "fake" ? "simulated" : dev.node}`}
          actions=${tvBusy ? html`<${Badge} kind="info" dot>On the TV now</${Badge}>` : html`<${Button} small icon=${live ? "stop" : "play"} onClick=${() => { setImgErr(false); setSeq((x) => x + 1); setLive(!live); }}>${live ? "Stop preview" : "Start preview"}</${Button}>`}>
          <div class="capture-view">
            ${tvBusy ? html`<div class="capture-msg"><${Icon} name="display" size=${28}/><b>The TV is showing this card</b><span>A capture card can only be used by one screen at a time. Watch it in Live Preview, or stop the test below.</span></div>`
              : !live ? html`<div class="capture-msg"><${Icon} name="hdmi" size=${28}/><b>${probing ? "Checking the signal…" : "Preview stopped"}</b></div>`
              : imgErr ? html`<div class="capture-msg"><${Icon} name="alert" size=${28}/><b>No picture from the card</b><span>The card may be in use or unplugged.</span>
                  <${Button} small onClick=${() => { setImgErr(false); setSeq((x) => x + 1); }}>Try again</${Button}></div>`
              : html`<${Picture} key=${seq} src=${src} rotate=${rotate} crop=${crop} onError=${() => setImgErr(true)}/>`}
          </div>
          <div class="row" style="margin-top:12px;gap:14px;flex-wrap:wrap;align-items:center">
            <div class="seg">${[0, 90, 180, 270].map((r) => html`<button class=${rotate === r ? "on" : ""} onClick=${() => setRotate(r)}>${r ? `↻ ${r}°` : "No rotation"}</button>`)}</div>
            <${Toggle} checked=${crop === "auto"} label="Trim black bars" onChange=${(v) => setCrop(v ? "auto" : "none")}/>
          </div>
          <div class="small muted" style="margin-top:6px">Rotation and trimming apply to this preview and to “Show on TV”. Set the same in the playlist's Capture input item.</div>
          <div class="row" style="margin-top:12px;gap:10px;flex-wrap:wrap">
            ${dev.audio ? html`<${Button} icon="volume" kind=${listen ? "primary" : "secondary"} onClick=${() => setListen(!listen)}>${listen ? "Stop listening" : "Listen to the sound"}</${Button}>`
              : html`<span class="small muted"><${Icon} name="volume" size=${14}/> This card has no sound input</span>`}
            ${listen ? html`<audio autoplay controls src=${`/api/capture/audio?node=${encodeURIComponent(dev.node)}`} style="height:34px"/>` : null}
          </div>
          ${listen ? html`<div class="small muted" style="margin-top:6px">Plays in this browser, a few seconds behind. The TV's speakers are not used.</div>` : null}
        </${Card}>
      </div>
      <div class="stack">
        <${Card} title="Signal" subtitle="What the card receives from the HDMI source"
          actions=${html`<${Button} small icon="pulse" busy=${probing} disabled=${tvBusy} onClick=${probe}>Check signal</${Button}>`}>
          ${!sig ? html`<div class="small muted">Press Check signal to read the resolution, frame rate, picture and sound level.</div>`
            : sig.error ? html`<div class="callout warn"><${Icon} name="alert"/><div>${sig.error}</div></div>`
            : html`<div class="kv">
              <span>Picture</span><b>${sig.picture ? html`<${Badge} kind="ok">Picture present</${Badge}>` : html`<${Badge} kind="warn">Black / no signal</${Badge}>`}</b>
              <span>Resolution</span><b>${sig.width ? `${sig.width} × ${sig.height}` : "—"}</b>
              <span>Frame rate</span><b>${sig.fps ? `${sig.fps} fps` : "—"}</b>
              <span>Format</span><b>${sig.codec || "—"}</b>
              <span>Sound</span><b>${!dev.audio ? "No sound input" : sig.sound_db == null ? "—" : sig.sound ? html`<${Badge} kind="ok">${sig.sound_db} dB</${Badge}>` : html`<${Badge}>Silent (${sig.sound_db} dB)</${Badge}>`}</b>
            </div>`}
        </${Card}>
        <${Card} title="Test on the TV" subtitle="Shows the card full screen for a few minutes, then the TV goes back to its playlist">
          <div class="form">
            ${screens.data.items.length > 1 ? html`<${Field} label="Screen"><${Select} value=${sid} onChange=${(v) => setSid(Number(v))} options=${screens.data.items.map((x) => [x.screen.id, x.screen.name])}/></${Field}>` : null}
            <${Field} label="For how long"><${Select} value=${minutes} onChange=${setMinutes} options=${[["1", "1 minute"], ["5", "5 minutes"], ["15", "15 minutes"], ["30", "30 minutes"], ["60", "1 hour"], ["120", "2 hours"], ["240", "4 hours"]]}/></${Field}>
            ${dev.audio ? html`<${Toggle} checked=${tvSound} label="With sound on the TV" onChange=${setTvSound}/>` : null}
            <div class="row" style="gap:8px">
              <${Button} kind="primary" icon="broadcast" onClick=${show}>Show on TV</${Button}>
              <${Button} icon="stop" onClick=${stopTv}>Stop test</${Button}>
            </div>
          </div>
        </${Card}>
        <div class="callout info"><${Icon} name="info"/><div>To use the card in the signage, add a <b>Capture input</b> item to a playlist (Playlists → Add content).
          Copy-protected sources (most set-top boxes and streaming sticks playing paid apps) send a blank picture to capture cards.</div></div>
      </div>
    </div>`;
}

// The MJPEG stream, drawn through the same rotate / trim code as the TV when either is on.
function Picture({ src, rotate, crop, onError }) {
  const box = useRef(null), img = useRef(null);
  const fx = needsCanvas({ rotate, crop });
  useEffect(() => {
    if (!fx || !box.current || !img.current) return;
    const v = mountCaptureView(box.current, img.current, { rotate, crop, fit: "contain" });
    return () => v.stop();
  }, [fx, rotate, crop]);
  return html`<div class="capture-pic" ref=${box}><img ref=${img} src=${src} alt="Live capture" onError=${onError} style=${fx ? "opacity:0" : ""}/></div>`;
}
