// Run: node relay/identify.test.mjs   (no dependencies; Node 18+)
// "What's playing?": the clip, AudioTag's answers, sharing and the limits. Nothing goes online.
import assert from "node:assert/strict";
import worker, { clipOf, songFrom } from "./worker.js";

const R = "https://relay.example.workers.dev";
function fakeKV(seed = {}) {
  const m = new Map(Object.entries(seed)), ttl = new Map();
  return { m, ttl, async get(k) { return m.get(k) ?? null; }, async put(k, v, o = {}) { m.set(k, String(v)); ttl.set(k, o.expirationTtl); }, async delete(k) { m.delete(k); } };
}
const month = `song:used:${new Date().toISOString().slice(0, 7)}`;
const env = (seed) => ({ REPORTS: fakeKV(seed), AUDIOTAG_KEY: "k3y", POLL_MS: 0 });
const ask = (e, ch = "1", ip = "1.2.3.4", method = "POST") => worker.fetch(new Request(`${R}/identify/${ch}`, { method, headers: { "CF-Connecting-IP": ip } }), e);

// 22.05 kHz ADTS frames, 100 bytes each; and MPEG-1 layer III, 128 kbps at 44.1 kHz (417 bytes).
const aac = (n) => { const d = new Uint8Array(100 * n); for (let i = 0; i < n; i++) d.set([0xff, 0xf1, 0x5c, 0x80, 0x0c, 0x9f, 0xfc], i * 100); return d; };
const mp3 = (n) => { const d = new Uint8Array(417 * n); for (let i = 0; i < n; i++) d.set([0xff, 0xfb, 0x90, 0x00], i * 417); return d; };
let cancelled = 0;
const stream = (d, size = 1000) => { let at = 0; return new ReadableStream({ pull(c) { if (at >= d.length) c.close(); else { c.enqueue(d.slice(at, at + size)); at += size; } }, cancel() { cancelled++; } }); };

// ---- The clip: whole frames, the right length, and the station let go of ----
let c = await clipOf(stream(new Uint8Array([...new Uint8Array(37).fill(7), ...aac(1000)])), 15);
assert.equal(c.mp3, false);
assert.ok(c.seconds >= 15 && c.seconds < 15.05, `${c.seconds}`);
assert.equal(c.audio.length, Math.ceil(15 * 22050 / 1024) * 100);
assert.deepEqual([...c.audio.slice(0, 2)], [0xff, 0xf1]);
assert.equal(cancelled, 1);
c = await clipOf(stream(mp3(1000)), 15);
assert.equal(c.mp3, true);
assert.ok(c.seconds >= 15 && c.seconds < 15.03);
assert.ok((await clipOf(stream(aac(50)), 15)).seconds < 3, "a stream that ends early");
assert.equal((await clipOf(stream(new Uint8Array(9000)), 15)).seconds, 0, "not audio");
// Junk in the middle is stepped over, not a reason to hang.
assert.ok((await clipOf(stream(new Uint8Array([...aac(100), ...new Uint8Array(250), ...aac(400)])), 15)).seconds >= 15);

// ---- Its answers ----
const found = [{ confidence: 20, time: "0 - 9", tracks: [["Wrong", "X", "Y", 1999]] },
  { confidence: 210, time: "0 - 15", tracks: [["Hukum", "Anirudh  Ravichander", "Jailer", 2023], ["Hukum (Live)", "", "", 0]] }];
assert.deepEqual(songFrom(found), { title: "Hukum", artist: "Anirudh Ravichander", album: "Jailer", year: "2023" });
assert.deepEqual(songFrom([{ confidence: 1, tracks: [["", "a"], ["B", null, undefined, 0]] }]), { title: "B", artist: "", album: "", year: "" });
for (const bad of [null, [], [{}], [{ tracks: [] }], "x"]) assert.equal(songFrom(bad), null);

// ---- Asking ----
let sent = [], replies = [], station = () => new Response(stream(aac(1000)));
globalThis.fetch = async (url, init = {}) => {
  if (String(url).startsWith("http://radios.")) { sent.push(String(url)); return station(); }
  assert.equal(String(url), "https://audiotag.info/api");
  assert.equal(init.method, "POST");
  assert.equal(init.body.get("apikey"), "k3y");
  sent.push(init.body);
  return new Response(JSON.stringify(replies.shift()));
};
const token = { success: true, error: null, token: "t0k", job_status: "wait" }, wait = { success: true, error: null, result: "wait" };
const start = (...r) => { sent = []; replies = r; };

let e = env();
start(token, wait, wait, { success: true, result: "found", data: found });
let r = await ask(e, "2");
assert.equal(r.status, 200);
assert.equal(r.headers.get("Access-Control-Allow-Origin"), "*");
assert.equal((await r.json()).song.title, "Hukum");
assert.equal(sent.length, 5);
assert.ok(sent[0].endsWith("/2"));
assert.equal(sent[1].get("action"), "identify");
assert.equal(sent[1].get("file").name, "radio.aac");
assert.equal(sent[2].get("action"), "get_result");
assert.equal(sent[2].get("token"), "t0k");
assert.equal(e.REPORTS.m.get(month), "16");
assert.equal(e.REPORTS.ttl.get("song:2"), 60);

// Someone else asking within the minute gets the same answer, free. Another station is its own question.
start();
assert.equal((await (await ask(e, "2", "9.9.9.9")).json()).song.title, "Hukum");
assert.equal(sent.length, 0);

// It doesn't know: that's an answer too (both ways it says so).
for (const no of [{ success: true, result: "not found" }, { success: false, error: "no recognition result found for the token" }]) {
  e = env(); start(token, no);
  r = await ask(e); assert.equal(r.status, 200); assert.deepEqual(await r.json(), { song: null, by: "audiotag" });
}
// Trouble at AudioTag, or a wrong key: said plainly, not remembered, and the key isn't in it.
for (const rs of [[{ success: false, error: "api key unrecognized" }], [token, { success: false, error: "internal error: server is not ready" }], [token, ...Array(25).fill(wait)]]) {
  e = env(); start(...rs);
  r = await ask(e); assert.equal(r.status, 502); assert.ok(!(await r.text()).includes("k3y")); assert.equal(e.REPORTS.m.has("song:1"), false);
}
e = { ...env(), AUDIOTAG_KEY: " k3y\n" }; start({ success: false, error: "api key unrecognized: k3y" });
assert.deepEqual(await (await ask(e)).json(), { error: "Song lookup's key isn't working.", reason: "identify: api key unrecognized: (key)" });
e = env(); start({ success: false, error: "credit balance exhausted" });
r = await ask(e); assert.equal(r.status, 503); assert.match((await r.json()).error, /used up/);

// AudioTag's maintenance page, sent as if all were well.
{ const was = globalThis.fetch; globalThis.fetch = async (u, i) => String(u).startsWith("http://radios.") ? was(u, i) : new Response("<html>AudioTag is under maintenance</html>");
  r = await ask(env()); assert.equal(r.status, 502); assert.equal((await r.json()).reason, "identify: under maintenance"); globalThis.fetch = was; }

// ---- AudD, when there's a key for it ----
{ const was = globalThis.fetch; let reply, form;
  globalThis.fetch = async (u, i) => { if (String(u).startsWith("http://radios.")) return was(u, i); assert.equal(String(u), "https://api.audd.io/"); form = i.body; return new Response(JSON.stringify(reply)); };
  const audd = () => ({ ...env(), AUDD_KEY: "t0k\n" });
  reply = { status: "success", result: { title: "Hukum", artist: "Anirudh", album: "Jailer", release_date: "2023-07-17", label: "Sun" } };
  assert.deepEqual(await (await ask(audd())).json(), { song: { title: "Hukum", artist: "Anirudh", album: "Jailer", year: "2023" }, by: "audd" });
  assert.equal(form.get("api_token"), "t0k"); assert.equal(form.get("apikey"), null); assert.equal(form.get("file").name, "radio.aac");
  reply = { status: "success", result: null }; assert.deepEqual(await (await ask(audd())).json(), { song: null, by: "audd" });
  for (const [code, status, re] of [[900, 502, /key/], [901, 502, /key/], [902, 503, /used up/], [300, 502, /answering/]]) {
    reply = { status: "error", error: { error_code: code, error_message: "bad t0k" } };
    r = await ask(audd()); assert.equal(r.status, status); const b = await r.json(); assert.match(b.error, re); assert.ok(!b.reason.includes("t0k"));
  }
  // The monthly limit can be raised with a setting.
  const month = `song:used:${new Date().toISOString().slice(0, 7)}`; reply = { status: "success", result: null };
  e = audd(); await e.REPORTS.put(month, "10000"); assert.equal((await ask(e)).status, 503);
  e.MONTH_SECONDS = "50000"; assert.equal((await ask(e)).status, 200);
  globalThis.fetch = was; }

// The station is down, or ends at once: nothing is sent to AudioTag or counted.
for (const s of [() => new Response("no", { status: 502 }), () => new Response(stream(aac(20))), () => { throw new Error("down"); }]) {
  const was = station; station = s; e = env(); start();
  assert.equal((await ask(e)).status, 502); assert.equal(sent.length, 1); assert.equal(e.REPORTS.m.has(month), false); station = was;
}

// ---- Limits ----
e = env({ [month]: "9990" }); start();
assert.equal((await ask(e)).status, 503); assert.equal(sent.length, 0);
e = env();
for (let i = 0; i < 20; i++) { start(token, { success: true, result: "not found" }); e.REPORTS.m.delete("song:1"); assert.equal((await ask(e)).status, 200); }
e.REPORTS.m.delete("song:1"); start();
assert.equal((await ask(e)).status, 429); assert.equal(sent.length, 0);

// ---- Who can ask what ----
start();
assert.equal((await ask(env(), "9")).status, 404);
assert.equal((await ask(env(), "1", "x", "GET")).status, 405);
r = await ask(env(), "1", "x", "OPTIONS"); assert.equal(r.status, 204); assert.match(r.headers.get("Access-Control-Allow-Methods"), /POST/);
r = await ask({ REPORTS: fakeKV() }); assert.equal(r.status, 503); assert.match((await r.json()).error, /set up/);
assert.equal((await ask({ AUDIOTAG_KEY: "k3y" })).status, 503);
assert.equal(sent.length, 0);

console.log("identify tests passed");
