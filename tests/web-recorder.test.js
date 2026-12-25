// Run: node tests/web-recorder.test.js   (the web player's recorder, against a made-up stream)
const assert = require("node:assert/strict");
const R = require("../docs/recorder.js");
const L = require("../docs/logic.js");

const wait = (ms) => new Promise((r) => setTimeout(r, ms));
/** A stream that sends `count` chunks of 1000 bytes, then ends, breaks or just waits. */
function station({ count = 3, then = "wait", type = "audio/aac", status = 200 } = {}) {
  const calls = { aborted: false };
  const fetcher = async (url, { signal }) => {
    calls.url = url;
    let c;
    const body = new ReadableStream({ start(x) {
      c = x;
      for (let i = 0; i < count; i++) c.enqueue(new Uint8Array(1000).fill(i));
      if (then === "end") c.close();
    } });
    if (then === "break") setTimeout(() => c.error(new Error("network")), 30);
    signal.addEventListener("abort", () => { calls.aborted = true; c.error(new DOMException("stopped", "AbortError")); });
    return new Response(body, { status, headers: { "Content-Type": type } });
  };
  return { fetcher, calls };
}
function recorder(s, more = {}) {
  const done = [];
  const phases = [];
  const r = R.create({ onChange: (x) => { if (phases.at(-1) !== x.phase) phases.push(x.phase); }, onDone: (saved, note) => done.push({ saved, note }), fetcher: s.fetcher, ...more });
  return { r, done, phases };
}

(async () => {
  // Stopped by hand: everything received is kept, byte for byte, and the connection is closed.
  let s = station(), t = recorder(s);
  t.r.start(1, "http://x/2", "Name");
  await wait(20);
  t.r.start(2, "http://x/3", "Other");           // already recording: ignored
  assert.equal(t.r.state.station, 1);
  t.r.stop();
  await wait(20);
  assert.deepEqual(t.phases, ["connecting", "recording", "idle"]);
  assert.equal(s.calls.aborted, true);
  assert.equal(t.done.length, 1);
  assert.equal(t.done[0].note, "");
  assert.equal(t.done[0].saved.name, "Name.aac");
  const got = new Uint8Array(await t.done[0].saved.blob.arrayBuffer());
  assert.equal(got.length, 3000);
  assert.deepEqual([got[0], got[1500], got[2999]], [0, 1, 2]);

  // MP3 stations get .mp3. The stream ending or breaking keeps what came.
  s = station({ then: "end", type: "audio/mpeg" }); t = recorder(s);
  t.r.start(0, "u", "A"); await wait(20);
  assert.equal(t.done[0].saved.name, "A.mp3");
  assert.match(t.done[0].note, /stopped sending/);
  s = station({ then: "break" }); t = recorder(s);
  t.r.start(0, "u", "A"); await wait(80);
  assert.match(t.r.state.note, /dropped/);

  // The time limit ends it.
  let now = 1000;
  s = station(); t = recorder(s, { clock: () => now, limitMs: 5000 });
  t.r.start(0, "u", "A"); await wait(20);
  now += 6000; await wait(600);
  assert.match(t.done[0].note, /1-hour limit/);
  assert.equal(t.done[0].saved.ms, 5000);

  // Nothing to save: no file, and it says why. Stopping before anything came is silent.
  s = station({ status: 502 }); t = recorder(s);
  t.r.start(0, "u", "A"); await wait(20);
  assert.equal(t.done.length, 0);
  assert.match(t.r.state.note, /isn't answering/);
  s = station({ count: 0 }); t = recorder(s);
  t.r.start(0, "u", "A"); await wait(20); t.r.stop(); await wait(20);
  assert.equal(t.done.length, 0);
  assert.equal(t.r.state.note, "");
  assert.equal(t.r.state.phase, "idle");

  // Labels and names.
  assert.equal(L.duration(754000), "12:34");
  assert.equal(L.duration(3600000), "60:00");
  assert.equal(L.fileSize(870400), "850 KB");
  assert.equal(L.fileSize(11.2 * 1048576), "11.2 MB");
  assert.equal(L.recordingName("Suryan 93.5 FM", "Iniya Iravu", new Date(Date.UTC(2026, 11, 18, 16, 13))), "Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43");
  assert.equal(L.recordingName("Big FM 92.7", "12/2: Hits?", new Date(Date.UTC(2026, 11, 18, 20, 0))), "Big FM 92.7 - 122 Hits - 2026-12-19 01.30");
  assert.equal(L.recordingName("Big FM 92.7", undefined, new Date(Date.UTC(2026, 11, 18, 20, 0))), "Big FM 92.7 - 2026-12-19 01.30");
  console.log("web recorder tests passed");
})().catch((e) => { console.error(e); process.exit(1); });
