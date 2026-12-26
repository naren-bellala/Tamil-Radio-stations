// The line at the top: it shows its pages in turn, the longer ones scrolling past like a stock ticker.
(function (root) {
  "use strict";
  const LETTERS_A_SECOND = 8, HOLD_MS = 8000;
  /** Draws on `box`: `still(text)` shows a line, `pass(text)` scrolls it past once. */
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
    /** Gives how long it takes, in ms. */
    function pass(text, short) {
      if (calm && calm.matches) { still(text, short); return HOLD_MS; }
      const wide = box.clientWidth;
      shown = null;
      line.className = "tick-line";
      line.textContent = text;
      const long = line.offsetWidth, ms = Math.round((wide + long) / (long / text.length) / LETTERS_A_SECOND * 1000);
      line.style.setProperty("--from", `${wide}px`);
      line.style.animationDuration = `${ms}ms`;
      line.className = "tick-line pass";
      return ms;
    }
    return { still, pass, visible: () => box.clientWidth > 0 };
  }

  /**
   * Shows pages in turn on a ticker. Call show() often, with the pages as they are now:
   * { id, text, short, ms } stays for `ms`; { id, text, short, pass: true } scrolls past once.
   * A page that wasn't there before goes next, at once.
   */
  function rota(line) {
    let at = null, until = 0, known = null;
    function show(pages, now = Date.now()) {
      if (!line.visible()) { at = known = null; return; }
      const ids = pages.map((p) => p.id), fresh = known && ids.find((id) => !known.includes(id));
      known = ids;
      let next = ids.indexOf(at);
      if (fresh) next = ids.indexOf(fresh);
      else if (next < 0) next = 0;                              // it has gone
      else if (now >= until) next = (next + 1) % ids.length;
      else { if (!pages[next].pass) line.still(pages[next].text, pages[next].short); return; }
      const page = pages[next];
      at = page.id;
      if (page.pass) until = now + line.pass(page.text, page.short);
      else { line.still(page.text, page.short); until = now + page.ms; }
    }
    return { show };
  }

  const api = { ticker, rota };
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.TRTicker = api;
})(typeof window === "object" ? window : this);
