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
  const SHARE_URL = location.origin + location.pathname;

  const audio = new Audio();
  audio.preload = "none";

  let selected = Math.max(0, STATIONS.findIndex((s) => s.id === localStorage.getItem("tr.last")));
  let wantPlaying = false;

  // ---- Page -----------------------------------------------------------------

  const tiles = STATIONS.map((s, i) => {
    const b = document.createElement("button");
    b.className = "tile";
    b.setAttribute("aria-label", s.title);
    const img = document.createElement("img");
    img.src = s.logo;
    img.alt = "";
    b.appendChild(img);
    b.addEventListener("click", () => pick(i));
    $("grid").appendChild(b);
    return b;
  });

  // Wide screens: a list of stations with what's on now (hidden on phones by CSS).
  const rows = STATIONS.map((s, i) => {
    const b = document.createElement("button");
    b.className = "row";
    b.innerHTML = `<img alt=""><div class="body"><div class="name"></div><div class="now"></div><div class="bar"><i></i></div></div><div class="end"></div>`;
    b.querySelector("img").src = s.logo;
    const name = b.querySelector(".name");
    name.textContent = s.title;
    name.insertAdjacentHTML("beforeend", '<span class="eq" aria-hidden="true"><b></b><b></b><b></b></span>');
    b.addEventListener("click", () => pick(i));
    $("rows").appendChild(b);
    return b;
  });

  function renderRows(now) {
    $("listSub").textContent = `${STATIONS.length} Chennai stations · ${L.formatTime(L.istNow(now).minute)} India time`;
    rows.forEach((r, i) => {
      const s = STATIONS[i];
      const show = L.currentShow(s, now);
      r.querySelector(".now").textContent = show ? `${show.name} · ${show.rj}` : "Live";
      const bar = r.querySelector(".bar");
      bar.hidden = !show;
      if (show) bar.firstChild.style.width = `${(L.showProgress(show, now) * 100).toFixed(1)}%`;
      r.querySelector(".end").textContent = show ? `till ${L.formatTime(show.end)}` : "";
      r.classList.toggle("selected", i === selected);
      r.classList.toggle("playing", i === selected && wantPlaying);
      r.setAttribute("aria-current", i === selected ? "true" : "false");
      r.setAttribute("aria-label", `${s.title}. ${show ? `${show.name} with ${show.rj}` : "Live"}${i === selected && wantPlaying ? ". Playing" : ""}`);
    });
  }

  function render() {
    const s = STATIONS[selected];
    const now = new Date();
    const show = L.currentShow(s, now);
    $("title").textContent = s.title;
    $("show").textContent = show ? `${show.name} · ${show.rj}` : s.subtitle;
    $("next").textContent = L.nextLabel(s, now);
    carousel.setImages();
    $("dots").textContent = STATIONS.map((_, i) => (i === selected ? "●" : "○")).join(" ");
    renderRows(now);
    tiles.forEach((t, i) => {
      t.classList.toggle("selected", i === selected);
      t.setAttribute("aria-pressed", String(i === selected));
    });
    $("play").innerHTML = wantPlaying ? "■&nbsp;&nbsp;&nbsp;Stop" : "▶&nbsp;&nbsp;&nbsp;Play";
    $("play").setAttribute("aria-label", wantPlaying ? "Stop" : "Play");
    setColours(s);
    updateMediaSession(s, show);
  }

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
    const s = STATIONS[selected];
    localStorage.setItem("tr.last", s.id);
    audio.src = streamUrl(s);
    setStatus("Connecting…");
    audio.play().catch((e) => {
      if (e && e.name === "NotAllowedError") { wantPlaying = false; setStatus("Tap Play to start"); render(); }
    });
    render();
  }

  function stop() {
    wantPlaying = false;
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

  function go(direction) {
    selected = (selected + direction + STATIONS.length) % STATIONS.length;
    localStorage.setItem("tr.last", STATIONS[selected].id);
    if (wantPlaying) start(); else render();
  }

  audio.addEventListener("playing", () => setStatus("● Live"));
  audio.addEventListener("waiting", () => { if (wantPlaying) setStatus("Buffering…"); });
  audio.addEventListener("error", () => {
    if (!wantPlaying || !audio.getAttribute("src")) return;
    wantPlaying = false;
    setStatus("Stream unavailable right now. Tap Play to retry.");
    render();
  });
  // If the stream ends or stalls for good, reconnect once.
  audio.addEventListener("ended", () => { if (wantPlaying) start(); });

  $("play").addEventListener("click", () => (wantPlaying ? stop() : start()));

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
      const [top, bottom] = L.gradientFor(rgb).map((c) => `rgb(${c.join(",")})`);
      back.style.background = `linear-gradient(${top}, ${bottom})`;
      back.style.opacity = "1";
      front.style.opacity = "0";
      [front, back] = [back, front];
      document.documentElement.style.setProperty("--top", top);
      document.documentElement.style.setProperty("--bottom", bottom);
      document.querySelector('meta[name="theme-color"]').content = top;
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
  let reportFor = null;
  $("reportBtn").addEventListener("click", () => {
    const s = STATIONS[selected];
    const show = L.currentShow(s, new Date());
    const { day, minute } = L.istNow(new Date());
    reportFor = { station: s.id, listed: show ? `${show.name} · ${show.rj}` : "" };
    $("reportCtx").textContent = `${s.title} · ${DAYS[day]} ${L.formatTime(minute)} India time` +
      (show ? ` · We list: ${show.name} (${show.rj})` : " · Nothing listed now");
    $("rErr").textContent = "";
    $("rSend").disabled = false;
    $("report").showModal();
    $("rShow").focus();
  });
  $("rCancel").addEventListener("click", () => $("report").close());
  $("reportForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const suggested = $("rShow").value.trim();
    if (suggested.length < 2) { $("rErr").textContent = "Please type the show's name."; return; }
    if (!relayReady) { $("rErr").textContent = "Reports aren't set up yet."; return; }
    $("rSend").disabled = true;
    $("rErr").textContent = "";
    try {
      const r = await fetch(`${RELAY}/report`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ ...reportFor, suggested, rj: $("rRj").value.trim(), note: $("rNote").value.trim(), app: "web" }),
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

  rows.forEach((r, i) => logoColour(STATIONS[i]).then((rgb) => r.style.setProperty("--c", `rgb(${rgb.join(",")})`)));
  setStatus(relayReady ? "Tap Play to listen" : "Relay not set up yet: add its address to config.js");
  render();
  setInterval(render, 30000); // follow the schedule as shows change
  window.TRApp = { audio, go, start, stop, carousel, state: () => ({ selected, wantPlaying, relay: RELAY }) };
})();
