// Vaanoli for the Mac: the web player's Radio look (../docs) in a see-through window with no
// frame, so only the radio shows. A menu bar icon has the rest; there's no Dock icon.
const { app, BrowserWindow, Menu, Tray, ipcMain, nativeImage, net, protocol, screen, session, shell } = require("electron");
const fs = require("node:fs");
const path = require("node:path");
const { pathToFileURL } = require("node:url");
const { SIZES, windowSize, keepOnScreen, fileFor, opensOutside } = require("./lib.js");

const PLAYER = fs.existsSync(path.join(__dirname, "player")) ? path.join(__dirname, "player") : path.join(__dirname, "..", "docs");
const SETTINGS = () => path.join(app.getPath("userData"), "desktop.json");
let win = null, tray = null, drag = null;
let settings = { size: "medium", onTop: true, x: null, y: null };

protocol.registerSchemesAsPrivileged([{ scheme: "app", privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true } }]);
if (!app.requestSingleInstanceLock()) app.quit();
app.on("second-instance", () => show());

function save() {
  try { fs.writeFileSync(SETTINGS(), JSON.stringify(settings)); } catch (e) { console.error("settings:", e.message); }
}

function createWindow() {
  const size = windowSize(settings.size);
  const at = keepOnScreen(settings, size, screen.getAllDisplays().map((d) => d.workArea), screen.getPrimaryDisplay().workArea);
  win = new BrowserWindow({
    ...size, ...at, show: false, title: "Vaanoli",
    transparent: true, backgroundColor: "#00000000", frame: false, hasShadow: false, roundedCorners: false,
    resizable: false, maximizable: false, minimizable: false, fullscreenable: false, skipTaskbar: true,
    webPreferences: { preload: path.join(__dirname, "preload.js"), backgroundThrottling: false, spellcheck: false, autoplayPolicy: "no-user-gesture-required" },
  });
  setOnTop(settings.onTop);
  win.webContents.once("did-finish-load", () => win.show());     // "ready-to-show" can fail to come for a see-through window
  // Closing puts the radio away and it keeps playing; Quit is in the menu.
  win.on("close", (e) => { if (!app.quitting) { e.preventDefault(); win.hide(); } });
  win.webContents.setWindowOpenHandler(({ url }) => { if (opensOutside(url)) shell.openExternal(url); return { action: "deny" }; });
  win.webContents.on("will-navigate", (e) => e.preventDefault());
  win.webContents.on("render-process-gone", () => win.reload());
  win.loadURL("app://vaanoli/index.html");
}

function show() { if (win) { win.show(); win.focus(); } }
function setOnTop(on) {
  settings.onTop = on;
  win.setAlwaysOnTop(on, "floating");
  if (process.platform === "darwin") win.setVisibleOnAllWorkspaces(on, { skipTransformProcessType: true });
}
/** Grows or shrinks about the radio's bottom right corner. */
function setSize(id) {
  const old = win.getBounds(), size = windowSize(id);
  settings.size = id;
  const at = keepOnScreen({ x: old.x + old.width - size.width, y: old.y + old.height - size.height }, size, screen.getAllDisplays().map((d) => d.workArea), screen.getPrimaryDisplay().workArea);
  win.setBounds({ ...at, ...size });
  Object.assign(settings, at);
  save();
}

// ---- The page's side (preload.js): clicks beside the radio go through, and dragging ----
const ours = (e) => win && e.sender === win.webContents;
ipcMain.on("solid", (e, solid) => { if (ours(e)) win.setIgnoreMouseEvents(!solid, { forward: true }); });
ipcMain.on("drag", (e, what) => {
  if (!ours(e)) return;
  const c = screen.getCursorScreenPoint();
  if (what === "start") { const [x, y] = win.getPosition(); drag = { dx: x - c.x, dy: y - c.y }; }
  else if (drag) {
    const size = windowSize(settings.size), x = c.x + drag.dx, y = c.y + drag.dy;
    if (what === "move") win.setBounds({ x, y, ...size });
    else { drag = null; [settings.x, settings.y] = win.getPosition(); save(); }
  }
});

// ---- Menus ----
const inPage = (js) => win.webContents.executeJavaScript(js, true).catch((e) => console.error("page:", e.message));
async function openMenu() {
  const now = (await inPage("({ ...TRApp.state(), names: TR_STATIONS.map((s) => s.title) })")) || { names: [], selected: -1, wantPlaying: false };
  tray.popUpContextMenu(Menu.buildFromTemplate([
    { label: now.wantPlaying ? "Stop" : "Play", click: () => inPage("TRApp.state().wantPlaying ? TRApp.stop() : TRApp.start()") },
    { label: "What's Playing?", enabled: now.wantPlaying, click: () => { show(); inPage("TRApp.identify()"); } },
    { type: "separator" },
    ...now.names.map((label, i) => ({ label, type: "radio", checked: i === now.selected, click: () => inPage(`TRApp.pick(${i})`) })),
    { type: "separator" },
    { label: win.isVisible() ? "Hide Radio" : "Show Radio", click: () => (win.isVisible() ? win.hide() : show()) },
    { label: "Keep on Top of Other Windows", type: "checkbox", checked: settings.onTop, click: (m) => { setOnTop(m.checked); save(); } },
    { label: "Size", submenu: Object.entries(SIZES).map(([id, s]) => ({ label: s.label, type: "radio", checked: id === settings.size, click: () => setSize(id) })) },
    { label: "Settings…", click: () => { show(); inPage("TRRadio.openSettings()"); } },
    { label: "Open at Login", type: "checkbox", checked: app.getLoginItemSettings().openAtLogin, click: (m) => app.setLoginItemSettings({ openAtLogin: m.checked }) },
    { type: "separator" },
    { label: `Vaanoli ${app.getVersion()}`, enabled: false },
    { label: "Quit Vaanoli", click: () => app.quit() },
  ]));
}

app.on("before-quit", () => { app.quitting = true; });
app.on("activate", () => show());
app.on("window-all-closed", () => {});

app.whenReady().then(() => {
  if (app.dock) app.dock.hide();
  try { settings = { ...settings, ...JSON.parse(fs.readFileSync(SETTINGS(), "utf8")) }; } catch (e) { /* first run */ }
  if (!SIZES[settings.size]) settings.size = "medium";
  protocol.handle("app", (req) => {
    const file = fileFor(PLAYER, req.url);
    return file ? net.fetch(pathToFileURL(file).href) : new Response("Not found", { status: 404 });
  });
  // The page only ever needs to copy the share link.
  session.defaultSession.setPermissionRequestHandler((wc, what, done) => done(what === "clipboard-sanitized-write"));
  // Not shown (no Dock icon), but it's what makes ⌘C, ⌘V, ⌘W and ⌘Q work.
  Menu.setApplicationMenu(Menu.buildFromTemplate([{ role: "appMenu" }, { role: "editMenu" }, { label: "Window", submenu: [{ role: "close" }] }]));
  createWindow();
  const icon = nativeImage.createFromPath(path.join(__dirname, "icons", "trayTemplate.png"));
  icon.setTemplateImage(true);
  tray = new Tray(icon);
  tray.setToolTip("Vaanoli");
  tray.on("click", openMenu);
  tray.on("right-click", openMenu);
  const back = () => { const b = win.getBounds(); win.setBounds({ ...b, ...keepOnScreen(b, b, screen.getAllDisplays().map((d) => d.workArea), screen.getPrimaryDisplay().workArea) }); };
  screen.on("display-removed", back);
  screen.on("display-metrics-changed", back);
});
