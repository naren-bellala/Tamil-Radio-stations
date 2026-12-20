// Run: node relay/worker.test.mjs   (no dependencies; Node 18+)
import assert from "node:assert/strict";
import worker, { firstFrame, audioConfig } from "./worker.js";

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

// ---- /<channel>.mp4: the AAC audio as fragmented MP4, for Cast speakers. ----
// Top-level boxes, and the boxes inside one.
const boxes = (d, from = 0, to = d.length) => { const out = []; const v = new DataView(d.buffer, d.byteOffset);
  for (let at = from; at + 8 <= to;) { const n = v.getUint32(at); out.push({ type: String.fromCharCode(...d.subarray(at + 4, at + 8)), at, n }); at += n; } return out; };
const hex = (d) => [...d].map((b) => b.toString(16).padStart(2, "0")).join("");
assert.equal(hex(audioConfig(1, 7, 2, true)), "2b920800", "HE-AAC: SBR, 22.05 kHz core, stereo, 44.1 kHz out, AAC-LC");
assert.equal(hex(audioConfig(1, 7, 2, false)), "1390", "AAC-LC, 22.05 kHz, stereo");
{
  // 100 frames of different sizes, some with a CRC (9-byte header), joined mid-frame.
  const frames = Array.from({ length: 100 }, (_, i) => {
    const f = adts(200 + (i % 7) * 13);
    for (let j = 7; j < f.length; j++) f[j] = (i + j) & 255;
    if (i % 10 === 3) { f[1] = 0xf0; }                 // protection_absent = 0: header is 9 bytes
    return f;
  });
  const payload = (f) => f.subarray(f[1] & 1 ? 7 : 9);
  globalThis.fetch = async () => new Response(chunked(cat(junk, ...frames), 97), { status: 200, headers: { "Content-Type": "audio/aacp" } });
  const res = await worker.fetch(req("/1.mp4"));
  assert.equal(res.headers.get("Content-Type"), "audio/mp4");
  const got = new Uint8Array(await res.arrayBuffer());
  const top = boxes(got);
  assert.deepEqual(top.map((b) => b.type), ["ftyp", "moov", "moof", "mdat", "moof", "mdat"], "header, then 2-second fragments (43 frames)");
  assert.ok(hex(got.subarray(top[1].at, top[1].at + top[1].n)).includes("05042b920800"), "moov says HE-AAC");
  const v = new DataView(got.buffer);
  const all = [];
  for (const [f, moof] of [[0, top[2]], [1, top[4]]]) {
    const mdat = top[3 + 2 * f];
    const traf = boxes(got, moof.at + 8, moof.at + moof.n).find((b) => b.type === "traf");
    const inner = boxes(got, traf.at + 8, traf.at + traf.n);
    const tfdt = inner.find((b) => b.type === "tfdt"), trun = inner.find((b) => b.type === "trun");
    assert.equal(v.getUint32(tfdt.at + 16), f * 43 * 2048, "times run on");
    assert.equal(v.getUint32(trun.at + 12), 43);
    assert.equal(v.getUint32(trun.at + 16), mdat.at + 8 - moof.at, "data offset points into the mdat");
    for (let i = 0; i < 43; i++) assert.equal(v.getUint32(trun.at + 20 + 4 * i), payload(frames[f * 43 + i]).length);
    all.push(got.subarray(mdat.at + 8, mdat.at + mdat.n));
  }
  assert.deepEqual(cat(...all), cat(...frames.slice(0, 86).map(payload)), "the audio, copied without ADTS headers");
  // An MP3 station's .mp4 is its MP3, as before; unknown names are still refused.
  globalThis.fetch = async () => new Response(chunked(mp3Stream, 97), { status: 200, headers: { "Content-Type": "audio/mpeg" } });
  assert.deepEqual(new Uint8Array(await (await worker.fetch(req("/2.mp4"))).arrayBuffer()), mp3Stream.slice(junk.length));
  for (const bad of ["/9.mp4", "/1.mp3", "/.mp4", "/1.mp4.mp4"]) assert.equal((await worker.fetch(req(bad))).status, 404, bad);
}

console.log("relay tests passed");
