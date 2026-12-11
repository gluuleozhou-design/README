'use strict';
// Main-process controller for the click engine and hotkey workers.

const path = require('path');
const { EventEmitter } = require('events');
const { Worker } = require('worker_threads');
const { performance } = require('perf_hooks');

class Engine extends EventEmitter {
  constructor() {
    super();
    this.ctrlSab = new SharedArrayBuffer(Int32Array.BYTES_PER_ELEMENT * 8);
    this.statsSab = new SharedArrayBuffer(Float64Array.BYTES_PER_ELEMENT * 8);
    this.ctrl = new Int32Array(this.ctrlSab);
    this.stats = new Float64Array(this.statsSab);
    this.token = 0;
    this.active = false;
    this.info = { backend: 'loading', real: false, hiResTimer: false };
    this._samples = [];
    this._statTimer = null;
    this._spawnClicker();
    this._spawnHotkey();
  }

  _spawnClicker() {
    this.clicker = new Worker(path.join(__dirname, 'clicker-worker.js'), {
      workerData: { ctrl: this.ctrlSab, stats: this.statsSab },
    });
    this.clicker.on('message', (m) => this._onClicker(m));
    this.clicker.on('error', (err) => {
      this.emit('error', String(err && err.stack || err));
      this._finish({ reason: 'error', clicks: this.stats[0] });
    });
    this.clicker.on('exit', (code) => {
      if (this._disposed) return;
      // Self-heal: a crashed engine thread is replaced transparently.
      this.emit('error', `Click engine exited (code ${code}); restarting.`);
      Atomics.store(this.ctrl, 0, 0);
      this._finish({ reason: 'error', clicks: this.stats[0] });
      setTimeout(() => this._spawnClicker(), 200);
    });
  }

  _spawnHotkey() {
    this.hotkey = new Worker(path.join(__dirname, 'hotkey-worker.js'));
    this.hotkey.on('message', (m) => {
      if (m.type === 'down' || m.type === 'up') this.emit('hotkey', m.type);
    });
    this.hotkey.on('error', (err) => this.emit('error', String(err && err.stack || err)));
  }

  _onClicker(m) {
    switch (m.type) {
      case 'ready':
        this.info = { backend: m.backend, real: m.real, hiResTimer: m.hiResTimer };
        this.emit('info', this.info);
        break;
      case 'fatal':
      case 'error':
        this.emit('error', m.error);
        if (m.token === undefined || m.token === this.token) this._finish({ reason: 'error', clicks: this.stats[0] });
        break;
      case 'done':
        if (m.token === this.token) this._finish(m);
        break;
      default:
        break;
    }
  }

  setGuardRect(rect, enabled) {
    if (rect) {
      this.ctrl[1] = Math.round(rect.x);
      this.ctrl[2] = Math.round(rect.y);
      this.ctrl[3] = Math.round(rect.width);
      this.ctrl[4] = Math.round(rect.height);
    }
    this.ctrl[5] = enabled ? 1 : 0;
  }

  setHotkey(hotkey) {
    this.hotkey.postMessage({ type: 'config', hotkey });
  }

  pauseHotkey(paused) {
    this.hotkey.postMessage({ type: 'pause', paused });
  }

  start(cfg) {
    if (this.active) this._signalStop();
    this.token = (this.token % 0x3fffffff) + 1;
    Atomics.store(this.ctrl, 0, this.token);
    this.active = true;
    this.stats[0] = 0;
    this.stats[1] = 0;
    this._samples = [{ t: performance.now(), c: 0 }];
    this.clicker.postMessage({ type: 'run', token: this.token, cfg });
    clearInterval(this._statTimer);
    this._statTimer = setInterval(() => this._emitStats(), 100);
    this.emit('state', { running: true });
  }

  /** Restart the current run with new settings (seamless live edit). */
  restart(cfg) {
    if (this.active) this.start(cfg);
  }

  _signalStop() {
    Atomics.store(this.ctrl, 0, 0);
    Atomics.notify(this.ctrl, 0);
  }

  stop() {
    if (!this.active) return;
    this._signalStop();
    // The worker reports 'done' with the old token; we finish immediately so the
    // UI is responsive, and ignore the late message.
    this._finish({ reason: 'stopped', clicks: this.stats[0] });
  }

  _emitStats() {
    const now = performance.now();
    const clicks = this.stats[0];
    this._samples.push({ t: now, c: clicks });
    while (this._samples.length > 2 && now - this._samples[0].t > 1000) this._samples.shift();
    const first = this._samples[0];
    const dt = (now - first.t) / 1000;
    const cps = dt > 0.05 ? Math.max(0, (clicks - first.c) / dt) : 0;
    this.emit('stats', {
      clicks,
      cps,
      skipped: this.stats[1],
      elapsedMs: this.stats[2] ? now - this.stats[2] : 0,
      worstLateMs: this.stats[3],
      guarded: this.stats[5] === 1,
    });
  }

  _finish(m) {
    if (!this.active) return;
    this.active = false;
    this.token++; // ignore any late messages from the finished run
    clearInterval(this._statTimer);
    this._statTimer = null;
    this.emit('stats', { clicks: m.clicks || 0, cps: 0, skipped: this.stats[1], elapsedMs: m.elapsedMs || 0, worstLateMs: this.stats[3], final: true });
    this.emit('state', { running: false, reason: m.reason });
  }

  dispose() {
    this._disposed = true;
    this._signalStop();
    clearInterval(this._statTimer);
    this.clicker.terminate();
    this.hotkey.terminate();
  }
}

module.exports = { Engine };
