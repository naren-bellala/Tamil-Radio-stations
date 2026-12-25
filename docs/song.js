// "What's playing?": asks the relay to listen to a station and name the song, and shows the
// answer on a ticker, a line that scrolls like a stock ticker. Between answers it shows the time.
(function (root) {
  "use strict";
  const SHOW_SONG_MS = 3 * 60 * 1000;   // about as long as the rest of the song
  const SHOW_NOTE_MS = 20 * 1000;
  const GIVE_UP_MS = 75 * 1000;

  const clean = (v, max) => (typeof v === "string" ? v.replace(/\s+/g, " ").trim().slice(0, max) : "");
  /** The relay's answer as a song, or null. */
  function songOf(s) {
    const title = clean(s && s.title, 120);
    if (!title) return null;
    const year = clean(String((s && s.year) || ""), 4);
    return { title, artist: clean(s.artist, 120), album: clean(s.album, 120), year: /^\d{4}$/.test(year) ? year : "" };
  }
  /** What the ticker reads out for a song: ["♪ Hukum", "Anirudh Ravichander", "Jailer", "2023"]. */
  function songParts(song) {
    const same = song.album.toLowerCase() === song.title.toLowerCase();
    return [`♪ ${song.title}`, song.artist, same ? "" : song.album, song.year].filter(Boolean);
  }
  /** Searches for the song elsewhere. */
  function songLinks(song) {
    const q = encodeURIComponent([song.title, song.artist || song.album].filter(Boolean).join(" "));
    return { youtube: `https://www.youtube.com/results?search_query=${q}`, spotify: `https://open.spotify.com/search/${q}` };
  }

  /** `onChange(state)` runs on every change. phase: idle | listening | song | note. */
  function create({ onChange, fetcher = (...a) => fetch(...a), later = setTimeout, never = clearTimeout }) {
    const state = { phase: "idle", station: -1, song: null, note: "" };
    let job = null, timer = null;
    const set = (next) => { Object.assign(state, { phase: "idle", station: -1, song: null, note: "" }, next); onChange(state); };
    const settle = (next, ms) => { job = null; set(next); timer = later(() => set({}), ms); };
    const say = (note) => { never(timer); settle({ phase: "note", note }, SHOW_NOTE_MS); };

    async function ask(station, url) {
      if (job) return;
      never(timer);
      const me = job = new AbortController();
      const patience = later(() => me.abort(), GIVE_UP_MS);
      set({ phase: "listening", station });
      let next, ms = SHOW_NOTE_MS;
      try {
        const r = await fetcher(url, { method: "POST", signal: me.signal, cache: "no-store" });
        const data = await r.json().catch(() => ({}));
        const song = r.ok ? songOf(data.song) : null;
        if (song) { next = { phase: "song", station, song: { ...song, by: data.by === "audd" ? "audd" : "audiotag" } }; ms = SHOW_SONG_MS; }
        else next = { phase: "note", note: r.ok ? "Couldn't tell. It may be an ad, or the RJ talking." : clean(data.error, 160) || "Couldn't look it up right now." };
      } catch (e) {
        next = { phase: "note", note: "Couldn't look it up. Check your connection." };
      }
      never(patience);
      if (job === me) settle(next, ms);       // else: the station changed meanwhile
    }
    /** Back to the time: the station changed. */
    function clear() {
      const was = job; job = null;
      if (was) was.abort();
      never(timer);
      if (state.phase !== "idle") set({});
    }
    return { ask, clear, say, state };
  }

  /** Draws on `box`: `still(text)` shows a line, `run(parts)` scrolls them round and round. */
  function ticker(box) {
    const line = document.createElement("span");
    line.className = "tick-line";
    box.classList.add("tick");
    box.replaceChildren(line);
    let shown = null;
    const calm = root.matchMedia && root.matchMedia("(prefers-reduced-motion: reduce)");
    /** `short` stands in when `text` doesn't fit. */
    function still(text, short) {
      const key = `${text}|${box.clientWidth}`;
      if (shown === key) return;
      shown = key;
      line.className = "tick-line";
      line.style.animationDuration = "";
      line.textContent = text;
      const pad = getComputedStyle(box), room = box.clientWidth - parseFloat(pad.paddingLeft) - parseFloat(pad.paddingRight);
      if (short && line.offsetWidth > room) line.textContent = short;
    }
    function run(parts) {
      if (calm && calm.matches) { still(parts.join(" · ")); return; }
      const text = parts.join("   ◆   ") + "   ◆   ";
      const wide = box.clientWidth, key = `${text}|${wide}`;
      if (shown === key || !wide) return;
      shown = key;
      line.className = "tick-line";
      line.textContent = text;
      const one = line.scrollWidth;
      // Two equal halves, each at least as long as the window: sliding by one half looks endless.
      const half = text.repeat(Math.max(1, Math.ceil(wide / one)));
      line.textContent = half + half;
      line.style.animationDuration = `${(half.length / 8).toFixed(1)}s`;   // about 8 letters a second
      line.className = "tick-line run";
    }
    return { still, run };
  }

  const api = { create, songOf, songParts, songLinks, ticker, SHOW_SONG_MS, SHOW_NOTE_MS };
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.TRSong = api;
})(typeof window === "object" ? window : this);
