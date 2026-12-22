// Wraith Loader — Electron main process.
//
// Owns the frameless, transparent window (Chromium renders the GUI — GPU-accelerated, fast, with
// real rounded corners), spawns the Java backend (dev.wraith.injector.bridge.BridgeServer) as a
// stdio JSON child process, and routes between them:
//   • OS/UI actions (window controls, native file dialogs, open link/folder, clipboard) → handled here
//   • engine actions (scan, inject, install, …) → written to the backend's stdin
//   • backend UI events (stdout JSON) → forwarded to the renderer → WraithUI.<fn>()
const { app, BrowserWindow, ipcMain, dialog, shell, clipboard } = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');
const { spawn } = require('child_process');

let win = null;
let bridge = null;
let bridgeReady = false;
let rendererReady = false;
let attachSent = false;

// ---------------------------------------------------------------- resource locations

function resourcesDir() {
  // Packaged: extraResources land next to the app under process.resourcesPath.
  // Dev: our own resources/ folder.
  return app.isPackaged ? process.resourcesPath : path.join(__dirname, 'resources');
}

function firstExisting(paths) {
  for (const p of paths) {
    try { if (p && fs.existsSync(p)) return p; } catch (e) { /* ignore */ }
  }
  return null;
}

function javaExe() {
  const exe = process.platform === 'win32' ? 'java.exe' : 'java';
  const bundled = path.join(resourcesDir(), 'jre', 'bin', exe);
  if (fs.existsSync(bundled)) return bundled;
  // dev fallback: JAVA_HOME or PATH
  if (process.env.JAVA_HOME) {
    const jh = path.join(process.env.JAVA_HOME, 'bin', exe);
    if (fs.existsSync(jh)) return jh;
  }
  return exe;
}

function gradleBuiltJar(moduleDir, prefix) {
  const libs = path.join(__dirname, '..', moduleDir, 'build', 'libs');
  try {
    const re = new RegExp('^' + prefix + '-.*\\.jar$');
    const jars = fs.readdirSync(libs).filter(f => re.test(f) && !f.endsWith('-sources.jar'));
    jars.sort();
    if (jars.length) return path.join(libs, jars[jars.length - 1]);
  } catch (e) { /* not a dev checkout */ }
  return null;
}

function injectorJar() {
  return firstExisting([
    path.join(resourcesDir(), 'wraith-injector.jar'),
    gradleBuiltJar('injector', 'injector')
  ]);
}

function agentJar() {
  return firstExisting([
    path.join(resourcesDir(), 'wraith-agent.jar'),
    gradleBuiltJar('agent', 'wraith-agent')
  ]);
}

// ---------------------------------------------------------------- data dir (mirrors Java Platform)

function dataDir() {
  if (process.platform === 'win32') {
    const base = process.env.LOCALAPPDATA || path.join(os.homedir(), 'AppData', 'Local');
    return path.join(base, 'WraithLoader');
  }
  if (process.platform === 'darwin') {
    return path.join(os.homedir(), 'Library', 'Application Support', 'WraithLoader');
  }
  const base = process.env.XDG_DATA_HOME || path.join(os.homedir(), '.local', 'share');
  return path.join(base, 'WraithLoader');
}

function logFile() {
  return path.join(dataDir(), 'logs', 'wraith-loader.log');
}

// ---------------------------------------------------------------- Java backend

function startBridge() {
  const jar = injectorJar();
  if (!jar) {
    console.error('Wraith: injector jar not found — backend will not start.');
    return;
  }
  // jdk.attach is kept for the automatic fallback; the primary path is the native library below.
  const args = ['--add-modules', 'jdk.attach'];
  const agent = agentJar();
  if (agent) args.push('-Dwraith.agent.jar=' + agent);
  const nativeLib = path.join(resourcesDir(), process.platform === 'win32' ? 'wraith_attach.dll' : 'libwraith_attach.so');
  if (fs.existsSync(nativeLib)) args.push('-Dwraith.native.lib=' + nativeLib);
  args.push('-cp', jar, 'dev.wraith.injector.bridge.BridgeServer');

  bridge = spawn(javaExe(), args, { stdio: ['pipe', 'pipe', 'pipe'] });

  let buf = '';
  bridge.stdout.on('data', (chunk) => {
    buf += chunk.toString('utf8');
    let nl;
    while ((nl = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, nl).trim();
      buf = buf.slice(nl + 1);
      if (!line || line.charCodeAt(0) !== 0x7b /* '{' */) continue; // ignore non-JSON
      let msg;
      try { msg = JSON.parse(line); } catch (e) { continue; }
      if (msg.ui === '__bridge_ready') { bridgeReady = true; maybeAttach(); continue; }
      if (msg.ui && win && !win.isDestroyed()) {
        win.webContents.send('wraith:ui', msg.ui, Array.isArray(msg.args) ? msg.args : []);
      }
    }
  });
  bridge.stderr.on('data', () => { /* JVM notices etc. — not part of the protocol */ });
  bridge.on('exit', () => { bridge = null; bridgeReady = false; });
  bridge.on('error', (err) => { console.error('Wraith: failed to start backend:', err.message); });
}

function sendToBridge(action, json) {
  if (!bridge || !bridge.stdin || !bridge.stdin.writable) return;
  let payload = {};
  try { payload = json ? JSON.parse(json) : {}; } catch (e) { payload = {}; }
  try { bridge.stdin.write(JSON.stringify({ action, payload }) + '\n'); } catch (e) { /* ignore */ }
}

// Fire WraithUI.attachBridge() once BOTH the page is loaded and the backend is up; that call makes
// the page send 'ready', which the backend answers with the real client/targets/settings.
function maybeAttach() {
  if (attachSent || !bridgeReady || !rendererReady || !win || win.isDestroyed()) return;
  attachSent = true;
  win.webContents.send('wraith:ui', 'attachBridge', []);
}

// ---------------------------------------------------------------- action routing

ipcMain.on('wraith:send', (_e, action, json) => {
  switch (action) {
    case 'minimize': if (win) win.minimize(); break;
    case 'close': if (win) win.close(); break;
    case 'browseClient': browseClient(); break;
    case 'browseInstance':
    case 'addInstanceFolder': browseInstance(); break;
    case 'openDataFolder': shell.openPath(dataDir()).catch(() => {}); break;
    case 'openLink': openLink(json); break;
    case 'copyLogs': copyLogs(); break;
    case 'moveWindow': moveWindow(json); break;
    case 'navigate': break; // page-only
    default: sendToBridge(action, json);
  }
});

async function browseClient() {
  if (!win) return;
  const res = await dialog.showOpenDialog(win, {
    title: 'Select Wraith client jar',
    properties: ['openFile'],
    filters: [{ name: 'Java archive', extensions: ['jar'] }, { name: 'All files', extensions: ['*'] }]
  });
  if (!res.canceled && res.filePaths[0]) {
    sendToBridge('selectClient', JSON.stringify({ path: res.filePaths[0] }));
  }
}

async function browseInstance() {
  if (!win) return;
  const res = await dialog.showOpenDialog(win, {
    title: 'Select a Minecraft instance folder',
    properties: ['openDirectory']
  });
  if (!res.canceled && res.filePaths[0]) {
    sendToBridge('addInstancePath', JSON.stringify({ path: res.filePaths[0] }));
  }
}

function openLink(json) {
  let id = '';
  try { id = (JSON.parse(json || '{}').id) || ''; } catch (e) { /* ignore */ }
  const urls = {
    discord: 'https://discord.com',
    github: 'https://github.com',
    site: 'https://modrinth.com',
    docs: 'https://code.claude.com/docs'
  };
  const url = urls[id];
  if (url) shell.openExternal(url).catch(() => {});
}

function copyLogs() {
  try {
    const text = fs.existsSync(logFile()) ? fs.readFileSync(logFile(), 'utf8') : '';
    clipboard.writeText(text);
    if (win && !win.isDestroyed()) win.webContents.send('wraith:ui', 'toast', ['Logs copied to clipboard', 'ok']);
  } catch (e) {
    if (win && !win.isDestroyed()) win.webContents.send('wraith:ui', 'toast', ['Could not read log file', 'bad']);
  }
}

// Custom frameless-window drag: the renderer owns the drag (so it can read the grab point and the
// pointer velocity for the drag-tilt physics) and streams the window's new top-left here, ~once per
// animation frame. Absolute positioning (cursor − grab offset) so there is no accumulated drift.
function moveWindow(json) {
  if (!win || win.isDestroyed()) return;
  let x, y;
  try { const p = JSON.parse(json || '{}'); x = p.x; y = p.y; } catch (e) { return; }
  if (typeof x !== 'number' || typeof y !== 'number' || !isFinite(x) || !isFinite(y)) return;
  try { win.setPosition(Math.round(x), Math.round(y)); } catch (e) { /* ignore */ }
}

// ---------------------------------------------------------------- window

function createWindow() {
  win = new BrowserWindow({
    // Flush to the GUI card (.frame is 1040×660). Sizing the content area to exactly the card means
    // there is no margin ring around it — the rounded window IS the GUI, with nothing but the smooth
    // corners showing. (A larger window left a transparent ring that the card's drop-shadow filled
    // as a dark "box".)
    width: 1040,
    height: 660,
    useContentSize: true,
    resizable: false,
    maximizable: false,
    fullscreenable: false,
    frame: false,
    transparent: true,
    backgroundColor: '#00000000',
    show: false,
    title: 'Wraith Launcher',
    icon: path.join(resourcesDir(), process.platform === 'win32' ? 'wraith.ico' : 'wraith.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: false,
      nodeIntegration: false,
      sandbox: false,
      backgroundThrottling: false,
      spellcheck: false
    }
  });

  win.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  win.once('ready-to-show', () => win.show());
  win.webContents.on('did-finish-load', () => { rendererReady = true; maybeAttach(); });
  win.on('closed', () => { win = null; });
}

// ---------------------------------------------------------------- lifecycle

app.whenReady().then(() => {
  startBridge();
  createWindow();
});

app.on('window-all-closed', () => {
  if (bridge) { try { bridge.kill(); } catch (e) { /* ignore */ } }
  app.quit();
});

app.on('before-quit', () => {
  if (bridge) { try { bridge.kill(); } catch (e) { /* ignore */ } }
});
