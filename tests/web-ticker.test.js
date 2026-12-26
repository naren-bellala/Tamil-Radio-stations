// Run: node tests/web-ticker.test.js
const assert = require("node:assert/strict");
const L = require("../docs/logic.js");
const at = new Date("2026-12-25T12:57:00Z");
assert.equal(L.timeLine(at, L.clockById("india")), "FRI 25 DEC · 6:27 PM IST");
assert.match(L.timeLine(at, L.clockById("local")), /^FRI 25 DEC · \d+:57 [AP]M LOCAL$/);

// A stand-in page: every letter is 10 wide.
globalThis.getComputedStyle = () => ({ paddingLeft: "0px", paddingRight: "0px" });
globalThis.document = { createElement: () => ({ style: { setProperty() {} }, textContent: "", get offsetWidth() { return this.textContent.length * 10; }, get scrollWidth() { return this.offsetWidth; } }) };
const box = (width) => ({ clientWidth: width, classList: { add() {} }, replaceChildren(e) { this.line = e; } });
const { ticker, rota } = require("../docs/ticker.js");

let b = box(300), t = ticker(b);
t.still("FRI 25 DEC · 6:27 PM IST", "6:27 PM IST"); assert.equal(b.line.textContent, "FRI 25 DEC · 6:27 PM IST");
b.clientWidth = 150; t.still("FRI 25 DEC · 6:27 PM IST", "6:27 PM IST"); assert.equal(b.line.textContent, "6:27 PM IST");
assert.equal(t.pass("x".repeat(20)), (150 + 200) / 10 / 8 * 1000); assert.match(b.line.className, /pass/);
t.still("OK"); assert.equal(b.line.className, "tick-line"); assert.equal(b.line.style.animationDuration, "");

// The pages: 27 min left on the timer shows as 27, and the last minute as 1.
const station = { id: "a", shows: [{ name: "Late", rj: "RJ X", days: [5], start: 1200, end: 1260 }] };
const india = L.clockById("india");
assert.deepEqual(L.tickerPages(station, at, india, null).map((p) => p.text), ["FRI 25 DEC · 6:27 PM IST", "Next: Late at 8:00 PM · RJ X"]);
assert.equal(L.tickerPages(station, at, L.clockById("local"), null)[1].text, "Next: Late at 8:00 PM IST · RJ X");
assert.equal(L.tickerPages(station, at, india, null)[1].short, "Next: 8:00 PM");
assert.equal(L.tickerPages(station, at, india, +at + 27 * 60000)[2].text, "SLEEP IN 27 MIN");
assert.equal(L.tickerPages(station, at, india, +at + 5000)[2].text, "SLEEP IN 1 MIN");
assert.deepEqual(L.tickerPages({ id: "a", shows: [] }, at, india, null).map((p) => p.id), ["time"]);

// In turn; a new page goes at once; one that goes away gives way to the time.
let seen = [], visible = true;
const r = rota({ visible: () => visible, still: (x) => { if (seen.at(-1) !== x) seen.push(x); }, pass: (x) => { seen.push(`>${x}`); return 3000; } });
const P = (...ids) => ids.map((id) => (id[0] === "n" ? { id, text: id, pass: true } : { id, text: id, ms: id === "time" ? 15000 : 8000 }));
r.show(P("time", "n1"), 0); r.show(P("time", "n1"), 14999); assert.deepEqual(seen, ["time"]);
r.show(P("time", "n1"), 15000); r.show(P("time", "n1"), 17999); assert.deepEqual(seen, ["time", ">n1"]);
r.show(P("time", "n1"), 18000); assert.equal(seen.at(-1), "time");
r.show(P("time", "n1", "sleep"), 19000); assert.equal(seen.at(-1), "sleep");
r.show(P("time", "n1"), 20000); assert.equal(seen.at(-1), "time");
r.show(P("time", "n2"), 21000); assert.equal(seen.at(-1), ">n2");                // another station
visible = false; r.show(P("time", "n2"), 22000); visible = true; r.show(P("time", "n2"), 23000); assert.equal(seen.at(-1), "time");
r.show(P("time"), 60000); r.show(P("time"), 90000); assert.equal(seen.at(-1), "time");
console.log("web ticker tests passed");
