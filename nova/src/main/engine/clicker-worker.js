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

const MAX_BATCH = 256; // clicks per SendInput call (each click = clickType * 2 records)

const PROFILES = {
  // spinMs: final stretch that is busy-waited. sleepGuardMs: how early to wake
  // from Atomics.wait before the deadline. preciseSleep: use the hi-res timer.
  efficient: { spinMs: 0, sleepGuardMs: 0, preciseSleep: true, minSleepMs: 0.25 },
  balanced: { spinMs: 0.35, sleepGuardMs: 2.0, preciseSleep: true, minSleepMs: 0.5 },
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

function cursorInGuard(fixedPoint) {
  if (ctrl[5] === 0) return false;
  const p = fixedPoint || backend.getCursor();
  if (!p) return false;
  const x = ctrl[1], y = ctrl[2], w = ctrl[3], h = ctrl[4];
  return p.x >= x && p.x < x + w && p.y >= y && p.y < y + h;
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
  const per = cfg.clickType; // records per click = per * 2
  let button = cfg.button;
  if (backend.swapButtons() && (button === 'left' || button === 'right')) {
    // With swapped mouse buttons Windows maps LEFTDOWN to the physical left
    // button (the logical right). Swap so "Left Click" stays a primary click.
    button = button === 'left' ? 'right' : 'left';
  }
  const buf = backend.buildInputBuffer(button, MAX_BATCH * per);
  const interval = cfg.intervalMs;
  const jitter = cfg.jitterPct / 100;
  const holdMs = cfg.holdMs;
  const fixed = cfg.position.mode === 'fixed';
  const fx = cfg.position.x, fy = cfg.position.y;
  const fixedPoint = { x: fx, y: fy };
  const maxCount = cfg.stop.mode === 'count' ? cfg.stop.count : Infinity;
  const maxLag = Math.max(50, interval * 4);

  const nextGap = jitter > 0
    ? () => Math.max(0.001, interval * (1 + jitter * (Math.random() * 2 - 1)))
    : () => interval;

  stats[0] = 0;
  stats[1] = 0;
  stats[3] = 0;
  stats[4] = 1;
  stats[5] = 0;
  backend.timerBegin();
  backend.boostThread(cfg.precision === 'exact');

  const t0 = performance.now();
  stats[2] = t0;
  const endAt = cfg.stop.mode === 'time' ? t0 + cfg.stop.seconds * 1000 : Infinity;
  let due = t0 + Math.max(0, cfg.startDelayMs || 0);
  let clicks = 0;
  let worstLate = 0;
  let reason = 'stopped';

  try {
    while (running(token)) {
      let now = performance.now();
      if (now >= endAt) { reason = 'time'; break; }

      if (now < due) {
        waitUntil(token, Math.min(due, endAt), profile);
        continue;
      }

      const late = now - due;
      if (late > maxLag) {
        // Thread was descheduled (system stall, sleep/resume...). Skip the
        // backlog instead of firing it all at once.
        due = now;
      } else if (late > worstLate) {
        worstLate = late;
        stats[3] = late;
      }

      let n = 0;
      while (due <= now && n < MAX_BATCH) { n++; due += nextGap(); }
      if (clicks + n > maxCount) n = maxCount - clicks;

      if (cursorInGuard(fixed ? fixedPoint : null)) {
        // Target is NOVA itself: never click our own window.
        stats[1] += n;
        stats[5] = 1;
        continue;
      }
      if (stats[5] !== 0) stats[5] = 0;
      if (fixed) backend.setCursor(fx, fy);

      if (holdMs > 0) {
        // Press, hold, release — one record at a time.
        for (let i = 0; i < n && running(token); i++) {
          for (let k = 0; k < per; k++) {
            backend.send(buf, 0, 1);
            const releaseAt = performance.now() + holdMs;
            waitUntil(token, releaseAt, profile);
            backend.send(buf, 1, 1); // always release, even if stopping
            if (k + 1 < per && running(token)) waitUntil(token, performance.now() + holdMs, profile);
          }
          clicks++;
          stats[0] = clicks;
        }
        // Holding pushes the schedule; never let it accumulate a backlog.
        const after = performance.now();
        if (due < after) due = after;
      } else {
        backend.send(buf, 0, n * per * 2);
        clicks += n;
        stats[0] = clicks;
      }

      if (clicks >= maxCount) { reason = 'count'; break; }
    }
  } finally {
    stats[4] = 0;
    stats[5] = 0;
    backend.timerEnd();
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
