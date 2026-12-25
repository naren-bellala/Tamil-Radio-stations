// Run: node tests/web-song.test.js
const assert = require("node:assert/strict");
const S = require("../docs/song.js"), L = require("../docs/logic.js");

assert.deepEqual(S.songOf({ title: " Hukum ", artist: "Anirudh", album: null, year: 2023 }), { title: "Hukum", artist: "Anirudh", album: "", year: "2023" });
for (const bad of [null, undefined, {}, { title: "" }, { title: 5 }]) assert.equal(S.songOf(bad), null);
const song = { title: "Hukum", artist: "Anirudh", album: "Jailer", year: "2023" };
assert.deepEqual(S.songParts(song), ["♪ Hukum", "Anirudh", "Jailer", "2023"]);
assert.deepEqual(S.songParts({ ...song, artist: "", album: "hukum", year: "" }), ["♪ Hukum"]);
assert.equal(S.songLinks({ ...song, title: "A & B" }).youtube, "https://www.youtube.com/results?search_query=A%20%26%20B%20Anirudh");

const at = new Date("2026-12-25T12:57:00Z");
assert.equal(L.timeLine(at, L.clockById("india")), "FRI 25 DEC · 6:27 PM IST");
assert.match(L.timeLine(at, L.clockById("local")), /^FRI 25 DEC · \d+:57 [AP]M LOCAL$/);

(async () => {
  let timers = new Map(), id = 0, seen = [], reply, calls = 0;
  const later = (f, ms) => { timers.set(++id, { f, ms }); return id; }, never = (t) => timers.delete(t);
  const fire = (ms) => { for (const [k, t] of [...timers]) if (t.ms === ms) { timers.delete(k); t.f(); } };
  const json = (body, ok = true) => ({ ok, json: async () => body });
  const make = () => { timers = new Map(); seen = []; calls = 0; return S.create({ later, never, onChange: (s) => seen.push(s.phase), fetcher: (u, o) => { calls++; assert.equal(o.method, "POST"); return reply(o); } }); };

  // Found: shown for a while, then back to the time. A second tap while listening does nothing.
  let c = make(); reply = async () => json({ song });
  const p = c.ask(2, "u"); c.ask(2, "u"); await p;
  assert.equal(calls, 1); assert.deepEqual(seen, ["listening", "song"]); assert.equal(c.state.station, 2); assert.equal(c.state.song.title, "Hukum");
  assert.equal(timers.size, 1); fire(S.SHOW_SONG_MS); assert.equal(c.state.phase, "idle");
  // Not known; the relay's own message; no JSON; offline.
  for (const [f, re] of [[async () => json({ song: null }), /RJ talking/], [async () => json({ error: "Used up." }, false), /^Used up\.$/],
    [async () => ({ ok: false, json: async () => { throw new Error(); } }), /right now/], [async () => { throw new Error("x"); }, /connection/]]) {
    c = make(); reply = f; await c.ask(0, "u"); assert.equal(c.state.phase, "note"); assert.match(c.state.note, re); fire(S.SHOW_NOTE_MS); assert.equal(c.state.phase, "idle");
  }
  // Changing station while it listens: the late answer for the old station is dropped.
  c = make(); let give; reply = (o) => new Promise((ok) => { give = () => ok(json({ song })); o.signal.addEventListener("abort", () => { seen.push("aborted"); }); });
  const late = c.ask(0, "u"); c.clear(); assert.equal(c.state.phase, "idle"); give(); await late;
  assert.equal(c.state.phase, "idle"); assert.deepEqual(seen, ["listening", "aborted", "idle"]); assert.equal(timers.size, 0);
  // Asking again after an answer drops the old answer's timer.
  c = make(); reply = async () => json({ song }); await c.ask(0, "u"); await c.ask(0, "u"); assert.equal(timers.size, 1); assert.equal(c.state.phase, "song");
  console.log("web song tests passed");
})().catch((e) => { console.error(e); process.exit(1); });
