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

  function render() {
    const s = STATIONS[selected];
    const now = new Date();
    const show = L.currentShow(s, now);
    $("title").textContent = s.title;
    $("show").textContent = show ? `${show.name} · ${show.rj}` : s.subtitle;
    $("next").textContent = L.nextLabel(s, now);
    $("artImg").src = s.logo;
    $("artImg").alt = s.title;
    $("dots").textContent = STATIONS.map((_, i) => (i === selected ? "●" : "○")).join(" ");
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

  // ---- Swipe the artwork ----------------------------------------------------

  let downX = null, downY = null;
  const art = $("art");
  art.addEventListener("pointerdown", (e) => { downX = e.clientX; downY = e.clientY; });
  art.addEventListener("pointerup", (e) => {
    if (downX === null) return;
    const dx = e.clientX - downX, dy = e.clientY - downY;
    downX = null;
    if (Math.abs(dx) < 40 || Math.abs(dx) < Math.abs(dy)) return;
    const dir = dx < 0 ? 1 : -1; // swipe left = next
    art.style.transform = `translateX(${-dir * 60}px)`;
    art.style.opacity = "0";
    setTimeout(() => {
      go(dir);
      art.style.transition = "none";
      art.style.transform = `translateX(${dir * 60}px)`;
      requestAnimationFrame(() => {
        art.style.transition = "";
        art.style.transform = "";
        art.style.opacity = "";
      });
    }, 150);
  });
  art.addEventListener("pointercancel", () => { downX = null; });
  document.addEventListener("keydown", (e) => {
    if (e.key === "ArrowRight") go(1);
    else if (e.key === "ArrowLeft") go(-1);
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

  // ---- Start -----------------------------------------------------------------

  setStatus(relayReady ? "Tap Play to listen" : "Relay not set up yet: add its address to config.js");
  render();
  setInterval(render, 30000); // follow the schedule as shows change
  window.TRApp = { audio, go, start, stop, state: () => ({ selected, wantPlaying, relay: RELAY }) };
})();
