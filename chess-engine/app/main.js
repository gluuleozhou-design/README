const { app, BrowserWindow, ipcMain } = require('electron');
const path = require('path');
const { UciEngine } = require('./uci');

const exe = process.platform === 'win32' ? 'nova.exe' : 'nova';
const engineDir = app.isPackaged ? path.join(process.resourcesPath, 'engine') : path.join(__dirname, 'engine');
const engine = new UciEngine(process.env.NOVA_ENGINE || path.join(engineDir, exe));
let win;

const toWindow = (channel, data) => {
  if (win && !win.isDestroyed()) win.webContents.send(channel, data);
};

if (!app.requestSingleInstanceLock()) app.quit();

app.whenReady().then(() => {
  win = new BrowserWindow({
    width: 1040,
    height: 760,
    minWidth: 640,
    minHeight: 480,
    backgroundColor: '#1d2126',
    autoHideMenuBar: true,
    title: 'Nova Chess',
    webPreferences: { preload: path.join(__dirname, 'preload.js') },
  });
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.loadFile(path.join('renderer', 'index.html'));
  engine.on('info', (i) => toWindow('engine:info', i));
});
app.on('second-instance', () => win && (win.isMinimized() && win.restore(), win.focus()));

// Errors are returned as data so the page can show the message itself.
const reply = (f) => async (_e, ...args) => {
  try {
    return { ok: true, value: await f(...args) };
  } catch (e) {
    return { ok: false, error: e.message };
  }
};
let device = '';
engine.on('device', (d) => { device = d; });
ipcMain.handle('engine:start', reply(async () => { await engine.start(); return device; }));
ipcMain.handle('engine:search', reply((moves, movetime) => {
  if (!Array.isArray(moves) || !moves.every((m) => /^[a-h][1-8][a-h][1-8][qrbn]?$/.test(m))) throw new Error('Bad move list.');
  return engine.search(moves, Math.min(60000, Math.max(50, Number(movetime) || 1000)));
}));
ipcMain.handle('engine:cancel', reply(() => engine.cancel()));

app.on('window-all-closed', () => { engine.quit(); app.quit(); });
