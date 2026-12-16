// KPCC Signage admin — shell, router, authentication and live event stream.
import { html, render, useState, useEffect, useBus, bus, GET, POST, Icon, Button, Field, Input, Toasts, ConfirmHost,
  Modal, toast, Spinner, playbackBadge } from "./lib.js";
import { Overview } from "./pages/overview.js";
import { LivePreview } from "./pages/preview.js";
import { Displays } from "./pages/displays.js";
import { MediaLibrary } from "./pages/media.js";
import { Playlists } from "./pages/playlists.js";
import { WorldClocks } from "./pages/clocks.js";
import { Scheduling } from "./pages/schedule.js";
import { Music } from "./pages/music.js";
import { Capture } from "./pages/capture.js";
import { Settings } from "./pages/settings.js";
import { Logs } from "./pages/logs.js";
import { Diagnostics } from "./pages/diagnostics.js";

const ROUTES = [
  ["overview", "Overview", "overview", Overview],
  ["preview", "Live Preview", "preview", LivePreview],
  ["displays", "Displays", "display", Displays],
  ["media", "Media Library", "media", MediaLibrary],
  ["playlists", "Playlists", "playlist", Playlists],
  ["clocks", "World Clocks", "clock", WorldClocks],
  ["music", "Music", "music", Music],
  ["capture", "Capture input", "hdmi", Capture],
  ["schedule", "Schedule", "calendar", Scheduling],
  ["settings", "Settings", "settings", Settings],
  ["logs", "System Logs", "logs", Logs],
  ["diagnostics", "Diagnostics", "pulse", Diagnostics],
];

function parseHash() {
  const [path, query] = (location.hash.replace(/^#\/?/, "") || "overview").split("?");
  const [page, ...rest] = path.split("/");
  return { page: page || "overview", rest, query: new URLSearchParams(query || "") };
}

export function navigate(to) { location.hash = `#/${to}`; }
window.kpccNavigate = navigate;

// ------------------------------------------------------- update detection
// After KPCC is updated, a page that was already open keeps running the old code. Notice and offer a reload.
let loadedAssets = null;
function checkAssets(v) {
  if (!v) return;
  if (loadedAssets == null) { loadedAssets = v; return; }
  if (v !== loadedAssets) bus.emit("updated", v);
}
setInterval(() => GET("/api/health", { quiet: true }).then((h) => checkAssets(h.assets)).catch(() => {}), 120000);

function UpdateBar() {
  const [show, setShow] = useState(false);
  useBus("updated", () => setShow(true));
  if (!show) return null;
  return html`<div class="update-bar"><${Icon} name="refresh" size=${16}/><span><b>KPCC was updated.</b> Reload to use the latest version.</span>
    <${Button} small kind="primary" onClick=${() => location.reload()}>Reload now</${Button}></div>`;
}

// ---------------------------------------------------------- live events
function startEvents() {
  let es, retry = 1000, closed = false;
  const open = () => {
    es = new EventSource("/api/admin/events");
    es.addEventListener("hello", (e) => { retry = 1000; bus.emit("sse", true); checkAssets(JSON.parse(e.data).assets); });
    for (const ev of ["player", "metrics", "log", "manifest", "displays", "net"]) {
      es.addEventListener(ev, (e) => bus.emit(ev, JSON.parse(e.data)));
    }
    es.onerror = () => {
      bus.emit("sse", false);
      es.close();
      if (!closed) setTimeout(open, (retry = Math.min(retry * 2, 15000)));
    };
  };
  open();
  return () => { closed = true; es?.close(); };
}

// --------------------------------------------------------------- login
function Login({ onDone, systemName }) {
  const [u, setU] = useState("admin");
  const [p, setP] = useState("");
  const [remember, setRemember] = useState(false);
  const [err, setErr] = useState("");
  const [busy, setBusy] = useState(false);
  const submit = async (e) => {
    e.preventDefault();
    setBusy(true); setErr("");
    try { const r = await POST("/api/auth/login", { username: u, password: p, remember }, { quiet: true }); onDone(r.user); }
    catch (ex) { setErr(ex.message); }
    finally { setBusy(false); }
  };
  return html`<div class="login"><form class="login-card" onSubmit=${submit}>
    <div class="brand"><div class="brand-mark"><${Icon} name="display"/></div><div><b>${systemName || "KPCC Signage"}</b><span>Signage management</span></div></div>
    <h2>Sign in</h2><p class="sub">Administrator access for this signage system.</p>
    <div class="form">
      <${Field} label="Username"><input class="input" autocomplete="username" value=${u} onInput=${(e) => setU(e.target.value)} autofocus/></${Field}>
      <${Field} label="Password" error=${err}><input class="input" type="password" autocomplete="current-password" value=${p} onInput=${(e) => setP(e.target.value)}/></${Field}>
      <label class="row small muted"><input type="checkbox" checked=${remember} onChange=${(e) => setRemember(e.target.checked)}/> Keep me signed in for 30 days</label>
      <${Button} kind="primary" type="submit" busy=${busy} cls="full">Sign in</${Button}>
    </div>
    <div class="login-foot">The initial password is in <code>config/initial-admin-password.txt</code> on the signage PC.</div>
  </form></div>`;
}

export function ChangePassword({ forced, onClose }) {
  const [cur, setCur] = useState(""), [n1, setN1] = useState(""), [n2, setN2] = useState("");
  const [err, setErr] = useState("");
  const save = async () => {
    if (n1.length < 8) return setErr("Use at least 8 characters");
    if (n1 !== n2) return setErr("The new passwords do not match");
    try { await POST("/api/auth/password", { current: cur, new: n1 }, { quiet: true }); toast("Password changed"); onClose(true); }
    catch (e) { setErr(e.message); }
  };
  return html`<${Modal} title=${forced ? "Set your administrator password" : "Change password"} onClose=${() => !forced && onClose(false)}
    footer=${html`${!forced ? html`<${Button} onClick=${() => onClose(false)}>Cancel</${Button}>` : null}<${Button} kind="primary" onClick=${save}>Save password</${Button}>`}>
    ${forced ? html`<div class="callout info" style="margin-bottom:16px"><${Icon} name="shield"/><div>This system is still using the generated initial password. Choose your own before making changes.</div></div>` : null}
    <div class="form">
      <${Field} label="Current password"><input class="input" type="password" value=${cur} onInput=${(e) => setCur(e.target.value)} autocomplete="current-password"/></${Field}>
      <${Field} label="New password" hint="At least 8 characters"><input class="input" type="password" value=${n1} onInput=${(e) => setN1(e.target.value)} autocomplete="new-password"/></${Field}>
      <${Field} label="Repeat new password" error=${err}><input class="input" type="password" value=${n2} onInput=${(e) => setN2(e.target.value)} autocomplete="new-password"/></${Field}>
    </div></${Modal}>`;
}

// ---------------------------------------------------------------- shell
function LivePill() {
  const [st, setSt] = useState(null);
  const [online, setOnline] = useState(true);
  useEffect(() => { GET("/api/screens/1/status", { quiet: true }).then(setSt).catch(() => {}); }, []);
  useBus("player", (p) => { if (p.screen_id === 1) setSt((s) => ({ ...(s || {}), ...p })); });
  useBus("sse", setOnline);
  const [kind, label] = online ? playbackBadge(st?.playback) : ["danger", "Server offline"];
  const cls = { ok: "ok", warn: "warn", danger: "danger" }[kind] || "";
  const title = st?.heartbeat?.item?.title;
  return html`<a class="live-pill" href="#/preview" style="color:inherit"><i class="pulse ${cls}"/><div><b>${label}</b><span>${title || "Reception TV"}</span></div></a>`;
}

function Shell({ user, onLogout, systemName }) {
  const [route, setRoute] = useState(parseHash());
  const [menu, setMenu] = useState(false); // mobile "More" sheet
  const [pw, setPw] = useState(user.must_change);
  useEffect(() => {
    const f = () => { setRoute(parseHash()); setMenu(false); window.scrollTo(0, 0); };
    addEventListener("hashchange", f);
    return () => removeEventListener("hashchange", f);
  }, []);
  useEffect(() => startEvents(), []);
  useBus("must-change", () => setPw(true));
  const cur = ROUTES.find((r) => r[0] === route.page) || ROUTES[0];
  const Page = cur[3];
  useEffect(() => { document.title = `${cur[1]} · ${systemName || "KPCC Signage"}`; }, [cur[1]]);
  const logout = async () => { await POST("/api/auth/logout", {}, { quiet: true }).catch(() => {}); onLogout(); };
  const nav = (r) => html`<a href="#/${r[0]}" class=${cur[0] === r[0] ? "on" : ""} title=${r[1]}><${Icon} name=${r[2]}/><span>${r[1]}</span></a>`;
  const BOTTOM = ["overview", "preview", "playlists", "media"];
  const inMore = !BOTTOM.includes(cur[0]);
  return html`<div class="app">
    <aside class="side">
      <div class="brand"><div class="brand-mark"><${Icon} name="display"/></div><div><b>${systemName || "KPCC Signage"}</b><span>Local signage control</span></div></div>
      <nav class="nav">
        ${ROUTES.slice(0, 2).map(nav)}
        <div class="nav-label">Content</div>${ROUTES.slice(3, 8).map(nav)}
        <div class="nav-label">System</div>${[ROUTES[2], ...ROUTES.slice(8)].map(nav)}
      </nav>
      <div class="side-foot"><${LivePill}/>
        <div class="user-row"><div class="avatar">${user.username.slice(0, 2).toUpperCase()}</div>
          <div class="who"><b>${user.username}</b><span>Administrator</span></div>
          <button class="icon-btn" title="Change password" onClick=${() => setPw(true)}><${Icon} name="key" size=${16}/></button>
          <button class="icon-btn" title="Sign out" onClick=${logout}><${Icon} name="logout" size=${16}/></button></div></div>
    </aside>
    <main class="main">
      <div class="topbar"><div class="brand-mark sm"><${Icon} name="display"/></div><b>${cur[1]}</b><div class="spacer"/><${LivePill}/></div>
      <div class="content" key=${route.page}><${Page} route=${route} user=${user}/></div>
    </main>
    <nav class="bottom-nav">
      ${ROUTES.filter((r) => BOTTOM.includes(r[0])).map((r) => html`<a href="#/${r[0]}" class=${cur[0] === r[0] ? "on" : ""}><${Icon} name=${r[2]} size=${21}/><span>${r[0] === "preview" ? "Preview" : r[0] === "media" ? "Media" : r[1]}</span></a>`)}
      <button class=${inMore || menu ? "on" : ""} onClick=${() => setMenu(!menu)}><${Icon} name="more" size=${21}/><span>More</span></button>
    </nav>
    ${menu ? html`<div class="sheet-back" onClick=${() => setMenu(false)}><div class="sheet" onClick=${(e) => e.stopPropagation()}>
      <div class="sheet-grip"/>
      <div class="sheet-grid">${ROUTES.filter((r) => !BOTTOM.includes(r[0])).map((r) => html`<a href="#/${r[0]}" class=${cur[0] === r[0] ? "on" : ""}>
        <span class="si"><${Icon} name=${r[2]} size=${20}/></span><span>${r[1]}</span></a>`)}</div>
      <div class="sheet-user"><div class="avatar">${user.username.slice(0, 2).toUpperCase()}</div><div class="who"><b>${user.username}</b><span>Administrator</span></div>
        <${Button} small icon="key" onClick=${() => { setMenu(false); setPw(true); }}>Password</${Button}><${Button} small icon="logout" onClick=${logout}>Sign out</${Button}></div>
    </div></div>` : null}
    ${pw ? html`<${ChangePassword} forced=${user.must_change} onClose=${(ok) => { setPw(false); if (ok) user.must_change = false; }}/>` : null}
  </div>`;
}

function Root() {
  const [me, setMe] = useState(undefined);
  const [name, setName] = useState("KPCC Signage");
  const load = () => GET("/api/auth/me", { quiet: true }).then((r) => { setMe(r.user); setName(r.system_name); }).catch(() => setMe(null));
  useEffect(() => { load(); }, []);
  useBus("unauthorized", () => setMe(null));
  if (me === undefined) return html`<${Spinner}/>`;
  return html`${me ? html`<${Shell} user=${me} systemName=${name} onLogout=${() => setMe(null)}/>` : html`<${Login} systemName=${name} onDone=${(u) => setMe(u)}/>`}
    <${Toasts}/><${ConfirmHost}/><${UpdateBar}/>`;
}

render(html`<${Root}/>`, document.getElementById("root"));
