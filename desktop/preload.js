// Runs beside the web player's page: makes it a radio with nothing round it.
const { contextBridge, ipcRenderer, webFrame } = require("electron");

try { localStorage.setItem("tr.theme", "radio"); } catch (e) { /* the page falls back by itself */ }
contextBridge.exposeInMainWorld("TR_SHARE_URL", "https://naren-bellala.github.io/Tamil-Radio-stations/");

const CSS = `
  html, body, html[data-theme="radio"] body, .rd { background: transparent !important; }
  .rd-room { display: none !important; }
  dialog::backdrop, .rd-scrim { background: transparent !important; }
  dialog { box-shadow: 0 12px 40px rgba(0, 0, 0, .5); }
  dialog.settings fieldset:has(input[name="theme"]) { display: none; }   /* only this look has no window */
  .rd-sheet { color-scheme: dark; }
  .rd-stage { cursor: grab; } .rd-stage.held { cursor: grabbing; }
`;
webFrame.insertCSS(CSS);        // now, before the page draws anything

// What does something when pressed; the rest of the radio is for dragging it.
const CONTROLS = "button, a, input, textarea, select, label, [role=slider], .rd-dial, .rd-sheet, .rd-scrim, dialog";

let mask = null;                 // the radio picture's see-through parts, at a quarter of its size
function readMask(img) {
  const c = document.createElement("canvas");
  c.width = Math.round(img.naturalWidth / 4); c.height = Math.round(img.naturalHeight / 4);
  const g = c.getContext("2d", { willReadFrequently: true });
  g.drawImage(img, 0, 0, c.width, c.height);
  mask = { w: c.width, h: c.height, a: g.getImageData(0, 0, c.width, c.height).data };
}
/** Is there anything to click at this point, or is it the desktop showing through? */
function solidAt(x, y) {
  if (document.querySelector("dialog[open]")) return true;
  const e = document.elementFromPoint(x, y);
  if (e && e.closest(CONTROLS)) return true;
  const stage = document.querySelector(".rd-stage");
  if (!stage || !mask) return true;
  const r = stage.getBoundingClientRect();
  const u = Math.floor((x - r.left) / r.width * mask.w), v = Math.floor((y - r.top) / r.height * mask.h);
  return u >= 0 && v >= 0 && u < mask.w && v < mask.h && mask.a[(v * mask.w + u) * 4 + 3] > 60;
}

let solid = null, held = false;
function look(x, y) {
  if (held) return;
  const now = solidAt(x, y);
  if (now !== solid) ipcRenderer.send("solid", solid = now);
}

window.addEventListener("DOMContentLoaded", () => {
  const set = document.querySelector(".rd-set"), ready = () => { if (set.naturalWidth) readMask(set); };
  set.addEventListener("load", ready);
  ready();
  // With clicks going through, macOS still tells us where the pointer is.
  window.addEventListener("mousemove", (e) => look(e.clientX, e.clientY));

  const stage = document.querySelector(".rd-stage");
  stage.addEventListener("pointerdown", (e) => {
    if (e.button !== 0 || e.target.closest(CONTROLS)) return;
    held = true;
    stage.classList.add("held");
    stage.setPointerCapture(e.pointerId);
    ipcRenderer.send("drag", "start");
  });
  stage.addEventListener("pointermove", () => { if (held) ipcRenderer.send("drag", "move"); });
  const drop = () => { if (!held) return; held = false; stage.classList.remove("held"); ipcRenderer.send("drag", "end"); };
  stage.addEventListener("pointerup", drop);
  stage.addEventListener("pointercancel", drop);
});
