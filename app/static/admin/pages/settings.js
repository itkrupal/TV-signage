import { html, useState, useEffect, useApi, GET, POST, PUT, DEL, Icon, Button, Card, Badge, PageHead, Spinner, Select, Field, Input,
  Toggle, Modal, Empty, Tabs, toast, confirmDialog, bytes, dateTime, Meter } from "../lib.js";

export function Settings({ route }) {
  const [tab, setTab] = useState(route.rest[0] || "general");
  const { data, reload, setData } = useApi("/api/settings");
  if (!data) return html`<${Spinner}/>`;
  return html`
    <${PageHead} title="Settings" subtitle="All settings are stored locally on this PC and survive restarts."/>
    <${Tabs} value=${tab} onChange=${(t) => { setTab(t); history.replaceState(null, "", `#/settings/${t}`); }} tabs=${[["general", "General", "settings"], ["audio", "Audio", "music"],
      ["storage", "Storage", "hdd"], ["security", "Network & security", "shield"], ["backups", "Backups", "archive"], ["about", "About", "info"]]}/>
    ${tab === "general" ? html`<${General} data=${data} setData=${setData}/>` : null}
    ${tab === "audio" ? html`<${Audio}/>` : null}
    ${tab === "storage" ? html`<${Storage}/>` : null}
    ${tab === "security" ? html`<${Security} data=${data} setData=${setData}/>` : null}
    ${tab === "backups" ? html`<${Backups} data=${data}/>` : null}
    ${tab === "about" ? html`<${About} data=${data}/>` : null}`;
}

function Audio() {
  const { data, reload, setData } = useApi("/api/audio");
  const scr = useApi("/api/screens/1");
  const [vol, setVol] = useState(null);
  useEffect(() => { if (data && vol == null) setVol(data.volume); }, [data]);
  if (!data || !scr.data) return html`<${Spinner}/>`;
  const screen = scr.data.screen;
  const sound = screen.settings.video.muted === false;
  const setMode = async (mode, profile) => { setData(await PUT("/api/audio", { mode, profile })); toast("Sound output updated"); };
  const setSound = async (on) => {
    await PUT("/api/screens/1", { settings: { ...screen.settings, video: { ...screen.settings.video, muted: !on } } });
    scr.reload(); toast(on ? "Videos now play with sound (from the next item)" : "Videos now play muted");
  };
  const test = async () => { await POST("/api/audio/test"); toast("Playing a test chime on the current output"); };
  const saveVol = async (v) => { setData(await PUT("/api/audio", { mode: data.mode, profile: data.profile, volume: v })); };
  const hdmi = data.outputs.filter((o) => o.hdmi || o.profile.includes("analog"));
  const active = data.outputs.find((o) => o.active);
  return html`<div class="grid g2">
    <${Card} title="Sound on the TV" subtitle="What plays with sound">
      <div class="form">
        <${Toggle} checked=${sound} label="Play video sound (videos and YouTube slides)" onChange=${setSound}/>
        <p class="small muted" style="margin:0">Each playlist item can still override this (item → Sound). Background music is set per playlist, in its Music tab.</p>
        <${Field} label=${`TV output volume · ${vol == null ? "—" : Math.round(vol * 100) + "%"}`} hint="The system volume of the signage PC; the TV's own volume still applies">
          <input type="range" min="0" max="1" step="0.05" value=${vol ?? 0.8} onInput=${(e) => setVol(Number(e.target.value))} onChange=${(e) => saveVol(Number(e.target.value))}/></${Field}>
        <div class="row"><${Button} icon="play" onClick=${test}>Play test sound</${Button}><span class="small muted">Plays a short chime on ${active ? active.description : "the current output"}</span></div>
      </div>
    </${Card}>
    <${Card} title="Sound output" subtitle="Which connector the sound is sent to">
      ${!data.available ? html`<div class="callout warn"><${Icon} name="alert"/><div>No audio outputs found (PipeWire not reachable).</div></div>` : html`
      <div class="stack" style="gap:8px">
        <label class="opt ${data.mode === "follow" ? "on" : ""}"><input type="radio" checked=${data.mode === "follow"} onChange=${() => setMode("follow")}/>
          <div><b>Follow the signage display (recommended)</b><span>Sound goes to the HDMI port of the screen the player is on${data.follow_connector ? ` — now ${data.follow_connector}` : ""}. Re-applied automatically after reboots and when the TV is switched off and on.</span></div></label>
        ${hdmi.map((o) => html`<label class="opt ${data.mode === "manual" && data.profile === o.profile ? "on" : ""} ${o.available ? "" : "dim"}">
          <input type="radio" disabled=${!o.available} checked=${data.mode === "manual" && data.profile === o.profile} onChange=${() => setMode("manual", o.profile)}/>
          <div><b>${o.description}${o.active ? html` <${Badge} kind="ok" dot>Active</${Badge}>` : null}</b>
            <span>${o.connectors.length ? `Connector ${o.connectors.join(", ")}` : o.hdmi ? "No display detected on this port" : "Headphone / line out of the PC"}${o.monitor ? ` · reports “${o.monitor}”` : ""}</span></div></label>`)}
      </div>`}
      ${data.last_error ? html`<div class="callout danger" style="margin-top:10px"><${Icon} name="alert"/><div>${data.last_error}</div></div>` : null}
    </${Card}>
  </div>`;
}

function General({ data, setData }) {
  const [f, setF] = useState({ system_name: data.system_name, session_tweaks: data.session_tweaks, browser: data.config.browser,
    relogin_seconds: data.config.relogin_seconds ?? 10,
    hw_video_flags: data.config.hw_video_flags, browser_extra_flags: (data.config.browser_extra_flags || []).join(" "), log_level: data.config.log_level });
  const save = async () => {
    const r = await PUT("/api/settings", { system_name: f.system_name, session_tweaks: f.session_tweaks,
      config: { browser: f.browser, hw_video_flags: f.hw_video_flags, browser_extra_flags: f.browser_extra_flags, log_level: f.log_level,
        relogin_seconds: Number(f.relogin_seconds) || 10 } });
    setData(r); toast("Settings saved — browser changes apply at the next player restart");
  };
  return html`<div class="grid g2">
    <${Card} title="System"><div class="form">
      <${Field} label="System name" hint="Shown in the admin header and browser tab"><${Input} value=${f.system_name} onInput=${(v) => setF({ ...f, system_name: v })}/></${Field}>
      <${Field} label="Log level"><${Select} value=${f.log_level} onChange=${(v) => setF({ ...f, log_level: v })} options=${["DEBUG", "INFO", "WARNING", "ERROR"]}/></${Field}>
      <${Toggle} checked=${f.session_tweaks} label="Keep the desktop awake (disable screen blanking, lock and notifications)" onChange=${(v) => setF({ ...f, session_tweaks: v })}/>
      <${Field} label="Sign back in after a sign-out" hint=${data.login_guard === "active" ? "If someone signs out of the desktop, the signage PC signs back in after this delay and the TV resumes."
          : "Not active on this PC: run  sudo bash scripts/kiosk-login-guard.sh  once to enable it."}>
        <div class="row"><div class="input-group" style="max-width:180px"><${Input} type="number" min="5" max="600" value=${f.relogin_seconds}
          onInput=${(v) => setF({ ...f, relogin_seconds: v })}/><span class="addon">sec</span></div>
          ${data.login_guard === "active" ? html`<${Badge} kind="ok" dot>Active</${Badge}>` : html`<${Badge} kind="warn" dot>Not installed</${Badge}>`}</div></${Field}>
    </div></${Card}>
    <${Card} title="Player browser"><div class="form">
      <${Field} label="Browser" hint=${`Detected: ${data.browser || "none — install with: sudo snap install chromium"}`}>
        <${Select} value=${f.browser} onChange=${(v) => setF({ ...f, browser: v })} options=${[["auto", "Automatic (Chrome, then Chromium)"], ["chromium", "Chromium"], ["google-chrome-stable", "Google Chrome"]]}/></${Field}>
      <${Toggle} checked=${f.hw_video_flags} label="Enable VA-API hardware video decoding flags" onChange=${(v) => setF({ ...f, hw_video_flags: v })}/>
      <${Field} label="Extra Chromium flags" hint="Advanced: space-separated, each starting with --"><${Input} value=${f.browser_extra_flags} onInput=${(v) => setF({ ...f, browser_extra_flags: v })}/></${Field}>
    </div></${Card}>
    <div class="full"><${Button} kind="primary" onClick=${save}>Save settings</${Button}></div>
  </div>`;
}

function Storage() {
  const { data, setData } = useApi("/api/storage");
  const [root, setRoot] = useState("");
  const [migrate, setMigrate] = useState(true);
  useEffect(() => { if (data) setRoot(data.media_root); }, [data]);
  if (!data) return html`<${Spinner}/>`;
  const save = async () => {
    if (!(await confirmDialog({ title: "Change media folder?", confirm: "Change folder", message: migrate
      ? `Existing files will be moved to ${root}. Large libraries can take a while.` : `Existing files stay where they are and will show as missing until you move them yourself.` }))) return;
    const r = await PUT("/api/storage", { media_root: root, migrate });
    setData(r); toast(`Media folder changed${r.moved ? ` — ${r.moved} files moved` : ""}`);
  };
  const pct = data.disk_total ? (data.disk_used / data.disk_total) * 100 : 0;
  return html`<div class="grid g2">
    <${Card} title="Media folder" subtitle="Large files live on disk, never in the database"><div class="form">
      <${Field} label="Location" hint="Absolute path. Sub-folders images/, videos/, banners/ and backgrounds/ are created automatically.">
        <${Input} value=${root} onInput=${setRoot} spellcheck="false"/></${Field}>
      <${Toggle} checked=${migrate} label="Move existing media to the new location" onChange=${setMigrate}/>
      <div class="row">${data.exists && data.writable ? html`<${Badge} kind="ok">Folder OK and writable</${Badge}>` : html`<${Badge} kind="danger">Folder missing or not writable</${Badge}>`}
        <div class="spacer"/><${Button} kind="primary" disabled=${root === data.media_root} onClick=${save}>Apply</${Button}></div>
    </div></${Card}>
    <${Card} title="Disk usage">
      <div class="row between"><b>${bytes(data.disk_used)} used</b><span class="muted">${bytes(data.disk_free)} free of ${bytes(data.disk_total)}</span></div>
      <${Meter} value=${pct}/>
      <table class="table" style="margin-top:14px"><tbody>
        ${Object.entries(data.categories).map(([k, v]) => html`<tr><td style="text-transform:capitalize">${k}</td><td class="num">${v.count} files</td><td class="num">${bytes(v.bytes)}</td></tr>`)}
        <tr><td>Thumbnails (cache)</td><td/><td class="num">${bytes(data.thumbnails_bytes)}</td></tr>
        <tr><td><b>Total media</b></td><td class="num"><b>${data.media_count}</b></td><td class="num"><b>${bytes(data.media_bytes)}</b></td></tr>
      </tbody></table>
      ${data.missing ? html`<div class="callout warn" style="margin-top:12px"><${Icon} name="alert"/><div>${data.missing} file(s) are registered but missing on disk. They are skipped during playback.</div></div>` : null}
    </${Card}>
  </div>`;
}

function Security({ data, setData }) {
  const c = data.config;
  const [f, setF] = useState({ bind_host: c.bind_host, port: c.port, allowed_networks: (c.allowed_networks || []).join("\n"), session_hours: c.session_hours,
    max_upload_mb: c.max_upload_mb, cookie_secure: c.cookie_secure });
  const [restart, setRestart] = useState(false);
  const [token, setToken] = useState(false);
  const save = async () => {
    const r = await PUT("/api/settings", { config: { ...f, port: Number(f.port), allowed_networks: f.allowed_networks.split(/\s+/).filter(Boolean) } });
    setData(r); toast("Saved"); if (r.restart_needed) setRestart(true);
  };
  const restartBackend = async () => {
    await POST("/api/system/restart-backend");
    toast("Backend restarting… the page reconnects automatically", "warn", 8000);
    setTimeout(() => location.reload(), 6000);
  };
  const regen = async () => {
    if (!(await confirmDialog({ title: "Regenerate player token?", confirm: "Regenerate", message: "Players on this PC are relaunched automatically with the new token." }))) return;
    await POST("/api/settings/regenerate-token"); toast("Player token regenerated");
  };
  const lan = location.hostname;
  return html`<div class="grid g2">
    <${Card} title="Network access" subtitle="Who can reach the admin panel"><div class="form">
      <${Field} label="Listen address" hint="0.0.0.0 = all LAN interfaces · 127.0.0.1 = this PC only"><${Input} value=${f.bind_host} onInput=${(v) => setF({ ...f, bind_host: v })}/></${Field}>
      <${Field} label="Port"><${Input} type="number" value=${f.port} onInput=${(v) => setF({ ...f, port: v })}/></${Field}>
      <${Field} label="Allowed client networks" hint="One CIDR per line. Requests from anywhere else are refused, even if the port is forwarded.">
        <textarea class="input mono" rows="6" value=${f.allowed_networks} onInput=${(e) => setF({ ...f, allowed_networks: e.target.value })}/></${Field}>
      ${restart ? html`<div class="callout warn"><${Icon} name="alert"/><div>Address or port changes apply after a backend restart (playback is not interrupted).
        <div style="margin-top:8px"><${Button} small onClick=${restartBackend}>Restart backend now</${Button}></div></div></div>` : null}
    </div></${Card}>
    <${Card} title="Sessions & uploads"><div class="form">
      <${Field} label="Session length"><div class="input-group"><${Input} type="number" min="1" value=${f.session_hours} onInput=${(v) => setF({ ...f, session_hours: v })}/><span class="addon">hours</span></div></${Field}>
      <${Field} label="Maximum upload size"><div class="input-group"><${Input} type="number" min="1" value=${f.max_upload_mb} onInput=${(v) => setF({ ...f, max_upload_mb: v })}/><span class="addon">MB</span></div></${Field}>
      <${Toggle} checked=${f.cookie_secure} label="Secure cookies (only when served over HTTPS by a reverse proxy)" onChange=${(v) => setF({ ...f, cookie_secure: v })}/>
      <hr class="sep"/>
      <${Field} label="Player access token" hint="Lets a player on another machine fetch content. Local players do not need it.">
        <div class="row"><input class="input mono" readonly value=${token ? data.player_token : "•".repeat(24)}/>
          <${Button} small onClick=${() => setToken(!token)}>${token ? "Hide" : "Show"}</${Button}><${Button} small onClick=${regen}>Regenerate</${Button}></div></${Field}>
    </div></${Card}>
    <div class="callout info full"><${Icon} name="shield"/><div>Passwords are stored as salted scrypt hashes. All changes require a signed-in administrator, and media access is restricted to the media folder.
      Admin address on your network: <b class="mono">http://${lan}:${c.port}/admin/</b></div></div>
    <div class="full"><${Button} kind="primary" onClick=${save}>Save network & security settings</${Button}></div>
  </div>`;
}

function Backups({ data }) {
  const { data: b, reload } = useApi("/api/backups");
  const [cfg, setCfg] = useState(data.backup);
  if (!b) return html`<${Spinner}/>`;
  const create = async () => { const r = await POST("/api/backups"); toast(`Backup created: ${r.name}`); reload(); };
  const restore = async (n) => {
    if (!(await confirmDialog({ title: "Restore this backup?", danger: true, confirm: "Restore", message: `Playlists, clocks, screens, schedules and settings will be replaced with the contents of ${n}. A safety backup of the current state is made first. Media files are not affected.` }))) return;
    await POST(`/api/backups/${n}/restore`, { restore_config: false }); toast("Backup restored"); reload();
  };
  const del = async (n) => { if (!(await confirmDialog({ title: "Delete backup?", danger: true, confirm: "Delete", message: n }))) return; await DEL(`/api/backups/${n}`); reload(); };
  const saveCfg = async () => { await PUT("/api/settings", { backup: cfg }); toast("Backup schedule saved"); };
  return html`<div class="grid g-main">
    <${Card} title="Backups" subtitle=${b.dir} pad=${false} actions=${html`<${Button} small kind="primary" icon="archive" onClick=${create}>Back up now</${Button}>`}>
      ${b.items.length ? html`<div class="table-wrap"><table class="table"><thead><tr><th>Backup</th><th>Created</th><th class="num">Size</th><th>Contents</th><th/></tr></thead><tbody>
        ${b.items.map((x) => html`<tr><td class="mono small">${x.name}</td><td class="small">${dateTime(x.created)}</td><td class="num">${bytes(x.size)}</td>
          <td class="small muted">${x.meta?.counts ? `${x.meta.counts.playlists} playlists · ${x.meta.counts.media} media` : "—"}</td>
          <td><div class="row" style="justify-content:flex-end;gap:2px"><a class="icon-btn" title="Download" href=${`/api/backups/${x.name}/download`}><${Icon} name="download" size=${16}/></a>
            <button class="icon-btn" title="Restore" onClick=${() => restore(x.name)}><${Icon} name="restart" size=${16}/></button>
            <button class="icon-btn danger" title="Delete" onClick=${() => del(x.name)}><${Icon} name="trash" size=${16}/></button></div></td></tr>`)}
      </tbody></table></div>` : html`<${Empty} icon="archive" title="No backups yet"/>`}
    </${Card}>
    <${Card} title="Automatic backups"><div class="form">
      <${Toggle} checked=${cfg.enabled} label="Back up the database daily" onChange=${(v) => setCfg({ ...cfg, enabled: v })}/>
      <${Field} label="Time"><input class="input" type="time" value=${cfg.time} onInput=${(e) => setCfg({ ...cfg, time: e.target.value })}/></${Field}>
      <${Field} label="Keep"><div class="input-group"><${Input} type="number" min="1" max="365" value=${cfg.keep} onInput=${(v) => setCfg({ ...cfg, keep: v })}/><span class="addon">daily backups</span></div></${Field}>
      <${Button} kind="primary" onClick=${saveCfg}>Save</${Button}>
      <p class="small muted" style="margin:0">Backups contain the database, configuration and playlist exports — not media files. Copy the media folder separately (e.g. to USB) for a full backup.</p>
    </div></${Card}>
  </div>`;
}

function About({ data }) {
  return html`<${Card} title="KPCC Signage" subtitle=${`Version ${data.version}`}>
    <dl class="kv" style="max-width:760px">
      ${Object.entries(data.paths).map(([k, v]) => html`<dt style="text-transform:capitalize">${k.replace("_", " ")}</dt><dd class="mono small">${v}</dd>`)}
      <dt>Player control</dt><dd>${data.player_mode === "systemd" ? "systemd user services" : "Managed process (development mode)"}</dd>
      <dt>Player browser</dt><dd class="mono small">${data.browser || "not found"}</dd>
    </dl>
    <p class="small muted" style="margin:16px 0 0">Command line: <code>kpcc-signage check</code> (self-test) · <code>kpcc-signage reset-password</code> · <code>kpcc-signage backup create</code></p>
  </${Card}>`;
}
