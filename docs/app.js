// Tamil Radio web player. Data: data.js (generated from the Android app).
// Logic: logic.js. Relay address: config.js (or ?relay=... for testing).
(function () {
  "use strict";
  const STATIONS = window.TR_STATIONS;
  const L = window.TRLogic;
  const $ = (id) => document.getElementById(id);

  const params = new URLSearchParams(location.search);
  const RELAY = (params.get("relay") || window.TR_RELAY || "").replace(/\/+$/, "");
  // https in real use; http://localhost only for local testing.
  const relayReady = (/^https:\/\//.test(RELAY) || /^http:\/\/(localhost|127\.0\.0\.1)[:/]/.test(RELAY)) && !RELAY.includes("YOUR-");
  const SHARE_URL = window.TR_SHARE_URL || location.origin + location.pathname;   // the Mac app sets it

  const audio = new Audio();
  audio.preload = "none";

  let selected = Math.max(0, STATIONS.findIndex((s) => s.id === localStorage.getItem("tr.last")));
  let wantPlaying = false;
  let isLive = false;          // audio is actually coming through

  // ---- Page -----------------------------------------------------------------

  const ICON = {
    live: "M7.76 16.24C6.67 15.16 6 13.66 6 12s.67-3.16 1.76-4.24l1.42 1.42C8.45 9.9 8 10.9 8 12c0 1.1.45 2.1 1.17 2.83l-1.41 1.41zm8.48 0C17.33 15.16 18 13.66 18 12s-.67-3.16-1.76-4.24l-1.42 1.42C15.55 9.9 16 10.9 16 12c0 1.1-.45 2.1-1.17 2.83l1.41 1.41zM12 10c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z",
    play: "M8 5v14l11-7z",
    stop: "M6 6h12v12H6z",
  };

  // ---- Station rows (Live tab) ---------------------------------

  function makeRow(i, parent) {
    const s = STATIONS[i];
    const row = document.createElement("div");
    row.className = "row";
    row.innerHTML =
      `<button class="pick"><img alt=""><span class="body"><span class="top"><span class="name"></span>` +
      `<span class="end"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICON.live}"/></svg><span></span></span></span>` +
      `<span class="now"></span><span class="bar"><i></i></span></span></button>`;
    row.querySelector("img").src = s.logo;
    const name = row.querySelector(".name");
    name.textContent = s.title;
    name.insertAdjacentHTML("beforeend", '<span class="eq" aria-hidden="true"><b></b><b></b><b></b></span>');
    row.querySelector(".pick").addEventListener("click", () => pick(i));
    parent.appendChild(row);
    return row;
  }
  const rows = STATIONS.map((_, i) => makeRow(i, $("paneLive")));

  function renderRows(now) {
    $("listSub").textContent = `Chennai · ${STATIONS.length} stations live`;
    $("liveCount").textContent = `Live (${STATIONS.length})`;
    const update = (r, i) => {
      const s = STATIONS[i];
      const show = L.currentShow(s, now);
      r.querySelector(".now").textContent = show ? `${show.name} · ${show.rj}` : "Chennai · Live";
      const bar = r.querySelector(".bar");
      bar.hidden = !show;
      if (show) bar.firstChild.style.width = `${(L.showProgress(show, now) * 100).toFixed(1)}%`;
      const end = r.querySelector(".end");
      end.hidden = !show;
      end.lastChild.textContent = show ? `Till ${L.formatTime(show.end)}` : "";
      r.classList.toggle("selected", i === selected);
      r.classList.toggle("playing", i === selected && wantPlaying);
      const pickBtn = r.querySelector(".pick");
      pickBtn.setAttribute("aria-current", i === selected ? "true" : "false");
      pickBtn.setAttribute("aria-label", `${s.title}. ${show ? `${show.name} with ${show.rj}, till ${L.formatTime(show.end)}` : "Live"}${i === selected && wantPlaying ? ". Playing" : ""}`);
    };
    rows.forEach(update);
  }

  // ---- Tabs ----------------------------------------------------------------------

  const TABS = { tabLive: "paneLive", tabSched: "paneSched" };
  function showTab(id) {
    for (const [tab, pane] of Object.entries(TABS)) {
      $(tab).setAttribute("aria-selected", String(tab === id));
      $(pane).hidden = tab !== id;
    }
    localStorage.setItem("tr.tab", id);
    if (id === "tabSched") renderSchedule();
  }
  Object.keys(TABS).forEach((t) => $(t).addEventListener("click", () => showTab(t)));

  // ---- Schedules tab ------------------------------------------------------------

  const DAY_NAMES = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
  const DAY_LONG = ["", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
  let schedStation = null, schedDay = null;   // null: follow the selected station / today
  const chips = STATIONS.map((s, i) => {
    const b = document.createElement("button");
    b.innerHTML = '<img alt="">';
    b.firstChild.src = s.logo;
    b.setAttribute("aria-label", s.title);
    b.addEventListener("click", () => { schedStation = i; renderSchedule(); });
    $("schedStations").appendChild(b);
    return b;
  });
  const dayBtns = [1, 2, 3, 4, 5, 6, 7].map((d) => {
    const b = document.createElement("button");
    b.addEventListener("click", () => { schedDay = d; renderSchedule(); });
    $("schedDays").appendChild(b);
    return b;
  });

  function renderSchedule() {
    if ($("paneSched").hidden) return;
    const now = new Date();
    const today = L.istNow(now).day;
    const i = schedStation ?? selected, day = schedDay ?? today;
    const s = STATIONS[i];
    chips.forEach((c, k) => c.setAttribute("aria-pressed", String(k === i)));
    dayBtns.forEach((b, k) => {
      b.textContent = k + 1 === today ? "Today" : DAY_NAMES[k + 1];
      b.setAttribute("aria-pressed", String(k + 1 === day));
      b.setAttribute("aria-label", DAY_LONG[k + 1]);
    });
    const onAir = L.currentShow(s, now);
    const list = $("schedList");
    list.style.setProperty("--c", rows[i].style.getPropertyValue("--c") || "#fff");
    list.innerHTML = "";
    const slots = L.daySchedule(s, day);
    if (!slots.length) {
      list.innerHTML = `<li class="empty-slot"><span class="time"></span><span class="sname">No shows listed for ${DAY_LONG[day]}</span><span class="rj">${s.title} plays music and shows we don't have times for.</span></li>`;
    }
    $("addShow").onclick = () => openEdit(i, day, null);
    $("addShow").setAttribute("aria-label", `Add a missing show on ${DAY_LONG[day]}`);
    for (const slot of slots) {
      const li = document.createElement("li");
      const live = day === today && onAir && onAir.name === slot.name && onAir.start === slot.start;
      li.className = live ? "now" : "";
      li.innerHTML = '<span class="time"></span><span class="sname"></span><span class="rj"></span>' +
        '<button class="edit"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"/></svg></button>';
      li.children[0].textContent = L.formatRange(slot.start, slot.end);
      li.children[1].textContent = slot.name;
      li.children[2].textContent = slot.rj;
      li.children[3].setAttribute("aria-label", `Correct ${slot.name}`);
      li.children[3].addEventListener("click", () => openEdit(i, day, slot));
      list.appendChild(li);
    }
  }

  function render() {
    const s = STATIONS[selected];
    const now = new Date();
    const show = L.currentShow(s, now);
    $("title").textContent = s.title;
    $("show").textContent = show ? `${show.name} · ${show.rj}` : s.subtitle;
    $("next").textContent = L.nextLabel(s, now, true);
    $("live").classList.toggle("on", wantPlaying && isLive);
    carousel.setImages();
    $("dots").textContent = STATIONS.map((_, i) => (i === selected ? "●" : "○")).join(" ");
    renderRows(now);
    renderSchedule();
    renderSleep();
    $("playPath").setAttribute("d", wantPlaying ? ICON.stop : ICON.play);
    $("play").setAttribute("aria-label", wantPlaying ? "Stop" : "Play");
    setColours(s);
    updateMediaSession(s, show);
    renderRecording();
    renderSong();
    renderHooks.forEach((f) => f());
  }
  const renderHooks = [];   // other views (the Radio look) redraw after each render

  function setStatus(text) { $("status").textContent = text; }

  // ---- Playback -------------------------------------------------------------

  function streamUrl(s) {
    // A fresh URL each time, so playback always starts at live (never old buffered audio).
    return `${RELAY}/${s.channel}?t=${Date.now()}`;
  }

  function start() {
    if (!relayReady) {
      setStatus("Relay not set up yet: add its address to config.js");
      return;
    }
    wantPlaying = true;
    if (song.state.station !== selected) song.clear();
    // A recording is of one station: changing station ends it.
    if (recorder.state.phase !== "idle" && recorder.state.station !== selected) recorder.stop();
    const s = STATIONS[selected];
    localStorage.setItem("tr.last", s.id);
    audio.src = streamUrl(s);
    isLive = false;
    setStatus("Connecting…");
    audio.play().catch((e) => {
      if (e && e.name === "NotAllowedError") { wantPlaying = false; setStatus("Tap Play to start"); render(); }
    });
    render();
  }

  function stop() {
    wantPlaying = false;
    isLive = false;
    sleepAt = null;
    recorder.stop();     // recording goes with playing
    audio.pause();
    audio.removeAttribute("src");
    audio.load(); // closes the stream connection
    setStatus("Stopped");
    render();
  }

  function pick(i) {
    if (wantPlaying && i === selected) return;
    selected = i;
    start();
  }

  /** Tunes to station `i`: plays it if the radio is on, otherwise just selects it. */
  function tune(i) {
    if (i === selected) return;
    selected = i;
    song.clear();
    localStorage.setItem("tr.last", STATIONS[selected].id);
    if (wantPlaying) start(); else render();
  }

  function go(direction) {
    selected = (selected + direction + STATIONS.length) % STATIONS.length;
    song.clear();
    localStorage.setItem("tr.last", STATIONS[selected].id);
    if (wantPlaying) start(); else render();
  }

  audio.addEventListener("playing", () => { isLive = true; setStatus("Playing live"); render(); });
  audio.addEventListener("waiting", () => { if (wantPlaying) { isLive = false; setStatus("Buffering…"); render(); } });
  audio.addEventListener("error", () => {
    if (!wantPlaying || !audio.getAttribute("src")) return;
    wantPlaying = false;
    recorder.stop();
    setStatus("Stream unavailable right now. Tap Play to retry.");
    render();
  });
  // If the stream ends or stalls for good, reconnect once.
  audio.addEventListener("ended", () => { if (wantPlaying) start(); });

  $("play").addEventListener("click", () => (wantPlaying ? stop() : start()));
  $("prev").addEventListener("click", () => carousel.slideTo(-1));
  $("nextBtn").addEventListener("click", () => carousel.slideTo(1));

  // ---- Recording ------------------------------------------------------------------

  const recHooks = [];       // other views (the Radio look) follow the recorder
  const recorder = window.TRRecorder.create({
    onChange: () => renderRecording(),
    onDone: (saved, note) => {
      saveRecording();
      toast(`${note ? note + " " : ""}Saved: ${L.duration(saved.ms)}, ${L.fileSize(saved.bytes)}`);
    },
  });
  /** Record, or stop recording. Recording goes with playing, so it starts playing too. */
  function toggleRecording() {
    if (recorder.state.phase !== "idle") { recorder.stop(); return; }
    if (!wantPlaying) start();
    if (!wantPlaying) return;        // no relay: start() has said so
    const s = STATIONS[selected], now = new Date();
    recorder.start(selected, streamUrl(s), L.recordingName(s.title, L.currentShow(s, now)?.name, now));
  }
  /** Saves the last recording as a file (again, if the browser didn't the first time). */
  async function saveRecording(tapped) {
    const saved = recorder.state.saved;
    if (!saved) return;
    // An iPhone's Home Screen app can't download files, but its share sheet can save them.
    if (tapped && navigator.standalone && navigator.canShare) {
      const files = [new File([saved.blob], saved.name, { type: saved.blob.type })];
      if (navigator.canShare({ files })) {
        try { await navigator.share({ files }); } catch (e) { /* cancelled */ }
        return;
      }
    }
    const a = document.createElement("a");
    const url = URL.createObjectURL(saved.blob);
    a.href = url;
    a.download = saved.name;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  }
  function renderRecording() {
    const { phase, ms, bytes, saved, note, station } = recorder.state;
    const on = phase !== "idle";
    $("rec").classList.toggle("on", on);
    $("rec").setAttribute("aria-label", on ? "Stop recording" : "Record");
    const hide = !on && !saved && !note;
    if ($("recPanel").hidden !== hide) { $("recPanel").hidden = hide; carousel.layout(0, false); }   // laptops: the logo makes room
    $("recPanel").classList.toggle("on", on);
    $("recTitle").textContent = on ? `Recording ${STATIONS[station].title}` : saved ? "Recording saved" : "Not recorded";
    $("recInfo").textContent = phase === "connecting" ? "Connecting…"
      : on ? `${L.duration(ms)} · ${L.fileSize(bytes)} · stops by itself at 60:00`
      : [saved && `${L.duration(saved.ms)} · ${L.fileSize(saved.bytes)} · in your downloads`, note].filter(Boolean).join(" · ");
    $("recSave").hidden = !saved;
    recHooks.forEach((f) => f());
  }
  $("rec").addEventListener("click", toggleRecording);
  $("recSave").addEventListener("click", () => saveRecording(true));
  // It's only in this page until it's saved: ask before closing.
  window.addEventListener("beforeunload", (e) => { if (recorder.state.phase !== "idle") { e.preventDefault(); e.returnValue = ""; } });

  // ---- What's playing? ------------------------------------------------------------
  // The relay listens to the station for a few seconds and asks a song service what it is.

  const songHooks = [];      // the Radio look has its own ticker
  const song = window.TRSong.create({ onChange: () => { renderSong(); songHooks.forEach((f) => f()); } });
  const bar = window.TRSong.ticker($("ticker"));
  function identify() {
    if (!relayReady) { song.say("Relay not set up yet."); return; }
    if (!wantPlaying) { song.say("Press Play first, then ask what's playing."); return; }
    song.ask(selected, `${RELAY}/identify/${STATIONS[selected].channel}`);
  }
  /** Puts the song, a message or `idle` (the time) on a ticker. */
  function showOn(line, idle) {
    const { phase, song: found, note } = song.state;
    if (phase === "listening") line.still("LISTENING…");
    else if (phase === "song") line.run(window.TRSong.songParts(found));
    else if (phase === "note") line.run([note]);
    else line.still(idle, idle.split(" · ")[1]);   // just the time, where the date doesn't fit
  }
  function renderSong() {
    const { phase, song: found, note } = song.state, busy = phase === "listening";
    $("songBtn").classList.toggle("small", !!(found || note));   // phones: more room for the ticker
    showOn(bar, L.timeLine(new Date(), L.CLOCKS[0]));
    $("ticker").disabled = !found;
    $("ticker").setAttribute("aria-label", found ? "Song details" : "Time");
    $("songBtn").classList.toggle("on", busy);
    $("songBtn").setAttribute("aria-busy", String(busy));
    // Read out once, instead of the scrolling copies.
    const said = busy ? "Listening" : found ? window.TRSong.songParts(found).join(", ") : note;
    if ($("songSaid").textContent !== said) $("songSaid").textContent = said;
  }
  function openSong() {
    const found = song.state.song;
    if (!found) return;
    const links = window.TRSong.songLinks(found);
    $("songTitle").textContent = found.title;
    $("songArtist").textContent = found.artist;
    $("songAlbum").textContent = [found.album, found.year].filter(Boolean).join(" · ");
    $("songYt").href = links.youtube;
    $("songSp").href = links.spotify;
    const [by, site] = found.by === "audd" ? ["AudD", "https://audd.io/"] : ["AudioTag", "https://audiotag.info/"];
    $("songBy").textContent = by; $("songBy").href = site;
    $("songDlg").showModal();
  }
  $("songBtn").addEventListener("click", identify);
  $("ticker").addEventListener("click", openSong);
  $("songClose").addEventListener("click", () => $("songDlg").close());
  window.addEventListener("resize", renderSong);

  // ---- Sleep timer ----------------------------------------------------------------

  let sleepAt = null;   // ms timestamp, or null
  function renderSleep() {
    const left = sleepAt ? Math.max(0, Math.ceil((sleepAt - Date.now()) / 60000)) : 0;
    $("sleepBadge").textContent = sleepAt ? `${left}m` : "";
    $("sleep").classList.toggle("active", !!sleepAt);
    $("sleep").setAttribute("aria-label", sleepAt ? `Sleep timer: stops in ${left} minutes` : "Sleep timer");
  }
  $("sleep").addEventListener("click", () => {
    const show = L.currentShow(STATIONS[selected], new Date());
    $("sleepShow").disabled = !show;
    $("sleepShow").textContent = show ? `End of this show (${L.formatTime(show.end)})` : "End of this show";
    $("sleepOff").hidden = !sleepAt;
    $("sleepCtx").textContent = sleepAt ? `Stops in ${Math.ceil((sleepAt - Date.now()) / 60000)} min. Change to:` : "Stop playing after:";
    $("sleepDlg").showModal();
  });
  $("sleepCancel").addEventListener("click", () => $("sleepDlg").close());
  $("sleepChoices").addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b) return;
    const v = b.dataset.min;
    if (v === "off") { sleepAt = null; toast("Sleep timer off"); }
    else {
      sleepAt = L.sleepDeadline(new Date(), v === "show" ? "show" : Number(v), L.currentShow(STATIONS[selected], new Date()));
      toast(`Sleep timer: stops at ${new Date(sleepAt).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}`);
    }
    $("sleepDlg").close();
    renderSleep();
  });
  setInterval(() => {
    if (!sleepAt) return;
    if (Date.now() >= sleepAt) { stop(); toast("Sleep timer: stopped"); }
    else renderSleep();
  }, 5000);

  // ---- Volume -----------------------------------------------------------------------
  // iPhones and iPads don't let pages change the volume (only the buttons do): hide it there.

  audio.volume = 0.5;
  if (audio.volume !== 0.5) $("volPanel").hidden = true;
  const savedVol = Number(localStorage.getItem("tr.vol") ?? 100);
  $("vol").value = String(savedVol);
  audio.volume = savedVol / 100;
  $("vol").addEventListener("input", () => {
    audio.volume = Number($("vol").value) / 100;
    localStorage.setItem("tr.vol", $("vol").value);
  });

  // ---- Carousel: swipe the artwork ------------------------------------------
  // Five slides: the selected station in the middle, two neighbours each side.
  // While dragging they follow the finger; on release they settle on the nearest
  // station. After a change the images shift by one, so nothing visibly jumps.

  const carousel = (() => {
    const el = $("art");
    const SLOTS = [-2, -1, 0, 1, 2];
    const slides = SLOTS.map(() => {
      const d = document.createElement("div");
      d.className = "slide";
      const img = document.createElement("img");
      img.alt = "";
      img.draggable = false;
      d.appendChild(img);
      el.appendChild(d);
      return d;
    });
    const n = STATIONS.length;
    const at = (k) => STATIONS[(((selected + k) % n) + n) % n];
    const step = () => slides[2].offsetWidth * 0.78;   // distance between slide centres

    // offset: how far the row has moved, in slides (-1 = next station is centred).
    function layout(offset, animate) {
      slides.forEach((d, i) => {
        const pos = SLOTS[i] + offset;
        const away = Math.min(Math.abs(pos), 1);        // 0 in the middle, 1 at the sides
        const scale = 1 - 0.28 * away;
        d.classList.toggle("animate", animate);
        d.style.transform = `translateX(${pos * step()}px) scale(${scale})`;
        d.style.filter = away > 0.01 ? `blur(${(4 * away).toFixed(2)}px)` : "none";
        d.style.opacity = String(Math.max(0, 1 - 0.45 * away - Math.max(0, Math.abs(pos) - 1)));
        d.style.zIndex = String(10 - Math.round(Math.abs(pos) * 2));
      });
    }
    function setImages() {
      slides.forEach((d, i) => {
        const st = at(SLOTS[i]);
        const img = d.firstChild;
        if (img.getAttribute("src") !== st.logo) img.src = st.logo;
        d.setAttribute("aria-hidden", SLOTS[i] === 0 ? "false" : "true");
        img.alt = SLOTS[i] === 0 ? st.title : "";
      });
    }

    let busy = false;
    // Animate to the neighbour in `dir` (+1 next, -1 previous), then make it the station.
    function slideTo(dir) {
      if (busy) return;
      busy = true;
      layout(-dir, true);
      setTimeout(() => { go(dir); layout(0, false); busy = false; }, 270);
    }

    let startX = null, startY = null, startT = 0, dx = 0, horizontal = null;
    el.addEventListener("pointerdown", (e) => {
      if (busy) return;
      startX = e.clientX; startY = e.clientY; startT = e.timeStamp; dx = 0; horizontal = null;
    });
    el.addEventListener("pointermove", (e) => {
      if (startX === null) return;
      dx = e.clientX - startX;
      const dy = e.clientY - startY;
      if (horizontal === null && (Math.abs(dx) > 8 || Math.abs(dy) > 8)) {
        horizontal = Math.abs(dx) > Math.abs(dy);
        if (horizontal) { el.setPointerCapture(e.pointerId); el.classList.add("dragging"); }
      }
      if (horizontal) layout(Math.max(-1, Math.min(1, dx / step())), false);
    });
    function end(e) {
      if (startX === null) return;
      const wasHorizontal = horizontal;
      startX = null;
      el.classList.remove("dragging");
      if (!wasHorizontal) {
        // A tap: on a side logo, go to that station.
        if (e.type !== "pointerup" || Math.abs(dx) > 8) return;
        const r = el.getBoundingClientRect(), mid = r.left + r.width / 2;
        const half = slides[2].offsetWidth / 2;
        if (e.clientX > mid + half) slideTo(1);
        else if (e.clientX < mid - half) slideTo(-1);
        return;
      }
      const speed = Math.abs(dx) / Math.max(1, e.timeStamp - startT);  // px per ms
      if (e.type === "pointerup" && (Math.abs(dx) > step() / 3 || (speed > 0.5 && Math.abs(dx) > 20))) {
        slideTo(dx < 0 ? 1 : -1);                    // swipe left = next
      } else {
        layout(0, true);                             // not far enough: spring back
      }
    }
    el.addEventListener("pointerup", end);
    el.addEventListener("pointercancel", end);
    window.addEventListener("resize", () => layout(0, false));

    return { setImages, layout, slideTo };
  })();
  carousel.layout(0, false);

  document.addEventListener("keydown", (e) => {
    if (e.key === "ArrowRight") carousel.slideTo(1);
    else if (e.key === "ArrowLeft") carousel.slideTo(-1);
    else if (e.key === " " && e.target === document.body) { e.preventDefault(); wantPlaying ? stop() : start(); }
  });

  // ---- Background colour from the logo ---------------------------------------

  const colourCache = {};
  let front = $("bgA"), back = $("bgB");

  function logoColour(s) {
    if (colourCache[s.id]) return Promise.resolve(colourCache[s.id]);
    return new Promise((resolve) => {
      const img = new Image();
      img.onload = () => {
        try {
          const c = document.createElement("canvas");
          c.width = c.height = 48;
          const g = c.getContext("2d", { willReadFrequently: true });
          g.drawImage(img, 0, 0, 48, 48);
          resolve((colourCache[s.id] = L.primaryColor(g.getImageData(0, 0, 48, 48).data)));
        } catch (e) { resolve([0x8e, 0x1b, 0x1b]); }
      };
      img.onerror = () => resolve([0x8e, 0x1b, 0x1b]);
      img.src = s.logo;
    });
  }

  let colourFor = null;
  function setColours(s) {
    if (colourFor === s.id) return;
    colourFor = s.id;
    logoColour(s).then((rgb) => {
      if (colourFor !== s.id) return;
      back.style.background = `radial-gradient(64vmax 50vmax at var(--gx) 32%, rgba(${rgb.join(",")},.42), transparent 70%), ` +
        "linear-gradient(160deg, #121a2c, #0b0f1a)";
      back.style.opacity = "1";
      front.style.opacity = "0";
      [front, back] = [back, front];
    });
  }

  // ---- Lock screen / headset / car controls (Media Session) ------------------

  function updateMediaSession(s, show) {
    if (!("mediaSession" in navigator)) return;
    navigator.mediaSession.metadata = new MediaMetadata({
      title: s.title,
      artist: show ? `${show.name} · ${show.rj}` : s.subtitle,
      album: "Tamil Radio",
      artwork: [{ src: new URL(s.logo, location.href).href, sizes: "320x320", type: "image/jpeg" }],
    });
    navigator.mediaSession.playbackState = wantPlaying ? "playing" : "paused";
  }
  if ("mediaSession" in navigator) {
    const ms = navigator.mediaSession;
    const set = (a, fn) => { try { ms.setActionHandler(a, fn); } catch (e) { /* not supported */ } };
    set("play", start);
    set("pause", stop);
    set("stop", stop);
    set("nexttrack", () => go(1));
    set("previoustrack", () => go(-1));
  }

  // ---- Share -----------------------------------------------------------------

  function toast(text) {
    const t = $("toast");
    t.textContent = text;
    t.classList.add("show");
    setTimeout(() => t.classList.remove("show"), 2200);
  }
  $("share").addEventListener("click", async () => {
    const data = {
      title: "Tamil Radio",
      text: "Listen live to Chennai FM stations: Mirchi, Suryan, Radio City, Big FM and Hello FM.",
      url: SHARE_URL,
    };
    if (navigator.share) {
      try { await navigator.share(data); } catch (e) { /* cancelled */ }
    } else {
      try { await navigator.clipboard.writeText(SHARE_URL); toast("Link copied"); }
      catch (e) { toast(SHARE_URL); }
    }
  });

  // ---- Report what's really on ---------------------------------------------
  // The schedules are typed in by hand and drift. Listeners can say what's on now;
  // the report goes to the relay, where the owner approves it and updates the app.

  const DAYS = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
  // What the open form is about: { station, listed, kind, day, slot (the show as listed) }.
  let reportFor = null;
  function openReport(title, ctx, values) {
    $("reportTitle").textContent = title;
    $("reportCtx").textContent = ctx;
    $("rShow").value = values.name || "";
    $("rRj").value = values.rj || "";
    $("rNote").value = "";
    $("rNote").placeholder = values.notePlaceholder;
    $("rTimes").hidden = !values.times;
    $("rStart").value = values.start || "";
    $("rEnd").value = values.end || "";
    $("rErr").textContent = "";
    $("rSend").disabled = false;
    $("report").showModal();
    $("rShow").focus();
  }
  /** The Schedules tab's pencil (a listed show) or "Add a missing show" (slot null). */
  function openEdit(i, day, slot) {
    const s = STATIONS[i];
    reportFor = { station: s.id, listed: slot ? `${slot.name} · ${slot.rj}` : "", kind: slot ? "edit" : "add", day,
      slot: slot ? { day, start: slot.start, end: slot.end } : null, was: slot };
    openReport(slot ? "Correct this show" : "Add a missing show",
      `${s.title} · ${DAY_LONG[day]}, India time · ` +
        (slot ? `We list: ${slot.name} (${slot.rj || "no RJ"}), ${L.formatRange(slot.start, slot.end)}` : "A show we don't list yet"),
      { name: slot?.name, rj: slot?.rj, times: true, start: slot ? L.toClock(slot.start) : "", end: slot ? L.toClock(slot.end) : "",
        notePlaceholder: slot ? "e.g. weekdays only" : "e.g. which days it's on" });
  }
  $("reportBtn").addEventListener("click", () => {
    const s = STATIONS[selected];
    const show = L.currentShow(s, new Date());
    const { day, minute } = L.istNow(new Date());
    // The listed show's slot, on the day it started (a show past midnight began yesterday).
    const slot = show && { day: minute < show.start ? (day + 5) % 7 + 1 : day, start: show.start, end: show.end };
    reportFor = { station: s.id, listed: show ? `${show.name} · ${show.rj}` : "", kind: "now", nowSlot: slot };
    openReport("What's on right now?", `${s.title} · ${DAYS[day]} ${L.formatTime(minute)} India time` +
      (show ? ` · We list: ${show.name} (${show.rj})` : " · Nothing listed now"),
      { notePlaceholder: "e.g. it starts at 7 PM, not 6" });
  });
  $("rCancel").addEventListener("click", () => $("report").close());
  $("reportForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const suggested = $("rShow").value.trim();
    if (suggested.length < 2) { $("rErr").textContent = "Please type the show's name."; return; }
    const rj = $("rRj").value.trim(), note = $("rNote").value.trim();
    const { kind, day, slot, was, station, listed, nowSlot } = reportFor;
    const body = { station, listed, suggested, rj, note, app: "web" };
    if (nowSlot) body.slot = nowSlot;
    if (kind !== "now") {
      const change = L.slotFrom(day, $("rStart").value, $("rEnd").value);
      if (!change) { $("rErr").textContent = "Please give when it starts and ends (not the same time)."; return; }
      if (change.end - change.start > 12 * 60) { $("rErr").textContent = "That's over 12 hours: check AM and PM."; return; }
      if (was && suggested === was.name && rj === was.rj && change.start === slot.start && change.end === slot.end && !note) {
        $("rErr").textContent = "Change the name, RJ or times first."; return;
      }
      Object.assign(body, { kind, change }, slot ? { slot } : {});
    }
    if (!relayReady) { $("rErr").textContent = "Reports aren't set up yet."; return; }
    $("rSend").disabled = true;
    $("rErr").textContent = "";
    try {
      const r = await fetch(`${RELAY}/report`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      });
      if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || "Couldn't send. Please try again.");
      $("report").close();
      $("rShow").value = $("rRj").value = $("rNote").value = "";
      toast("Thanks! Sent for review.");
    } catch (err) {
      $("rErr").textContent = err.message === "Failed to fetch" ? "Couldn't send. Check your connection." : err.message;
      $("rSend").disabled = false;
    }
  });

  // ---- Start -----------------------------------------------------------------

  STATIONS.forEach((s, i) => logoColour(s).then((rgb) => {
    const c = `rgb(${L.shade(rgb, 0.55, 0.95).join(",")})`;
    rows[i].style.setProperty("--c", c);
    renderSchedule();
  }));
  setStatus(relayReady ? "Tap Play to listen" : "Relay not set up yet: add its address to config.js");
  // ---- Schedule changes the owner approved (served by the relay) -----------------
  // Laid over the schedule built into data.js. The last copy is kept in this browser,
  // so it applies at once; a fresh one is fetched on each visit.
  const BASE = STATIONS.map((s) => ({ ...s }));
  function useChanges(changes) {
    const next = L.applyChanges(BASE, changes);
    STATIONS.forEach((s, i) => { s.shows = next[i].shows; });
  }
  try { useChanges(JSON.parse(localStorage.getItem("tr.changes") || "[]")); } catch (e) { /* ignore a bad copy */ }
  if (relayReady) {
    fetch(`${RELAY}/schedule`).then((r) => (r.ok ? r.json() : null)).then((data) => {
      if (!data || !Array.isArray(data.changes)) return;
      const text = JSON.stringify(data.changes);
      if (text === (localStorage.getItem("tr.changes") || "[]")) return;
      localStorage.setItem("tr.changes", text);
      useChanges(data.changes);
      render();
      renderSchedule();
    }).catch(() => {});
  }

  showTab(TABS[localStorage.getItem("tr.tab")] ? localStorage.getItem("tr.tab") : "tabLive");
  render();
  setInterval(renderSong, 5000);
  setInterval(render, 30000); // follow the schedule as shows change
  window.TRApp = {
    audio, go, start, stop, carousel, showTab, pick, tune, toast, renderSchedule, toggleRecording, saveRecording,
    state: () => ({ selected, wantPlaying, isLive, sleepAt, relay: RELAY }),
    identify, openSong, showOn, song: song.state,
    onSong: (f) => { songHooks.push(f); f(); },
    recording: recorder.state,
    onRecording: (f) => { recHooks.push(f); f(); },
    onRender: (f) => { renderHooks.push(f); f(); },
  };
})();
