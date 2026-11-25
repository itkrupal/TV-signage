import { html, useState, useEffect, useBus, GET, Icon, Button, Card, Badge, PageHead, Spinner, Select, dateTime } from "../lib.js";

export function Logs() {
  const [f, setF] = useState({ level: "", source: "", q: "" });
  const [data, setData] = useState(null);
  const [live, setLive] = useState(true);
  const load = async (more) => {
    const qs = new URLSearchParams(Object.entries({ ...f, limit: 200, ...(more ? { before: data.items[data.items.length - 1].id } : {}) }).filter(([, v]) => v));
    const r = await GET(`/api/logs?${qs}`);
    setData((d) => more ? { ...r, items: [...d.items, ...r.items] } : r);
  };
  useEffect(() => { load(); }, [f.level, f.source]);
  useEffect(() => { const t = setTimeout(() => load(), 300); return () => clearTimeout(t); }, [f.q]);
  useBus("log", (e) => {
    if (!live) return;
    if (f.source && e.source !== f.source) return;
    if (f.level === "WARNING" && e.level === "INFO") return;
    if (f.level === "ERROR" && e.level !== "ERROR") return;
    setData((d) => d && { ...d, items: [e, ...d.items].slice(0, 1000) });
  }, [live, f]);
  const kind = { INFO: "info", WARNING: "warn", ERROR: "danger" };
  return html`
    <${PageHead} title="System Logs" subtitle="Events from the backend, players, watchdog and display manager. Retained for 30 days.">
      <a class="btn" href="/api/logs/file"><${Icon} name="download" size=${16}/>Download kpcc.log</a>
    </${PageHead}>
    <div class="toolbar">
      <div class="search"><${Icon} name="search" size=${16}/><input class="input" placeholder="Search messages" value=${f.q} onInput=${(e) => setF({ ...f, q: e.target.value })}/></div>
      <div style="width:160px"><${Select} value=${f.level} onChange=${(v) => setF({ ...f, level: v })} options=${[["", "All levels"], ["WARNING", "Warnings & errors"], ["ERROR", "Errors only"]]}/></div>
      <div style="width:180px"><${Select} value=${f.source} onChange=${(v) => setF({ ...f, source: v })} options=${[["", "All sources"], ...(data?.sources || [])]}/></div>
      <div class="spacer"/>
      <button class="btn ${live ? "" : "btn-ghost"}" onClick=${() => setLive(!live)}><i class="pulse ${live ? "ok" : ""}" style="margin-right:4px"/>${live ? "Live" : "Paused"}</button>
    </div>
    <${Card} pad=${false}>
      ${!data ? html`<${Spinner}/>` : html`<div class="table-wrap"><table class="table log-table"><thead><tr><th>Time</th><th>Level</th><th>Source</th><th>Message</th></tr></thead><tbody>
        ${data.items.map((e) => html`<tr key=${e.id}><td class="ts">${dateTime(e.ts)}</td><td><${Badge} kind=${kind[e.level]}>${e.level}</${Badge}></td>
          <td><span class="src">${e.source}</span></td><td class="msg">${e.message}${e.data ? html` <span class="faint mono tiny">${JSON.stringify(e.data)}</span>` : null}</td></tr>`)}
        ${!data.items.length ? html`<tr><td colspan="4" class="muted">No matching events.</td></tr>` : null}
      </tbody></table></div>
      ${data.items.length >= 200 ? html`<div class="card-body" style="text-align:center"><${Button} small onClick=${() => load(true)}>Load older</${Button}></div>` : null}`}
    </${Card}>`;
}
