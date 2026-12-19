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
    if (path === "/report" || path === "/schedule" || path === "/admin" || path.startsWith("/admin/")) {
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
// The owner applies (after checking and editing it) or rejects each report on /admin.
// Applied changes are served at /schedule; the app and the web page lay them over the
// schedule they have built in, so a change shows up without a new release. In KV:
//   report:<time>-<random>  -> JSON report (status "pending"; "approved" from before changes)
//   schedule:changes        -> JSON list of applied changes, oldest first
//   rl:<address>:<hour>     -> reports sent from that address this hour (rate limit)
//
// A change, for one station on some days: the listed show starting at `replaces`
// (minutes, or null) is taken off those days, then the show {name, rj, start, end}
// is put on them (no name: the listed show is just removed).
// No IP address is stored with a report.

const STATIONS = {
  "radio-mirchi": "Radio Mirchi 98.3",
  "suryan-fm": "Suryan 93.5 FM",
  "radio-city": "Radio City 91.1",
  "big-fm": "Big FM 92.7",
  "hello-fm": "Hello FM 106.4",
};
const LIMIT_PER_HOUR = 10;
const CHANGES = "schedule:changes";
const MAX_CHANGES = 500;

/** A change as the owner applies it, checked; or a string saying what's wrong. */
function changeOf(c) {
  if (!c || typeof c !== "object") return "No change given.";
  if (!STATIONS[c.station]) return "Unknown station.";
  const ints = (n, lo, hi) => Number.isInteger(n) && n >= lo && n <= hi;
  if (!Array.isArray(c.days) || !c.days.length || !c.days.every((d) => ints(d, 1, 7))) return "Pick at least one day.";
  const days = [...new Set(c.days)].sort();
  const replaces = c.replaces === null || c.replaces === undefined ? null : c.replaces;
  if (replaces !== null && !ints(replaces, 0, 1439)) return "The listed show's start time isn't valid.";
  const name = text(c.name, 80), rj = text(c.rj, 60);
  if (name === null || rj === null) return "The name or RJ is too long.";
  if (!name) {
    if (replaces === null) return "Give the show's name (or say which listed show to remove).";
    return { station: c.station, days, replaces, name: "", rj: "", start: null, end: null };
  }
  if (name.length < 2) return "Give the show's name.";
  if (!ints(c.start, 0, 1439) || !ints(c.end, 1, 2880) || c.end <= c.start || c.end - c.start > 1440) return "Check the start and end times.";
  return { station: c.station, days, replaces, name, rj, start: c.start, end: c.end };
}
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

  if (path === "/schedule") {
    if (request.method !== "GET" && request.method !== "HEAD") return json({ error: "Method not allowed" }, 405);
    // A show at the same start as a listed one takes its place on those days, so an added
    // show doesn't end up hidden behind the listed one (apps from v2.8 read "replaces").
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]")
      .map((c) => (c.name && c.replaces == null ? { ...c, replaces: c.start } : c));
    return new Response(JSON.stringify({ changes }), {
      headers: { ...corsHeaders(), "Content-Type": "application/json", "Cache-Control": "public, max-age=300" },
    });
  }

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
    const slot = kind === "now" ? (body.slot === undefined ? null : slotOf(body.slot)) : kind === "edit" ? slotOf(body.slot) : null;
    const change = kind === "now" ? null : slotOf(body.change);
    if ((kind === "edit" && !slot) || (kind !== "now" && !change) || (kind === "now" && body.slot !== undefined && !slot)) {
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
    return json({ reports: out, stations: STATIONS });
  }

  if (path === "/admin/apply" && request.method === "POST") {
    let body = {};
    try { body = await request.json(); } catch (e) { /* empty */ }
    const change = changeOf(body.change);
    if (typeof change === "string") return json({ error: change }, 400);
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]");
    if (changes.length >= MAX_CHANGES) return json({ error: "Too many changes: fold them into the app's schedule first." }, 409);
    const now = new Date();
    const entry = { id: `c-${now.getTime().toString(36)}-${Math.random().toString(36).slice(2, 6)}`, at: now.toISOString(), ...change,
      ...(typeof body.from === "string" ? { from: body.from.slice(0, 300) } : {}) };
    changes.push(entry);
    await kv.put(CHANGES, JSON.stringify(changes));
    // The report it came from is dealt with.
    if (typeof body.report === "string" && body.report.startsWith("report:")) await kv.delete(body.report);
    return json({ ok: true, change: entry });
  }
  if (path === "/admin/changes" && request.method === "GET") {
    return json({ changes: JSON.parse((await kv.get(CHANGES)) || "[]") });
  }
  const u = path.match(/^\/admin\/changes\/(.+)\/undo$/);
  if (u && request.method === "POST") {
    const id = decodeURIComponent(u[1]);
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]");
    const left = changes.filter((c) => c.id !== id);
    if (left.length === changes.length) return json({ error: "Not found" }, 404);
    await kv.put(CHANGES, JSON.stringify(left));
    return json({ ok: true });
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
  .row { display: flex; gap: 8px; margin-top: 10px; flex-wrap: wrap; align-items: center; }
  button { font: inherit; border: 0; border-radius: 8px; padding: 8px 14px; cursor: pointer; }
  .ok { background: #1e7d32; color: #fff; } .no { background: #c62828; color: #fff; } .plain { background: #e0dcd8; }
  input, textarea { font: inherit; padding: 8px; border: 1px solid #ccc; border-radius: 8px; box-sizing: border-box; }
  #key { width: 100%; max-width: 360px; }
  .form { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 10px; margin-top: 10px; padding-top: 10px; border-top: 1px solid #eee; }
  .form label { font-size: 12px; color: #555; display: block; margin-bottom: 2px; }
  .form input:not([type=checkbox]) { width: 100%; }
  .form .wide { grid-column: 1 / -1; }
  .days { display: flex; flex-wrap: wrap; gap: 4px 12px; }
  .days label { font-size: 14px; color: #222; }
  .msg { color: #c62828; font-size: 13px; }
  .will { font-size: 14px; background: #f3efe9; border-radius: 8px; padding: 8px 10px; }
  .will.warn { background: #fdecea; }
  input:disabled { background: #eee; color: #999; }
  select { font: inherit; padding: 8px; border: 1px solid #ccc; border-radius: 8px; }
  .empty { color: #777; }
  textarea { width: 100%; height: 120px; font-size: 13px; }
</style></head><body><main>
<h1>Schedule reports</h1>
<div id="login" hidden>
  <p>Enter your admin key (the ADMIN_KEY secret you set on the relay).</p>
  <input id="key" type="password" autocomplete="current-password" placeholder="Admin key">
  <button class="ok" id="go">Open</button> <span id="err" class="meta"></span>
</div>
<div id="app" hidden>
  <div class="row"><button class="plain" id="reload">Refresh</button><button class="plain" id="logout">Forget key on this device</button></div>
  <h2>Waiting for review</h2>
  <p class="meta">Check each one, fix it if needed, then Apply: the app and the web page show it within about an hour, no update needed.</p>
  <div id="pending"></div>
  <h2>Make a change yourself</h2>
  <p class="meta">Correct a show, add one or remove one without waiting for a report.</p>
  <div class="row"><select id="newStation"></select><button class="plain" id="newChange">New change</button></div>
  <div id="own"></div>
  <h2>Live changes</h2>
  <p class="meta">Applied on top of the schedule built into the app. Undo takes one back.</p>
  <div id="changes"></div>
  <p class="meta" id="foldHelp">To fold these into the app's own schedule (Schedule.kt) some day, copy this list.</p>
  <textarea id="export" readonly></textarea>
  <div class="row"><button class="plain" id="copy">Copy list</button></div>
</div>
<script>
const DAYS = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const time = (m) => { m %= 1440; const h = Math.floor(m / 60), mm = String(m % 60).padStart(2, "0"); return (h % 12 || 12) + ":" + mm + (h < 12 ? " AM" : " PM"); };
const clock = (m) => { m %= 1440; return String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0"); };
const parseClock = (v) => { const m = /^(\\d{1,2}):(\\d{2})/.exec(v || ""); return m ? +m[1] * 60 + +m[2] : null; };
const range = (s) => time(s.start) + " – " + time(s.end);
const sameTimes = (a, b) => a && b && a.start === b.start && a.end === b.end;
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
/** A report as one line of text. */
function line(r) {
  const t = newTimes(r);
  return r.stationTitle + " · " + when(r) + ": " +
    (r.listed ? "listed \\"" + r.listed + "\\", " : "") + (r.kind === "add" ? "add \\"" : "should be \\"") + r.suggested + "\\"" +
    (r.rj ? " (" + r.rj + ")" : "") + (t ? " at " + t : "") + (r.note ? " · note: " + r.note : "");
}
/** What the form starts with, from a report: the day, the listed show it replaces, and the times. */
function proposal(r) {
  const base = { station: r.station, name: r.suggested, rj: r.rj || "" };
  if (r.kind === "edit") return { ...base, days: [r.slot.day], replaces: r.slot.start, start: r.change.start, end: r.change.end };
  if (r.kind === "add") return { ...base, days: [r.change.day], replaces: null, start: r.change.start, end: r.change.end };
  if (r.slot) return { ...base, days: [r.slot.day], replaces: r.slot.start, start: r.slot.start, end: r.slot.end };
  return { ...base, days: [r.day], replaces: null, start: null, end: null };
}
function dayList(days) {
  const s = days.join(",");
  if (s === "1,2,3,4,5,6,7") return "Every day";
  if (s === "1,2,3,4,5") return "Mon–Fri";
  if (s === "1,2,3,4,5,6") return "Mon–Sat";
  return days.map((d) => DAYS[d]).join(", ");
}
/** An applied change as one line of text. */
function describe(c, title) {
  const where = (title || c.station) + " · " + dayList(c.days) + ": ";
  if (!c.name) return where + "remove the show at " + time(c.replaces);
  return where + (c.replaces !== null ? "the show at " + time(c.replaces) + " becomes " : "add ") +
    "\\"" + c.name + "\\"" + (c.rj ? " (" + c.rj + ")" : "") + ", " + range(c);
}

/** What a change from the form will do, in words, and whether it looks wrong. */
function preview(c, title) {
  if (!c.days.length) return { text: "nothing yet: tick at least one day.", warn: true };
  if (!c.name) {
    if (c.replaces === null) return { text: "nothing yet: give a show name, or the start of the listed show to remove.", warn: true };
    return { text: describe(c, title) + " (nothing in its place).", warn: true };
  }
  if (c.start === null || c.end === null) return { text: "nothing yet: set when it starts and ends.", warn: true };
  const long = c.end - c.start > 12 * 60;
  return { text: describe(c, title) + (long ? ". That's over 12 hours: check AM and PM." : "."), warn: long };
}

/** The editable form under a report; on Apply it sends the change. */
function form(r, done) {
  const p = proposal(r);
  const f = el("div", "form");
  const field = (label, input, wide) => { const w = el("div", wide ? "wide" : ""); const l = el("label", "", label); w.append(l, input); f.append(w); return input; };
  const name = field("Show name", Object.assign(el("input"), { value: p.name, maxLength: 80 }));
  const rj = field("RJ", Object.assign(el("input"), { value: p.rj, maxLength: 60 }));
  const start = field("Starts", Object.assign(el("input"), { type: "time", value: p.start === null ? "" : clock(p.start) }));
  const end = field("Ends", Object.assign(el("input"), { type: "time", value: p.end === null ? "" : clock(p.end) }));
  const days = el("div", "days");
  const boxes = DAYS.slice(1).map((d, i) => { const b = Object.assign(el("input"), { type: "checkbox", checked: p.days.includes(i + 1) }); const l = el("label"); l.append(b, " " + d); days.append(l); return b; });
  field("Days", days, true);
  const replaces = field("Replaces the listed show starting at (empty: none; a show at the same start is replaced anyway)", Object.assign(el("input"), { type: "time", value: p.replaces === null ? "" : clock(p.replaces) }));
  const remove = Object.assign(el("input"), { type: "checkbox" });
  const rl = el("label"); rl.append(remove, " Only remove that listed show (nothing goes in its place)");
  field("", rl);
  const will = el("div", "will wide"); f.append(will);
  const msg = el("div", "msg wide"); f.append(msg);
  f.read = () => {
    const rep = parseClock(replaces.value);
    const c = { station: r.station, days: boxes.flatMap((b, i) => (b.checked ? [i + 1] : [])), replaces: rep };
    if (remove.checked) return { ...c, name: "", rj: "" };
    const s = parseClock(start.value); let e = parseClock(end.value);
    if (s !== null && e !== null && e <= s) e += 1440;     // runs past midnight
    return { ...c, name: name.value.trim(), rj: rj.value.trim(), start: s, end: e };
  };
  // Says in words what Apply will do, as the form is changed.
  const update = () => {
    for (const i of [name, rj, start, end]) i.disabled = remove.checked;
    const w = preview(f.read(), stationTitle(r.station));
    will.textContent = "Apply will: " + w.text;
    will.className = "will wide" + (w.warn ? " warn" : "");
  };
  f.addEventListener("input", update);
  f.addEventListener("change", update);
  update();
  f.msg = msg;
  return f;
}

function reportCard(r) {
  const c = el("div", "card");
  c.append(el("div", "meta", r.stationTitle + " · " + when(r) + " · sent " + new Date(r.at).toLocaleString() + " · " + r.app));
  const t = newTimes(r);
  c.append(el("div", "sug", (r.kind === "add" ? "Add: " : "") + r.suggested + (r.rj ? " · " + r.rj : "") + (t ? " · " + t : "")));
  if (r.listed) { const w = el("div", "meta"); w.append("Listed as: ", el("span", "was", r.listed)); c.append(w); }
  if (r.note) c.append(el("div", "meta", "Note: " + r.note));
  const f = form(r);
  c.append(f);
  const row = el("div", "row");
  const apply = el("button", "ok", "Apply to schedule");
  apply.onclick = async () => {
    apply.disabled = true; f.msg.textContent = "";
    try { await api("/admin/apply", { method: "POST", body: JSON.stringify({ report: r.id, change: f.read(), from: line(r) }) }); load(); }
    catch (e) { apply.disabled = false; f.msg.textContent = e.message; }
  };
  const reject = el("button", "no", "Reject");
  reject.onclick = async () => { reject.disabled = true; try { await api("/admin/reports/" + encodeURIComponent(r.id), { method: "POST", body: JSON.stringify({ status: "rejected" }) }); load(); } catch (e) { reject.disabled = false; f.msg.textContent = e.message; } };
  row.append(apply, reject);
  c.append(row);
  return c;
}

function changeCard(ch, title) {
  const c = el("div", "card");
  c.append(el("div", "sug", describe(ch, title)));
  c.append(el("div", "meta", "Applied " + new Date(ch.at).toLocaleString() + (ch.from ? " · from: " + ch.from : "")));
  const row = el("div", "row");
  const undo = el("button", "plain", "Undo");
  undo.onclick = async () => { if (!confirm("Take this change back?")) return; undo.disabled = true; try { await api("/admin/changes/" + encodeURIComponent(ch.id) + "/undo", { method: "POST" }); load(); } catch (e) { undo.disabled = false; alert(e.message); } };
  row.append(undo);
  c.append(row);
  return c;
}

let titles = {};
function stationTitle(id) { return titles[id] || id; }
/** A blank form for a change of your own, for one station. */
function ownCard(station) {
  const c = el("div", "card");
  c.append(el("div", "sug", "New change · " + stationTitle(station)));
  const f = form({ station, suggested: "", rj: "", day: (new Date(Date.now() + 330 * 60000).getUTCDay() + 6) % 7 + 1 });
  c.append(f);
  const row = el("div", "row");
  const apply = el("button", "ok", "Apply to schedule");
  apply.onclick = async () => {
    apply.disabled = true; f.msg.textContent = "";
    try { await api("/admin/apply", { method: "POST", body: JSON.stringify({ change: f.read(), from: "made on the review page" }) }); c.remove(); load(); }
    catch (e) { apply.disabled = false; f.msg.textContent = e.message; }
  };
  const cancel = el("button", "plain", "Cancel");
  cancel.onclick = () => c.remove();
  row.append(apply, cancel);
  c.append(row);
  return c;
}
$("newChange").onclick = () => { if ($("newStation").value) $("own").prepend(ownCard($("newStation").value)); };

async function load() {
  const [{ reports, stations }, { changes }] = await Promise.all([api("/admin/reports"), api("/admin/changes")]);
  titles = stations;
  if (!$("newStation").options.length) {
    $("newStation").replaceChildren(...Object.entries(stations).map(([id, t]) => Object.assign(el("option", "", t), { value: id })));
  }
  show(true);
  $("pending").replaceChildren(...(reports.length ? reports.map(reportCard) : [el("p", "empty", "Nothing waiting.")]));
  const newest = changes.slice().reverse();
  $("changes").replaceChildren(...(newest.length ? newest.map((c) => changeCard(c, stations[c.station])) : [el("p", "empty", "None yet.")]));
  $("export").value = changes.map((c) => describe(c, stations[c.station])).join("\\n");
  for (const id of ["export", "copy", "foldHelp"]) $(id).hidden = !changes.length;
}
$("go").onclick = () => { key = $("key").value.trim(); localStorage.setItem("tr.adminKey", key); load().catch(() => {}); };
$("key").onkeydown = (e) => { if (e.key === "Enter") $("go").click(); };
$("reload").onclick = () => load().catch(() => {});
$("logout").onclick = () => { localStorage.removeItem("tr.adminKey"); key = ""; show(false); };
$("copy").onclick = () => { navigator.clipboard.writeText($("export").value).then(() => { $("copy").textContent = "Copied"; setTimeout(() => $("copy").textContent = "Copy list", 1500); }); };
if (key) load().catch(() => show(false)); else show(false);
</script></main></body></html>`;
