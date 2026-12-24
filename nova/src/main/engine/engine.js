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
    this.target = null;
    this.elevated = false;
    this._startedAt = 0;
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
      Atomics.store(this.ctrl, 0, 0);
      this._finish({ reason: 'error', clicks: this.stats[0] });
      // Self-heal, but give up if the thread cannot start at all.
      const now = performance.now();
      this._crashes = (this._crashes || []).filter((t) => now - t < 30000);
      this._crashes.push(now);
      if (this._crashes.length > 3) {
        this.emit('error', 'The click engine could not start. Please restart NOVA.');
        return;
      }
      this.emit('error', `Click engine exited (code ${code}); restarting.`);
      setTimeout(() => { if (!this._disposed) this._spawnClicker(); }, 200);
    });
  }

  _spawnHotkey() {
    this.hotkey = new Worker(path.join(__dirname, 'hotkey-worker.js'));
    this.hotkey.on('message', (m) => {
      if (m.type === 'down' || m.type === 'up') this.emit('hotkey', m.type);
      else if (m.type === 'elevated') this.elevated = m.elevated;
      else if (m.type === 'target') { this.target = m.target; this.emit('target', m.target); }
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
    this._run(cfg, null);
  }

  /** Apply new settings to the current run without resetting its counters. */
  restart(cfg) {
    if (!this.active) return;
    this._run(cfg, { clicks: this.stats[0], elapsedMs: performance.now() - this._startedAt });
  }

  _run(cfg, carry) {
    if (this.active) this._signalStop();
    this.token = (this.token % 0x3fffffff) + 1;
    Atomics.store(this.ctrl, 0, this.token);
    this.active = true;
    if (!carry) {
      this.stats[0] = 0;
      this.stats[1] = 0;
      this._startedAt = performance.now();
      this._samples = [{ t: this._startedAt, c: 0 }];
    }
    this.clicker.postMessage({ type: 'run', token: this.token, cfg: { ...cfg, carry } });
    clearInterval(this._statTimer);
    this._statTimer = setInterval(() => this._emitStats(), 100);
    this.emit('state', { running: true });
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
      elapsedMs: now - this._startedAt,
      worstLateMs: this.stats[3],
      guarded: this.stats[5] === 1,
      refused: this.stats[6] === 1,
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

  /** Stop, let the worker release any held button, then end the threads. */
  async dispose() {
    this._disposed = true;
    clearInterval(this._statTimer);
    this._signalStop();
    const deadline = performance.now() + 500;
    while (this.stats[4] === 1 && performance.now() < deadline) {
      await new Promise((r) => setTimeout(r, 5));
    }
    // A thread stuck inside an OS call must not keep the app from closing.
    await Promise.race([
      Promise.allSettled([this.clicker.terminate(), this.hotkey.terminate()]),
      new Promise((r) => setTimeout(r, 500)),
    ]);
  }
}

module.exports = { Engine };
