import { html, useState, useEffect, useApi, GET, POST, PUT, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select, Field, Input,
  Toggle, Modal, Empty, Tabs, toast, confirmDialog, playbackBadge, useBus } from "../lib.js";

const ORIENT = [["normal", "Landscape"], ["90", "Portrait (rotated left)"], ["270", "Portrait (rotated right)"], ["180", "Landscape (flipped)"]];

export function Displays({ route }) {
  const [tab, setTab] = useState(route.query.get("tab") || "screens");
  const disp = useApi("/api/displays");
  useBus("displays", () => disp.reload());
  return html`
    <${PageHead} title="Displays" subtitle="Physical monitors detected from the operating system, and the signage screens that run on them.">
      <${Button} icon="refresh" onClick=${async () => { await disp.setData(await GET("/api/displays?refresh=1")); toast("Displays re-detected"); }}>Re-detect displays</${Button}>
    </${PageHead}>
    <${Tabs} value=${tab} onChange=${setTab} tabs=${[["screens", "Signage screens", "display"], ["physical", "Physical displays", "layers"]]}/>
    ${!disp.data ? html`<${Spinner}/>` : tab === "screens" ? html`<${Screens} disp=${disp.data}/>` : html`<${Physical} disp=${disp.data} reload=${disp.reload} setData=${disp.setData}/>`}`;
}

// ============================================================ physical
function LayoutMap({ disp, sel, onSel }) {
  const mons = disp.monitors.filter((m) => m.logical);
  if (!mons.length) return html`<div class="layout-map"/>`;
  const maxX = Math.max(...mons.map((m) => m.logical.x + m.logical.width)), maxY = Math.max(...mons.map((m) => m.logical.y + m.logical.height));
  const sx = 88 / Math.max(maxX, 1), sy = 80 / Math.max(maxY, 1);
  const s = Math.min(sx, sy * (8 / 21) * (21 / 8));
  const signage = new Set(disp.screens.filter((x) => x.resolved?.ok).map((x) => x.resolved.connector));
  const groups = {};
  for (const m of mons) (groups[`${m.logical.x},${m.logical.y}`] ||= []).push(m);
  return html`<div class="layout-map">${Object.values(groups).map((g, gi) => {
    const m = g[0], l = m.logical, mirror = g.length > 1;
    const w = (l.width / maxX) * 80, h = (l.height / maxY) * 76;
    return html`<div class="mon ${mirror ? "mirror" : ""} ${g.some((x) => x.connector === sel) ? "sel" : ""} ${g.some((x) => signage.has(x.connector)) ? "signage" : ""}"
      style=${`left:${6 + (l.x / maxX) * 88}%;top:${12 + (l.y / maxY) * 76}%;width:${Math.min(w, 88)}%;height:${Math.min(h, 76)}%`}
      onClick=${() => onSel(m.connector)}>
      ${g.map((x) => html`<b>${x.connector}</b><span>${x.display_name}</span>`)}
      <span>${l.width}×${l.height}${mirror ? " · mirrored" : ""}</span>${l.primary ? html`<span class="pri">★ Primary</span>` : null}</div>`;
  })}</div>`;
}

function Physical({ disp, reload, setData }) {
  const [sel, setSel] = useState(disp.monitors[0]?.connector);
  const [cfg, setCfg] = useState(null);
  const [persistent, setPersistent] = useState(false);
  const init = () => setCfg({
    layout: disp.mirrored ? "mirror" : "extend",
    monitors: disp.monitors.map((m) => ({ connector: m.connector, enabled: m.enabled, mode: m.current_mode?.id || m.modes.find((x) => x.preferred)?.id,
      scale: m.logical?.scale || 1, transform: m.logical?.transform || "normal", primary: !!m.primary })),
  });
  useEffect(init, [disp]);
  if (!cfg) return null;
  const ro = disp.backend !== "mutter";
  const setMon = (c, patch) => setCfg({ ...cfg, monitors: cfg.monitors.map((m) => m.connector === c ? { ...m, ...patch }
    : patch.primary ? { ...m, primary: false } : m) });
  const apply = async () => {
    const ok = await confirmDialog({ title: "Apply display configuration?", confirm: "Apply now",
      message: `Screens may flicker for a moment. The layout is saved as the KPCC display profile and re-applied automatically after reboot or reconnection.${persistent ? " You chose to also persist it in GNOME: someone must confirm the dialog on the PC within 20 seconds or it reverts." : ""}` });
    if (!ok) return;
    const st = await POST("/api/displays/apply", { ...cfg, persistent, auto_apply: true });
    toast("Display configuration applied");
    setData({ ...disp, ...st });
    reload();
  };
  const changed = JSON.stringify(cfg) !== JSON.stringify({ layout: disp.mirrored ? "mirror" : "extend", monitors: disp.monitors.map((m) => ({ connector: m.connector, enabled: m.enabled,
    mode: m.current_mode?.id || m.modes.find((x) => x.preferred)?.id, scale: m.logical?.scale || 1, transform: m.logical?.transform || "normal", primary: !!m.primary })) });
  return html`<div class="stack">
    ${disp.mirrored ? html`<div class="callout warn"><${Icon} name="alert"/><div><b>Displays are mirrored.</b> Every mirrored screen shows the same picture, so signage would also cover the desk monitor.
      Choose <b>Extended</b> below and apply to give the signage its own display.</div></div>` : null}
    ${disp.errors?.length && disp.backend !== "mutter" ? html`<div class="callout info"><${Icon} name="info"/><div>Detection fallback in use (${disp.backend}). ${disp.note || ""} <span class="tiny mono">${disp.errors.join(" · ")}</span></div></div>` : null}
    <${Card} title="Layout" subtitle=${`Detected via ${disp.backend === "mutter" ? "GNOME Mutter (D-Bus) — real connectors and EDID" : disp.backend}`}
      actions=${html`${disp.profile ? html`<${Badge} kind="accent">KPCC profile saved</${Badge}>` : null}`}>
      <${LayoutMap} disp=${disp} sel=${sel} onSel=${setSel}/>
    </${Card}>
    <div class="grid g2">${disp.monitors.map((m) => {
      const c = cfg.monitors.find((x) => x.connector === m.connector);
      const mode = m.modes.find((x) => x.id === c.mode);
      const sizes = [...new Set(m.modes.filter((x) => !x.interlaced).map((x) => `${x.width}x${x.height}`))];
      const rates = m.modes.filter((x) => `${x.width}x${x.height}` === (mode ? `${mode.width}x${mode.height}` : "") && !x.interlaced);
      return html`<div class="disp-card ${sel === m.connector ? "sel" : ""}" onClick=${() => setSel(m.connector)}>
        <div class="row between"><h4><${Icon} name="display"/>${m.display_name}</h4>
          <div class="row">${m.primary ? html`<${Badge} kind="accent">Primary</${Badge}>` : html`<${Badge}>Secondary</${Badge}>`}
            ${m.enabled ? html`<${Badge} kind="ok" dot>On</${Badge}>` : html`<${Badge} kind="neutral">Off</${Badge}>`}</div></div>
        <dl class="kv small"><dt>Connector</dt><dd class="mono">${m.connector}</dd><dt>Manufacturer / model</dt><dd>${m.vendor || "—"} · ${m.product || "—"}</dd>
          <dt>Serial</dt><dd class="mono">${m.serial || "—"}</dd><dt>Current mode</dt><dd>${m.current_mode ? `${m.current_mode.width}×${m.current_mode.height} @ ${m.current_mode.refresh} Hz` : "Disabled"}</dd>
          <dt>Position · scale</dt><dd>${m.logical ? `${m.logical.x},${m.logical.y} · ${m.logical.scale}×` : "—"}</dd>
          <dt>Max resolution</dt><dd>${(() => { const b = [...m.modes].sort((a, z) => z.width * z.height - a.width * a.height)[0]; return b ? `${b.width}×${b.height}` : "—"; })()}</dd></dl>
        ${ro ? null : html`<div class="form cols2">
          <${Field} label="Resolution"><${Select} value=${mode ? `${mode.width}x${mode.height}` : ""} options=${sizes}
            onChange=${(v) => { const best = m.modes.filter((x) => `${x.width}x${x.height}` === v && !x.interlaced).sort((a, z) => z.refresh - a.refresh)[0]; setMon(m.connector, { mode: best.id }); }}/></${Field}>
          <${Field} label="Refresh rate"><${Select} value=${c.mode} options=${rates.map((x) => [x.id, `${x.refresh.toFixed(2)} Hz`])} onChange=${(v) => setMon(m.connector, { mode: v })}/></${Field}>
          <${Field} label="Orientation"><${Select} value=${c.transform} options=${ORIENT} onChange=${(v) => setMon(m.connector, { transform: v })}/></${Field}>
          <${Field} label="Scale" hint=${c.scale !== 1 ? "Use 100% on signage outputs for pixel-exact 4K" : ""}><${Select} value=${c.scale} options=${(mode?.scales || [1]).map((x) => [x, `${Math.round(x * 100)}%`])}
            onChange=${(v) => setMon(m.connector, { scale: Number(v) })}/></${Field}>
          <div class="full row" style="gap:20px"><${Toggle} checked=${c.enabled} label="Enabled" onChange=${(v) => setMon(m.connector, { enabled: v })}/>
            <${Toggle} checked=${c.primary} label="Primary display" onChange=${(v) => v && setMon(m.connector, { primary: true })}/></div></div>`}
        ${mode && mode.width >= 3840 && mode.refresh > 31 && m.connector.startsWith("HDMI") ? html`<div class="callout warn small"><${Icon} name="alert"/>
          <div>HD Graphics 530's HDMI port is HDMI 1.4: 4K is limited to 30 Hz. Use DisplayPort for 4K60.</div></div>` : null}
      </div>`; })}</div>
    ${ro ? html`<div class="callout info"><${Icon} name="info"/><div>Display settings can only be changed from KPCC under a GNOME (Mutter) session. Current backend: ${disp.backend}.</div></div>` : html`
    <${Card} title="Apply configuration">
      <div class="row wrap" style="gap:20px">
        <${Field} label="Arrangement"><div class="seg"><button class=${cfg.layout === "extend" ? "on" : ""} onClick=${() => setCfg({ ...cfg, layout: "extend" })}>Extended (recommended)</button>
          <button class=${cfg.layout === "mirror" ? "on" : ""} onClick=${() => setCfg({ ...cfg, layout: "mirror" })}>Mirrored</button></div></${Field}>
        <${Toggle} checked=${persistent} label="Also persist in GNOME settings (needs confirmation at the PC)" onChange=${setPersistent}/>
        <div class="spacer"/>
        <${Button} onClick=${init} disabled=${!changed}>Reset</${Button}>
        <${Button} kind="primary" icon="check" onClick=${apply}>Apply configuration</${Button}>
      </div>
      ${disp.profile ? html`<p class="small muted" style="margin:12px 0 0">A KPCC display profile is saved and re-applied at startup and when displays reconnect.
        <a href="#" onClick=${async (e) => { e.preventDefault(); await DEL("/api/displays/profile"); toast("Display profile removed"); reload(); }}>Remove profile</a></p>` : null}
    </${Card}>`}
  </div>`;
}

// ============================================================= screens
function Screens({ disp }) {
  const { data, reload } = useApi("/api/screens");
  const playlists = useApi("/api/playlists");
  const boards = useApi("/api/clocks");
  const [edit, setEdit] = useState(null);
  useBus("player", (p) => data && reload(), [data]);
  if (!data || !playlists.data || !boards.data) return html`<${Spinner}/>`;
  const add = async () => { const s = await POST("/api/screens", { name: `Screen ${data.items.length + 1}`, settings: { autostart: false } }); await reload(); setEdit(s.id); };
  return html`<div class="stack">
    ${data.items.map((x) => { const st = x.status || {}; const [pk, pl] = playbackBadge(st.playback); const t = x.target || {};
      return html`<${Card} key=${x.screen.id} title=${x.screen.name} subtitle=${`Screen ${x.screen.id} · ${x.playlist?.name || "no playlist"}`}
        actions=${html`<${Badge} kind=${pk} dot>${pl}</${Badge}>${!x.screen.enabled ? html`<${Badge}>Disabled</${Badge}>` : null}`}>
        <div class="grid g3">
          <dl class="kv small"><dt>Target display</dt><dd>${x.screen.target?.connector ? `${x.screen.target.connector} (${[x.screen.target.vendor, x.screen.target.product].filter(Boolean).join(" ")})` : "Primary display"}</dd>
            <dt>Resolved to</dt><dd>${t.ok ? `${t.connector} · ${t.width}×${t.height}` : html`<span class="danger-t">${t.reason}</span>`}</dd>
            <dt>Fallback</dt><dd>${{ primary: "Primary display", any: "Any other display", none: "Wait for display" }[x.screen.settings.fallback]}</dd></dl>
          <dl class="kv small"><dt>Theme</dt><dd>${x.screen.settings.theme}</dd><dt>Window</dt><dd>${x.screen.settings.window_mode}</dd>
            <dt>Auto-start</dt><dd>${x.screen.settings.autostart ? "Yes" : "No"}</dd></dl>
          <div class="row wrap" style="align-content:flex-start;justify-content:flex-end">
            <${Button} small icon="play" onClick=${async () => { await POST(`/api/screens/${x.screen.id}/player/start`); toast("Player started"); reload(); }}>Start</${Button}>
            <${Button} small icon="stop" onClick=${async () => { await POST(`/api/screens/${x.screen.id}/player/stop`); toast("Player stopped"); reload(); }}>Stop</${Button}>
            <${Button} small icon="restart" onClick=${async () => { await POST(`/api/screens/${x.screen.id}/player/restart`); toast("Player restarting"); }}>Restart</${Button}>
            <${Button} small icon="target" onClick=${async () => { await POST(`/api/screens/${x.screen.id}/player/identify`); toast("Look at the TV: the screen number is shown"); }}>Identify</${Button}>
            <${Button} small kind="primary" icon="settings" onClick=${() => setEdit(x.screen.id)}>Configure</${Button}>
          </div></div>
        ${t.used_fallback ? html`<div class="callout warn" style="margin-top:12px"><${Icon} name="alert"/><div>${t.reason}</div></div>` : null}
        ${t.mirrored ? html`<div class="callout warn" style="margin-top:12px"><${Icon} name="alert"/><div>Target output is mirrored — signage will also appear on the mirrored display. Switch to Extended under Physical displays.</div></div>` : null}
      </${Card}>`; })}
    <div><${Button} icon="plus" onClick=${add}>Add another signage screen</${Button}></div>
    ${edit ? html`<${ScreenEditor} id=${edit} disp=${disp} playlists=${playlists.data.items} boards=${boards.data.items} onClose=${(ch) => { setEdit(null); if (ch) reload(); }}/>` : null}
  </div>`;
}

function ScreenEditor({ id, disp, playlists, boards, onClose }) {
  const [s, setS] = useState(null);
  const [tab, setTab] = useState("display");
  useEffect(() => { GET(`/api/screens/${id}`).then((r) => setS(r.screen)); }, [id]);
  if (!s) return html`<${Modal} title="Screen" onClose=${() => onClose(false)}><${Spinner}/></${Modal}>`;
  const st = s.settings;
  const set = (patch) => setS({ ...s, ...patch });
  const setSt = (patch) => setS({ ...s, settings: { ...st, ...patch } });
  const sub = (k, patch) => setSt({ [k]: { ...st[k], ...patch } });
  const save = async () => { await PUT(`/api/screens/${id}`, { name: s.name, enabled: s.enabled, target: s.target, default_playlist_id: s.default_playlist_id, settings: st }); toast("Screen settings saved"); onClose(true); };
  const del = async () => { if (!(await confirmDialog({ title: "Delete screen?", danger: true, confirm: "Delete", message: `“${s.name}” and its player will be removed.` }))) return;
    await DEL(`/api/screens/${id}`); toast("Screen deleted"); onClose(true); };
  const monOpts = [["", "Primary display (automatic)"], ...disp.monitors.map((m) => [m.connector, `${m.connector} — ${m.display_name}${m.current_mode ? ` (${m.current_mode.width}×${m.current_mode.height})` : " (off)"}`])];
  const pickMon = (c) => { const m = disp.monitors.find((x) => x.connector === c); set({ target: m ? { connector: m.connector, vendor: m.vendor, product: m.product, serial: m.serial } : {} }); };
  return html`<${Modal} title=${`Configure · ${s.name}`} xl onClose=${() => onClose(false)} footer=${html`
    <${Button} kind="danger" icon="trash" onClick=${del}>Delete screen</${Button}><div class="spacer"/>
    <${Button} onClick=${() => onClose(false)}>Cancel</${Button}><${Button} kind="primary" onClick=${save}>Save settings</${Button}>`}>
    <${Tabs} value=${tab} onChange=${setTab} tabs=${[["display", "Display & startup", "display"], ["content", "Content & look", "playlist"], ["playback", "Playback", "play"], ["reliability", "Idle & recovery", "shield"]]}/>
    ${tab === "display" ? html`<div class="form cols2">
      <${Field} label="Screen name"><${Input} value=${s.name} onInput=${(v) => set({ name: v })}/></${Field}>
      <${Field} label="Status"><${Toggle} checked=${s.enabled} label="Screen enabled" onChange=${(v) => set({ enabled: v })}/></${Field}>
      <${Field} label="Target physical display" hint="Matched by EDID identity first, so moving the cable to another port still works"><${Select} value=${s.target?.connector || ""} options=${monOpts} onChange=${pickMon}/></${Field}>
      <${Field} label="If the display is unavailable"><${Select} value=${st.fallback} onChange=${(v) => setSt({ fallback: v })}
        options=${[["primary", "Fall back to the primary display"], ["any", "Use any other connected display"], ["none", "Wait until it is reconnected"]]}/></${Field}>
      <${Field} label="Window mode"><${Select} value=${st.window_mode} onChange=${(v) => setSt({ window_mode: v })}
        options=${[["kiosk", "Kiosk — true fullscreen, no browser UI (recommended)"], ["fullscreen", "Fullscreen app window"], ["window", "Window (testing only)"]]}/></${Field}>
      <${Field} label="Startup"><div class="stack" style="gap:10px"><${Toggle} checked=${st.autostart} label="Start this player automatically after boot" onChange=${(v) => setSt({ autostart: v })}/>
        <${Toggle} checked=${st.hide_cursor} label="Hide mouse cursor" onChange=${(v) => setSt({ hide_cursor: v })}/></div></${Field}>
      <div class="full callout info small"><${Icon} name="info"/><div>Resolution, refresh rate, orientation and scaling are properties of the physical display — set them under <b>Physical displays</b>. Changing the target display relaunches the player on the new output.</div></div>
    </div>` : null}
    ${tab === "content" ? html`<div class="form cols2">
      <${Field} label="Default playlist" hint="Used when no schedule applies"><${Select} value=${s.default_playlist_id || ""} onChange=${(v) => set({ default_playlist_id: v ? Number(v) : null })}
        options=${[["", "Global default playlist"], ...playlists.map((p) => [p.id, p.name])]}/></${Field}>
      <${Field} label="Theme"><${Select} value=${st.theme} onChange=${(v) => setSt({ theme: v })}
        options=${[["corporate-dark", "Corporate dark"], ["premium-light", "Premium light"], ["minimal-black", "Minimal black"], ["modern-gradient", "Modern gradient"], ["elegant-clock", "Elegant"]]}/></${Field}>
      <${Field} label="Screen background"><${Select} value=${st.background.type} onChange=${(v) => sub("background", { type: v })} options=${[["theme", "Theme background"], ["color", "Solid colour"]]}/></${Field}>
      ${st.background.type === "color" ? html`<${Field} label="Background colour"><input class="input" type="color" value=${st.background.color} onInput=${(e) => sub("background", { color: e.target.value })}/></${Field}>` : html`<div/>`}
      <${Field} label="Brand name"><${Input} value=${st.brand.name} onInput=${(v) => sub("brand", { name: v })}/></${Field}>
      <${Field} label="Tagline"><${Input} value=${st.brand.tagline} onInput=${(v) => sub("brand", { tagline: v })}/></${Field}>
      <${Field} label="Default transition"><${Select} value=${st.transition} onChange=${(v) => setSt({ transition: v })}
        options=${[["fade", "Fade"], ["crossfade", "Crossfade"], ["slide-left", "Slide left"], ["slide-up", "Slide up"], ["zoom", "Zoom"], ["blur", "Blur"], ["none", "Cut"]]}/></${Field}>
      <${Field} label=${`Transition time · ${st.transition_ms} ms`}><input type="range" min="0" max="3000" step="100" value=${st.transition_ms} onInput=${(e) => setSt({ transition_ms: Number(e.target.value) })}/></${Field}>
    </div>` : null}
    ${tab === "playback" ? html`<div class="form cols3">
      <${Field} label="Image duration"><div class="input-group"><${Input} type="number" min="1" value=${st.image_duration} onInput=${(v) => setSt({ image_duration: v })}/><span class="addon">sec</span></div></${Field}>
      <${Field} label="Clock screen duration"><div class="input-group"><${Input} type="number" min="1" value=${st.clock_duration} onInput=${(v) => setSt({ clock_duration: v })}/><span class="addon">sec</span></div></${Field}>
      <${Field} label="Layout screen duration"><div class="input-group"><${Input} type="number" min="1" value=${st.layout_duration} onInput=${(v) => setSt({ layout_duration: v })}/><span class="addon">sec</span></div></${Field}>
      <${Field} label="Image fit"><${Select} value=${st.fit} onChange=${(v) => setSt({ fit: v })} options=${[["contain", "Contain (no crop)"], ["cover", "Cover (fill)"], ["stretch", "Stretch"]]}/></${Field}>
      <${Field} label="Behind contained images"><${Select} value=${st.backdrop} onChange=${(v) => setSt({ backdrop: v })} options=${[["blur", "Blurred copy"], ["theme", "Theme"], ["black", "Black"]]}/></${Field}>
      <div/>
      <${Field} label="Video sound"><${Toggle} checked=${!st.video.muted} label="Play video audio" onChange=${(v) => sub("video", { muted: !v })}/></${Field}>
      <${Field} label=${`Volume · ${Math.round(st.video.volume * 100)}%`}><input type="range" min="0" max="1" step="0.05" value=${st.video.volume} onInput=${(e) => sub("video", { volume: Number(e.target.value) })}/></${Field}>
      <${Field} label="Maximum video length" hint="0 = always play to the end"><div class="input-group"><${Input} type="number" min="0" value=${st.video.max_seconds} onInput=${(v) => sub("video", { max_seconds: v || 0 })}/><span class="addon">sec</span></div></${Field}>
    </div>` : null}
    ${tab === "reliability" ? html`<div class="form cols2">
      <${Field} label="When nothing can play"><${Select} value=${st.idle.mode} onChange=${(v) => sub("idle", { mode: v })}
        options=${[["clock", "Show a world clock"], ["logo", "Show brand name / message"], ["black", "Black screen"]]}/></${Field}>
      ${st.idle.mode === "clock" ? html`<${Field} label="Idle clock board"><${Select} value=${st.idle.clock_board_id || ""} onChange=${(v) => sub("idle", { clock_board_id: v ? Number(v) : null })}
        options=${[["", "First board"], ...boards.map((b) => [b.id, b.name])]}/></${Field}>` : html`<${Field} label="Idle message"><${Input} value=${st.idle.message} onInput=${(v) => sub("idle", { message: v })}/></${Field}>`}
      <${Field} label="Watchdog timeout" hint="Restart the player if it stops reporting for this long"><div class="input-group"><${Input} type="number" min="30" value=${st.restart.watchdog_seconds}
        onInput=${(v) => sub("restart", { watchdog_seconds: v })}/><span class="addon">sec</span></div></${Field}>
      <${Field} label="Reopen after the window is closed" hint="If someone closes the signage (e.g. Alt+F4) or the browser crashes, it reopens after this delay">
        <div class="input-group"><${Input} type="number" min="1" max="600" value=${st.restart.reopen_seconds ?? 10}
        onInput=${(v) => sub("restart", { reopen_seconds: v })}/><span class="addon">sec</span></div></${Field}>
      <${Field} label="Daily page refresh" hint="Fresh start at a quiet time (applied between items); empty = off"><input class="input" type="time" value=${st.restart.daily_reload}
        onInput=${(e) => sub("restart", { daily_reload: e.target.value })}/></${Field}>
      <${Field} label="Daily browser restart" hint="Full Chromium restart; empty = off"><input class="input" type="time" value=${st.restart.browser_restart}
        onInput=${(e) => sub("restart", { browser_restart: e.target.value })}/></${Field}>
    </div>` : null}
  </${Modal}>`;
}
