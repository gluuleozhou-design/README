'use strict';
const net = require('node:net');
const path = require('node:path');
const { execFile } = require('node:child_process');
const { EventEmitter } = require('node:events');
const { VpnError } = require('./errors');

// Windows only lets elevated processes create pipes below this prefix, so
// whoever answers here is the installed helper service.
const PIPE = '\\\\.\\pipe\\ProtectedPrefix\\Administrators\\DUO\\helper';
const SERVICE = 'DUOHelper';
const MAX_REPLY = 1024 * 1024;

const wait = (ms) => new Promise((r) => setTimeout(r, ms));

/** Asks Windows to start the on-demand helper. The installer granted this. */
function startService() {
  if (process.platform !== 'win32') return Promise.reject(new VpnError('not_windows'));
  const sc = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'sc.exe');
  return new Promise((resolve, reject) => {
    execFile(sc, ['start', SERVICE], { windowsHide: true, timeout: 15000 }, (err) => {
      const code = err ? err.code : 0;
      if (code === 0 || code === 1056) resolve(); // 1056: already running
      else if (code === 1060) reject(new VpnError('helper_missing'));
      else if (code === 1058) reject(new VpnError('helper_disabled'));
      else if (code === 5) reject(new VpnError('permission_denied'));
      else reject(new VpnError('helper_unavailable', `sc start: ${code}`));
    });
  });
}

/** JSON-lines client for the helper service. One connection, many requests. */
class HelperClient extends EventEmitter {
  constructor({ pipe = PIPE, start = startService, startTimeout = 12000 } = {}) {
    super();
    this.pipe = pipe;
    this.start = start;
    this.startTimeout = startTimeout;
    this.socket = null;
    this.pending = new Map();
    this.nextId = 1;
  }

  get connected() { return this.socket !== null; }

  /** Connects, starting the service first when it is not running. */
  ensure() {
    if (this.socket) return Promise.resolve();
    this.connecting ??= this.#establish().finally(() => { this.connecting = null; });
    return this.connecting;
  }

  /** Connects only if the service is already running. */
  async tryConnect() {
    if (this.socket) return true;
    try {
      await this.#dial();
      return true;
    } catch {
      return false;
    }
  }

  async #establish() {
    const deadline = Date.now() + this.startTimeout;
    let started = false;
    for (;;) {
      try {
        await this.#dial();
        return;
      } catch (e) {
        if (e.code === 'EBUSY') throw new VpnError('helper_busy');
        if (e.code === 'EPERM' || e.code === 'EACCES') throw new VpnError('permission_denied');
        if (Date.now() > deadline) throw new VpnError('helper_unavailable', e.code);
      }
      if (!started) {
        await this.start();
        started = true;
      }
      await wait(100);
    }
  }

  #dial() {
    return new Promise((resolve, reject) => {
      const s = net.connect(this.pipe);
      const fail = (e) => {
        clearTimeout(timer);
        if (this.socket === s) this.socket = null;
        s.destroy();
        reject(e);
      };
      // A busy pipe makes Windows queue the connection silently.
      const timer = setTimeout(() => fail(Object.assign(new Error('busy'), { code: 'EBUSY' })), 5000);
      s.once('error', fail);
      s.once('connect', () => {
        this.#attach(s);
        // The helper hangs up at once on programs it does not recognise, so
        // being connected only counts after it has said hello.
        this.request('hello', undefined, 4000).then((hello) => {
          clearTimeout(timer);
          s.off('error', fail);
          this.version = hello.version;
          resolve();
        }, fail);
      });
    });
  }

  #attach(s) {
    this.socket = s;
    s.setEncoding('utf8');
    let buf = '';
    s.on('data', (chunk) => {
      buf += chunk;
      if (buf.length > MAX_REPLY) { s.destroy(); return; }
      let nl;
      while ((nl = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, nl);
        buf = buf.slice(nl + 1);
        this.#receive(line);
      }
    });
    s.on('error', () => {});
    s.on('close', () => {
      if (this.socket !== s) return;
      this.socket = null;
      for (const p of this.pending.values()) p.reject(new VpnError('helper_unavailable', 'connection closed'));
      this.pending.clear();
      this.emit('close');
    });
  }

  #receive(line) {
    let msg;
    try { msg = JSON.parse(line); } catch { return; }
    const p = this.pending.get(msg.id);
    if (!p) return;
    if (msg.error) p.reject(new VpnError(String(msg.error.code), String(msg.error.message)));
    else p.resolve(msg.result);
  }

  request(method, params, timeout = 10000) {
    return new Promise((resolve, reject) => {
      if (!this.socket) { reject(new VpnError('helper_unavailable', 'not connected')); return; }
      const id = this.nextId++;
      const timer = setTimeout(() => done(reject)(new VpnError('helper_unavailable', `${method} timed out`)), timeout);
      const done = (fn) => (v) => { clearTimeout(timer); this.pending.delete(id); fn(v); };
      this.pending.set(id, { resolve: done(resolve), reject: done(reject) });
      this.socket.write(`${JSON.stringify({ id, method, params })}\n`);
    });
  }

  close() {
    this.socket?.destroy();
  }
}

module.exports = { HelperClient, startService, PIPE, SERVICE };
