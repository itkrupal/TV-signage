// KPCC Signage — QR codes, generated locally with the bundled open-source qrcode-generator (MIT).
// Used by the screen-design overlay, the "Scan me" slide and the admin previews.

import qrcode from "/static/vendor/qrcode-generator.mjs";

qrcode.stringToBytes = qrcode.stringToBytesFuncs["UTF-8"]; // names, ₹, Gujarati… must survive

const vEsc = (s) => String(s ?? "").replace(/\\/g, "\\\\").replace(/\n/g, "\\n").replace(/([,;])/g, "\\$1");
const wEsc = (s) => String(s ?? "").replace(/([\\;,:"])/g, "\\$1");

export const QR_KINDS = ["link", "text", "contact", "wifi", "whatsapp"];

// What the phone receives when the code is scanned.
export function qrPayload(q) {
  q = q || {};
  switch (q.kind) {
    case "text": return String(q.text || "");
    case "contact": {
      const lines = ["BEGIN:VCARD", "VERSION:3.0", `FN:${vEsc(q.name)}`];
      if (q.org) lines.push(`ORG:${vEsc(q.org)}`);
      if (q.phone) lines.push(`TEL;TYPE=WORK,VOICE:${vEsc(q.phone)}`);
      if (q.email) lines.push(`EMAIL;TYPE=WORK:${vEsc(q.email)}`);
      if (q.website) lines.push(`URL:${vEsc(q.website)}`);
      if (q.address) lines.push(`ADR;TYPE=WORK:;;${vEsc(q.address)};;;;`);
      lines.push("END:VCARD");
      return lines.join("\n");
    }
    case "wifi":
      return `WIFI:T:${q.security === "nopass" ? "nopass" : q.security || "WPA"};S:${wEsc(q.ssid)};${q.security === "nopass" ? "" : `P:${wEsc(q.password)};`}${q.hidden ? "H:true;" : ""};`;
    case "whatsapp": {
      const n = String(q.wa_phone || "").replace(/\D/g, "");
      return `https://wa.me/${n}${q.wa_message ? `?text=${encodeURIComponent(q.wa_message)}` : ""}`;
    }
    default: {
      const u = String(q.url || "").trim();
      return u && !/^[a-z][a-z0-9+.-]*:/i.test(u) ? `https://${u}` : u;
    }
  }
}

export function qrDefaultCaption(kind) {
  return { link: "Scan to visit", text: "Scan to read", contact: "Scan to save our contact", wifi: "Scan to join our Wi-Fi",
    whatsapp: "Chat with us on WhatsApp" }[kind] || "Scan me";
}

// SVG element (scales crisply to any size). Dark modules on a light square with the standard quiet zone,
// which every phone camera can read regardless of the card around it.
export function qrSvg(text, { dark = "#0b0d12", light = "#ffffff", quiet = 2, ecc = "M" } = {}) {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  let qr;
  try {
    qr = qrcode(0, ecc);
    qr.addData(text || " ");
    qr.make();
  } catch (e) {
    throw new Error("Too much information for one QR code — shorten the text");
  }
  const n = qr.getModuleCount(), size = n + quiet * 2;
  svg.setAttribute("viewBox", `0 0 ${size} ${size}`);
  svg.setAttribute("shape-rendering", "crispEdges");
  svg.setAttribute("role", "img");
  svg.setAttribute("aria-label", "QR code");
  const bg = document.createElementNS(ns, "rect");
  bg.setAttribute("width", size); bg.setAttribute("height", size); bg.setAttribute("fill", light);
  svg.appendChild(bg);
  let d = "";
  for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (qr.isDark(r, c)) d += `M${c + quiet} ${r + quiet}h1v1h-1z`;
  const path = document.createElementNS(ns, "path");
  path.setAttribute("d", d); path.setAttribute("fill", dark);
  svg.appendChild(path);
  return svg;
}
