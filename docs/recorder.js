// Records a station in the browser. It reads the stream over its own connection, next to the
// player's, and keeps it exactly as the station sends it (AAC, or MP3), up to an hour.
// The recording stays in memory until it ends; app.js then saves it as a file.
(function (root) {
  "use strict";
  const LIMIT_MS = 60 * 60 * 1000;

  /** `onChange(state)` runs on every change; `onDone(saved)` once when a recording is ready to save. */
  function create({ onChange, onDone, fetcher = (...a) => fetch(...a), clock = () => Date.now(), limitMs = LIMIT_MS }) {
    // phase: idle | connecting | recording. saved: the last recording, until the next one starts.
    const state = { phase: "idle", station: -1, ms: 0, bytes: 0, saved: null, note: "" };
    let job = null;

    function start(station, url, nameFor) {
      if (job) return;
      const me = job = { abort: new AbortController(), stopped: false };
      Object.assign(state, { phase: "connecting", station, ms: 0, bytes: 0, saved: null, note: "" });
      onChange(state);
      run(me, url, nameFor);
    }

    /** Stops, keeping what's recorded. */
    function stop() {
      if (!job) return;
      job.stopped = true;
      job.abort.abort();
    }

    async function run(me, url, nameFor) {
      const chunks = [];
      let note = "", type = "audio/aac", began = 0, timer = null, bytes = 0;
      const elapsed = () => (began ? Math.min(clock() - began, limitMs) : 0);
      const tick = () => { state.ms = elapsed(); state.bytes = bytes; onChange(state); };
      try {
        const r = await fetcher(url, { signal: me.abort.signal, cache: "no-store" });
        if (!r.ok || !r.body) throw new Error("the station isn't answering");
        type = (r.headers.get("Content-Type") || type).split(";")[0];
        const reader = r.body.getReader();
        for (;;) {
          const { done, value } = await reader.read();
          if (done) { note = "The station stopped sending, so the recording ended."; break; }
          if (!began) {
            began = clock();
            state.phase = "recording";
            timer = setInterval(() => { tick(); if (elapsed() >= limitMs) { me.limit = true; me.abort.abort(); } }, 500);
          }
          chunks.push(value);
          bytes += value.length;
          if (bytes === value.length) tick();
          if (elapsed() >= limitMs) { me.limit = true; me.abort.abort(); break; }
        }
      } catch (e) {
        if (!me.stopped && !me.limit) note = bytes ? "The connection dropped, so the recording ended." : "Couldn't record: the station isn't answering.";
      }
      clearInterval(timer);
      if (me.limit) note = "Stopped at the 1-hour limit.";
      const ms = elapsed();
      const saved = bytes ? { name: `${nameFor}.${/mpeg|mp3/.test(type) ? "mp3" : "aac"}`, blob: new Blob(chunks, { type }), ms, bytes } : null;
      job = null;
      Object.assign(state, { phase: "idle", ms, bytes, saved, note });
      onChange(state);
      if (saved) onDone(saved, note);
    }

    return { start, stop, state };
  }

  const api = { create, LIMIT_MS };
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.TRRecorder = api;
})(this);
