// Run: node tests/web-ticker.test.js
const assert = require("node:assert/strict");
const L = require("../docs/logic.js");
const at = new Date("2026-12-25T12:57:00Z");
assert.equal(L.timeLine(at, L.clockById("india")), "FRI 25 DEC · 6:27 PM IST");
assert.match(L.timeLine(at, L.clockById("local")), /^FRI 25 DEC · \d+:57 [AP]M LOCAL$/);

// A stand-in page: every letter is 10 wide.
globalThis.getComputedStyle = () => ({ paddingLeft: "0px", paddingRight: "0px" });
globalThis.document = { createElement: () => ({ style: {}, textContent: "", get offsetWidth() { return this.textContent.length * 10; }, get scrollWidth() { return this.offsetWidth; } }) };
const box = (width) => ({ clientWidth: width, classList: { add() {} }, replaceChildren(e) { this.line = e; } });
const { ticker } = require("../docs/ticker.js");

let b = box(300), t = ticker(b);
t.still("FRI 25 DEC · 6:27 PM IST", "6:27 PM IST"); assert.equal(b.line.textContent, "FRI 25 DEC · 6:27 PM IST");
b.clientWidth = 150; t.still("FRI 25 DEC · 6:27 PM IST", "6:27 PM IST"); assert.equal(b.line.textContent, "6:27 PM IST");
// Scrolling: two equal halves, each at least as long as the window.
t.run(["News", "More"]);
const text = b.line.textContent, half = text.slice(0, text.length / 2);
assert.equal(half + half, text); assert.ok(half.length * 10 >= 150); assert.match(b.line.className, /run/); assert.ok(parseFloat(b.line.style.animationDuration) > 0);
t.still("OK"); assert.equal(b.line.className, "tick-line"); assert.equal(b.line.style.animationDuration, "");
console.log("web ticker tests passed");
