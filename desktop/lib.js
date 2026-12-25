// What main.js works out, apart from Electron so it can be tested (lib.test.js).
const path = require("node:path");

const RATIO = 894 / 1146;      // the wide set's picture (docs/radio/stage.js)
const SIZES = {
  small: { label: "Small", width: 640 },
  medium: { label: "Medium", width: 800 },
  large: { label: "Large", width: 960 },
  huge: { label: "Extra Large", width: 1146 },
};
const windowSize = (id) => { const width = (SIZES[id] || SIZES.medium).width; return { width, height: Math.round(width * RATIO) }; };

/** Where to put the window: where it was if enough of it to grab is on a screen, else the main screen's bottom right. */
function keepOnScreen(at, size, areas, main) {
  const seen = Number.isFinite(at.x) && Number.isFinite(at.y) && areas.some((a) =>
    Math.min(at.x + size.width, a.x + a.width) - Math.max(at.x, a.x) >= 160 && Math.min(at.y + size.height, a.y + a.height) - Math.max(at.y, a.y) >= 160);
  return seen ? { x: Math.round(at.x), y: Math.round(at.y) }
    : { x: Math.max(main.x, main.x + main.width - size.width - 16), y: Math.max(main.y, main.y + main.height - size.height - 16) };
}

/** The player's file for an app:// address; null for anything outside its folder. */
function fileFor(folder, url) {
  let name;
  try { name = decodeURIComponent(new URL(url).pathname); } catch (e) { return null; }
  const file = path.normalize(path.join(folder, name === "/" ? "index.html" : name));
  return file.startsWith(folder + path.sep) && !name.includes("\0") ? file : null;
}
const opensOutside = (url) => /^https:\/\//i.test(url);

module.exports = { SIZES, windowSize, keepOnScreen, fileFor, opensOutside };
