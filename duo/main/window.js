'use strict';
const fs = require('node:fs/promises');
const path = require('node:path');
const { BrowserWindow, protocol, session } = require('electron');

const ORIGIN = 'app://duo';
const RENDERER = path.join(__dirname, '..', 'renderer');
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.woff2': 'font/woff2', '.svg': 'image/svg+xml' };
const CSP = "default-src 'none'; script-src 'self'; style-src 'self'; font-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

// Must run before the app is ready.
function registerScheme() {
  protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true } }]);
}

/** Serves only files from renderer/, and nothing else to the page at all. */
function serveRenderer() {
  protocol.handle('app', async (req) => {
    const url = new URL(req.url);
    const file = path.normalize(path.join(RENDERER, decodeURIComponent(url.pathname)));
    const type = TYPES[path.extname(file)];
    if (url.host !== 'duo' || req.method !== 'GET' || !type || !file.startsWith(RENDERER + path.sep)) return new Response(null, { status: 404 });
    try {
      return new Response(await fs.readFile(file), {
        headers: { 'Content-Type': `${type}; charset=utf-8`, 'Content-Security-Policy': CSP, 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'no-cache' },
      });
    } catch {
      return new Response(null, { status: 404 });
    }
  });
  const ses = session.defaultSession;
  ses.setPermissionRequestHandler((_wc, _permission, done) => done(false));
  ses.setPermissionCheckHandler(() => false);
  ses.webRequest.onBeforeRequest((d, done) => done({ cancel: !d.url.startsWith(`${ORIGIN}/`) && !d.url.startsWith('devtools://') }));
  ses.on('will-download', (e) => e.preventDefault());
}

function createWindow({ icon, dev }) {
  const win = new BrowserWindow({
    width: 940,
    height: 620,
    minWidth: 880,
    minHeight: 580,
    show: false,
    title: 'DUO',
    icon,
    backgroundColor: '#080C0A',
    titleBarStyle: 'hidden',
    titleBarOverlay: { color: '#00000000', symbolColor: '#89968D', height: 38 },
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, '..', 'preload', 'index.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      webSecurity: true,
      devTools: dev,
      spellcheck: false,
      backgroundThrottling: true,
    },
  });
  win.removeMenu();
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.webContents.on('will-attach-webview', (e) => e.preventDefault());
  win.loadURL(`${ORIGIN}/index.html`);
  return win;
}

const isOurs = (frame) => Boolean(frame) && frame.parent === null && frame.url.startsWith(`${ORIGIN}/`);

module.exports = { registerScheme, serveRenderer, createWindow, isOurs };
