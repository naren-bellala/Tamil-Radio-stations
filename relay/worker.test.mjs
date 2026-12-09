// Run: node relay/worker.test.mjs   (no dependencies; Node 18+)
import assert from "node:assert/strict";
import worker, { firstFrame } from "./worker.js";

const calls = [];
globalThis.fetch = async (url, init) => {
  calls.push({ url, init });
  if (url.endsWith("/9")) throw new Error("should never be called");
  if (url.endsWith("/4")) return new Response("down", { status: 503 });
  return new Response(new Uint8Array([0xff, 0xf1, 1, 2, 3]), /* too short to align: passed through as-is */ {
    status: 200, headers: { "Content-Type": "audio/aacp" },
  });
};
const req = (path, method = "GET") => new Request("https://relay.example.workers.dev" + path, { method });

let r = await worker.fetch(req("/1"));
assert.equal(r.status, 200);
assert.equal(r.headers.get("Content-Type"), "audio/aac");
assert.equal(r.headers.get("Access-Control-Allow-Origin"), "*");
assert.deepEqual([...new Uint8Array(await r.arrayBuffer())], [0xff, 0xf1, 1, 2, 3]);
assert.equal(calls[0].url, "http://radios.crabdance.com:8002/1");
assert.equal(calls[0].init.headers["Icy-MetaData"], "0");

for (const bad of ["/", "/9", "/http://evil.example/", "/6", "/01"]) {
  const before = calls.length;
  assert.equal((await worker.fetch(req(bad))).status, 404, bad);
  assert.equal(calls.length, before, "no upstream call for " + bad);
}
assert.equal((await worker.fetch(req("/2?t=123"))).status, 200);   // cache-buster is fine
assert.equal((await worker.fetch(req("/4"))).status, 502);
assert.equal((await worker.fetch(req("/2", "POST"))).status, 405);
assert.equal((await worker.fetch(req("/2", "OPTIONS"))).status, 204);
const head = await worker.fetch(req("/3", "HEAD"));
assert.equal(head.status, 200);
assert.equal(head.body, null);

// ---- Frame alignment: streams join mid-frame; the browser needs a clean start. ----
// ADTS (AAC) frame: 7-byte header with the frame length in it.
const adts = (len) => { const f = new Uint8Array(len).fill(0x11);
  f.set([0xff, 0xf1, 0x50 | (7 << 2) | 0, 0x80 | ((len >> 11) & 3), (len >> 3) & 0xff, ((len & 7) << 5) | 0x1f, 0xfc]); return f; };
// MP3 frame: MPEG-1 Layer III, 128 kbps, 44.1 kHz, no padding = 417 bytes.
const mp3 = () => { const f = new Uint8Array(417).fill(0x22); f.set([0xff, 0xfb, 0x90, 0x64]); return f; };
const cat = (...parts) => { const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let i = 0; for (const p of parts) { out.set(p, i); i += p.length; } return out; };
// A partial frame tail that even contains a fake sync word.
const junk = new Uint8Array([9, 0xff, 0xf1, 0x50, 0x80, 0x00, 0x1f, 0xfc, 3, 4, 0xff, 0xfb, 7]);

const aacStream = cat(junk, adts(300), adts(310), adts(290), adts(305));
assert.equal(firstFrame(aacStream), junk.length);
const mp3Stream = cat(junk, mp3(), mp3(), mp3(), mp3());
assert.equal(firstFrame(mp3Stream), junk.length);
assert.equal(firstFrame(cat(adts(300), adts(300), adts(300))), 0);
assert.equal(firstFrame(new Uint8Array([1, 2, 3])), -1);              // need more data
assert.equal(firstFrame(cat(junk, adts(300))), -1);                   // one frame isn't proof

// Through the Worker, arriving in small network-sized chunks.
const chunked = (bytes, size) => new ReadableStream({ start(c) { for (let i = 0; i < bytes.length; i += size) c.enqueue(bytes.slice(i, i + size)); c.close(); } });
for (const [stream, type] of [[aacStream, "audio/aacp"], [mp3Stream, "audio/mpeg"]]) {
  globalThis.fetch = async () => new Response(chunked(stream, 97), { status: 200, headers: { "Content-Type": type } });
  const got = new Uint8Array(await (await worker.fetch(req("/1"))).arrayBuffer());
  assert.deepEqual(got, stream.slice(junk.length), type + " starts on a frame");
}
// Not audio we recognise: pass it through untouched rather than drop it.
const odd = new Uint8Array(70000).map((_, i) => i % 251);
globalThis.fetch = async () => new Response(chunked(odd, 4096), { status: 200, headers: { "Content-Type": "audio/aac" } });
assert.deepEqual(new Uint8Array(await (await worker.fetch(req("/1"))).arrayBuffer()), odd);

console.log("relay tests passed");
