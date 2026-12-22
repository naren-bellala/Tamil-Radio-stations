// Run: node tests/web-logic.test.js   (checks the web player against the Android test cases)
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const L = require("../docs/logic.js");

const ctx = { window: {} };
vm.runInNewContext(fs.readFileSync(path.join(__dirname, "../docs/data.js"), "utf8"), ctx);
const st = Object.fromEntries(ctx.window.TR_STATIONS.map((s) => [s.id, s]));

// India time -> Date. 2026-12-07 is a Monday.
const ist = (day, h, m = 0) => new Date(Date.UTC(2026, 11, day, h, m) - 330 * 60000);
const cur = (id, d) => (L.currentShow(st[id], d) || {}).name || null;

// Same cases as ScheduleTest.kt
assert.equal(cur("radio-mirchi", ist(7, 8, 30)), "Hello Chennai");
assert.equal(cur("radio-mirchi", ist(7, 12)), "12 to 2 with Mirchi Ash");
assert.equal(cur("radio-mirchi", ist(7, 22)), "The Late Night Show");
assert.equal(cur("radio-mirchi", ist(11, 18)), "Semma Evening");
assert.equal(cur("radio-mirchi", ist(11, 20)), "Club Mirchi");
assert.equal(cur("suryan-fm", ist(7, 17, 30)), "Chennai 360");
assert.equal(cur("suryan-fm", ist(7, 16)), "Dishyum Dishyum");
assert.equal(cur("suryan-fm", ist(7, 20)), null);
assert.equal(cur("radio-mirchi", ist(13, 10)), null);
assert.equal(cur("radio-mirchi", ist(7, 3)), null);
assert.equal(cur("hello-fm", ist(7, 23, 30)), "Raakozhi");
assert.equal(cur("hello-fm", ist(8, 1, 30)), "Raakozhi");
assert.equal(cur("hello-fm", ist(8, 2)), null);
assert.equal(cur("radio-city", ist(8, 0, 30)), "Love Guru");
assert.equal(cur("radio-city", ist(7, 0, 30)), null);
assert.equal(cur("radio-city", ist(13, 0, 30)), "Love Guru");
assert.equal(cur("big-fm", ist(7, 11)), "BIG Madras Café");
assert.equal(cur("big-fm", ist(13, 21)), "BIG Unplugged");
assert.equal(cur("radio-city", ist(12, 19)), "Radio City Top 25");
assert.equal(cur("radio-city", ist(12, 17, 15)), "Freedom Hour");
assert.equal(cur("hello-fm", ist(13, 6)), "Aathi Soodi");

assert.equal(L.nextLabel(st["suryan-fm"], ist(7, 8, 15)), "Next: Blade No. 1 at 9:00 AM");
assert.equal(L.nextLabel(st["radio-mirchi"], ist(12, 23)), "Next: Hello Chennai Mon at 7:00 AM");
assert.equal(L.nextLabel(st["suryan-fm"], ist(7, 22)), "Next: Degree Kaapi Show tomorrow at 7:00 AM");
// Progress through the show on air (for the station list on wide screens).
const club = st["radio-mirchi"].shows.find((x) => x.name === "Club Mirchi");
assert.equal(L.showProgress(club, ist(1, 21, 30)), 0.5);           // 7 PM to midnight
const late = { start: 23 * 60, end: 26 * 60 };                         // 11 PM to 2 AM
assert.equal(L.showProgress(late, ist(2, 0, 30)), 0.5);              // after midnight
assert.equal(L.showProgress(late, ist(1, 23, 0)), 0);
assert.equal(L.formatTime(0), "12:00 AM");
assert.equal(L.formatTime(12 * 60 + 5), "12:05 PM");

// Colours: HSL round trip, and white text readable (>= 4.5:1) on every gradient.
for (const hex of [0xd32f2f, 0xffd600, 0x1565c0, 0x0d1b5e, 0x808080, 0xffffff, 0x000000]) {
  const rgb = [hex >> 16 & 255, hex >> 8 & 255, hex & 255];
  assert.deepEqual(L.fromHsl(...L.toHsl(...rgb)), rgb);
}
const lum = (rgb) => { const f = (c) => { c /= 255; return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
  return 0.2126 * f(rgb[0]) + 0.7152 * f(rgb[1]) + 0.0722 * f(rgb[2]); };
for (const rgb of [[0xb7,0x1c,0x1c],[0xff,0xd6,0],[0xff,0xc1,0x07],[0x15,0x65,0xc0],[0x0d,0x1b,0x5e],[0,0xe6,0x76],[255,255,255]]) {
  for (const c of L.gradientFor(rgb)) assert.ok(1.05 / (lum(c) + 0.05) >= 4.5, `contrast for ${rgb}`);
}
// primaryColor: mostly-red image -> red; white image with a blue patch -> blue.
const img = (fill, n, patch, k) => { const a = []; for (let i = 0; i < n; i++) a.push(...(i < k ? patch : fill), 255); return a; };
assert.deepEqual(L.primaryColor(img([200, 20, 20], 100, [255, 255, 255], 10)), [200, 20, 20]);
assert.deepEqual(L.primaryColor(img([255, 255, 255], 100, [20, 60, 200], 30)), [20, 60, 200]);
// Approved changes from the relay, laid over the built-in schedule.
{
  const big = ctx.window.TR_STATIONS.find((x) => x.id === "big-fm");
  const changes = [
    // Weekdays: BIG Madras Café (10 AM) now ends at 11:30.
    { station: "big-fm", days: [1, 2, 3, 4, 5], replaces: 600, name: "BIG Madras Café", rj: "RJ V", start: 600, end: 690 },
    // Sunday: Time Pass (12 PM) is gone.
    { station: "big-fm", days: [7], replaces: 720, name: "" },
    // Saturday: a new late show past midnight.
    { station: "big-fm", days: [6], replaces: null, name: "Night Drive", rj: "", start: 1410, end: 1500 },
    // Nonsense is skipped.
    { station: "nope", days: [1], name: "X", start: 0, end: 60 },
    { station: "big-fm", days: [], name: "X", start: 0, end: 60 },
    { station: "big-fm", days: [1], name: "X", start: 60, end: 60 },
    { station: "big-fm", days: [1], name: "" },
  ];
  const after = L.applyChanges(ctx.window.TR_STATIONS, changes);
  const b = after.find((x) => x.id === "big-fm");
  const fri = L.daySchedule(b, 5).map((x) => `${x.name} ${x.start}-${x.end} ${x.rj}`);
  assert.ok(fri.includes("BIG Madras Café 600-690 RJ V"), fri.join("; "));
  assert.equal(fri.filter((x) => x.startsWith("BIG Madras Café")).length, 1, "the old one is off Friday");
  assert.ok(!L.daySchedule(b, 7).some((x) => x.name === "Time Pass"));
  assert.ok(L.daySchedule(b, 6).some((x) => x.name === "Night Drive" && x.end === 1500));
  // Night Drive is on air at 12:30 AM Sunday morning (it started Saturday).
  assert.equal(L.currentShow(b, ist(13, 0, 30)).name, "Night Drive");
  // Other stations, and the original list, are untouched.
  const J = JSON.stringify;
  assert.equal(J(after.find((x) => x.id === "hello-fm")), J(ctx.window.TR_STATIONS.find((x) => x.id === "hello-fm")));
  assert.ok(big.shows.some((x) => x.name === "Time Pass" && x.days.includes(7)));
  assert.equal(J(L.applyChanges(ctx.window.TR_STATIONS, null)), J(ctx.window.TR_STATIONS));
  // A show added at a listed show's start takes its place that day: Night Drive, not Club Mirchi
  // (7 PM - 12 AM), on Saturdays.
  const m = L.applyChanges(ctx.window.TR_STATIONS, [
    { station: "radio-mirchi", days: [6], replaces: null, name: "Night Drive", rj: "", start: 1140, end: 1440 },
  ]).find((x) => x.id === "radio-mirchi");
  assert.deepEqual(L.daySchedule(m, 6).filter((x) => x.start === 1140).map((x) => x.name).join(), "Night Drive");
  assert.equal(L.currentShow(m, ist(19, 20, 0)).name, "Night Drive", "Saturday 8 PM");
  assert.equal(L.currentShow(m, ist(18, 20, 0)).name, "Club Mirchi", "Friday 8 PM");
}
// Times for correcting a show in the Schedules tab.
assert.equal(L.toClock(420), "07:00"); assert.equal(L.toClock(1560), "02:00"); assert.equal(L.toClock(1439), "23:59");
assert.deepEqual(L.slotFrom(5, "07:00", "09:30"), { day: 5, start: 420, end: 570 });
assert.deepEqual(L.slotFrom(6, "23:00", "02:00"), { day: 6, start: 1380, end: 1560 });
assert.deepEqual(L.slotFrom(3, "23:00", "00:00"), { day: 3, start: 1380, end: 1440 });
assert.equal(L.slotFrom(1, "07:00", "07:00"), null);
assert.equal(L.slotFrom(1, "", "07:00"), null);
assert.equal(L.slotFrom(1, "25:00", "07:00"), null);
// Next show with its RJ.
assert.match(L.nextLabel(st["suryan-fm"], ist(7, 8, 15), true), /^Next: Blade No\. 1 at 9:00 AM · RJ \S/);

// Day schedule: in start order; an overlapped show ends where the later one starts.
const fri = L.daySchedule(st["radio-mirchi"], 5);
const semma = fri.find((x) => x.name === "Semma Evening"), clubFri = fri.find((x) => x.name === "Club Mirchi");
assert.equal(semma.end, clubFri.start);
assert.ok(fri.every((x, i) => i === 0 || fri[i - 1].start <= x.start));
assert.equal(L.daySchedule(st["radio-mirchi"], 7).length, 0);         // Sunday: none listed
assert.equal(L.formatRange(420, 660), "7:00 – 11:00 AM");
assert.equal(L.formatRange(1380, 1560), "11:00 PM – 2:00 AM");
assert.equal(L.formatRange(660, 780), "11:00 AM – 1:00 PM");

// Sleep timer: minutes from now, or to the end of the show (past midnight too).
const t0 = ist(8, 0, 30);
assert.equal(L.sleepDeadline(t0, 30, null) - t0.getTime(), 30 * 60000);
assert.equal(L.sleepDeadline(t0, "show", L.currentShow(st["hello-fm"], t0)) - t0.getTime(), 90 * 60000);
assert.equal(L.sleepDeadline(t0, "show", null), null);

// Radio look: same cases as RadioMathTest.kt and RadioSoundsTest.kt.
const titles = Array.from(ctx.window.TR_STATIONS, (s) => s.title);
const order = L.dialOrder(titles);
assert.equal(L.frequency("Radio Mirchi 98.3"), 98.3);
assert.equal(L.frequency("Suryan 93.5 FM"), 93.5);
assert.equal(L.frequency("x"), null);
assert.deepEqual(order, [2, 3, 1, 0, 4]);
assert.ok(Math.abs(L.stopFraction(0, 5) - 1 / 6) < 1e-9 && Math.abs(L.stopFraction(4, 5) - 5 / 6) < 1e-9);
assert.equal(L.tuneSteps(39), 0); assert.equal(L.tuneSteps(80), 2); assert.equal(L.tuneSteps(-41), -1);
assert.equal(L.radioStep(order, 3, -1), 2);
assert.equal(L.radioStep(order, 2, -1), 2);
assert.equal(L.radioStep(order, 4, 1), 4);
assert.equal(L.radioStep(order, 1, 1), 0);
assert.equal(L.radioStep(order, 2, 9), 4);
for (const max of [15, 100]) for (let v = 0; v <= max; v++) assert.equal(L.volumeFromAngle(L.angleFromVolume(v, max), max), v);
assert.equal(L.angleFromVolume(0, 100), -135); assert.equal(L.angleFromVolume(100, 100), 135);
assert.equal(L.volumeFromAngle(-500, 100), 0); assert.equal(L.volumeFromAngle(500, 100), 100);
assert.ok(L.volumeTick(0, 7, 100)); assert.ok(!L.volumeTick(0, 5, 100));

// Settings: unknown values fall back to the defaults.
// The set that reads larger is the one shown (RadioStageTest.kt has the same cases).
const phoneSet = { w: 390, h: 740 }, wideSet = { w: 1140, h: 632 };
for (const [w, h, form] of [[390, 780, "phone"], [360, 560, "phone"], [844, 390, "wide"], [1440, 900, "wide"], [768, 1024, "phone"], [1024, 768, "wide"], [2560, 1080, "wide"]]) {
  const f = L.stageFit(w, h, phoneSet, wideSet), s = f.form === "phone" ? phoneSet : wideSet;
  assert.equal(f.form, form, `${w}x${h}`);
  assert.ok(s.w * f.scale <= w + 1e-6 && s.h * f.scale <= h + 1e-6);
}
// A meter's scale stays inside its window at both ends of the needle's swing.
for (const [w, h] of [[144.7, 48.2], [134.7, 82.4]]) {
  const m = L.meterShape(w, h), a = m.swing * Math.PI / 180;
  assert.ok(Math.sin(a) * m.radius <= w * 0.41 && m.pivot - Math.cos(a) * m.radius < h);
}

assert.deepEqual(L.THEMES.map((t) => [t.id, t.label]), [["modern", "Modern"], ["radio", "Radio"]]);
assert.equal(L.themeById("radio").id, "radio");
assert.equal(L.themeById("neon").id, "modern");
assert.equal(L.themeById(null).id, "modern");
assert.deepEqual(L.CLOCKS.map((c) => c.label), ["India time", "Your local time"]);
assert.equal(L.clockById(null).id, "india");
assert.equal(L.clockById("local").zone, undefined);
assert.equal(L.clockById("india").zone, "Asia/Kolkata");

// Sounds: short, quiet, end silently, same every time.
for (const kind of L.SOUND_KINDS) {
  const s = L.synth(kind, 44100);
  assert.ok(s.length >= 100 && s.length <= 4410, `${kind} length ${s.length}`);
  const peak = Math.max(...Array.from(s, Math.abs));
  assert.ok(peak <= 0.6 && peak > 0.05, `${kind} peak ${peak}`);
  assert.ok(Math.abs(s[s.length - 1]) < 0.01, `${kind} ends at ${s[s.length - 1]}`);
}
assert.deepEqual(Array.from(L.synth("clack", 44100)), Array.from(L.synth("clack", 44100)));

console.log("web logic tests passed");
