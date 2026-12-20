// Run: node relay/reports.test.mjs   (no dependencies; Node 18+)
// Listener reports of the show actually on air, and the owner's review of them.
import assert from "node:assert/strict";
import worker from "./worker.js";

// In-memory stand-in for a Cloudflare KV namespace.
function fakeKV() {
  const m = new Map();
  return {
    m,
    async get(k) { return m.has(k) ? m.get(k) : null; },
    async put(k, v) { m.set(k, String(v)); },
    async delete(k) { m.delete(k); },
    async list({ prefix = "" } = {}) {
      return { keys: [...m.keys()].filter((k) => k.startsWith(prefix)).sort().map((name) => ({ name })), list_complete: true };
    },
  };
}
const env = () => ({ REPORTS: fakeKV(), ADMIN_KEY: "s3cret-key" });
const R = "https://relay.example.workers.dev";
const post = (path, body, headers = {}) => new Request(R + path, {
  method: "POST", headers: { "Content-Type": "application/json", "CF-Connecting-IP": "1.2.3.4", ...headers },
  body: typeof body === "string" ? body : JSON.stringify(body),
});
const admin = (path, method = "GET", body, key = "s3cret-key") => new Request(R + path, {
  method, headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" },
  body: body ? JSON.stringify(body) : undefined,
});
const good = { station: "suryan-fm", listed: "Kisu Kisu Geetha", suggested: "Hello Chennai", rj: "RJ Ram", note: "", app: "web" };

// ---- Submitting ----
let e = env();
let r = await worker.fetch(post("/report", good), e);
assert.equal(r.status, 201);
assert.equal(r.headers.get("Access-Control-Allow-Origin"), "*");
const stored = [...e.REPORTS.m.entries()].filter(([k]) => k.startsWith("report:"));
assert.equal(stored.length, 1);
const rep = JSON.parse(stored[0][1]);
assert.equal(rep.station, "suryan-fm");
assert.equal(rep.suggested, "Hello Chennai");
assert.equal(rep.status, "pending");
// The time is the server's (India time), not the phone's.
assert.ok(rep.day >= 1 && rep.day <= 7 && rep.minute >= 0 && rep.minute < 1440);
assert.ok(!("ip" in rep), "no IP address is stored with the report");

// Preflight from the web page.
assert.equal((await worker.fetch(new Request(R + "/report", { method: "OPTIONS" }), e)).status, 204);

// Rejected input: nothing stored.
e = env();
for (const bad of [
  { ...good, station: "bbc" },
  { ...good, suggested: "" },
  { ...good, suggested: " x " },
  { ...good, suggested: "a".repeat(81) },
  { ...good, rj: "r".repeat(61) },
  { ...good, note: "n".repeat(201) },
  { ...good, suggested: 42 },
]) assert.equal((await worker.fetch(post("/report", bad), e)).status, 400, JSON.stringify(bad).slice(0, 60));
assert.equal((await worker.fetch(post("/report", "not json"), e)).status, 400);
assert.equal((await worker.fetch(post("/report", "x".repeat(5000)), e)).status, 413);
assert.equal([...e.REPORTS.m.keys()].filter((k) => k.startsWith("report:")).length, 0);

// Per-address limit: 10 an hour.
e = env();
for (let i = 0; i < 10; i++) assert.equal((await worker.fetch(post("/report", good), e)).status, 201);
assert.equal((await worker.fetch(post("/report", good), e)).status, 429);
assert.equal((await worker.fetch(post("/report", good, { "CF-Connecting-IP": "5.6.7.8" }), e)).status, 201);

// Not set up (no KV bound): a clear error, not a crash.
assert.equal((await worker.fetch(post("/report", good), {})).status, 503);

// ---- Reviewing ----
e = env();
await worker.fetch(post("/report", good), e);
await worker.fetch(post("/report", { ...good, station: "big-fm", suggested: "Take It Easy" }), e);

assert.equal((await worker.fetch(admin("/admin/reports", "GET", null, "wrong"), e)).status, 401);
assert.equal((await worker.fetch(new Request(R + "/admin/reports"), e)).status, 401);
assert.equal((await worker.fetch(admin("/admin/reports"), { REPORTS: e.REPORTS })).status, 503, "no ADMIN_KEY set");

let list = await (await worker.fetch(admin("/admin/reports"), e)).json();
assert.equal(list.reports.length, 2);
assert.ok(list.reports.every((x) => x.id && x.status === "pending" && x.stationTitle));
const [a, b] = list.reports;

r = await worker.fetch(admin("/admin/reports/" + a.id, "POST", { status: "approved" }), e);
assert.equal(r.status, 200);
r = await worker.fetch(admin("/admin/reports/" + b.id, "POST", { status: "rejected" }), e);
assert.equal(r.status, 200);
list = await (await worker.fetch(admin("/admin/reports"), e)).json();
assert.deepEqual(list.reports.map((x) => x.status), ["approved"], "rejected reports are deleted");

// Done: an approved report that has been put into the schedule is removed.
r = await worker.fetch(admin("/admin/reports/" + a.id, "POST", { status: "done" }), e);
assert.equal(r.status, 200);
assert.equal((await (await worker.fetch(admin("/admin/reports"), e)).json()).reports.length, 0);

assert.equal((await worker.fetch(admin("/admin/reports/report:nope", "POST", { status: "approved" }), e)).status, 404);
await worker.fetch(post("/report", good), e);
const c = (await (await worker.fetch(admin("/admin/reports"), e)).json()).reports[0];
assert.equal((await worker.fetch(admin("/admin/reports/" + encodeURIComponent(c.id), "POST", { status: "weird" }), e)).status, 400);
assert.equal((await worker.fetch(admin("/admin/reports/rl:1.2.3.4", "POST", { status: "done" }), e)).status, 404, "only report keys");

// The review page itself: served, holds no reports or key.
r = await worker.fetch(new Request(R + "/admin"), e);
assert.equal(r.status, 200);
assert.match(r.headers.get("Content-Type"), /text\/html/);
const page = await r.text();
assert.ok(page.includes("Schedule reports") && !page.includes("s3cret-key") && !page.includes("Hello Chennai"));

// ---- Correcting a show in the Schedules tab, or adding one ----
e = env();
const edit = { ...good, kind: "edit", listed: "Hello Thamizhaa · RJ Balaji", suggested: "Hello Thamizhaa", rj: "RJ Balaji",
  slot: { day: 5, start: 420, end: 600 }, change: { day: 5, start: 420, end: 540 } };
assert.equal((await worker.fetch(post("/report", edit), e)).status, 201);
const addShow = { ...good, kind: "add", listed: "", suggested: "Night Drive", rj: "RJ Vijay", change: { day: 6, start: 1380, end: 1560 } };
assert.equal((await worker.fetch(post("/report", addShow), e)).status, 201);
const saved = [...e.REPORTS.m.entries()].filter(([k]) => k.startsWith("report:")).map(([, v]) => JSON.parse(v));
const ed = saved.find((x) => x.kind === "edit"), ad = saved.find((x) => x.kind === "add");
assert.deepEqual([ed.day, ed.minute, ed.slot, ed.change], [5, 420, { day: 5, start: 420, end: 600 }, { day: 5, start: 420, end: 540 }]);
assert.deepEqual([ad.day, ad.minute, ad.slot, ad.change.end], [6, 1380, undefined, 1560], "an add has no listed slot; runs past midnight");
assert.equal(JSON.parse([...e.REPORTS.m.entries()].find(([k]) => k.startsWith("report:"))[1]).status, "pending");
// A plain "what's on now" report is kind "now", as before.
await worker.fetch(post("/report", good), e);
assert.ok([...e.REPORTS.m.values()].some((v) => v.includes('"kind":"now"')));
// Bad kinds and times: nothing stored.
e = env();
for (const bad of [
  { ...edit, kind: "delete" },
  { ...edit, slot: undefined },
  { ...edit, change: undefined },
  { ...addShow, change: undefined },
  { ...edit, change: { day: 8, start: 420, end: 540 } },
  { ...edit, change: { day: 5, start: 600, end: 540 } },
  { ...edit, change: { day: 5, start: 420.5, end: 540 } },
  { ...edit, change: { day: 5, start: -1, end: 540 } },
  { ...edit, change: { day: 5, start: 0, end: 1500 } },
  { ...edit, change: "7 to 9" },
]) assert.equal((await worker.fetch(post("/report", bad), e)).status, 400, JSON.stringify(bad).slice(0, 80));
assert.equal([...e.REPORTS.m.keys()].filter((k) => k.startsWith("report:")).length, 0);

// The review page's script runs: build its list line for each kind with a stand-in page.
{
  const html = await (await worker.fetch(new Request(R + "/admin"), e)).text();
  const js = html.match(/<script>([\s\S]*)<\/script>/)[1];
  const els = {};
  const doc = { getElementById: (id) => (els[id] ||= { hidden: false, value: "", textContent: "", replaceChildren() {}, append() {} }), createElement: () => ({ append() {} }) };
  const store = { getItem: () => "", setItem() {}, removeItem() {} };
  const fn = new Function("document", "localStorage", "navigator", "fetch", js + "; return line;");
  const line = fn(doc, store, {}, async () => ({}));
  const T = (x) => line({ stationTitle: "Big FM 92.7", rj: "", note: "", listed: "", ...x });
  assert.equal(T({ kind: "edit", listed: "Hello Thamizhaa · RJ Balaji", suggested: "Hello Thamizhaa", rj: "RJ Balaji", slot: { day: 5, start: 420, end: 600 }, change: { day: 5, start: 420, end: 540 } }),
    'Big FM 92.7 · Fri 7:00 AM – 10:00 AM (India time): listed "Hello Thamizhaa · RJ Balaji", should be "Hello Thamizhaa" (RJ Balaji) at 7:00 AM – 9:00 AM');
  assert.equal(T({ kind: "edit", listed: "A · B", suggested: "C", slot: { day: 1, start: 60, end: 120 }, change: { day: 1, start: 60, end: 120 } }),
    'Big FM 92.7 · Mon 1:00 AM – 2:00 AM (India time): listed "A · B", should be "C"', "same times: not repeated");
  assert.equal(T({ kind: "add", suggested: "Night Drive", rj: "RJ Vijay", note: "weekends", change: { day: 6, start: 1380, end: 1560 } }),
    'Big FM 92.7 · Sat (India time), new show: add "Night Drive" (RJ Vijay) at 11:00 PM – 2:00 AM · note: weekends');
  assert.equal(T({ day: 2, minute: 615, listed: "X", suggested: "Y" }),
    'Big FM 92.7 · Tue 10:15 AM (India time), heard live: listed "X", should be "Y"', "older reports have no kind");
}

// ---- Applying changes: served at /schedule for the app and the web page ----
e = env();
let sch = await worker.fetch(new Request(R + "/schedule"), e);
assert.equal(sch.status, 200);
assert.equal(sch.headers.get("Access-Control-Allow-Origin"), "*");
assert.match(sch.headers.get("Cache-Control"), /max-age=300/);
assert.deepEqual(await sch.json(), { changes: [] });

await worker.fetch(post("/report", edit), e);
const rid = (await (await worker.fetch(admin("/admin/reports"), e)).json()).reports[0].id;
const fix = { station: "big-fm", days: [1, 2, 3, 4, 5], replaces: 600, name: "BIG Madras Café", rj: "RJ Vignesh", start: 600, end: 690 };
assert.equal((await worker.fetch(admin("/admin/apply", "POST", { change: fix }, "wrong"), e)).status, 401, "owner only");
r = await worker.fetch(admin("/admin/apply", "POST", { report: rid, change: { ...fix, days: [5, 1, 5, 3, 2, 4] }, from: "a report" }), e);
assert.equal(r.status, 200);
const applied = (await r.json()).change;
assert.ok(applied.id && applied.at);
assert.deepEqual(applied.days, [1, 2, 3, 4, 5], "days sorted, no repeats");
assert.equal((await (await worker.fetch(admin("/admin/reports"), e)).json()).reports.length, 0, "its report is cleared");
let served = (await (await worker.fetch(new Request(R + "/schedule"), e)).json()).changes;
assert.equal(served.length, 1);
assert.deepEqual({ ...served[0], id: 0, at: 0 }, { id: 0, at: 0, ...fix, from: "a report" });
// A removal, and a new show running past midnight.
assert.equal((await worker.fetch(admin("/admin/apply", "POST", { change: { station: "hello-fm", days: [7], replaces: 1380, name: "" } }), e)).status, 200);
assert.equal((await worker.fetch(admin("/admin/apply", "POST", { change: { station: "hello-fm", days: [6], replaces: null, name: "Night Drive", rj: "", start: 1410, end: 1500 } }), e)).status, 200);
served = (await (await worker.fetch(new Request(R + "/schedule"), e)).json()).changes;
assert.deepEqual(served.map((c) => [c.station, c.name, c.start, c.end]), [["big-fm", "BIG Madras Café", 600, 690], ["hello-fm", "", null, null], ["hello-fm", "Night Drive", 1410, 1500]]);
// A new show is served as replacing any listed show at its start, so v2.8 shows it in place of that one.
assert.equal(served[2].replaces, 1410);
assert.equal((await (await worker.fetch(admin("/admin/changes"), e)).json()).changes[2].replaces, null, "stored as applied");
// Bad changes are refused, and nothing is added.
for (const bad of [
  { ...fix, station: "bbc" },
  { ...fix, days: [] },
  { ...fix, days: [0] },
  { ...fix, replaces: 1440 },
  { ...fix, name: "x" },
  { ...fix, name: "", replaces: null },
  { ...fix, start: 700, end: 690 },
  { ...fix, start: null },
  { ...fix, end: 3000 },
  { ...fix, rj: "r".repeat(61) },
]) assert.equal((await worker.fetch(admin("/admin/apply", "POST", { change: bad }), e)).status, 400, JSON.stringify(bad).slice(0, 80));
assert.equal((await (await worker.fetch(admin("/admin/changes"), e)).json()).changes.length, 3);
// Undo.
assert.equal((await worker.fetch(admin("/admin/changes/" + served[1].id + "/undo", "POST"), e)).status, 200);
assert.equal((await worker.fetch(admin("/admin/changes/nope/undo", "POST"), e)).status, 404);
assert.deepEqual((await (await worker.fetch(new Request(R + "/schedule"), e)).json()).changes.map((c) => c.name), ["BIG Madras Café", "Night Drive"]);
// "Wrong show?" can now say which listed show it was about.
assert.equal((await worker.fetch(post("/report", { ...good, slot: { day: 3, start: 1260, end: 1380 } }), e)).status, 201);
assert.equal((await worker.fetch(post("/report", { ...good, slot: { day: 3 } }), e)).status, 400);

// The review page's form starts from the report, and describes changes in words.
{
  const html = await (await worker.fetch(new Request(R + "/admin"), e)).text();
  const js = html.match(/<script>([\s\S]*)<\/script>/)[1];
  const doc = { getElementById: () => ({ hidden: false, value: "", textContent: "", replaceChildren() {}, append() {} }), createElement: () => ({ append() {} }) };
  const fn = new Function("document", "localStorage", "navigator", "fetch", js + "; return { proposal, describe, preview, headline };");
  const { proposal, describe, preview, headline } = fn(doc, { getItem: () => "", setItem() {}, removeItem() {} }, {}, async () => ({}));
  assert.deepEqual(proposal({ station: "big-fm", kind: "edit", suggested: "A", rj: "B", slot: { day: 5, start: 600, end: 720 }, change: { day: 5, start: 600, end: 690 } }),
    { station: "big-fm", name: "A", rj: "B", days: [5], replaces: 600, start: 600, end: 690 });
  assert.deepEqual(proposal({ station: "big-fm", kind: "add", suggested: "A", rj: "", change: { day: 6, start: 1410, end: 1500 } }),
    { station: "big-fm", name: "A", rj: "", days: [6], replaces: null, start: 1410, end: 1500 });
  assert.deepEqual(proposal({ station: "big-fm", kind: "now", suggested: "A", rj: "", day: 2, minute: 700, slot: { day: 2, start: 600, end: 720 } }),
    { station: "big-fm", name: "A", rj: "", days: [2], replaces: 600, start: 600, end: 720 });
  assert.deepEqual(proposal({ station: "big-fm", suggested: "A", day: 2, minute: 700 }),
    { station: "big-fm", name: "A", rj: "", days: [2], replaces: null, start: null, end: null }, "older reports: times to fill in");
  assert.equal(describe(fix, "Big FM 92.7"), 'Big FM 92.7 · Mon–Fri: the show at 10:00 AM becomes "BIG Madras Café" (RJ Vignesh), 10:00 AM – 11:30 AM');
  assert.equal(describe({ station: "hello-fm", days: [7], replaces: 1380, name: "" }, "Hello FM 106.4"), "Hello FM 106.4 · Sun: remove the show at 11:00 PM");
  assert.equal(describe({ station: "hello-fm", days: [5, 6], replaces: null, name: "Night Drive", rj: "", start: 1410, end: 1500 }, "Hello FM 106.4"),
    'Hello FM 106.4 · Fri, Sat: add "Night Drive", 11:30 PM – 1:00 AM');
  // The form says what Apply will do, and flags what looks wrong.
  const nd = { station: "radio-mirchi", days: [6], replaces: 1140, name: "Night Drive", rj: "Mirchi Jithu", start: 1140, end: 1440 };
  assert.deepEqual(preview(nd, "Radio Mirchi 98.3"),
    { text: 'Radio Mirchi 98.3 · Sat: the show at 7:00 PM becomes "Night Drive" (Mirchi Jithu), 7:00 PM – 12:00 AM.', warn: false });
  assert.deepEqual(preview({ ...nd, name: "", rj: "", start: null, end: null }, "Radio Mirchi 98.3"),
    { text: "Radio Mirchi 98.3 · Sat: remove the show at 7:00 PM (nothing in its place).", warn: true });
  assert.equal(preview({ ...nd, start: 1260, end: 2160 }, "Radio Mirchi 98.3").warn, true, "9 PM - 12 PM: over 12 hours");
  assert.match(preview({ ...nd, days: [] }).text, /tick at least one day/);
  assert.match(preview({ ...nd, start: null }).text, /starts and ends/);
  assert.match(preview({ ...nd, name: "", replaces: null }).text, /give a show name/);
  assert.equal(headline("java.lang.RuntimeException: boom\n\tat a.b(C.kt:1)\nCaused by: java.util.ConcurrentModificationException\n\tat x.y"), "java.util.ConcurrentModificationException");
  assert.equal(headline("java.lang.IllegalStateException: x\n\tat a"), "java.lang.IllegalStateException: x");
}

// ---- Crash reports ----
{
  const e = env();
  const crash = { app: "android", version: "2.9", device: "samsung SM-S928B", android: "15 (35)", kind: "crash", when: "2026-12-20 18:05",
    trace: "java.util.ConcurrentModificationException\n\tat com.example.mirchiradio.Speakers.loadOnCast(Speakers.kt:350)", log: "18:00 cast load 1.mp4", note: "casting" };
  assert.equal((await worker.fetch(post("/crash", crash), e)).status, 201);
  assert.equal((await worker.fetch(post("/crash", { ...crash, trace: "" }), e)).status, 400, "needs the error");
  assert.equal((await worker.fetch(post("/crash", "nope"), e)).status, 400);
  assert.equal((await worker.fetch(post("/crash", { ...crash, trace: "x".repeat(50000) }), e)).status, 413);
  assert.equal((await worker.fetch(new Request(R + "/crash"), e)).status, 405);
  // Long fields are cut, unknown ones dropped.
  assert.equal((await worker.fetch(post("/crash", { ...crash, note: "n".repeat(900), extra: "x" }), e)).status, 201);
  // Owner only.
  assert.equal((await worker.fetch(admin("/admin/crashes", "GET", undefined, "wrong"), e)).status, 401);
  let list = (await (await worker.fetch(admin("/admin/crashes"), e)).json()).crashes;
  assert.equal(list.length, 2);
  const long = list.find((c) => c.note.length > 100);
  assert.equal(long.note.length, 500);
  assert.equal(long.extra, undefined);
  assert.ok(list.every((c) => c.trace === crash.trace && c.at && c.id.startsWith("crash:")));
  // Five an hour from one address.
  for (let i = 0; i < 3; i++) assert.equal((await worker.fetch(post("/crash", crash), e)).status, 201);
  assert.equal((await worker.fetch(post("/crash", crash), e)).status, 429);
  // Delete.
  assert.equal((await worker.fetch(admin("/admin/crashes/" + encodeURIComponent(long.id) + "/delete", "POST"), e)).status, 200);
  assert.equal((await worker.fetch(admin("/admin/crashes/crash%3Anope/delete", "POST"), e)).status, 404);
  assert.equal((await worker.fetch(admin("/admin/crashes/report%3Ax/delete", "POST"), e)).status, 404);
  assert.equal((await (await worker.fetch(admin("/admin/crashes"), e)).json()).crashes.length, 4);
}

// Streams still work alongside.
globalThis.fetch = async () => new Response(new Uint8Array([1, 2, 3]), { status: 200, headers: { "Content-Type": "audio/aacp" } });
assert.equal((await worker.fetch(new Request(R + "/1"), e)).status, 200);

console.log("report tests passed");
