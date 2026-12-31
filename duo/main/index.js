'use strict';
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { app, clipboard, dialog, ipcMain, net: enet, Notification, powerMonitor, safeStorage, shell } = require('electron');

const { registerScheme, serveRenderer, createWindow, isOurs } = require('./window');
const { DuoTray } = require('./tray');
const { Logger, redactKeys, redactReport } = require('./logger');
const { INVOKE, LINKS, GUIDES, validate } = require('./ipc-contract');
const { Settings } = require('../server-management/settings');
const { ProfileStore } = require('../server-management/profile-store');
const { HelperClient } = require('../vpn/helper-client');
const { ConnectionManager } = require('../vpn/connection-manager');
const { decodeConfig, parseConfig, summarize, handshakeRequest } = require('../vpn/config');
const { describe } = require('../vpn/errors');
const { createProbe } = require('../networking/probe');
const publicIp = require('../networking/public-ip');
const { runLeakCheck } = require('../networking/leak-check');

const dev = !app.isPackaged;
const ENGINE_VERSION = '1.1.1';
const assets = path.join(__dirname, '..', 'assets');
const bin = dev ? path.join(__dirname, '..', 'build', 'bin') : path.join(process.resourcesPath, 'bin');

app.setAppUserModelId('app.duo.desktop');
if (!app.requestSingleInstanceLock()) app.exit(0);
registerScheme();

let win; let tray; let log; let settings; let profiles; let vpn; let helper; let probe;
let quitting = false;
let ip = { state: 'loading', v4: null, v6: null, country: null };
let before = null; // public addresses seen without the VPN, kept in memory only
let ipRun = 0;
const imports = new Map(); // parsed profiles waiting for a name; the page only gets a token
const latencies = new Map(); // id → last handshake test

/** How large packets to this profile's server may be. See vpn/engine/cmd/duo-probe/mtu.go. */
function pathMtu(config) {
  // Cloudflare stands in for servers that ignore pings, if the user lets DUO contact it at all.
  return probe.mtu(handshakeRequest(parseConfig(config)).host, settings.get('publicIpLookup') ? '1.1.1.1' : null);
}

// --- Pushing state to the interface ----------------------------------------

const vpnView = () => ({ ...vpn.snapshot(), publicIp: ip });
const dataView = () => ({
  profiles: profiles.list().map((p) => ({ ...p, test: latencies.get(p.id) ?? null })),
  settings: settings.all(),
  history: settings.get('history') ? profiles.history() : [],
});
const send = (channel, value) => {
  if (win && !win.isDestroyed() && win.isVisible()) win.webContents.send(channel, value);
};
const pushVpn = () => send('push:vpn', vpnView());
const pushData = () => { send('push:data', dataView()); updateTray(); };

function updateTray() {
  const s = vpn.snapshot();
  const p = profiles.get(['disconnected', 'error'].includes(s.state) ? profiles.selectedId : s.profileId);
  const title = {
    disconnected: 'Disconnected', connecting: s.attempt ? 'Reconnecting…' : 'Connecting…', disconnecting: 'Disconnecting…',
    connected: s.protection?.fullTunnel ? 'Protected' : 'Connected', error: s.error?.title,
  }[s.state];
  tray?.update({ state: s.state, title, server: p?.name, canConnect: Boolean(p) });
}

// --- Public address --------------------------------------------------------

async function refreshIp() {
  const run = ++ipRun;
  if (!settings.get('publicIpLookup')) {
    ip = { state: 'off', v4: null, v6: null, country: null };
    pushVpn();
    return;
  }
  ip = { state: 'loading', v4: null, v6: null, country: null };
  pushVpn();
  let v4 = null; let v6 = null;
  for (let i = 0; i < 2 && !v4 && !v6; i++) {
    if (i) await new Promise((r) => setTimeout(r, 2500)); // routes may still be settling
    if (run !== ipRun) return;
    [v4, v6] = await Promise.all([publicIp.lookup(4), publicIp.lookup(6)]);
  }
  if (run !== ipRun) return;
  ip = { state: v4 || v6 ? 'ok' : 'unavailable', v4: v4?.ip ?? null, v6: v6?.ip ?? null, country: (v4 ?? v6)?.country ?? null };
  if (vpn.snapshot().state === 'disconnected') before = { v4: ip.v4, v6: ip.v6 };
  pushVpn();
}

// --- Requests from the interface -------------------------------------------

/** Expected problems become { error } so the page can show them in words. */
const failure = (e) => ({ error: e?.code === 'invalid_config' && e.name === 'ConfigError'
  ? { code: 'invalid_config', title: 'Invalid WireGuard configuration', detail: e.message }
  : describe(e) });

function stage(text, suggestedName) {
  const summary = summarize(parseConfig(text));
  const token = randomUUID();
  imports.clear();
  imports.set(token, text);
  return { token, suggestedName, summary };
}

const handlers = {
  'app:state': () => ({
    vpn: vpnView(), ...dataView(),
    app: { version: app.getVersion(), engine: ENGINE_VERSION, electron: process.versions.electron, chromium: process.versions.chrome, node: process.versions.node, secureStorage: safeStorage.isEncryptionAvailable(), recovered: Boolean(profiles.file.recovered) },
  }),
  'app:openLink': (id) => shell.openExternal(LINKS[id]),
  'app:guide': (id) => fs.promises.readFile(path.join(__dirname, '..', 'docs', GUIDES[id]), 'utf8'),

  'vpn:connect': () => connectSelected(),
  'vpn:disconnect': () => vpn.disconnect(),
  'vpn:leakCheck': async () => runLeakCheck({
    snapshot: vpn.snapshot(), before, adapters: await probe.adapters(),
    lookup: settings.get('publicIpLookup') ? publicIp.lookup : null,
  }),

  'profiles:pickFile': async () => {
    const r = await dialog.showOpenDialog(win, {
      title: 'Choose a WireGuard profile', buttonLabel: 'Import', properties: ['openFile'],
      filters: [{ name: 'WireGuard profile', extensions: ['conf'] }, { name: 'All files', extensions: ['*'] }],
    });
    if (r.canceled) return null;
    const file = r.filePaths[0];
    const { size } = await fs.promises.stat(file);
    // Checked before reading, so a huge file is never loaded.
    const text = decodeConfig(size > 1024 * 1024 ? Buffer.alloc(1024 * 1024) : await fs.promises.readFile(file));
    return stage(text, path.basename(file).replace(/\.conf$/i, ''));
  },
  'profiles:importText': (text) => stage(text, ''),
  'profiles:save': ({ token, ...meta }) => {
    const config = imports.get(token);
    if (!config) throw new Error('import expired');
    const p = profiles.add({ ...meta, config });
    imports.delete(token);
    return p;
  },
  'profiles:update': (id, patch) => profiles.update(id, patch),
  'profiles:remove': async (id) => {
    const s = vpn.snapshot();
    if (s.profileId === id && !['disconnected', 'error'].includes(s.state)) await vpn.disconnect();
    latencies.delete(id);
    profiles.remove(id);
  },
  'profiles:setDefault': (id) => profiles.setDefault(id),
  'profiles:select': (id) => profiles.select(id),
  'profiles:test': async (id) => {
    const s = vpn.snapshot();
    let r;
    if (s.state === 'connected' && s.profileId === id) {
      // A second handshake with the same keys would disturb the live tunnel.
      r = { ok: true, rttMs: s.latency, live: true };
    } else {
      r = await probe.handshake(handshakeRequest(parseConfig(profiles.secret(id))));
      if (!r.ok) r = { ok: false, ...describe({ code: r.code }) };
      r.viaVpn = s.state === 'connected' && Boolean(s.protection?.fullTunnel);
    }
    const result = { ok: r.ok, rttMs: r.rttMs ?? null, title: r.title, detail: r.detail, viaVpn: Boolean(r.viaVpn), live: Boolean(r.live), at: Date.now() };
    latencies.set(id, result);
    pushData();
    return result;
  },

  'settings:set': (patch) => settings.set(patch),
  'history:clear': () => profiles.clearHistory(),

  'diagnostics:get': () => diagnostics(),
  'diagnostics:copy': async () => clipboard.writeText(await report()),
  'diagnostics:save': async () => {
    const r = await dialog.showSaveDialog(win, { title: 'Save diagnostics', defaultPath: path.join(app.getPath('documents'), 'DUO-diagnostics.txt'), filters: [{ name: 'Text', extensions: ['txt'] }] });
    if (r.canceled) return false;
    await fs.promises.writeFile(r.filePath, await report());
    return true;
  },
};

for (const channel of Object.keys(INVOKE)) {
  ipcMain.handle(channel, async (event, ...args) => {
    if (!isOurs(event.senderFrame) || !validate(channel, args)) {
      log.write(`rejected call to ${channel}`);
      throw new Error('Invalid request');
    }
    try {
      return await handlers[channel](...args);
    } catch (e) {
      if (e.name !== 'ConfigError') log.write(`${channel}: ${e.code ?? ''} ${e.message}`);
      return failure(e);
    }
  });
}

async function connectSelected() {
  const s = vpn.snapshot();
  if (ip.state === 'ok' && s.state === 'disconnected') before = { v4: ip.v4, v6: ip.v6 };
  await vpn.connect(profiles.selectedId);
}

// --- Diagnostics -----------------------------------------------------------

async function diagnostics() {
  const s = vpn.snapshot();
  const reachable = helper.connected || await helper.ensure().then(() => true, (e) => { log.write(`diagnostics: ${e.code}`); return e; });
  const remote = reachable === true ? await helper.request('log', { lines: 200 }, 10000).catch(() => null) : null;
  const problem = reachable === true ? null : describe(reachable);
  const adapters = await probe.adapters();
  const checks = [
    { ok: reachable === true, label: 'DUO VPN service', value: problem ? problem.detail : `Running, version ${helper.version}` },
    { ok: fs.existsSync(path.join(bin, 'wireguard.exe')), label: 'WireGuard engine', value: `Official WireGuard for Windows ${ENGINE_VERSION}` },
    { ok: safeStorage.isEncryptionAvailable(), label: 'Secure storage', value: safeStorage.isEncryptionAvailable() ? 'Windows data protection is available' : 'Not available. DUO will not store private keys.' },
    { ok: enet.isOnline(), label: 'Network', value: enet.isOnline() ? 'This PC is online' : 'No network connection' },
    { ok: remote ? !remote.otherTunnels?.length : null, label: 'Other WireGuard tunnels', value: remote?.otherTunnels?.length ? `${remote.otherTunnels.length} running outside DUO. They can conflict.` : remote ? 'None' : 'Unknown' },
  ];
  return {
    checks,
    tunnel: { active: s.tunnelActive, state: s.state, routing: s.routing, lastHandshake: s.stats?.lastHandshake ?? null },
    adapters: (adapters ?? []).filter((a) => a.up).map(({ name, description, ipv4, ipv6 }) => ({ name, description, ipv4, ipv6 })),
    log: [...log.tail(200), ...(remote?.helper ?? []).map((l) => `service: ${l}`), ...(remote?.engine ?? []).map((l) => `wireguard: ${l}`)].map(redactKeys),
  };
}

async function report() {
  const d = await diagnostics();
  const v = process.versions;
  const names = profiles.list().flatMap((p) => [p.name, p.location, p.provider, p.summary.endpoint.replace(/:\d+$/, '')]);
  const text = [
    `DUO ${app.getVersion()} diagnostics`,
    `Windows ${os.release()} ${process.arch}, Electron ${v.electron}, Chromium ${v.chrome}, Node ${v.node}`,
    '', 'Checks', ...d.checks.map((c) => `  [${c.ok === null ? '--' : c.ok ? 'ok' : '!!'}] ${c.label}: ${c.value}`),
    '', `State: ${d.tunnel.state}, tunnel ${d.tunnel.active ? 'active' : 'inactive'}, routing ${JSON.stringify(d.tunnel.routing)}`,
    `Settings: ${JSON.stringify(settings.all())}`,
    `Profiles: ${profiles.list().length}`,
    '', 'Adapters', ...d.adapters.map((a) => `  ${a.name} (${a.description}) ipv4=${a.ipv4} ipv6=${a.ipv6}`),
    '', 'Log', ...d.log,
  ].join('\r\n');
  return redactReport(text, names);
}

// --- Lifecycle -------------------------------------------------------------

function applyLoginItem() {
  if (dev || process.platform !== 'win32') return;
  app.setLoginItemSettings({ openAtLogin: settings.get('launchAtStartup'), name: 'DUO', args: ['--autostart'] });
}

function showWindow() {
  if (!win || win.isDestroyed()) openWindow(true);
  else {
    if (win.isMinimized()) win.restore();
    win.show();
    win.focus();
  }
}

function openWindow(show) {
  win = createWindow({ icon: path.join(assets, 'icon.png'), dev });
  const toTray = () => settings.get('minimizeToTray') && !quitting;
  const visibility = () => {
    const v = win.isVisible() && !win.isMinimized();
    vpn.setVisible(v);
    if (v) { pushData(); pushVpn(); }
  };
  win.once('ready-to-show', () => { if (show) win.show(); });
  win.on('minimize', () => { if (toTray()) win.hide(); visibility(); });
  for (const e of ['show', 'hide', 'restore']) win.on(e, visibility);
  win.on('close', (e) => {
    if (quitting) return;
    e.preventDefault();
    if (toTray()) win.hide(); else quit();
  });
  // Windows is signing out or shutting down.
  win.on('session-end', () => { quitting = true; vpn.disconnect(); });
}

async function quit() {
  if (quitting) return;
  if (!['disconnected', 'error'].includes(vpn.snapshot().state)) {
    const { response } = await dialog.showMessageBox(...[win?.isVisible() ? win : null].filter(Boolean), {
      type: 'question', title: 'DUO', message: 'Quit DUO and disconnect?', detail: 'Your traffic will use your normal connection again.',
      buttons: ['Disconnect and quit', 'Cancel'], defaultId: 0, cancelId: 1, noLink: true,
    });
    if (response !== 0) return;
  }
  quitting = true;
  // Also covers an error state in which a tunnel is still blocking traffic.
  await Promise.race([vpn.disconnect(), new Promise((r) => setTimeout(r, 60000))]);
  vpn.dispose();
  helper.close();
  app.quit();
}

function watchVpn() {
  let last = vpn.snapshot();
  vpn.on('state', (s) => {
    const was = last;
    last = s;
    pushVpn();
    updateTray();
    if (s.state === was.state && s.phase === was.phase) return;
    log.write(`state ${s.state}${s.phase ? ` (${s.phase})` : ''}${s.error ? ` ${s.error.code}` : ''}`);
    if (s.state === 'connected' || (s.state === 'disconnected' && was.state !== 'disconnected') || (s.state === 'error' && was.state !== 'error')) refreshIp();
    else if (s.state === 'connecting' && was.state !== 'connecting') { ipRun++; ip = { state: 'loading', v4: null, v6: null, country: null }; pushVpn(); }
    const lost = was.state === 'connected' && (s.state === 'connecting' || s.state === 'error');
    if (lost && !win?.isVisible() && Notification.isSupported()) {
      new Notification({ title: 'VPN connection interrupted', body: s.phase === 'blocked' ? 'The kill switch is blocking traffic until the server is back.' : 'Your traffic is not protected at the moment.', icon: path.join(assets, 'icon.png') })
        .on('click', showWindow).show();
    }
  });
  vpn.on('connected', (id) => { if (settings.get('history')) profiles.recordConnected(id, Date.now()); });
  vpn.on('ended', (e) => {
    if (!settings.get('history')) return;
    const p = profiles.get(e.profileId);
    if (p) profiles.recordSession({ name: p.name, type: p.type, start: e.start, end: e.end, rx: e.rx, tx: e.tx, reason: e.reason });
  });
}

app.on('second-instance', () => { if (app.isReady() && vpn) showWindow(); });
app.on('window-all-closed', () => {});
app.on('before-quit', (e) => {
  if (quitting || !vpn) return;
  e.preventDefault();
  quit();
});

app.whenReady().then(async () => {
  const dir = app.getPath('userData');
  log = new Logger(path.join(dir, 'logs', 'duo.log'));
  process.on('uncaughtException', (e) => log.write(`uncaught: ${e.stack}`));
  process.on('unhandledRejection', (e) => log.write(`unhandled: ${e?.stack ?? e}`));
  log.write(`DUO ${app.getVersion()} started`);

  settings = new Settings(path.join(dir, 'settings.json'));
  profiles = new ProfileStore(path.join(dir, 'servers.dat'), safeStorage);
  probe = createProbe(path.join(bin, 'duo-probe.exe'));
  helper = new HelperClient(dev && process.env.DUO_DEV_PIPE ? { pipe: process.env.DUO_DEV_PIPE } : {});
  vpn = new ConnectionManager({ helper, profiles, settings, ping: probe.ping, pathMtu, log: (s) => log.write(s) });

  settings.on('change', (keys) => {
    if (keys.includes('launchAtStartup')) applyLoginItem();
    if (keys.includes('publicIpLookup')) refreshIp();
    if (keys.includes('history') && !settings.get('history')) profiles.clearHistory();
    pushData();
  });
  profiles.on('change', pushData);

  serveRenderer();
  watchVpn();
  tray = new DuoTray({ open: showWindow, connect: connectSelected, disconnect: () => vpn.disconnect(), quit });
  updateTray();
  const hidden = settings.get('startMinimized');
  openWindow(!hidden);
  vpn.setVisible(!hidden);

  powerMonitor.on('resume', () => vpn.nudge());
  await vpn.adopt();
  if (vpn.snapshot().state === 'disconnected') refreshIp();
});
