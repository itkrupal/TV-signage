import { html, useState, useEffect, useBus, useApi, GET, Icon, Button, Card, Badge, PageHead, Spinner, Sparkline, Meter, bytes, dur, dateTime, ago } from "../lib.js";

export function Diagnostics() {
  const { data, setData } = useApi("/api/diagnostics");
  const [hw, setHw] = useState(null);
  const [hwBusy, setHwBusy] = useState(false);
  useBus("metrics", (m) => setData((d) => d && { ...d, system: { ...d.system, latest: m, history: [...d.system.history.slice(-179), m.point] } }));
  useBus("player", (p) => setData((d) => d && { ...d, players: d.players.map((x) => x.screen.id === p.screen_id ? { ...x, ...p } : x) }));
  const runHw = async () => { setHwBusy(true); try { setHw(await GET("/api/diagnostics/hwvideo")); } finally { setHwBusy(false); } };
  useEffect(() => { runHw(); }, []);
  if (!data) return html`<${Spinner}/>`;
  const s = data.system, m = s.latest || {}, h = s.history || [];
  return html`
    <${PageHead} title="Diagnostics" subtitle="Performance, playback health and hardware video decoding — verified rather than assumed."/>
    <div class="grid g4" style="margin-bottom:18px">
      <div class="card stat"><div class="k"><${Icon} name="cpu" size=${15}/>CPU</div><div class="v">${Math.round(m.cpu || 0)}%</div><${Sparkline} points=${h.map((p) => p.cpu)}/></div>
      <div class="card stat"><div class="k"><${Icon} name="layers" size=${15}/>Memory</div><div class="v">${Math.round(m.mem?.percent || 0)}%<small>${bytes(m.mem?.used)}</small></div><${Sparkline} points=${h.map((p) => p.mem)} color="var(--accent-2)"/></div>
      <div class="card stat"><div class="k"><${Icon} name="display" size=${15}/>Player browser</div><div class="v">${bytes(h.at(-1)?.player_rss)}<small>${(h.at(-1)?.player_cpu || 0).toFixed(1)}% CPU</small></div>
        <${Sparkline} points=${h.map((p) => (p.player_rss || 0) / 1048576)} max=${Math.max(1024, ...h.map((p) => (p.player_rss || 0) / 1048576))} color="#10a36b"/></div>
      <div class="card stat"><div class="k"><${Icon} name="zap" size=${15}/>CPU temperature</div><div class="v">${m.temp ?? "—"}<small>°C</small></div><${Sparkline} points=${h.map((p) => p.temp)} max=${100} color="#d98a00"/></div>
    </div>
    <div class="grid g2">
      <div class="stack">
        <${Card} title="Hardware video decoding (VA-API)" actions=${html`<${Button} small icon="refresh" busy=${hwBusy} onClick=${runHw}>Run check</${Button}>`}>
          ${!hw ? html`<${Spinner}/>` : html`<div class="stack" style="gap:12px">
            <dl class="kv small"><dt>GPU</dt><dd>${hw.gpu}</dd><dt>Render node</dt><dd>${hw.render_node ? (hw.render_access ? "/dev/dri/renderD128 · accessible" : "present · NO ACCESS") : "missing"}</dd>
              <dt>VA-API driver</dt><dd>${(hw.driver || "").replace(/\s*\(\s*\)\s*$/, "") || (hw.vainfo_installed ? "not loaded" : "vainfo not installed")}</dd>
              <dt>Driver files</dt><dd class="mono tiny">${hw.drivers_present.join(", ") || "none"}</dd></dl>
            ${Object.keys(hw.decode || {}).length ? html`<table class="table"><thead><tr><th>Codec (driver level)</th><th>Hardware decode</th></tr></thead><tbody>
              ${Object.entries(hw.decode).map(([k, v]) => html`<tr><td>${k}</td><td>${v ? html`<${Badge} kind="ok">Supported</${Badge}>` : html`<${Badge} kind="neutral">No</${Badge}>`}</td></tr>`)}</tbody></table>` : null}
            ${hw.recommendations.map((r) => html`<div class="callout warn small"><${Icon} name="alert"/><div class="mono">${r}</div></div>`)}
            ${hw.raw ? html`<details><summary class="small muted" style="cursor:pointer">Raw vainfo output</summary><pre class="raw">${hw.raw}</pre></details>` : null}
          </div>`}
        </${Card}>
        <${Card} title="How to confirm the browser really uses the GPU">
          <ol class="small" style="margin:0;padding-left:18px;line-height:1.8">
            <li>Driver level: the table above must show <b>H.264 supported</b>.</li>
            <li>Browser level: “Decoder capabilities reported by the player” below — <b>power efficient = yes</b> means Chromium selected a hardware decoder.</li>
            <li>Playback level: while a 4K video plays, player CPU should stay well below 50% and dropped frames near 0.</li>
            <li>Ground truth on the PC: <code>sudo intel_gpu_top</code> shows load on the <b>Video</b> engine; <code>chrome://media-internals</code> shows <code>VaapiVideoDecoder</code>.</li>
          </ol></${Card}>
      </div>
      <div class="stack">
        ${data.players.map((p) => { const hb = p.heartbeat || {}; const caps = hb.capabilities || {};
          return html`<${Card} key=${p.screen.id} title=${`Player · ${p.screen.name}`} subtitle=${p.service?.mode === "systemd" ? `systemd unit · PID ${p.service?.pid || "—"}` : "managed process"}>
            <dl class="kv small">
              <dt>Service state</dt><dd>${p.service?.state || "—"}${p.service?.systemd_restarts ? ` · ${p.service.systemd_restarts} automatic restarts` : ""}</dd>
              <dt>Player uptime</dt><dd>${hb.uptime ? dur(hb.uptime) : "—"}</dd>
              <dt>JS heap</dt><dd>${hb.memory ? `${bytes(hb.memory.used)} / ${bytes(hb.memory.limit)}` : "—"}</dd>
              <dt>Viewport / screen</dt><dd>${hb.viewport ? `${hb.viewport.w}×${hb.viewport.h} · screen ${hb.screen?.w}×${hb.screen?.h}` : "—"}</dd>
              <dt>Browser time zone</dt><dd>${hb.timezone || "—"}</dd>
              <dt>Errors since start</dt><dd>${hb.errors ?? "—"}${hb.last_error ? ` · last: ${hb.last_error.message}` : ""}</dd>
              <dt>User agent</dt><dd class="tiny" title=${hb.user_agent}>${hb.user_agent || "—"}</dd>
            </dl>
            ${Object.keys(caps).length ? html`<h4 style="margin:16px 0 8px;font-size:13px">Decoder capabilities reported by the player</h4>
              <table class="table"><thead><tr><th>Format</th><th>Supported</th><th>Smooth</th><th>Power efficient (HW)</th></tr></thead><tbody>
              ${Object.entries(caps).map(([k, v]) => html`<tr><td>${k}</td><td>${yn(v.supported)}</td><td>${yn(v.smooth)}</td><td>${yn(v.powerEfficient)}</td></tr>`)}</tbody></table>`
              : html`<p class="small muted">Capabilities appear once the TV player has connected.</p>`}
            ${hb.video_stats?.length ? html`<h4 style="margin:16px 0 8px;font-size:13px">Recent video playback</h4>
              <table class="table"><thead><tr><th>Video</th><th>Resolution</th><th class="num">Frames</th><th class="num">Dropped</th></tr></thead><tbody>
              ${hb.video_stats.map((v) => html`<tr><td class="small">${v.title}</td><td class="small">${v.width}×${v.height}</td><td class="num">${v.decoded}</td>
                <td class="num ${v.dropped / Math.max(1, v.decoded) > 0.02 ? "danger-t" : ""}">${v.dropped} (${((v.dropped / Math.max(1, v.decoded)) * 100).toFixed(1)}%)</td></tr>`)}</tbody></table>` : null}
            ${p.restarts?.length ? html`<h4 style="margin:16px 0 8px;font-size:13px">Restarts</h4>${p.restarts.slice(-5).reverse().map((r) => html`<div class="small">${dateTime(r.ts)} — ${r.reason}</div>`)}` : null}
          </${Card}>`; })}
        <${Card} title="Host">
          <dl class="kv small"><dt>Hostname</dt><dd>${s.host}</dd><dt>OS</dt><dd>${s.os}</dd><dt>Kernel</dt><dd>${s.kernel}</dd><dt>CPU</dt><dd>${s.cpu_model} (${s.cpu_count} threads)</dd>
            <dt>System uptime</dt><dd>${dur(s.uptime)}</dd><dt>Backend uptime</dt><dd>${dur(s.app_uptime)} · ${bytes(m.backend_rss)} RSS</dd>
            <dt>Browser</dt><dd class="tiny">${data.browser.version || data.browser.path || "not installed"}</dd>
            <dt>GPU frequency</dt><dd>${m.gpu?.freq_mhz ? `${m.gpu.freq_mhz} / ${m.gpu.max_mhz} MHz` : "—"}</dd></dl>
          ${data.launch ? html`<details style="margin-top:12px"><summary class="small muted" style="cursor:pointer">Player launch command</summary>
            <pre class="raw">${[data.launch.browser, ...data.launch.args].join(" \\\n  ")}</pre></details>` : null}
        </${Card}>
      </div>
    </div>`;
}

const yn = (v) => v == null ? html`<span class="faint">—</span>` : v ? html`<${Badge} kind="ok">Yes</${Badge}>` : html`<${Badge}>No</${Badge}>`;
