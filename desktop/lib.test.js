const assert = require("node:assert/strict");
const { SIZES, windowSize, keepOnScreen, fileFor, opensOutside } = require("./lib.js");
const main = { x: 0, y: 25, width: 1440, height: 800 }, size = windowSize("medium");
assert.deepEqual(size, { width: 800, height: 624 });
assert.deepEqual(windowSize("nonsense"), size);
assert.ok(Object.keys(SIZES).every((k) => windowSize(k).height < windowSize(k).width));
assert.deepEqual(keepOnScreen({ x: null, y: null }, size, [main], main), { x: 624, y: 185 });          // first run
assert.deepEqual(keepOnScreen({ x: -300, y: 100 }, size, [main], main), { x: -300, y: 100 });          // partly off: left there
assert.deepEqual(keepOnScreen({ x: 1700, y: 100 }, size, [main], main), { x: 624, y: 185 });           // its screen has gone
assert.deepEqual(keepOnScreen({ x: 1700, y: 100 }, size, [main, { x: 1440, y: 0, width: 1920, height: 1080 }], main), { x: 1700, y: 100 });
assert.equal(fileFor("/p", "app://vaanoli/"), "/p/index.html");
assert.equal(fileFor("/p", "app://vaanoli/radio/wide.webp?v=5"), "/p/radio/wide.webp");
assert.equal(fileFor("/p", "app://vaanoli/..%2f..%2fetc/passwd"), null);
assert.ok(opensOutside("https://www.youtube.com/x") && !opensOutside("file:///etc/passwd") && !opensOutside("javascript:1"));
console.log("desktop tests passed");
