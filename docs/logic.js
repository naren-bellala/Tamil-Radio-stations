// Pure logic for the web player (no page access), shared with tests.
// Mirrors the Android app's Schedule.kt and StationColors.kt.
(function (root) {
  "use strict";

  const IST_OFFSET_MIN = 330; // India has no daylight saving.

  /** India-time weekday (1 = Mon ... 7 = Sun) and minute of day for a JS Date. */
  function istNow(date) {
    const t = new Date(date.getTime() + IST_OFFSET_MIN * 60000);
    const day = t.getUTCDay() === 0 ? 7 : t.getUTCDay();
    return { day, minute: t.getUTCHours() * 60 + t.getUTCMinutes() };
  }

  /** The show on air, or null. Later start wins; past-midnight shows carry over. */
  function currentShow(station, date) {
    const { day, minute } = istNow(date);
    const yesterday = day === 1 ? 7 : day - 1;
    let best = null;
    for (const s of station.shows) {
      if (s.days.includes(day) && minute >= s.start && minute < s.end) {
        if (!best || s.start > best.start) best = s;
      }
    }
    if (best) return best;
    for (const s of station.shows) {
      if (s.days.includes(yesterday) && s.end > 1440 && minute + 1440 < s.end) return s;
    }
    return null;
  }

  const DAY_SHORT = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

  function formatTime(minuteOfDay) {
    const m = minuteOfDay % 1440;
    const h = Math.floor(m / 60), mm = m % 60;
    const h12 = h % 12 === 0 ? 12 : h % 12;
    return `${h12}:${String(mm).padStart(2, "0")} ${h < 12 ? "AM" : "PM"}`;
  }

  /** "Next: Blade No. 1 at 9:00 AM" (with "tomorrow"/weekday when not today, and " · RJ" if withRj), or "". */
  function nextLabel(station, date, withRj = false) {
    const { day, minute } = istNow(date);
    for (let d = 0; d <= 7; d++) {
      const dayNum = ((day - 1 + d) % 7) + 1;
      const starts = station.shows
        .filter((s) => s.days.includes(dayNum) && d * 1440 + s.start > minute)
        .sort((a, b) => a.start - b.start);
      if (starts.length) {
        const s = starts[0];
        const when = d === 0 ? "" : d === 1 ? "tomorrow " : DAY_SHORT[dayNum] + " ";
        return `Next: ${s.name} ${when}at ${formatTime(s.start)}${withRj && s.rj ? ` · ${s.rj}` : ""}`;
      }
    }
    return "";
  }

  // --- Colours -------------------------------------------------------------

  function toHsl(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    const l = (max + min) / 2;
    if (max === min) return [0, 0, l];
    const d = max - min;
    const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    let h;
    if (max === r) h = (g - b) / d + (g < b ? 6 : 0);
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    return [h * 60, s, l];
  }

  function fromHsl(h, s, l) {
    const c = (1 - Math.abs(2 * l - 1)) * s;
    const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
    const m = l - c / 2;
    let rgb;
    if (h < 60) rgb = [c, x, 0];
    else if (h < 120) rgb = [x, c, 0];
    else if (h < 180) rgb = [0, c, x];
    else if (h < 240) rgb = [0, x, c];
    else if (h < 300) rgb = [x, 0, c];
    else rgb = [c, 0, x];
    return rgb.map((v) => Math.min(255, Math.max(0, Math.round((v + m) * 255))));
  }

  /** Same hue, fixed lightness, saturation capped. */
  function shade(rgb, lightness, maxSat = 0.8) {
    const [h, s] = toHsl(rgb[0], rgb[1], rgb[2]);
    return fromHsl(h, Math.min(s, maxSat), lightness);
  }

  /** Background gradient (top, bottom) for a logo colour; white text stays readable. */
  function gradientFor(rgb) {
    return [shade(rgb, 0.27), shade(rgb, 0.09)];
  }

  /**
   * The main colour of an image's pixels (RGBA bytes): the most common colour
   * bucket, or the most vivid one if that's near white/black/grey.
   */
  function primaryColor(pixels) {
    const buckets = new Map();
    for (let i = 0; i < pixels.length; i += 4) {
      if (pixels[i + 3] < 128) continue;
      const key = ((pixels[i] >> 4) << 8) | ((pixels[i + 1] >> 4) << 4) | (pixels[i + 2] >> 4);
      const b = buckets.get(key) || { n: 0, r: 0, g: 0, b: 0 };
      b.n++; b.r += pixels[i]; b.g += pixels[i + 1]; b.b += pixels[i + 2];
      buckets.set(key, b);
    }
    const colours = [...buckets.values()].map((b) => {
      const rgb = [b.r / b.n, b.g / b.n, b.b / b.n].map(Math.round);
      return { n: b.n, rgb, hsl: toHsl(rgb[0], rgb[1], rgb[2]) };
    }).sort((a, b) => b.n - a.n);
    if (!colours.length) return [0x8e, 0x1b, 0x1b];
    const top = colours[0];
    if (top.hsl[1] >= 0.15 && top.hsl[2] >= 0.08 && top.hsl[2] <= 0.92) return top.rgb;
    const vivid = colours
      .map((c) => ({ c, score: c.n * c.hsl[1] * (1 - Math.abs(c.hsl[2] - 0.5) * 2) }))
      .sort((a, b) => b.score - a.score)[0];
    return vivid && vivid.score > 0 ? vivid.c.rgb : top.rgb;
  }

  /** How far through [show] we are at [date], 0..1 (handles shows past midnight). */
  function showProgress(show, date) {
    let m = istNow(date).minute;
    if (m < show.start) m += 1440;            // started yesterday, runs past midnight
    return Math.max(0, Math.min(1, (m - show.start) / (show.end - show.start)));
  }

  /**
   * The day's line-up (1 = Mon ... 7 = Sun), in start order. Where two shows overlap,
   * the later one is on air from its start, so the earlier one is shown ending there.
   */
  function daySchedule(station, day) {
    const list = station.shows.filter((s) => s.days.includes(day)).sort((a, b) => a.start - b.start);
    return list.map((s, i) => {
      const next = list[i + 1];
      return { ...s, end: next && next.start < s.end ? next.start : s.end };
    });
  }

  /** "7:00 – 11:00 AM" or "11:00 PM – 2:00 AM". */
  function formatRange(start, end) {
    const a = formatTime(start), b = formatTime(end);
    const sameHalf = a.slice(-2) === b.slice(-2);
    return `${sameHalf ? a.slice(0, -3) : a} – ${b}`;
  }

  /**
   * The schedule with the owner's approved changes (from the relay's /schedule) laid
   * over it, in order. A change, for one station on some days: the listed show starting
   * at `replaces` comes off those days, then {name, rj, start, end} goes on them (no
   * name: just the removal). Changes that don't make sense are skipped. Doesn't
   * modify `stations`.
   */
  function applyChanges(stations, changes) {
    const out = new Map(stations.map((s) => [s.id, { ...s, shows: s.shows.map((x) => ({ ...x, days: [...x.days] })) }]));
    const int = (n, lo, hi) => Number.isInteger(n) && n >= lo && n <= hi;
    for (const c of Array.isArray(changes) ? changes : []) {
      const st = c && out.get(c.station);
      if (!st || !Array.isArray(c.days) || !c.days.length || !c.days.every((d) => int(d, 1, 7))) continue;
      const replaces = int(c.replaces, 0, 1439) ? c.replaces : null;
      const adds = typeof c.name === "string" && c.name.length > 0;
      if (adds && !(int(c.start, 0, 1439) && int(c.end, 1, 2880) && c.end > c.start)) continue;
      if (!adds && replaces === null) continue;
      // The listed show it replaces, and any at the new start: a show there takes its place.
      const gone = (x) => x.start === replaces || (adds && x.start === c.start);
      st.shows = st.shows
        .map((x) => (gone(x) ? { ...x, days: x.days.filter((d) => !c.days.includes(d)) } : x))
        .filter((x) => x.days.length);
      if (adds) st.shows.push({ name: c.name, rj: typeof c.rj === "string" ? c.rj : "", days: [...c.days], start: c.start, end: c.end });
    }
    return stations.map((s) => out.get(s.id));
  }

  /** "HH:MM" (24-hour, for an <input type="time">) for a minute of the day. */
  function toClock(minute) {
    const m = ((minute % 1440) + 1440) % 1440;
    return `${String(Math.floor(m / 60)).padStart(2, "0")}:${String(m % 60).padStart(2, "0")}`;
  }

  /**
   * A show's slot from two "HH:MM" times: an end at or before the start runs past
   * midnight (23:00-02:00 is 1380..1560). Null if a time is missing or both are equal.
   */
  function slotFrom(day, start, end) {
    const parse = (t) => { const m = /^(\d{1,2}):(\d{2})$/.exec(t || ""); return m && +m[1] < 24 && +m[2] < 60 ? +m[1] * 60 + +m[2] : null; };
    const a = parse(start); let b = parse(end);
    if (a === null || b === null || a === b) return null;
    if (b < a) b += 1440;
    return { day, start: a, end: b };
  }

  /** When a sleep timer set at `date` should stop: after `minutes`, or at the end of `show`. */
  function sleepDeadline(date, minutes, show) {
    if (minutes !== "show") return date.getTime() + minutes * 60000;
    if (!show) return null;
    let m = istNow(date).minute;
    if (m < show.start) m += 1440;
    return date.getTime() + (show.end - m) * 60000 - date.getSeconds() * 1000;
  }

  // ---- Radio look (mirrors RadioMath.kt and RadioSounds.kt) ----

  const SWEEP = 270;   // the volume knob turns -135° .. +135°
  const DETENT = 40;      // px of sliding per station
  const TUNE_TURN = 45;   // degrees the fine-tuning knob turns per station

  /** The station's frequency: the last number in its name ("Suryan 93.5 FM" → 93.5). */
  function frequency(title) {
    const all = String(title).match(/\d+(\.\d+)?/g);
    return all ? Number(all[all.length - 1]) : null;
  }
  /** Station indexes in dial order, lowest frequency first. */
  function dialOrder(titles) {
    const f = (i) => frequency(titles[i]) ?? Infinity;
    return titles.map((_, i) => i).sort((a, b) => f(a) - f(b));
  }
  /** Where stop `slot` sits across the scale (0..1); the stops are evenly spaced. */
  function stopFraction(slot, count) { return (slot + 1) / (count + 1); }
  /** Whole detents in `px` of wheel travel (toward zero). */
  function tuneSteps(px) { return Math.trunc(px / DETENT); }
  /** The station `steps` stops along the dial from `current`; stops at the ends. */
  function radioStep(order, current, steps) {
    const at = Math.max(0, order.indexOf(current));
    return order[Math.min(order.length - 1, Math.max(0, at + steps))];
  }
  function angleFromVolume(v, max) {
    return max <= 0 ? -SWEEP / 2 : -SWEEP / 2 + SWEEP * Math.min(max, Math.max(0, v)) / max;
  }
  function volumeFromAngle(a, max) {
    const c = Math.min(SWEEP / 2, Math.max(-SWEEP / 2, a));
    return Math.min(max, Math.max(0, Math.round((c + SWEEP / 2) / SWEEP * max)));
  }
  /** Whether turning the volume from `from` to `to` (of `max`) passes a tick. */
  function volumeTick(from, to, max) {
    const step = Math.max(1, Math.floor(max / 15));
    return Math.floor(from / step) !== Math.floor(to / step);
  }

  // ---- Settings ----
  const THEMES = [{ id: "modern", label: "Modern" }, { id: "radio", label: "Radio" }];
  const CLOCKS = [
    { id: "india", label: "India time", zone: "Asia/Kolkata", suffix: "IST" },
    { id: "local", label: "Your local time", zone: undefined, suffix: "LOCAL" },
  ];
  function themeById(id) { return THEMES.find((t) => t.id === id) || THEMES[0]; }
  function clockById(id) { return CLOCKS.find((c) => c.id === id) || CLOCKS[0]; }

  // ---- Sounds: made here, so there are no audio files ----
  const SOUND_KINDS = ["clack", "clackSoft", "tick", "tickFine", "clunk", "key"];
  const PEAK = { clack: 0.55, clackSoft: 0.30, tick: 0.40, tickFine: 0.22, clunk: 0.55, key: 0.35 };

  /** One sound as samples in -1..1 at `rate`. The same every time. */
  function synth(kind, rate) {
    let seed = SOUND_KINDS.indexOf(kind) * 7919 + 17;
    const noise = () => {   // mulberry32: small, seeded
      seed = (seed + 0x6D2B79F5) | 0;
      let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return (((t ^ (t >>> 14)) >>> 0) / 4294967296) * 2 - 1;
    };
    const ms = (v) => Math.floor(rate * v / 1000);
    const sin = (hz, t) => Math.sin(2 * Math.PI * hz * t);
    const ex = Math.exp;
    let n, f;
    switch (kind) {
      case "clack": case "clackSoft": {
        const p = kind === "clack" ? 2300 : 3100;
        n = ms(kind === "clack" ? 45 : 30);
        f = (t) => noise() * ex(-t * 900) * 0.8 + sin(p, t) * ex(-t * 140) + sin(p * 2.7, t) * ex(-t * 300) * 0.4;
        break;
      }
      case "tick": n = ms(14); f = (t) => sin(3200, t) * ex(-t * 500) + noise() * ex(-t * 2500) * 0.6; break;
      case "tickFine": n = ms(9); f = (t) => sin(4600, t) * ex(-t * 700) + noise() * ex(-t * 3500) * 0.4; break;
      case "clunk": n = ms(80); f = (t) => sin(170, t) * ex(-t * 60) + sin(620, t) * ex(-t * 120) * 0.5 + noise() * ex(-t * 700) * 0.7; break;
      default: n = ms(28); f = (t) => sin(1500, t) * ex(-t * 220) + noise() * ex(-t * 1500) * 0.6;
    }
    const raw = new Float32Array(n);
    for (let i = 0; i < n; i++) raw[i] = f(i / rate);
    const fade = ms(3);   // never ends with a click
    for (let i = 0; i < fade; i++) raw[n - 1 - i] *= i / fade;
    let max = 0;
    for (const v of raw) max = Math.max(max, Math.abs(v));
    const k = (PEAK[kind] || 0.35) / (max || 1);
    for (let i = 0; i < n; i++) raw[i] *= k;
    return raw;
  }

  /** Which set fits a w x h screen better, and its scale. The wide one shows more on each key, so it wins when close. */
  function stageFit(w, h, phone, wide) {
    const p = Math.min(w / phone.w, h / phone.h), d = Math.min(w / wide.w, h / wide.h);
    return d * 1.25 >= p ? { form: "wide", scale: d } : { form: "phone", scale: p };
  }
  /** A meter's needle: its pivot below the middle of a w x h window, how far the scale is from it, and its swing each way. */
  function meterShape(w, h) {
    const pivot = h * (w > h * 2.2 ? 1.5 : 1.08), radius = pivot - h * 0.36;
    return { pivot, radius, swing: Math.min(46, Math.asin(Math.min(1, w * 0.4 / radius)) * 180 / Math.PI) };
  }

  // ---- Recordings (the same names and labels the Android app used) ----
  /** 754000 ms -> "12:34"; an hour shows as "60:00". */
  function duration(ms) {
    const s = Math.floor(ms / 1000), two = (v) => String(v).padStart(2, "0");
    return `${two(Math.floor(s / 60))}:${two(s % 60)}`;
  }
  /** The ticker's line: "FRI 25 DEC · 6:27 PM IST". `clock` is one of CLOCKS. */
  function timeLine(date, clock) {
    const f = (o) => new Intl.DateTimeFormat("en-US", { ...o, timeZone: clock.zone }).formatToParts(date).reduce((a, p) => ({ ...a, [p.type]: p.value }), {});
    const d = f({ weekday: "short", day: "numeric", month: "short" }), t = f({ hour: "numeric", minute: "2-digit", hour12: true });
    return `${d.weekday} ${d.day} ${d.month} · ${t.hour}:${t.minute} ${t.dayPeriod} ${clock.suffix}`.toUpperCase();
  }
  /** What the ticker shows in turn (see rota in ticker.js): the time, the station's next show, and the sleep timer while it's on. */
  function tickerPages(station, date, clock, sleepAt) {
    const time = timeLine(date, clock), pages = [{ id: "time", text: time, short: time.split(" · ")[1], ms: 15000 }];
    const next = nextLabel(station, date, true);
    if (next) {
      // Shows are in India time: say so if the clock isn't.
      const text = clock.id === "india" ? next : next.replace(/( at \d+:\d\d [AP]M)/, "$1 IST");
      pages.push({ id: `next ${station.id}`, text, short: next.replace(/^Next: (.*) at (\d.*?M).*$/, "Next: $2"), pass: true });
    }
    if (sleepAt) pages.push({ id: "sleep", text: `SLEEP IN ${Math.max(1, Math.ceil((sleepAt - date) / 60000))} MIN`, ms: 8000 });
    return pages;
  }
  /** "850 KB", "11.2 MB". */
  function fileSize(bytes) {
    return bytes < 1048576 ? `${Math.round(bytes / 1024)} KB` : `${(bytes / 1048576).toFixed(1)} MB`;
  }
  /** "Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43", India time, without characters file systems reject. */
  function recordingName(station, show, date) {
    const at = new Date(date.getTime() + 330 * 60000).toISOString();
    return [station, show, `${at.slice(0, 10)} ${at.slice(11, 16).replace(":", ".")}`].filter(Boolean).join(" - ")
      .replace(/[\\/:*?"<>|]/g, "").trim();
  }

  const api = { timeLine, tickerPages, duration, fileSize, recordingName, frequency, dialOrder, stopFraction, tuneSteps, radioStep, angleFromVolume, volumeFromAngle, volumeTick, stageFit, meterShape,
    THEMES, CLOCKS, themeById, clockById, SOUND_KINDS, synth, DETENT, TUNE_TURN, applyChanges, toClock, slotFrom, istNow, currentShow, nextLabel, showProgress, daySchedule, formatRange, sleepDeadline, formatTime, toHsl, fromHsl, shade, gradientFor, primaryColor };
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.TRLogic = api;
})(this);
