// Tamil Radio web player: Settings, and the Radio look (சென்னை வானொலி).
// The radio is a second view over the same player as app.js: it shows the same state
// and drives the same actions, so switching looks never touches playback.
(function () {
  "use strict";
  const STATIONS = window.TR_STATIONS;
  const L = window.TRLogic;
  const APP = window.TRApp;
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, html) => {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (html !== undefined) e.innerHTML = html;
    return e;
  };
  const store = {
    get: (k) => { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set: (k, v) => { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } },
  };

  // ---- Sounds: made by logic.js, played with WebAudio ------------------------------
  // The AudioContext is made inside the first tap (browsers only allow sound after one).

  let soundsOn = store.get("tr.sounds") !== "0";
  let ctx = null;
  const buffers = {};
  function sound(kind) {
    if (!soundsOn) return;
    try {
      if (!ctx) {
        const AC = window.AudioContext || window.webkitAudioContext;
        if (!AC) return;
        ctx = new AC();
      }
      if (ctx.state === "suspended") ctx.resume();
      if (!buffers[kind]) {
        const data = L.synth(kind, ctx.sampleRate);
        const b = ctx.createBuffer(1, data.length, ctx.sampleRate);
        b.getChannelData(0).set(data);
        buffers[kind] = b;
      }
      const src = ctx.createBufferSource();
      src.buffer = buffers[kind];
      src.connect(ctx.destination);
      src.start();
    } catch (e) { /* no sound is fine */ }
  }
  const buzz = () => { if (navigator.vibrate) try { navigator.vibrate(8); } catch (e) { /* not allowed */ } };

  // ---- Settings ------------------------------------------------------------------

  let theme = L.themeById(store.get("tr.theme"));
  let clock = L.clockById(store.get("tr.clock"));

  const dlg = el("dialog", "settings");
  dlg.id = "settingsDlg";
  dlg.setAttribute("aria-labelledby", "settingsTitle");
  const radios = (name, items, current) => items.map((it) =>
    `<label class="opt"><input type="radio" name="${name}" value="${it.id}"${it.id === current ? " checked" : ""}> ${it.label}</label>`).join("");
  function fillSettings() {
    dlg.innerHTML =
      `<h2 id="settingsTitle">Settings</h2>` +
      `<fieldset><legend>Theme</legend>${radios("theme", L.THEMES, theme.id)}</fieldset>` +
      `<fieldset><legend>Radio clock</legend>${radios("clock", L.CLOCKS, clock.id)}</fieldset>` +
      `<fieldset><legend>Sounds</legend><label class="opt switch"><span>Radio sounds</span>` +
      `<input type="checkbox" id="soundsOn"${soundsOn ? " checked" : ""}></label>` +
      `<p class="hint">Clicks for the Radio look's switches, knobs and buttons.</p></fieldset>` +
      `<div class="actions"><button type="button" class="cancel" id="settingsClose">Close</button></div>`;
    dlg.querySelectorAll("input[name=theme]").forEach((r) => r.addEventListener("change", () => {
      dlg.close();
      applyTheme(L.themeById(r.value));
    }));
    dlg.querySelectorAll("input[name=clock]").forEach((r) => r.addEventListener("change", () => {
      clock = L.clockById(r.value);
      store.set("tr.clock", clock.id);
      tickClock();
      layout();
    }));
    dlg.querySelector("#soundsOn").addEventListener("change", (e) => {
      soundsOn = e.target.checked;
      store.set("tr.sounds", soundsOn ? "1" : "0");
      if (soundsOn) sound("key");
    });
    dlg.querySelector("#settingsClose").addEventListener("click", () => dlg.close());
  }
  document.body.appendChild(dlg);
  function openSettings() { fillSettings(); dlg.showModal(); }
  $("settingsBtn").addEventListener("click", openSettings);

  /** Shows `t` and remembers it. Only the views change; the audio is left alone. */
  function applyTheme(t) {
    theme = t;
    store.set("tr.theme", t.id);
    document.documentElement.dataset.theme = t.id;
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = t.id === "radio" ? "#3a3126" : "#0b0f1a";
    if (t.id !== "radio") closeSheet();
    layout();
    render();
  }

  // ---- The radio -------------------------------------------------------------------

  const n = STATIONS.length;
  const order = L.dialOrder(STATIONS.map((s) => s.title));
  const short = (title) => {
    const words = title.split(/\s+/).filter((w) => !/\d/.test(w) && !/^(radio|fm)$/i.test(w));
    return (words[0] || title).toUpperCase();
  };
  const volumeLocked = () => $("volPanel").hidden;   // iPhone/iPad: only the buttons set it
  const volume = () => (volumeLocked() ? 100 : Number($("vol").value));

  const root = el("div", "rd");
  root.id = "radio";
  root.setAttribute("aria-label", "Radio look");
  root.innerHTML = `
<img class="rd-room" alt="" draggable="false">
<div class="rd-stage">
  <img class="rd-set" alt="" draggable="false">
  <i class="rd-on" id="rdLamp"></i><span class="rd-onair">ON AIR</span>
  <div class="rd-name" aria-label="Chennai Vanoli">சென்னை வானொலி</div>
  <button class="rd-clock" id="rdClock"></button>
  <button class="rd-key rd-song" id="rdSong" aria-label="What's playing?"><i class="rd-on"></i><b>SONG?</b></button>
  <button class="rd-cog" id="rdCog" aria-label="Settings"></button>
  <div class="rd-meter" id="rdStream"></div>
  <div class="rd-meter" id="rdLevel"></div>
  <div class="rd-dial" id="rdDial" role="group" aria-label="Tuning dial"></div>
  <img class="rd-logo" id="rdLogo" alt="" draggable="false">
  <div class="rd-screen" aria-live="polite">
    <div class="rd-title"><span id="rdTitle"></span><b id="rdLive"> · LIVE</b></div>
    <div class="rd-head">NOW ON AIR</div><div id="rdShow"></div>
    <div class="rd-head" id="rdNextHead">NEXT</div><div id="rdNext"></div>
    <div class="rd-status"><span id="rdStatus"></span><button id="rdTape" hidden></button></div>
  </div>
  <span class="rd-cap" id="rdPlayCap">STOP / PLAY</span>
  <button class="rd-key" id="rdPlay"><i class="rd-on"></i><b></b></button>
  <span class="rd-cap" id="rdRecCap">RECORD</span>
  <button class="rd-key" id="rdRec"><i class="rd-on"></i><em></em></button>
  <span class="rd-cap" id="rdTuneCap">FINE TUNE</span>
  <div class="rd-wheel" id="rdWheel" tabindex="0" role="slider" aria-label="Fine tuning. Slide left or right, or tap either side, to change station"><i></i></div>
  <div class="rd-knob" id="rdKnob" tabindex="0" role="slider" aria-label="Volume" aria-valuemin="0" aria-valuemax="100"><svg aria-hidden="true"></svg><i></i></div>
  <span class="rd-cap" id="rdVolCap">VOLUME</span>
  <div id="rdHeads"></div>
  <div id="rdSwitches"></div>
  <div id="rdPresets" role="group" aria-label="Station keys"></div>
</div>
<div class="rd-scrim" id="rdScrim" hidden></div>
<section class="rd-sheet" id="rdSheet" hidden aria-label="Schedule">
  <header><b>SCHEDULE</b><span>India time</span><button id="rdSheetClose" aria-label="Close">✕</button></header>
  <div class="rd-sheet-body" id="rdSheetBody">
    <h3 class="rd-h">ON AIR NOW</h3><div id="rdAir"></div>
    <h3 class="rd-h">BY STATION AND DAY</h3>
  </div>
</section>`;
  document.body.appendChild(root);
  const q = (id) => root.querySelector("#" + id);

  // Meters: a needle over the lit amber window.
  function meter(box, caption) {
    let needle = null, at = 0, swing = 0;
    const turnTo = (v) => { at = v; if (needle) needle.style.transform = `rotate(${(2 * Math.max(0, Math.min(1, v)) - 1) * swing}deg)`; };
    return {
      set: turnTo,
      draw(w, h) {
        const m = L.meterShape(w, h), x = w / 2, big = h > 60;
        swing = m.swing;
        const pt = (deg, r) => { const a = deg * Math.PI / 180; return `${(x + Math.sin(a) * r).toFixed(1)} ${(m.pivot - Math.cos(a) * r).toFixed(1)}`; };
        const arc = (a, b, cls) => `<path class="arc ${cls}" d="M${pt(a, m.radius)} A${m.radius} ${m.radius} 0 0 1 ${pt(b, m.radius)}"/>`;
        let marks = "";
        for (let i = 0; i <= 20; i++) {
          const a = -swing + 2 * swing * i / 20;
          marks += `<path class="arc ${i >= 16 ? "red" : ""}" d="M${pt(a, m.radius)} L${pt(a, m.radius + h * (i % 5 ? 0.07 : 0.14))}"/>`;
        }
        box.innerHTML = `<svg viewBox="0 0 ${w} ${h}" aria-hidden="true">${arc(-swing, 0.6 * swing, "")}${arc(0.6 * swing, swing, "red")}${marks}` +
          `<text x="${x}" y="${h * (big ? 0.72 : 0.8)}" style="font-size:${big ? 11 : 9}px">${caption}</text>` +
          `<path class="needle" style="transform-origin:${x}px ${m.pivot}px" d="M${x} ${m.pivot} L${x} ${m.pivot - m.radius - h * 0.16}"/></svg>`;
        needle = box.querySelector(".needle");
        turnTo(at);
      },
    };
  }
  const streamMeter = meter(q("rdStream"), "STREAM");
  const levelMeter = meter(q("rdLevel"), "VOLUME");

  // Dial: evenly spaced stops in frequency order, and a red needle that glides.
  const dial = q("rdDial");
  dial.innerHTML = `<span class="rd-end lo">87.5</span><span class="rd-end hi">108</span><svg class="rd-scale" viewBox="0 0 480 20" preserveAspectRatio="none" aria-hidden="true">${Array.from({ length: 49 }, (_, i) => `<path d="M${i * 10} 20V${i % 4 ? 8 : 0}"/>`).join("")}<path d="M0 20H480"/></svg><span class="rd-mhz">MHz</span>` +
    order.map((i, slot) => {
      const s = STATIONS[i];
      return `<button class="rd-stop" data-i="${i}" style="left:${(L.stopFraction(slot, n) * 100).toFixed(2)}%" aria-label="${s.title}">` +
        `<b>${L.frequency(s.title)}</b><span>${short(s.title)}</span></button>`;
    }).join("") + `<i class="rd-needle" id="rdNeedle"></i>`;
  dial.querySelectorAll(".rd-stop").forEach((b) => b.addEventListener("click", () => {
    sound("tick"); buzz();
    APP.tune(Number(b.dataset.i));
  }));

  // Station keys: the picked one's coloured button stays pressed in, and lit.
  const presets = STATIONS.map((s, i) => {
    const b = el("button", "rd-preset", `<i class="rd-on"></i><img alt="" src="${s.logo}" draggable="false"><b>${s.title}</b><span></span><em></em>`);
    b.addEventListener("click", () => { sound("clunk"); buzz(); APP.pick(i); });
    q("rdPresets").appendChild(b);
    return b;
  });
  // What's on everywhere, at the top of the schedule.
  const air = STATIONS.map((s, i) => {
    const b = el("button", "rd-air", `<img alt="" src="${s.logo}"><span class="rd-pt"><b>${s.title}</b><span class="rd-ps"></span></span>` +
      `<span class="rd-pe"><i class="rd-bar"><i></i></i><span class="rd-till"></span></span>`);
    b.addEventListener("click", () => { sound("clunk"); buzz(); closeSheet(); APP.pick(i); });
    q("rdAir").appendChild(b);
    return b;
  });

  // Bat switches. Schedule and Sleep stay up while their thing is on; the rest spring back.
  const SWITCHES = [
    ["SCHEDULE", () => openSheet()],
    ["SLEEP", () => $("sleep").click()],
    ["SHARE", () => $("share").click()],
    ["WRONG SHOW?", () => $("reportBtn").click()],
  ];
  const switches = SWITCHES.map(([label, act]) => {
    const b = el("button", "rd-switch", `<i class="rd-on"></i><span>${label}</span>`);
    b.setAttribute("aria-label", label.toLowerCase().replace(/^\w/, (c) => c.toUpperCase()));
    b.addEventListener("click", () => {
      sound("clack"); buzz();
      b.classList.add("flip");
      setTimeout(() => { b.classList.remove("flip"); if (!b.classList.contains("on")) sound("clackSoft"); }, 260);
      act();
    });
    q("rdSwitches").appendChild(b);
    return b;
  });

  // Stop / Play.
  q("rdPlay").addEventListener("click", () => { sound("clunk"); buzz(); $("play").click(); });
  q("rdRec").addEventListener("click", () => { sound("clunk"); buzz(); APP.toggleRecording(); });
  q("rdTape").addEventListener("click", () => { sound("key"); APP.saveRecording(true); });
  /** RECORD stays down while recording; the display's bottom line counts, then offers the file. */
  function renderRecording() {
    const { phase, ms, saved, note } = APP.recording, on = phase !== "idle", tape = q("rdTape");
    q("rdRec").classList.toggle("on", on);
    q("rdRec").setAttribute("aria-label", on ? "Stop recording" : "Record");
    tape.textContent = on ? `● REC ${L.duration(ms)}` : saved ? "SAVE AGAIN" : note ? "COULDN'T RECORD" : "";
    tape.hidden = !tape.textContent;
    tape.disabled = !saved;
  }
  q("rdCog").addEventListener("click", () => { sound("key"); buzz(); openSettings(); });

  // FINE TUNE: slide across the knob (one station per 40px), or tap either side of it.
  const wheel = q("rdWheel");
  let drag = null;
  let turned = 0;   // degrees
  const turnKnob = (d) => { turned += d; wheel.style.setProperty("--turn", `${turned.toFixed(1)}deg`); };
  const stepBy = (d) => {
    const next = L.radioStep(order, APP.state().selected, d);
    if (next !== APP.state().selected) { sound("tick"); buzz(); APP.tune(next); }
  };
  const nudge = (d) => { turnKnob(d * L.TUNE_TURN); stepBy(d); };
  wheel.addEventListener("pointerdown", (e) => {
    drag = { x: e.clientX, dx: 0, used: 0, moved: 0 };
    wheel.setPointerCapture(e.pointerId);
  });
  wheel.addEventListener("pointermove", (e) => {
    if (!drag) return;
    const dx = e.clientX - drag.x;
    drag.moved = Math.max(drag.moved, Math.abs(dx));
    turnKnob((dx - drag.dx) / L.DETENT * L.TUNE_TURN);
    drag.dx = dx;
    const steps = L.tuneSteps(dx) - drag.used;
    if (steps) { drag.used += steps; stepBy(Math.sign(steps)); }
  });
  const endDrag = (e) => {
    if (!drag) return;
    if (drag.moved < 6) {
      const r = wheel.getBoundingClientRect();
      nudge(e.clientX < r.left + r.width / 2 ? -1 : 1);
    }
    drag = null;
  };
  wheel.addEventListener("pointerup", endDrag);
  wheel.addEventListener("pointercancel", () => { drag = null; });
  wheel.addEventListener("keydown", (e) => {
    const d = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1 }[e.key];
    if (d) { e.preventDefault(); nudge(d); }
  });

  // Volume knob: turn it like a real one, or use the arrow keys.
  const knob = q("rdKnob");
  let turn = null;
  const angleAt = (e) => {
    const r = knob.getBoundingClientRect();
    return Math.atan2(e.clientY - (r.top + r.height / 2), e.clientX - (r.left + r.width / 2)) * 180 / Math.PI;
  };
  const setVolume = (v) => {
    if (volumeLocked()) { APP.toast("Use your phone's volume buttons"); return; }
    const before = volume();
    const after = Math.max(0, Math.min(100, Math.round(v)));
    if (after === before) return;
    $("vol").value = String(after);
    $("vol").dispatchEvent(new Event("input"));
    if (L.volumeTick(before, after, 100)) sound("tickFine");
    renderVolume();
  };
  knob.addEventListener("pointerdown", (e) => {
    turn = { last: angleAt(e), angle: L.angleFromVolume(volume(), 100), moved: 0 };
    knob.setPointerCapture(e.pointerId);
  });
  knob.addEventListener("pointermove", (e) => {
    if (!turn) return;
    const now = angleAt(e);
    let d = now - turn.last;
    if (d > 180) d -= 360;
    if (d < -180) d += 360;
    turn.last = now;
    turn.moved += Math.abs(d);
    turn.angle = Math.max(-135, Math.min(135, turn.angle + d));
    setVolume(L.volumeFromAngle(turn.angle, 100));
  });
  knob.addEventListener("pointerup", (e) => {
    if (turn && turn.moved < 8) {
      const r = knob.getBoundingClientRect();
      setVolume(volume() + (e.clientX < r.left + r.width / 2 ? -7 : 7));
    }
    turn = null;
  });
  knob.addEventListener("pointercancel", () => { turn = null; });
  knob.addEventListener("keydown", (e) => {
    const d = { ArrowLeft: -5, ArrowDown: -5, ArrowRight: 5, ArrowUp: 5 }[e.key];
    if (d) { e.preventDefault(); setVolume(volume() + d); }
  });
  function renderVolume() {
    const v = volume();
    knob.style.setProperty("--turn", `${L.angleFromVolume(v, 100)}deg`);
    knob.setAttribute("aria-valuenow", String(v));
    q("rdVolCap").textContent = volumeLocked() ? "VOLUME · PHONE" : `VOLUME ${v}%`;
    levelMeter.set(v / 100);
  }

  // Schedule: the Modern look's schedule panel, lent to a sheet that slides up.
  let lent = null;
  function openSheet() {
    const pane = $("paneSched");
    lent = { pane, parent: pane.parentElement, next: pane.nextSibling };
    q("rdSheetBody").appendChild(pane);
    pane.hidden = false;
    APP.renderSchedule();
    q("rdSheet").hidden = false;
    q("rdScrim").hidden = false;
    switches[0].classList.add("on");
    q("rdSheetClose").focus();
  }
  function closeSheet() {
    if (!lent) return;
    lent.parent.insertBefore(lent.pane, lent.next);
    APP.showTab(store.get("tr.tab") === "tabSched" ? "tabSched" : "tabLive");
    lent = null;
    q("rdSheet").hidden = true;
    q("rdScrim").hidden = true;
    switches[0].classList.remove("on");
    sound("clackSoft");
  }
  q("rdSheetClose").addEventListener("click", closeSheet);
  q("rdScrim").addEventListener("click", closeSheet);
  document.addEventListener("keydown", (e) => { if (e.key === "Escape" && lent && !document.querySelector("dialog[open]")) closeSheet(); });

  // The ticker: the time (India unless Settings says local), or what's playing.
  const clockText = q("rdClock"), line = window.TRSong.ticker(clockText);
  function tickClock() {
    const { phase, song } = APP.song;
    APP.showOn(line, L.timeLine(new Date(), clock));
    clockText.disabled = !song;
    clockText.setAttribute("aria-label", song ? "Song details" : clock.label);
    q("rdSong").classList.toggle("on", phase === "listening");
  }
  setInterval(tickClock, 5000);
  clockText.addEventListener("click", () => { sound("key"); APP.openSong(); });
  q("rdSong").addEventListener("click", () => { sound("clunk"); buzz(); APP.identify(); });

  // STREAM meter: rests when stopped, wavers while buffering, sits up and lively when live.
  setInterval(() => {
    const st = APP.state();
    const base = !st.wantPlaying ? 0.02 : st.isLive ? 0.72 : 0.35;
    streamMeter.set(base + (st.wantPlaying ? (Math.random() - 0.5) * (st.isLive ? 0.08 : 0.2) : 0));
  }, 450);

  // ---- Drawing: after every render of app.js ----------------------------------------

  function render() {
    if (document.documentElement.dataset.theme !== "radio") return;
    const st = APP.state();
    const s = STATIONS[st.selected];
    const now = new Date();
    const live = st.wantPlaying && st.isLive;
    root.classList.toggle("live", live);
    q("rdNeedle").style.left = `${(L.stopFraction(order.indexOf(st.selected), n) * 100).toFixed(2)}%`;
    dial.querySelectorAll(".rd-stop").forEach((b) => b.classList.toggle("on", Number(b.dataset.i) === st.selected));
    q("rdLogo").src = s.logo;
    q("rdTitle").textContent = $("title").textContent;
    q("rdLive").hidden = !live;
    q("rdShow").textContent = $("show").textContent;
    const next = $("next").textContent;
    q("rdNext").textContent = next.replace(/^Next:\s*/i, "");
    q("rdNextHead").hidden = !next;
    if (fit) fitText();
    q("rdStatus").textContent = $("status").textContent;
    const play = q("rdPlay");
    play.classList.toggle("on", st.wantPlaying);
    play.setAttribute("aria-label", st.wantPlaying ? "Stop" : "Play");
    STATIONS.forEach((x, i) => {
      const show = L.currentShow(x, now), on = i === st.selected, key = presets[i], row = air[i];
      const till = show ? `till ${L.formatTime(show.end)}` : "";
      key.classList.toggle("on", on);
      key.setAttribute("aria-pressed", String(on));
      key.querySelector("span").textContent = show ? show.name : "Live";
      key.querySelector("em").textContent = on && live ? "ON AIR" : till;
      key.setAttribute("aria-label", `${x.title}${show ? `: ${show.name}, ${till}` : ""}`);
      row.classList.toggle("on", on);
      row.querySelector(".rd-ps").textContent = show ? `${show.name}${show.rj ? ` · ${show.rj}` : ""}` : "Chennai · Live";
      const bar = row.querySelector(".rd-bar");
      bar.hidden = !show;
      if (show) bar.firstChild.style.width = `${(L.showProgress(show, now) * 100).toFixed(1)}%`;
      row.querySelector(".rd-till").textContent = till;
    });
    switches[1].classList.toggle("on", !!st.sleepAt);
    renderVolume();
  }
  // ---- Placing: every part goes where the picture (radio/stage.js) has it --------------

  let fit = null, part = null;
  const place = (e, r) => { e.style.left = `${r[0]}px`; e.style.top = `${r[1]}px`; e.style.width = `${r[2]}px`; e.style.height = `${r[3]}px`; };
  /** Shows the "on" picture's piece for `r`, inside a box placed at `box`. */
  const litPiece = (e, r, box) => {
    place(e, [r[0] - box[0], r[1] - box[1], r[2], r[3]]);
    e.style.background = `url(radio/${fit.form}-on.webp?v=5) ${-r[0]}px ${-r[1]}px / ${part.w}px ${part.h}px no-repeat`;
  };
  /** Shrinks text until it fits its box, never cut off. */
  function shrink(e, max, min) {
    let size = max;
    e.style.fontSize = `${size}px`;
    while (size > min && (e.scrollWidth > e.clientWidth || e.scrollHeight > e.clientHeight + 1)) e.style.fontSize = `${size -= 0.5}px`;
  }
  function build() {
    const P = part, wide = fit.form === "wide";
    root.classList.toggle("wide", wide);
    root.querySelector(".rd-set").src = `radio/${fit.form}.webp?v=5`;
    root.querySelector(".rd-room").src = `radio/${fit.form}-room.webp?v=5`;
    const stage = root.querySelector(".rd-stage");
    stage.style.width = `${P.w}px`; stage.style.height = `${P.h}px`;
    litPiece(q("rdLamp"), P.lamp, [0, 0]);
    place(root.querySelector(".rd-onair"), P.onAir);
    place(root.querySelector(".rd-name"), P.name);
    place(clockText, [P.clock[0] + 5, P.clock[1], P.clock[2] - 10, P.clock[3]]);
    const songKey = q("rdSong");
    place(songKey, P.song);
    litPiece(songKey.querySelector(".rd-on"), P.song, P.song);
    P.songFace.forEach((r, i) => {
      songKey.style.setProperty(i ? "--down" : "--up", `${r[1] + r[3] / 2 - P.song[1]}px`);
      songKey.style.setProperty(i ? "--down-x" : "--up-x", `${r[0] + r[2] / 2 - P.song[0]}px`);
    });
    place(q("rdCog"), P.cog);
    [q("rdStream"), q("rdLevel")].forEach((e, i) => place(e, P.meters[i]));
    streamMeter.draw(P.meters[0][2], P.meters[0][3]);
    levelMeter.draw(P.meters[1][2], P.meters[1][3]);
    place(dial, P.dial);
    place(q("rdLogo"), P.logo);
    place(root.querySelector(".rd-screen"), P.screen);
    place(q("rdPlayCap"), P.playCap); place(q("rdTuneCap"), P.wheelCap); place(q("rdVolCap"), P.volumeCap);
    const play = q("rdPlay");
    place(play, P.play);
    litPiece(play.querySelector(".rd-on"), P.play, P.play);
    place(q("rdRecCap"), P.recCap);
    place(q("rdRec"), P.rec);
    litPiece(q("rdRec").querySelector(".rd-on"), P.rec, P.rec);
    place(q("rdRec").querySelector("em"), [P.recDot[0] - P.rec[0], P.recDot[1] - P.rec[1], P.recDot[2], P.recDot[3]]);
    P.playFace.forEach((r, i) => play.style.setProperty(i ? "--down" : "--up", `${r[1] + r[3] / 2 - P.play[1]}px`));
    place(wheel, P.wheel);
    place(wheel.querySelector("i"), [P.wheelKnob[0] - P.wheel[0], P.wheelKnob[1] - P.wheel[1], P.wheelKnob[2], P.wheelKnob[3]]);
    q("rdHeads").replaceChildren(...P.heads.map((t) => { const e = el("span", "rd-title-plate", t.text); place(e, t.box); e.style.fontSize = `${t.box[3] * 0.72}px`; return e; }));
    // The knob: a scale round its base, and a mark on its cap (which stands nearer, so it's drawn apart).
    place(knob, P.knob);
    const c = P.knob[2] / 2;
    let scale = "";
    for (let i = 0; i <= 30; i++) {
      const a = (-135 + i * 9) * Math.PI / 180, r1 = P.knobRadius + 2.5, r2 = P.knobRadius + (i % 3 ? 4.5 : 6);
      scale += `<line x1="${c + Math.sin(a) * r1}" y1="${c - Math.cos(a) * r1}" x2="${c + Math.sin(a) * r2}" y2="${c - Math.cos(a) * r2}"/>`;
    }
    const svg = knob.querySelector("svg");
    svg.setAttribute("viewBox", `0 0 ${P.knob[2]} ${P.knob[3]}`);
    svg.innerHTML = scale;
    place(knob.querySelector("i"), [P.knobCap[0] - P.knob[0], P.knobCap[1] - P.knob[1], P.knobCap[2], P.knobCap[3]]);
    P.switches.forEach((sw, i) => {
      place(switches[i], sw.box);
      litPiece(switches[i].querySelector(".rd-on"), sw.art, sw.box);
      place(switches[i].querySelector("span"), [sw.label[0] - sw.box[0], sw.label[1] - sw.box[1], sw.label[2], sw.label[3]]);
    });
    P.keys.forEach((k, i) => {
      const b = presets[i];
      if (!b) return;
      place(b, k.box);
      litPiece(b.querySelector(".rd-on"), k.box, k.box);
      for (const [tag, r] of [["img", k.logo], ["b", k.title], ["span", k.show], ["em", k.till]]) place(b.querySelector(tag), [r[0] - k.box[0], r[1] - k.box[1], r[2], r[3]]);
    });
  }
  function layout() {
    if (document.documentElement.dataset.theme !== "radio") return;
    const safe = getComputedStyle(root);
    const l = parseFloat(safe.paddingLeft), t = parseFloat(safe.paddingTop);
    const w = root.clientWidth - l - parseFloat(safe.paddingRight), h = root.clientHeight - t - parseFloat(safe.paddingBottom);
    if (w <= 0 || h <= 0) return;
    const was = fit && fit.form;
    fit = L.stageFit(w, h, window.TR_STAGE.phone, window.TR_STAGE.wide);
    part = window.TR_STAGE[fit.form];
    if (fit.form !== was) build();
    const sc = fit.scale, x = l + (w - part.w * sc) / 2, y = t + (h - part.h * sc) / 2;
    root.querySelector(".rd-stage").style.transform = `translate(${x}px, ${y}px) scale(${sc})`;
    place(root.querySelector(".rd-room"), [x - part.w * sc * (part.room[0] - 1) / 2, y - part.h * sc * (part.room[1] - 1) / 2, part.w * sc * part.room[0], part.h * sc * part.room[1]]);
    fitText();
  }
  function fitText() {
    shrink(root.querySelector(".rd-name"), fit.form === "wide" ? 26 : 16, 9);
    tickClock();
    shrink(root.querySelector(".rd-title"), fit.form === "wide" ? 22 : 14, 9);   // LIVE stays in sight
    if (fit.form !== "wide") shrink(q("rdNext"), 12, 10); else q("rdNext").style.fontSize = "";
    // Long names: NEXT gives up its second line rather than run into the status.
    const screen = root.querySelector(".rd-screen"), next = q("rdNext");
    screen.classList.remove("tight");
    screen.classList.toggle("tight", next.offsetTop + next.offsetHeight > screen.querySelector(".rd-status").offsetTop);
  }
  window.addEventListener("resize", layout);
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(layout);

  layout();
  APP.onRender(render);
  APP.onRecording(renderRecording);
  APP.onSong(tickClock);
  window.TRRadio = { applyTheme, openSettings, render };
})();
