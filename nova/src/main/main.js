'use strict';
// NOVA Autoclicker — Electron main process.

const path = require('path');
const { app, BrowserWindow, ipcMain, screen, Menu, shell } = require('electron');
const { Engine } = require('./engine/engine');
const { SettingsStore, LIMITS } = require('./settings');

const IS_WIN = process.platform === 'win32';
const RENDERER = path.join(__dirname, '..', 'renderer');
const BASE_W = 1000;
const BASE_H = 640;

// The engine thread already runs at elevated priority; keep Chromium from
// throttling the main process when NOVA is in the background.
app.commandLine.appendSwitch('disable-renderer-backgrounding');
app.commandLine.appendSwitch('disable-background-timer-throttling');
if (IS_WIN) app.setAppUserModelId('app.nova.autoclicker');

if (!app.requestSingleInstanceLock()) {
  app.quit();
  process.exit(0);
}

let win = null;
let engine = null;
let store = null;
let pickers = [];
let pickTimer = null;
let lastError = null;

function send(channel, payload) {
  if (win && !win.isDestroyed()) win.webContents.send(channel, payload);
}

function engineConfig(s) {
  return {
    button: s.button,
    clickType: s.clickType,
    intervalMs: s.intervalMs,
    jitterPct: s.jitterPct,
    holdMs: s.holdMs,
    precision: s.precision,
    position: s.position,
    stop: s.stop,
  };
}

function physicalRect(rect) {
  // GetCursorPos works in physical pixels (NOVA is per-monitor DPI aware).
  return IS_WIN ? screen.dipToScreenRect(win, rect) : rect;
}

function updateGuard() {
  if (!win || win.isDestroyed() || !engine) return;
  const s = store.get();
  const visible = win.isVisible() && !win.isMinimized();
  engine.setGuardRect(physicalRect(win.getBounds()), s.guard && visible);
}

function applyWindowSettings(s) {
  if (!win) return;
  win.setAlwaysOnTop(!!s.alwaysOnTop, 'floating');
}

function startClicking() {
  if (pickers.length) return;
  engine.start(engineConfig(store.get()));
}

function stopClicking() {
  engine.stop();
}

function toggleClicking() {
  if (engine.active) stopClicking();
  else startClicking();
}

function createWindow() {
  win = new BrowserWindow({
    width: BASE_W,
    height: BASE_H,
    resizable: false,
    maximizable: false,
    fullscreenable: false,
    frame: false,
    transparent: true,
    hasShadow: false,
    backgroundColor: '#00000000',
    title: 'NOVA Autoclicker',
    icon: path.join(__dirname, '..', '..', 'assets', 'icon.png'),
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      spellcheck: false,
      backgroundThrottling: false,
    },
  });

  win.loadFile(path.join(RENDERER, 'index.html'));
  win.once('ready-to-show', () => {
    fitToScreen();
    win.show();
    updateGuard();
  });
  for (const ev of ['move', 'moved', 'resize', 'show', 'hide', 'minimize', 'restore']) {
    win.on(ev, updateGuard);
  }
  win.on('closed', () => { win = null; });

  // Never navigate away or open windows from the UI.
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https:\/\//.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  applyWindowSettings(store.get());
}

// Scale the UI down on small or heavily scaled displays so it always fits.
function fitToScreen() {
  const { workArea } = screen.getDisplayMatching(win.getBounds());
  const scale = Math.min(1, (workArea.height - 16) / BASE_H, (workArea.width - 16) / BASE_W);
  if (scale >= 1) return;
  const w = Math.floor(BASE_W * scale);
  const h = Math.floor(BASE_H * scale);
  win.setMinimumSize(w, h);
  win.setBounds({
    x: workArea.x + Math.floor((workArea.width - w) / 2),
    y: workArea.y + Math.floor((workArea.height - h) / 2),
    width: w,
    height: h,
  });
  win.webContents.setZoomFactor(scale);
}

// ---- Position picker -------------------------------------------------------

function closePickers(result) {
  clearInterval(pickTimer);
  pickTimer = null;
  for (const p of pickers) if (!p.isDestroyed()) p.destroy();
  pickers = [];
  engine.pauseHotkey(false);
  if (win && !win.isDestroyed()) {
    win.show();
    win.focus();
  }
  send('nova:pick-result', result);
}

function cursorPhysical() {
  const p = screen.getCursorScreenPoint();
  return IS_WIN ? screen.dipToScreenPoint(p) : p;
}

function openPickers() {
  if (pickers.length) return;
  if (engine.active) stopClicking();
  engine.pauseHotkey(true);
  for (const d of screen.getAllDisplays()) {
    const p = new BrowserWindow({
      x: d.bounds.x,
      y: d.bounds.y,
      width: d.bounds.width,
      height: d.bounds.height,
      frame: false,
      transparent: true,
      resizable: false,
      movable: false,
      skipTaskbar: true,
      alwaysOnTop: true,
      hasShadow: false,
      focusable: true,
      backgroundColor: '#00000000',
      show: false,
      webPreferences: {
        preload: path.join(__dirname, 'preload.js'),
        contextIsolation: true,
        sandbox: true,
        nodeIntegration: false,
      },
    });
    p.setAlwaysOnTop(true, 'screen-saver');
    p.setBounds(d.bounds);
    p.loadFile(path.join(RENDERER, 'picker.html'));
    p.once('ready-to-show', () => p.showInactive());
    pickers.push(p);
  }
  // Focus the picker under the cursor so Esc works immediately.
  const here = screen.getDisplayNearestPoint(screen.getCursorScreenPoint());
  const target = pickers.find((p) => {
    const b = p.getBounds();
    return b.x === here.bounds.x && b.y === here.bounds.y;
  }) || pickers[0];
  setTimeout(() => { if (target && !target.isDestroyed()) { target.show(); target.focus(); } }, 120);

  pickTimer = setInterval(() => {
    const pos = cursorPhysical();
    for (const p of pickers) if (!p.isDestroyed()) p.webContents.send('nova:pick-cursor', pos);
  }, 33);
}

// ---- IPC -------------------------------------------------------------------

function publicState() {
  return {
    settings: store.get(),
    info: engine.info,
    running: engine.active,
    limits: LIMITS,
    version: app.getVersion(),
    platform: process.platform,
    electron: process.versions.electron,
    chrome: process.versions.chrome,
    lastError,
  };
}

function registerIpc() {
  ipcMain.handle('nova:get-state', () => publicState());

  ipcMain.handle('nova:set-settings', (_e, patch) => {
    const prev = store.get();
    const merged = {
      ...prev,
      ...patch,
      position: { ...prev.position, ...(patch && patch.position) },
      stop: { ...prev.stop, ...(patch && patch.stop) },
      hotkey: { ...prev.hotkey, ...(patch && patch.hotkey) },
    };
    const s = store.set(merged);
    engine.setHotkey(s.hotkey);
    applyWindowSettings(s);
    updateGuard();
    engine.restart(engineConfig(s));
    return s;
  });

  ipcMain.handle('nova:reset-settings', () => {
    const s = store.reset();
    engine.setHotkey(s.hotkey);
    applyWindowSettings(s);
    updateGuard();
    engine.restart(engineConfig(s));
    return s;
  });

  ipcMain.on('nova:start', () => startClicking());
  ipcMain.on('nova:stop', () => stopClicking());
  ipcMain.on('nova:toggle', () => toggleClicking());
  ipcMain.on('nova:hotkey-capture', (_e, capturing) => engine.pauseHotkey(!!capturing));
  ipcMain.on('nova:pick-start', () => openPickers());
  ipcMain.on('nova:pick-done', () => {
    if (!pickers.length) return;
    closePickers({ ok: true, ...cursorPhysical() });
  });
  ipcMain.on('nova:pick-cancel', () => {
    if (pickers.length) closePickers({ ok: false });
  });
  ipcMain.on('nova:window', (_e, action) => {
    if (!win) return;
    if (action === 'minimize') win.minimize();
    else if (action === 'close') win.close();
  });
}

// ---- App lifecycle ---------------------------------------------------------

app.on('second-instance', () => {
  if (win) {
    if (win.isMinimized()) win.restore();
    win.show();
    win.focus();
  }
});

app.whenReady().then(() => {
  Menu.setApplicationMenu(null);
  store = new SettingsStore(app.getPath('userData'));
  engine = new Engine();

  engine.on('state', (st) => {
    send('nova:state', st);
    updateGuard();
  });
  engine.on('stats', (st) => send('nova:stats', st));
  engine.on('info', (info) => send('nova:info', info));
  engine.on('error', (msg) => {
    lastError = msg;
    console.error('[nova] engine:', msg);
    send('nova:error', msg);
  });
  engine.on('hotkey', (edge) => {
    const hk = store.get().hotkey;
    if (hk.mode === 'hold') {
      if (edge === 'down') startClicking();
      else stopClicking();
    } else if (edge === 'down') {
      toggleClicking();
    }
  });
  engine.setHotkey(store.get().hotkey);

  registerIpc();
  createWindow();
  screen.on('display-metrics-changed', updateGuard);
  screen.on('display-added', updateGuard);
  screen.on('display-removed', updateGuard);
});

app.on('before-quit', () => {
  if (engine) engine.dispose();
  if (store) store.flush();
});

app.on('window-all-closed', () => {
  if (!pickers.length) app.quit();
});
