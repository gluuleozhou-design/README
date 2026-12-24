'use strict';
// Settings model: defaults, validation/clamping and persistence.

const fs = require('fs');
const path = require('path');

const LIMITS = Object.freeze({
  minCps: 0.001, // one click every ~16.7 minutes
  maxCps: 50000, // 20 µs interval; far beyond what most apps can consume
  minIntervalMs: 0.02,
  maxIntervalMs: 1000000,
  maxHoldMs: 10000,
  maxJitter: 90,
});

const BUTTONS = ['left', 'right', 'middle', 'x1', 'x2'];
const PRESS_MODES = ['auto', 'instant', 'custom'];
const PRECISIONS = ['efficient', 'balanced', 'exact'];

const DEFAULTS = Object.freeze({
  button: 'left',
  clickType: 1, // 1 = single, 2 = double, 3 = triple
  intervalMs: 1000 / 15, // canonical timing value; CPS is derived from it
  jitterPct: 0,
  pressMode: 'auto', // auto = held long enough for games, instant, or custom (holdMs)
  holdMs: 30,
  precision: 'balanced',
  position: { mode: 'cursor', x: 0, y: 0 },
  stop: { mode: 'never', count: 1000, seconds: 60 },
  hotkey: { enabled: true, mode: 'toggle', vk: 0x75, ctrl: false, shift: false, alt: false, label: 'F6' },
  guard: true,
  alwaysOnTop: false,
});

function num(v, def, min, max) {
  const n = Number(v);
  if (!Number.isFinite(n)) return def;
  return Math.min(max, Math.max(min, n));
}

function sanitize(input) {
  const s = input && typeof input === 'object' ? input : {};
  const d = DEFAULTS;
  const pos = s.position || {};
  const stop = s.stop || {};
  const hk = s.hotkey || {};
  return {
    button: BUTTONS.includes(s.button) ? s.button : d.button,
    clickType: [1, 2, 3].includes(Number(s.clickType)) ? Number(s.clickType) : d.clickType,
    intervalMs: num(s.intervalMs, d.intervalMs, LIMITS.minIntervalMs, LIMITS.maxIntervalMs),
    jitterPct: num(s.jitterPct, d.jitterPct, 0, LIMITS.maxJitter),
    // 1.0 settings had no pressMode: a hold time there was a deliberate choice,
    // but its default of 0 is what games failed to see, so it becomes auto.
    pressMode: PRESS_MODES.includes(s.pressMode) ? s.pressMode : (Number(s.holdMs) > 0 ? 'custom' : d.pressMode),
    holdMs: Number(s.holdMs) > 0 ? num(s.holdMs, d.holdMs, 1, LIMITS.maxHoldMs) : d.holdMs,
    precision: PRECISIONS.includes(s.precision) ? s.precision : d.precision,
    position: {
      mode: pos.mode === 'fixed' ? 'fixed' : 'cursor',
      x: Math.round(num(pos.x, 0, -100000, 100000)),
      y: Math.round(num(pos.y, 0, -100000, 100000)),
    },
    stop: {
      mode: ['never', 'count', 'time'].includes(stop.mode) ? stop.mode : 'never',
      count: Math.round(num(stop.count, d.stop.count, 1, 1e12)),
      seconds: num(stop.seconds, d.stop.seconds, 0.01, 1e7),
    },
    hotkey: {
      enabled: hk.enabled !== undefined ? !!hk.enabled : d.hotkey.enabled,
      mode: hk.mode === 'hold' ? 'hold' : 'toggle',
      vk: Math.round(num(hk.vk, d.hotkey.vk, 1, 254)),
      ctrl: !!hk.ctrl,
      shift: !!hk.shift,
      alt: !!hk.alt,
      label: typeof hk.label === 'string' && hk.label.length < 40 ? hk.label : d.hotkey.label,
    },
    guard: s.guard !== undefined ? !!s.guard : d.guard,
    alwaysOnTop: !!s.alwaysOnTop,
  };
}

class SettingsStore {
  constructor(dir) {
    this.file = path.join(dir, 'settings.json');
    this.data = sanitize(DEFAULTS);
    this._timer = null;
    try {
      const raw = fs.readFileSync(this.file, 'utf8');
      this.data = sanitize(JSON.parse(raw));
    } catch (_) {
      /* first run or unreadable file: keep defaults */
    }
  }

  get() {
    return this.data;
  }

  set(next) {
    this.data = sanitize(next);
    this._scheduleSave();
    return this.data;
  }

  reset() {
    return this.set(DEFAULTS);
  }

  _scheduleSave() {
    clearTimeout(this._timer);
    this._timer = setTimeout(() => this.flush(), 250);
  }

  flush() {
    clearTimeout(this._timer);
    try {
      fs.mkdirSync(path.dirname(this.file), { recursive: true });
      const tmp = this.file + '.tmp';
      fs.writeFileSync(tmp, JSON.stringify(this.data, null, 2));
      fs.renameSync(tmp, this.file);
    } catch (err) {
      console.error('[nova] failed to save settings:', err);
    }
  }
}

module.exports = { SettingsStore, sanitize, DEFAULTS, LIMITS };
