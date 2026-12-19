// Tamil Radio relay (Cloudflare Worker).
//
// The radio streams are plain http on port 8002, which browsers won't play on an
// https page. This Worker passes them through over https:
//   https://<your-worker>.workers.dev/1   ->   http://radios.crabdance.com:8002/1
// Only the station channels below are relayed, so it can't be used as a general proxy.
// Needs the "allow_custom_ports" compatibility flag (see wrangler.toml / README).
//
// It also takes listeners' reports of the show actually on air (POST /report), and
// serves a password-protected page for reviewing them (/admin). That part needs a KV
// namespace bound as REPORTS and a secret ADMIN_KEY (see README).

const UPSTREAM = "http://radios.crabdance.com:8002/";
const CHANNELS = new Set(["1", "2", "3", "4", "5"]);

// ---- Frame alignment ---------------------------------------------------------
// The radio server starts every connection in the middle of an audio frame.
// Android's player skips the partial frame itself, but browsers (Chrome at least)
// reject a cross-origin stream that doesn't start cleanly. So drop the bytes before
// the first whole frame. Handles AAC (ADTS) and MP3, the two formats the stations use.

const MP3_KBPS = { v1: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
                   v2: [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160] };
const MP3_RATE = { 3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000] };

// Length of the frame starting at d[k]; 0 if there isn't one; -1 if more bytes are needed.
function frameLength(d, k) {
  if (k + 6 > d.length) return -1;
  if (d[k] !== 0xff) return 0;
  const b1 = d[k + 1], b2 = d[k + 2];
  if ((b1 & 0xf6) === 0xf0) {                                  // ADTS (AAC)
    if (((b2 >> 2) & 15) > 11) return 0;
    const len = ((d[k + 3] & 3) << 11) | (d[k + 4] << 3) | (d[k + 5] >> 5);
    return len >= 7 ? len : 0;
  }
  if ((b1 & 0xe0) === 0xe0 && ((b1 >> 1) & 3) === 1) {         // MP3 (MPEG audio layer III)
    const version = (b1 >> 3) & 3;                             // 3 = MPEG-1, 2 = MPEG-2, 0 = MPEG-2.5
    if (version === 1) return 0;
    const kbps = MP3_KBPS[version === 3 ? "v1" : "v2"][b2 >> 4];
    const rate = MP3_RATE[version][(b2 >> 2) & 3];
    if (!kbps || !rate) return 0;
    return Math.floor(((version === 3 ? 144 : 72) * kbps * 1000) / rate) + ((b2 >> 1) & 1);
  }
  return 0;
}

const FRAMES_TO_CONFIRM = 3;  // a sync word can occur by chance; three chained frames can't
const ALIGN_LIMIT = 64 * 1024; // give up looking after this much and pass the data on as is

// Offset of the first of FRAMES_TO_CONFIRM back-to-back frames, or -1 if not found (yet).
export function firstFrame(d) {
  for (let k = 0; k + 6 <= d.length; k++) {
    let at = k, n = 0;
    while (n < FRAMES_TO_CONFIRM) {
      const len = frameLength(d, at);
      if (len <= 0) break;
      at += len; n++;
    }
    if (n === FRAMES_TO_CONFIRM) return k;
  }
  return -1;
}

function alignToFrames(body) {
  let pending = new Uint8Array(0), aligned = false;
  return body.pipeThrough(new TransformStream({
    transform(chunk, out) {
      if (aligned) { out.enqueue(chunk); return; }
      const joined = new Uint8Array(pending.length + chunk.length);
      joined.set(pending); joined.set(chunk, pending.length);
      const start = firstFrame(joined);
      if (start >= 0 || joined.length >= ALIGN_LIMIT) {
        aligned = true;
        out.enqueue(joined.subarray(Math.max(start, 0)));
        pending = null;
      } else {
        pending = joined;
      }
    },
    flush(out) { if (!aligned && pending.length) out.enqueue(pending); },
  }));
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
    "Access-Control-Allow-Headers": "Range",
  };
}

export default {
  async fetch(request, env = {}) {
    const path = new URL(request.url).pathname;
    if (path === "/report" || path === "/admin" || path.startsWith("/admin/")) {
      return reports(request, env, path);
    }
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405, headers: corsHeaders() });
    }
    const channel = path.replace(/^\/+|\/+$/g, "");
    if (!CHANNELS.has(channel)) {
      return new Response("Not found", { status: 404, headers: corsHeaders() });
    }

    let upstream;
    try {
      upstream = await fetch(UPSTREAM + channel, {
        headers: { "User-Agent": "TamilRadioRelay/1.0", "Icy-MetaData": "0" },
      });
    } catch (e) {
      return new Response("Stream unavailable", { status: 502, headers: corsHeaders() });
    }
    if (!upstream.ok || !upstream.body) {
      return new Response("Stream unavailable", { status: 502, headers: corsHeaders() });
    }

    const headers = new Headers(corsHeaders());
    // The server says "audio/aacp"; browsers know "audio/aac".
    const type = (upstream.headers.get("Content-Type") || "audio/aac").replace("audio/aacp", "audio/aac");
    headers.set("Content-Type", type);
    headers.set("Cache-Control", "no-store");
    // After the first whole frame the audio passes straight through, so it uses
    // almost no CPU time.
    return new Response(request.method === "HEAD" ? null : alignToFrames(upstream.body), { status: 200, headers });
  },
};

// ---- Schedule reports ------------------------------------------------------------
// Listeners say what's really on air (kind "now"), correct a show in the Schedules
// tab ("edit": its name, RJ or times) or add a missing one ("add"). Times are minutes
// after midnight, India time, as in the app (an end past 1440 runs past midnight).
// The owner approves or rejects each report on
// /admin and updates the schedule in the app by hand. Reports are kept in KV:
//   report:<time>-<random>  -> JSON report (status "pending" or "approved")
//   rl:<address>:<hour>     -> reports sent from that address this hour (rate limit)
// No IP address is stored with a report.

const STATIONS = {
  "radio-mirchi": "Radio Mirchi 98.3",
  "suryan-fm": "Suryan 93.5 FM",
  "radio-city": "Radio City 91.1",
  "big-fm": "Big FM 92.7",
  "hello-fm": "Hello FM 106.4",
};
const LIMIT_PER_HOUR = 10;
const MAX_BODY = 2000;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status, headers: { ...corsHeaders(), "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

/** India-time weekday (1 = Mon ... 7 = Sun) and minute of day. */
function istNow(date = new Date()) {
  const t = new Date(date.getTime() + 330 * 60000);
  return { day: t.getUTCDay() === 0 ? 7 : t.getUTCDay(), minute: t.getUTCHours() * 60 + t.getUTCMinutes() };
}

/** A trimmed string of at most [max] characters ("" if absent), or null if invalid. */
function text(v, max, required = false) {
  if (v === undefined || v === null) return required ? null : "";
  if (typeof v !== "string") return null;
  const t = v.replace(/\s+/g, " ").trim();
  if (t.length > max || (required && t.length < 2)) return null;
  return t;
}

/** A slot {day: 1-7, start, end} with whole minutes, or null if invalid. */
function slotOf(v) {
  if (!v || typeof v !== "object") return null;
  const ok = (n, lo, hi) => Number.isInteger(n) && n >= lo && n <= hi;
  if (!ok(v.day, 1, 7) || !ok(v.start, 0, 1439) || !ok(v.end, 1, 2880) || v.end <= v.start || v.end - v.start > 1440) return null;
  return { day: v.day, start: v.start, end: v.end };
}

function sameText(a, b) {
  // Compares without returning early, so the key can't be guessed by timing.
  if (typeof a !== "string" || typeof b !== "string") return false;
  let diff = a.length ^ b.length;
  for (let i = 0; i < Math.max(a.length, b.length); i++) diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  return diff === 0;
}

async function reports(request, env, path) {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: { ...corsHeaders(), "Access-Control-Allow-Methods": "GET, POST, OPTIONS", "Access-Control-Allow-Headers": "Content-Type, Authorization" } });
  }
  if (path === "/admin" && request.method === "GET") {
    return new Response(ADMIN_PAGE, { headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "X-Frame-Options": "DENY" } });
  }
  const kv = env.REPORTS;
  if (!kv) return json({ error: "Reports are not set up on the relay yet." }, 503);

  if (path === "/report") {
    if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);
    const raw = await request.text();
    if (raw.length > MAX_BODY) return json({ error: "Too long" }, 413);
    let body;
    try { body = JSON.parse(raw); } catch (e) { return json({ error: "Not JSON" }, 400); }
    if (!body || typeof body !== "object") return json({ error: "Not JSON" }, 400);
    const station = typeof body.station === "string" && STATIONS[body.station] ? body.station : null;
    const suggested = text(body.suggested, 80, true);
    const listed = text(body.listed, 120);
    const rj = text(body.rj, 60);
    const note = text(body.note, 200);
    const app = body.app === "android" ? "android" : "web";
    const kind = body.kind === undefined ? "now" : ["now", "edit", "add"].includes(body.kind) ? body.kind : null;
    if (!station || suggested === null || listed === null || rj === null || note === null || kind === null) {
      return json({ error: "Please give the station and the show name (2–80 characters)." }, 400);
    }
    // edit: the slot as listed, and its times as they should be; add: the new show's times.
    const slot = kind === "edit" ? slotOf(body.slot) : null;
    const change = kind === "now" ? null : slotOf(body.change);
    if ((kind === "edit" && !slot) || (kind !== "now" && !change)) {
      return json({ error: "Please check the show's day and times." }, 400);
    }

    const now = new Date();
    const who = request.headers.get("CF-Connecting-IP") || "unknown";
    const rlKey = `rl:${who}:${Math.floor(now.getTime() / 3600000)}`;
    const sent = parseInt((await kv.get(rlKey)) || "0", 10);
    if (sent >= LIMIT_PER_HOUR) return json({ error: "Thanks, that's plenty for now. Please try again later." }, 429);
    await kv.put(rlKey, String(sent + 1), { expirationTtl: 3600 });

    // day and minute: when it was heard ("now"), or the listed slot's start (edit, add).
    const { day, minute } = kind === "now" ? istNow(now) : { day: (slot || change).day, minute: (slot || change).start };
    const id = `report:${now.toISOString()}-${Math.random().toString(36).slice(2, 8)}`;
    const report = { station, kind, listed, suggested, rj, note, app, day, minute, at: now.toISOString(), status: "pending" };
    if (slot) report.slot = slot;
    if (change) report.change = change;
    await kv.put(id, JSON.stringify(report));
    return json({ ok: true }, 201);
  }

  // ---- Owner only ----
  if (!env.ADMIN_KEY) return json({ error: "Set the ADMIN_KEY secret on the relay first." }, 503);
  const auth = request.headers.get("Authorization") || "";
  if (!sameText(auth.replace(/^Bearer /, ""), env.ADMIN_KEY)) return json({ error: "Wrong key" }, 401);

  if (path === "/admin/reports" && request.method === "GET") {
    const out = [];
    let cursor;
    do {
      const page = await kv.list({ prefix: "report:", cursor });
      for (const k of page.keys) {
        const v = await kv.get(k.name);
        if (!v) continue;
        try { const r = JSON.parse(v); out.push({ id: k.name, ...r, stationTitle: STATIONS[r.station] || r.station }); } catch (e) { /* skip */ }
      }
      cursor = page.list_complete ? undefined : page.cursor;
    } while (cursor && out.length < 1000);
    out.sort((a, b) => (a.at < b.at ? 1 : -1));   // newest first
    return json({ reports: out });
  }

  const m = path.match(/^\/admin\/reports\/(.+)$/);
  if (m && request.method === "POST") {
    const id = decodeURIComponent(m[1]);
    if (!id.startsWith("report:")) return json({ error: "Not found" }, 404);
    const v = await kv.get(id);
    if (!v) return json({ error: "Not found" }, 404);
    let body = {};
    try { body = await request.json(); } catch (e) { /* empty */ }
    if (body.status === "approved") {
      await kv.put(id, JSON.stringify({ ...JSON.parse(v), status: "approved" }));
    } else if (body.status === "rejected" || body.status === "done") {
      await kv.delete(id);                     // rejected, or approved and now in the app
    } else {
      return json({ error: "status must be approved, rejected or done" }, 400);
    }
    return json({ ok: true });
  }
  return json({ error: "Not found" }, 404);
}

const ADMIN_PAGE = `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Schedule reports · Tamil Radio</title>
<style>
  body { font: 15px system-ui, -apple-system, sans-serif; margin: 0; background: #f4f1ee; color: #222; }
  main { max-width: 720px; margin: 0 auto; padding: 16px; }
  h1 { font-size: 20px; } h2 { font-size: 16px; margin: 24px 0 8px; color: #555; }
  .card { background: #fff; border-radius: 12px; padding: 12px 14px; margin: 10px 0; box-shadow: 0 1px 3px rgba(0,0,0,.12); }
  .meta { color: #666; font-size: 13px; }
  .sug { font-size: 17px; font-weight: 600; margin: 4px 0; }
  .was { color: #888; text-decoration: line-through; }
  .row { display: flex; gap: 8px; margin-top: 10px; flex-wrap: wrap; }
  button { font: inherit; border: 0; border-radius: 8px; padding: 8px 14px; cursor: pointer; }
  .ok { background: #1e7d32; color: #fff; } .no { background: #c62828; color: #fff; } .plain { background: #e0dcd8; }
  input { font: inherit; padding: 8px; border: 1px solid #bbb; border-radius: 8px; width: 260px; max-width: 100%; }
  textarea { width: 100%; height: 140px; font: 13px ui-monospace, monospace; }
  .empty { color: #777; }
</style></head><body><main>
<h1>Schedule reports</h1>
<div id="login" hidden>
  <p>Enter your admin key (the ADMIN_KEY secret you set on the relay).</p>
  <input id="key" type="password" autocomplete="current-password" placeholder="Admin key">
  <button class="ok" id="go">Open</button> <span id="err" class="meta"></span>
</div>
<div id="app" hidden>
  <div class="row"><button class="plain" id="reload">Refresh</button><button class="plain" id="logout">Forget key on this device</button></div>
  <h2>Waiting for review</h2><div id="pending"></div>
  <h2>Approved: to put in the app</h2>
  <p class="meta" id="exportHelp">Copy this list and send it to whoever updates the schedule (Schedule.kt), then mark each as done.</p>
  <textarea id="export" readonly></textarea>
  <div class="row"><button class="plain" id="copy">Copy list</button></div>
  <div id="approved"></div>
</div>
<script>
const DAYS = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const time = (m) => { m %= 1440; const h = Math.floor(m / 60), mm = String(m % 60).padStart(2, "0"); return (h % 12 || 12) + ":" + mm + (h < 12 ? " AM" : " PM"); };
const range = (s) => time(s.start) + " – " + time(s.end);
const sameTimes = (a, b) => a && b && a.start === b.start && a.end === b.end;
/** Where the report is about, and the new times if they changed. */
function when(r) {
  if (r.kind === "edit") return DAYS[r.slot.day] + " " + range(r.slot) + " (India time)";
  if (r.kind === "add") return DAYS[r.change.day] + " (India time), new show";
  return DAYS[r.day] + " " + time(r.minute) + " (India time), heard live";
}
function newTimes(r) {
  if (r.kind === "add") return range(r.change);
  if (r.kind === "edit" && !sameTimes(r.slot, r.change)) return range(r.change);
  return "";
}
const $ = (id) => document.getElementById(id);
let key = localStorage.getItem("tr.adminKey") || "";

async function api(path, opts = {}) {
  const r = await fetch(path, { ...opts, headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" } });
  if (r.status === 401) { localStorage.removeItem("tr.adminKey"); key = ""; show(false, "Wrong key"); throw new Error("401"); }
  if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || r.status);
  return r.json();
}
function show(loggedIn, msg) { $("login").hidden = loggedIn; $("app").hidden = !loggedIn; $("err").textContent = msg || ""; }
function el(tag, cls, txt) { const e = document.createElement(tag); if (cls) e.className = cls; if (txt !== undefined) e.textContent = txt; return e; }
function line(r) {
  const t = newTimes(r);
  return r.stationTitle + " · " + when(r) + ": " +
    (r.listed ? "listed \\"" + r.listed + "\\", " : "") + (r.kind === "add" ? "add \\"" : "should be \\"") + r.suggested + "\\"" +
    (r.rj ? " (" + r.rj + ")" : "") + (t ? " at " + t : "") + (r.note ? " · note: " + r.note : "");
}
function card(r) {
  const c = el("div", "card");
  c.append(el("div", "meta", r.stationTitle + " · " + when(r) + " · sent " + new Date(r.at).toLocaleString() + " · " + r.app));
  const t = newTimes(r);
  c.append(el("div", "sug", (r.kind === "add" ? "Add: " : "") + r.suggested + (r.rj ? " · " + r.rj : "") + (t ? " · " + t : "")));
  if (r.listed) { const w = el("div", "meta"); w.append("Listed as: ", el("span", "was", r.listed)); c.append(w); }
  if (r.note) c.append(el("div", "meta", "Note: " + r.note));
  const row = el("div", "row");
  const act = (label, cls, status) => { const b = el("button", cls, label); b.onclick = async () => { b.disabled = true; try { await api("/admin/reports/" + encodeURIComponent(r.id), { method: "POST", body: JSON.stringify({ status }) }); load(); } catch (e) { b.disabled = false; alert(e.message); } }; row.append(b); };
  if (r.status === "pending") { act("Approve", "ok", "approved"); act("Reject", "no", "rejected"); }
  else act("Done: it's in the app", "plain", "done");
  c.append(row);
  return c;
}
async function load() {
  const { reports } = await api("/admin/reports");
  show(true);
  const pending = reports.filter((r) => r.status === "pending"), approved = reports.filter((r) => r.status === "approved");
  $("pending").replaceChildren(...(pending.length ? pending.map(card) : [el("p", "empty", "Nothing waiting.")]));
  $("approved").replaceChildren(...approved.map(card));
  $("export").value = approved.map(line).join("\\n");
  for (const id of ["export", "copy", "exportHelp"]) $(id).hidden = !approved.length;
}
$("go").onclick = () => { key = $("key").value.trim(); localStorage.setItem("tr.adminKey", key); load().catch(() => {}); };
$("key").onkeydown = (e) => { if (e.key === "Enter") $("go").click(); };
$("reload").onclick = () => load().catch(() => {});
$("logout").onclick = () => { localStorage.removeItem("tr.adminKey"); key = ""; show(false); };
$("copy").onclick = () => { navigator.clipboard.writeText($("export").value).then(() => { $("copy").textContent = "Copied"; setTimeout(() => $("copy").textContent = "Copy list", 1500); }); };
if (key) load().catch(() => show(false)); else show(false);
</script></main></body></html>`;
