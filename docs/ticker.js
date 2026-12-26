// A line that can scroll like a stock ticker. It shows the time; run() is there for longer news.
(function (root) {
  "use strict";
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

  const api = { ticker };
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.TRTicker = api;
})(typeof window === "object" ? window : this);
