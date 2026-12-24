'use strict';
// NOVA click engine — runs on a dedicated worker thread.
//
// Timing model
//   * Clicks are scheduled on an absolute timeline (due += interval), so there
//     is no cumulative drift no matter how long it runs.
//   * Waiting is hybrid: long gaps sleep on Atomics.wait (instantly
//     interruptible by Stop), short gaps use a Win32 high-resolution waitable
//     timer, and the last fraction of a millisecond is spun on
//     performance.now() depending on the precision profile.
//   * When several clicks are due at once (very high CPS, or after a short OS
//     stall) they are delivered in a single SendInput() call, which the OS
//     inserts atomically into the input stream. A long stall never produces a
//     burst: anything later than MAX_LAG is dropped and the timeline re-syncs.
//
// Shared memory
//   ctrl  Int32Array   [0] run token (0 = idle)   [1..4] guard rect x,y,w,h
//                      [5] guard enabled
//   stats Float64Array [0] clicks this run  [1] clicks skipped by guard
//                      [2] run start (performance.timeOrigin-relative ms)
//                      [3] worst scheduling lateness (ms)  [4] engine busy flag
//                      [5] 1 while clicks are held back by the window guard
//                      [6] 1 while Windows is rejecting our input
//
// Press model
//   Games usually sample the mouse once per rendered frame. A press that starts
//   and ends between two frames does not exist for them, so by default ("auto")
//   every press is held for up to AUTO_HOLD_MS, i.e. longer than a 60 fps frame,
//   with a release gap at least as long. Only above ~500 clicks per second,
//   where nothing frame-based can follow anyway, are clicks sent as instant
//   down/up pairs.

const { parentPort, workerData } = require('worker_threads');
const { performance } = require('perf_hooks');
const { loadBackend } = require('./backend');

const ctrl = new Int32Array(workerData.ctrl);
const stats = new Float64Array(workerData.stats);

let backend;
try {
  backend = loadBackend();
} catch (err) {
  parentPort.postMessage({ type: 'fatal', error: String(err && err.stack || err) });
  throw err;
}

parentPort.postMessage({
  type: 'ready',
  backend: backend.name,
  real: backend.real,
  hiResTimer: !!backend.hiResTimer,
});

backend.disableThrottling();

const AUTO_HOLD_MS = 25;
const MIN_PRESS_MS = 1; // below this, auto falls back to instant pairs
const GUARD_CACHE_MS = 15;
const MAX_BATCH = 256; // clicks per SendInput call (each click = clickType * 2 records)

const PROFILES = {
  // spinMs: final stretch that is busy-waited. sleepGuardMs: how early to wake
  // from Atomics.wait before the deadline. preciseSleep: use the hi-res timer.
  efficient: { spinMs: 0, sleepGuardMs: 0, preciseSleep: true, minSleepMs: 0.25 },
  balanced: { spinMs: 0.9, sleepGuardMs: 2.0, preciseSleep: true, minSleepMs: 1.0 },
  exact: { spinMs: 2.5, sleepGuardMs: 3.0, preciseSleep: false, minSleepMs: 0 },
};

function running(token) {
  return Atomics.load(ctrl, 0) === token;
}

/** Interruptible sleep: returns early if the run token changes. */
function sleepMs(token, ms) {
  if (ms <= 0) return;
  Atomics.wait(ctrl, 0, token, ms);
}

let guardAt = -Infinity;
let guardHit = false;

/**
 * True when a click would land on NOVA itself. The rectangle is only a cheap
 * pre-check: NOVA may well be *behind* the target there (games lock the cursor
 * to the centre of the screen), so ask Windows which window is on top.
 */
function wouldHitNova(fixedPoint) {
  if (ctrl[5] === 0) return false;
  const p = fixedPoint || backend.getCursor();
  if (!p) return false;
  const x = ctrl[1], y = ctrl[2], w = ctrl[3], h = ctrl[4];
  if (p.x < x || p.x >= x + w || p.y < y || p.y >= y + h) return false;
  const now = performance.now();
  if (now - guardAt > GUARD_CACHE_MS) {
    guardHit = backend.ownWindowAt(p.x, p.y);
    guardAt = now;
  }
  return guardHit;
}

function waitUntil(token, target, profile) {
  // Coarse, interruptible sleep for anything comfortably in the future.
  let remaining = target - performance.now();
  const coarse = remaining - profile.sleepGuardMs - 1;
  if (coarse >= 1) {
    sleepMs(token, coarse);
    if (!running(token)) return;
    remaining = target - performance.now();
  }
  if (remaining <= 0) return;
  if (profile.spinMs === 0) {
    // Efficient profile: never spin. Sleep through and accept a tiny overshoot;
    // anything that came due meanwhile is delivered as one batch.
    if (!backend.sleepPrecise(remaining)) sleepMs(token, remaining);
    return;
  }
  // Fine sleep on the high-resolution timer (Windows) for the bulk of the rest.
  if (profile.preciseSleep && remaining > profile.spinMs + profile.minSleepMs) {
    const ms = remaining - profile.spinMs;
    if (!backend.sleepPrecise(ms)) {
      // No precise timer available (non-Windows): Atomics.wait is precise enough.
      sleepMs(token, ms);
    }
  }
  // Spin the final stretch for exact timing.
  if (profile.spinMs > 0) {
    while (performance.now() < target) {
      if ((ctrl[0] | 0) !== token) return;
    }
  }
}

function run(token, cfg) {
  const profile = PROFILES[cfg.precision] || PROFILES.balanced;
  const per = cfg.clickType; // presses per tick (single / double / triple)
  let button = cfg.button;
  if (backend.swapButtons() && (button === 'left' || button === 'right')) {
    // With swapped mouse buttons Windows maps LEFTDOWN to the physical left
    // button (the logical right). Swap so "Left Click" stays a primary click.
    button = button === 'left' ? 'right' : 'left';
  }
  const buf = backend.buildInputBuffer(button, MAX_BATCH * per);
  const interval = cfg.intervalMs;
  const jitter = cfg.jitterPct / 100;
  // How long each press is held; 0 = instant pairs.
  let holdMs = 0;
  if (cfg.pressMode === 'custom') holdMs = cfg.holdMs;
  else if (cfg.pressMode !== 'instant') {
    holdMs = Math.min(AUTO_HOLD_MS, interval / (2 * per));
    if (holdMs < MIN_PRESS_MS) holdMs = 0;
  }
  const fixed = cfg.position.mode === 'fixed';
  const fx = cfg.position.x, fy = cfg.position.y;
  const fixedPoint = { x: fx, y: fy };
  const maxCount = cfg.stop.mode === 'count' ? cfg.stop.count : Infinity;
  const maxLag = Math.max(50, interval * 4);

  const nextGap = jitter > 0
    ? () => Math.max(0.001, interval * (1 + jitter * (Math.random() * 2 - 1)))
    : () => interval;

  // A live settings change continues the same run.
  const carried = cfg.carry || { clicks: 0, elapsedMs: 0 };
  stats[0] = carried.clicks;
  stats[1] = 0;
  stats[3] = 0;
  stats[4] = 1;
  stats[5] = 0;
  stats[6] = 0;
  guardAt = -Infinity;
  backend.timerBegin();
  backend.boostProcess(true);
  backend.boostThread(cfg.precision === 'exact');

  const t0 = performance.now();
  stats[2] = t0;
  const endAt = cfg.stop.mode === 'time' ? t0 + cfg.stop.seconds * 1000 - carried.elapsedMs : Infinity;
  let due = t0 + Math.max(0, cfg.startDelayMs || 0);
  let clicks = carried.clicks; // individual presses, so a double click counts as 2
  let lastUp = -Infinity;
  let worstLate = 0;
  let reason = 'stopped';

  // Returns how many presses really went in (0 when Windows refused them).
  const press = (first, records) => {
    const sent = backend.send(buf, first, records);
    const refused = sent < records ? 1 : 0;
    if (stats[6] !== refused) stats[6] = refused;
    return sent;
  };
  const aim = () => {
    if (!fixed) return;
    const p = backend.getCursor();
    if (p && p.x === fx && p.y === fy) return;
    backend.setCursor(fx, fy);
    backend.nudge();
  };

  try {
    while (running(token)) {
      if (clicks >= maxCount) { reason = 'count'; break; }
      const now = performance.now();
      if (now >= endAt) { reason = 'time'; break; }

      // Never press again before the previous release had time to be seen. The
      // ideal timeline (due) is untouched, so the average rate stays exact.
      const at = holdMs > 0 ? Math.max(due, lastUp + holdMs * 0.7) : due;
      if (now < at) {
        waitUntil(token, Math.min(at, endAt), profile);
        continue;
      }

      const late = now - at;
      if (now - due > maxLag) {
        // Thread was descheduled (system stall, sleep/resume...). Skip the
        // backlog instead of firing it all at once.
        due = now;
      } else if (late > worstLate) {
        worstLate = late;
        stats[3] = late;
      }

      const blocked = wouldHitNova(fixed ? fixedPoint : null);
      if (stats[5] !== (blocked ? 1 : 0)) stats[5] = blocked ? 1 : 0;

      if (holdMs > 0) {
        const gap = nextGap();
        due += gap;
        if (blocked) { stats[1] += per; continue; }
        aim();
        const hold = cfg.pressMode === 'custom' ? holdMs : Math.min(holdMs, gap / (2 * per));
        for (let k = 0; k < per && clicks < maxCount && running(token); k++) {
          if (k > 0) {
            waitUntil(token, lastUp + hold, profile);
            if (!running(token)) break;
          }
          if (press(0, 1) === 1) {
            clicks++;
            stats[0] = clicks;
          }
          // Release on schedule. If the press itself went out late, shorten the
          // hold a little rather than pushing every following click back.
          const pressedAt = performance.now();
          const planned = k === 0 ? at + hold : pressedAt + hold;
          waitUntil(token, Math.max(planned, pressedAt + hold * 0.7), profile);
          press(1, 1); // always release, even when stopping mid-press
          lastUp = performance.now();
        }
      } else {
        let n = 0;
        while (due <= now && n < MAX_BATCH) { n++; due += nextGap(); }
        if (blocked) { stats[1] += n * per; continue; }
        aim();
        const pairs = Math.min(n * per, maxCount - clicks);
        clicks += press(0, pairs * 2) >> 1;
        stats[0] = clicks;
      }
    }
  } finally {
    stats[4] = 0;
    stats[5] = 0;
    stats[6] = 0;
    backend.timerEnd();
    if (Atomics.load(ctrl, 0) === 0 || running(token)) backend.boostProcess(false);
    // Release the run token if it is still ours (natural end of a run).
    const finishedOnItsOwn = Atomics.compareExchange(ctrl, 0, token, 0) === token;
    parentPort.postMessage({
      type: 'done',
      token,
      reason: finishedOnItsOwn ? reason : 'stopped',
      clicks,
      elapsedMs: performance.now() - t0,
      worstLateMs: worstLate,
    });
  }
}

parentPort.on('message', (msg) => {
  if (msg && msg.type === 'run') {
    try {
      run(msg.token, msg.cfg);
    } catch (err) {
      parentPort.postMessage({ type: 'error', token: msg.token, error: String(err && err.stack || err) });
    }
  }
});
