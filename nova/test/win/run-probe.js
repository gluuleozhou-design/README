'use strict';
// Runs the real click engine against game-probe.exe and reports what the "game" saw.
// node run-probe.js <probe.exe> <result.json>
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');
const { Engine } = require('../../src/main/engine/engine.js');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const [probe, out] = process.argv.slice(2);
const SECS = 2;
const base = { button: 'left', clickType: 1, jitterPct: 0, holdMs: 0, pressMode: process.env.PRESS || 'auto', precision: 'balanced',
  position: { mode: 'cursor', x: 0, y: 0 }, stop: { mode: 'never', count: 0, seconds: 0 } };
const cases = [
  { name: '10 cps', cps: 10 }, { name: '15 cps', cps: 15 }, { name: '25 cps', cps: 25 },
  { name: '10 cps custom 60ms', cps: 10, pressMode: 'custom', holdMs: 60 },
  { name: '15 cps jitter 40%', cps: 15, jitterPct: 40 },
  { name: '200 cps', cps: 200 }, { name: '2000 cps', cps: 2000 },
  { name: '15 cps double', cps: 15, clickType: 2 },
  { name: '15 cps, NOVA hidden behind the game', cps: 15, guard: true },
];
(async () => {
  const e = new Engine();
  const errors = [];
  e.on('error', (m) => errors.push(m));
  const targets = [];
  e.on('target', (t) => targets.push(t));
  await sleep(1500);
  const rows = [];
  for (const c of cases) {
    const f = path.join(path.dirname(out), 'probe.txt');
    try { fs.unlinkSync(f); } catch (_) {}
    const p = spawn(probe, [String(SECS + 1.6), '60', f], { stdio: 'ignore' });
    await sleep(1000);
    e.setGuardRect({ x: 0, y: 0, width: 4000, height: 4000 }, !!c.guard);
    const { name, cps, guard, ...over } = c;
    e.start({ ...base, ...over, intervalMs: 1000 / cps });
    await sleep(SECS * 1000);
    const claimed = e.stats[0];
    e.stop();
    await new Promise((r) => p.on('exit', r));
    rows.push({ name, expected: cps * SECS * (c.clickType || 1), claimed, ...JSON.parse(fs.readFileSync(f, 'utf8')) });
    fs.writeFileSync(out, JSON.stringify({ info: e.info, rows, errors, targets }, null, 1));
  }
  await e.dispose();
  process.exit(0);
})().catch((err) => { fs.writeFileSync(out, JSON.stringify({ fail: String(err.stack) })); process.exit(1); });
