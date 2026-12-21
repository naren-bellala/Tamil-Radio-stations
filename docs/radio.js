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
    if (meta) meta.content = t.id === "radio" ? "#1c140e" : "#0b0f1a";
    if (t.id !== "radio") closeSheet();
    render();
    fitName();
  }

  // ---- The radio -------------------------------------------------------------------

  const n = STATIONS.length;
  const order = L.dialOrder(STATIONS.map((s) => s.title));
  const short = (title) => {
    const words = title.split(/\s+/).filter((w) => !/\d/.test(w) && !/^(radio|fm)$/i.test(w));
    return (words[0] || title).toUpperCase();
  };
  const LAMPS = { "radio-mirchi": "red", "radio-city": "blue", "hello-fm": "violet" };
  const GLOW = { red: "#ff5a3c", amber: "#ffc46b", blue: "#7cc4ff", violet: "#e0a6f0" };
  const volumeLocked = () => $("volPanel").hidden;   // iPhone/iPad: only the buttons set it
  const volume = () => (volumeLocked() ? 100 : Number($("vol").value));

  const root = el("div", "rd");
  root.id = "radio";
  root.setAttribute("aria-label", "Radio look");
  root.innerHTML = `
<div class="rd-cab"><div class="rd-front">
  <div class="rd-plate">
    <div class="rd-onair"><i class="rd-lamp"></i><span>ON<br>AIR</span></div>
    <div class="rd-name" aria-label="Chennai Vanoli">சென்னை வானொலி</div>
    <div class="rd-glass rd-clock" id="rdClock"></div>
    <button class="rd-cog" id="rdCog" aria-label="Settings"></button>
  </div>
  <div class="rd-metal rd-dialpanel">
    <div class="rd-meters">
      <div class="rd-meter" id="rdStream"></div>
      <div class="rd-meter" id="rdLevel"></div>
    </div>
    <div class="rd-dial" id="rdDial" role="group" aria-label="Tuning dial"></div>
  </div>
  <div class="rd-body">
    <div class="rd-col rd-left">
      <section class="rd-panel rd-presets" aria-label="Station presets">
        <h3>STATION PRESETS · ON AIR NOW</h3>
        <div id="rdPresets"></div>
      </section>
    </div>
    <div class="rd-col rd-right">
      <section class="rd-metal rd-controls">
        <div class="rd-cell"><span class="rd-cap">STOP / PLAY</span><button class="rd-key" id="rdPlay"><i></i></button></div>
        <div class="rd-cell rd-tune"><span class="rd-cap">FINE TUNE</span>
          <div class="rd-wheel" id="rdWheel" tabindex="0" role="slider" aria-label="Fine tuning. Slide left or right, or tap either end, to change station"><b></b></div></div>
        <div class="rd-cell rd-wideknob"></div>
      </section>
      <section class="rd-metal rd-now">
        <div class="rd-bezel"><img id="rdLogo" alt=""></div>
        <div class="rd-glass rd-screen" aria-live="polite">
          <div class="rd-title"><span id="rdTitle"></span><b id="rdLive"> · LIVE</b></div>
          <div class="rd-head">NOW ON AIR</div><div id="rdShow"></div>
          <div class="rd-head" id="rdNextHead">NEXT</div><div id="rdNext"></div>
          <div class="rd-status" id="rdStatus"></div>
        </div>
      </section>
      <section class="rd-panel rd-counter">
        <div class="rd-knobcell"><div class="rd-knob" id="rdKnob" tabindex="0" role="slider" aria-label="Volume" aria-valuemin="0" aria-valuemax="100"><svg class="rd-ticks" viewBox="-60 -60 120 120"></svg><i></i></div>
          <span class="rd-cap" id="rdVolCap">VOLUME</span></div>
        <div class="rd-grille"></div>
      </section>
      <section class="rd-panel rd-switches" id="rdSwitches"></section>
    </div>
  </div>
</div></div>
<div class="rd-scrim" id="rdScrim" hidden></div>
<section class="rd-sheet" id="rdSheet" hidden aria-label="Schedule">
  <header><b>SCHEDULE</b><span>India time</span><button id="rdSheetClose" aria-label="Close">✕</button></header>
  <div class="rd-sheet-body" id="rdSheetBody"></div>
</section>`;
  document.body.appendChild(root);
  const q = (id) => root.querySelector("#" + id);

  // Volume knob: tick ring, then the knob itself. On wide screens it sits with the controls.
  const ticks = root.querySelector(".rd-ticks");
  for (let i = 0; i <= 54; i++) {
    const a = (-135 + i * 5) * Math.PI / 180;
    const r1 = 51, r2 = i % 3 === 0 ? 59 : 56;
    ticks.insertAdjacentHTML("beforeend",
      `<line x1="${Math.sin(a) * r1}" y1="${-Math.cos(a) * r1}" x2="${Math.sin(a) * r2}" y2="${-Math.cos(a) * r2}"/>`);
  }
  const wideQuery = window.matchMedia("(min-width: 900px)");
  function placeKnob() {
    const cell = root.querySelector(wideQuery.matches ? ".rd-wideknob" : ".rd-counter");
    const knob = root.querySelector(".rd-knobcell");
    if (knob.parentElement !== cell) cell.insertBefore(knob, cell.firstChild);
  }
  (wideQuery.addEventListener ? wideQuery.addEventListener("change", placeKnob) : wideQuery.addListener(placeKnob));
  placeKnob();

  // Meters: a needle over a lit amber face.
  function meter(box, caption) {
    box.innerHTML = `<svg viewBox="0 0 120 64" aria-hidden="true">
      <path class="arc" d="M26.3 29.7 A44 44 0 0 1 82.0 19.9"/><path class="arc red" d="M82.0 19.9 A44 44 0 0 1 93.7 29.7"/>
      ${Array.from({ length: 21 }, (_, i) => {
        const a = (-50 + i * 5) * Math.PI / 180, r2 = i % 5 === 0 ? 37 : 40;
        return `<line class="${i >= 16 ? "red" : ""}" x1="${60 + Math.sin(a) * 44}" y1="${58 - Math.cos(a) * 44}" x2="${60 + Math.sin(a) * r2}" y2="${58 - Math.cos(a) * r2}"/>`;
      }).join("")}
      <text x="60" y="44">${caption}</text>
      <line class="needle" x1="60" y1="58" x2="60" y2="18"/><circle cx="60" cy="58" r="3"/></svg>`;
    const needle = box.querySelector(".needle");
    return (v) => { needle.style.transform = `rotate(${-50 + 100 * Math.max(0, Math.min(1, v))}deg)`; };
  }
  const streamMeter = meter(q("rdStream"), "STREAM");
  const levelMeter = meter(q("rdLevel"), "VOLUME");

  // Dial: evenly spaced stops in frequency order, and a red needle that glides.
  const dial = q("rdDial");
  dial.innerHTML = `<span class="rd-end lo">87.5</span><span class="rd-end hi">108</span><i class="rd-scale"></i><span class="rd-mhz">MHz</span>` +
    order.map((i, slot) => {
      const s = STATIONS[i];
      return `<button class="rd-stop" data-i="${i}" style="left:${(L.stopFraction(slot, n) * 100).toFixed(2)}%" aria-label="${s.title}">` +
        `<b>${L.frequency(s.title)}</b><span>${short(s.title)}</span></button>`;
    }).join("") + `<i class="rd-needle" id="rdNeedle"></i>`;
  dial.querySelectorAll(".rd-stop").forEach((b) => b.addEventListener("click", () => {
    sound("tick"); buzz();
    APP.tune(Number(b.dataset.i));
  }));

  // Presets: a lamp button and a card per station.
  const presets = STATIONS.map((s, i) => {
    const row = el("div", "rd-preset");
    const lamp = LAMPS[s.id] || "amber";
    row.innerHTML = `<button class="rd-lens" style="--lamp:url(radio/lamp-${lamp}.png);--glow:${GLOW[lamp]}" aria-label="${s.title}"></button>` +
      `<button class="rd-card rd-glass"><img alt="" src="${s.logo}"><span class="rd-pt"><b>${s.title}</b><span class="rd-ps"></span></span>` +
      `<span class="rd-pe"><i class="rd-bar"><i></i></i><span class="rd-till"></span></span></button>`;
    const pick = () => { sound("clunk"); buzz(); APP.pick(i); };
    row.querySelector(".rd-lens").addEventListener("click", pick);
    row.querySelector(".rd-card").addEventListener("click", pick);
    q("rdPresets").appendChild(row);
    return row;
  });

  // Bat switches. Schedule and Sleep stay up while their thing is on; the rest spring back.
  const SWITCHES = [
    ["SCHEDULE", () => openSheet()],
    ["SLEEP", () => $("sleep").click()],
    ["SHARE", () => $("share").click()],
    ["WRONG<br>SHOW?", () => $("reportBtn").click()],
  ];
  const switches = SWITCHES.map(([label, act]) => {
    const b = el("button", "rd-switch", `<i class="rd-dot"></i><i class="rd-bush"><i class="rd-lever"></i></i><span>${label}</span>`);
    b.setAttribute("aria-label", label.replace("<br>", " ").toLowerCase().replace(/^\w/, (c) => c.toUpperCase()));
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
  q("rdCog").addEventListener("click", () => { sound("key"); buzz(); openSettings(); });

  // FINE TUNE: drag the ribbed wheel (one station per 40px), or tap either end.
  const wheel = q("rdWheel");
  let drag = null;
  let ribs = 0;
  const stepBy = (d) => {
    const next = L.radioStep(order, APP.state().selected, d);
    if (next !== APP.state().selected) { sound("tick"); buzz(); APP.tune(next); }
  };
  wheel.addEventListener("pointerdown", (e) => {
    drag = { x: e.clientX, used: 0, moved: 0 };
    wheel.setPointerCapture(e.pointerId);
  });
  wheel.addEventListener("pointermove", (e) => {
    if (!drag) return;
    const dx = e.clientX - drag.x;
    drag.moved = Math.max(drag.moved, Math.abs(dx));
    ribs += e.movementX || 0;
    wheel.style.setProperty("--ribs", `${ribs}px`);
    const steps = L.tuneSteps(dx) - drag.used;
    if (steps) { drag.used += steps; stepBy(Math.sign(steps)); }
  });
  const endDrag = (e) => {
    if (!drag) return;
    if (drag.moved < 6) {
      const r = wheel.getBoundingClientRect();
      stepBy(e.clientX < r.left + r.width / 2 ? -1 : 1);
    }
    drag = null;
  };
  wheel.addEventListener("pointerup", endDrag);
  wheel.addEventListener("pointercancel", () => { drag = null; });
  wheel.addEventListener("keydown", (e) => {
    const d = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1 }[e.key];
    if (d) { e.preventDefault(); stepBy(d); }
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
    levelMeter(v / 100);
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

  // Clock: one, India time unless Settings says local.
  const clockText = q("rdClock");
  function tickClock() {
    try {
      const t = new Intl.DateTimeFormat("en-US", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: clock.zone }).format(new Date());
      clockText.textContent = `${t} ${clock.suffix}`;
    } catch (e) {
      clockText.textContent = clock.suffix;
    }
    clockText.setAttribute("aria-label", clock.label);
  }
  tickClock();
  setInterval(tickClock, 5000);

  // STREAM meter: rests when stopped, wavers while buffering, sits up and lively when live.
  setInterval(() => {
    const st = APP.state();
    const base = !st.wantPlaying ? 0.02 : st.isLive ? 0.72 : 0.35;
    streamMeter(base + (st.wantPlaying ? (Math.random() - 0.5) * (st.isLive ? 0.08 : 0.2) : 0));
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
    q("rdStatus").textContent = $("status").textContent;
    const play = q("rdPlay");
    play.classList.toggle("down", st.wantPlaying);
    play.setAttribute("aria-label", st.wantPlaying ? "Stop" : "Play");
    presets.forEach((row, i) => {
      const show = L.currentShow(STATIONS[i], now);
      row.classList.toggle("on", i === st.selected);
      row.querySelector(".rd-ps").textContent = show ? `${show.name} · ${show.rj}` : "Chennai · Live";
      const bar = row.querySelector(".rd-bar");
      bar.hidden = !show;
      if (show) bar.firstChild.style.width = `${(L.showProgress(show, now) * 100).toFixed(1)}%`;
      row.querySelector(".rd-till").textContent = show ? `till ${L.formatTime(show.end)}` : "";
      row.querySelector(".rd-card").setAttribute("aria-label", `${STATIONS[i].title}${show ? `: ${show.name}` : ""}`);
    });
    switches[1].classList.toggle("on", !!st.sleepAt);
    renderVolume();
  }
  // The name plate's lettering shrinks until "சென்னை வானொலி" fits, never cut off.
  const nameEl = root.querySelector(".rd-name");
  function fitName() {
    if (document.documentElement.dataset.theme !== "radio") return;
    let size = 22;
    nameEl.style.fontSize = `${size}px`;
    while (size > 11 && nameEl.scrollWidth > nameEl.clientWidth) nameEl.style.fontSize = `${--size}px`;
  }
  window.addEventListener("resize", fitName);
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(fitName);

  APP.onRender(render);
  fitName();
  window.TRRadio = { applyTheme, openSettings, render };
})();
