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

// Streams still work alongside.
globalThis.fetch = async () => new Response(new Uint8Array([1, 2, 3]), { status: 200, headers: { "Content-Type": "audio/aacp" } });
assert.equal((await worker.fetch(new Request(R + "/1"), e)).status, 200);

console.log("report tests passed");
