/**
 * Measures the strength of the bots by playing them against each other and against
 * Stockfish's own strength limiter (UCI_Elo), then fits ratings to all results.
 *
 *   npm run calibrate -- [seconds] [results.json] [pair filter, such as "expert"]
 *
 * Results add up in the file, so several short runs give the same answer as a long one.
 * The scale is UCI_Elo's (engine ratings). It is a guide, not a FIDE or online rating.
 */
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { availableParallelism } from 'node:os';
import { Chess } from 'chess.js';
import { spawnEngine } from '../server/src/engine/node.ts';
import { BOT_LEVELS, chooseMove } from '../shared/src/bots.ts';
import type { UciEngine } from '../shared/src/uci.ts';

const [seconds = '60', file = 'calibration.json', only = ''] = process.argv.slice(2);
const until = Date.now() + Number(seconds) * 1000;
type Tally = Record<string, { score: number; games: number }>;
const tally: Tally = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : {};
const elos = [1320, 1500, 1800, 2100, 2400, 2700, 3000, 3190];
const anchor = (e: number) => `uci${e}`;

const levels = BOT_LEVELS.slice(0, -1);

/** Maximum likelihood with the anchors held at their stated rating. */
function fit() {
  const r: Record<string, number> = Object.fromEntries([...levels.map((l) => [l.id, l.elo]), ...elos.map((e) => [anchor(e), e])]);
  const err: Record<string, number> = {};
  const games = Object.entries(tally).filter(([, t]) => t.games).map(([k, t]) => { const [a, b] = k.split(' '); return { a, b, ...t }; });
  const K = Math.LN10 / 400;
  for (let step = 0; step < 500; step++) for (const l of levels) {
    let grad = 0, info = 0;
    for (const g of games) if (g.a === l.id || g.b === l.id) {
      const e = 1 / (1 + 10 ** ((r[g.b] - r[g.a]) / 400));
      grad += (g.a === l.id ? 1 : -1) * K * (g.score - g.games * e);
      info += K * K * g.games * e * (1 - e);
    }
    if (info) r[l.id] += Math.max(-50, Math.min(50, grad / (info + 1e-9)));
    err[l.id] = info ? 1 / Math.sqrt(info) : Infinity;
  }
  return { r, err, games };
}

// Neighbouring levels, and each level against the two anchors nearest to what is known so far.
// The unrestricted level is left out: it beats everything here, so no rating can be fitted to it.
const known = fit().r;
const pairs: [string, string][] = [];
levels.forEach((l, i) => {
  if (levels[i + 1]) pairs.push([l.id, levels[i + 1].id]);
  for (const e of [...elos].sort((a, b) => Math.abs(a - known[l.id]) - Math.abs(b - known[l.id])).slice(0, 2)) pairs.push([l.id, anchor(e)]);
});
/** Games being played right now: they spread the work but are only counted once finished. */
const playing: Record<string, number> = {};
const active = pairs.filter((p) => !only || p.some((x) => x.includes(only)));

const OPENINGS = ['e4 e5 Nf3 Nc6', 'e4 c5 Nf3 d6', 'd4 d5 c4 e6', 'd4 Nf6 c4 g6', 'e4 e6 d4 d5', 'e4 c6 d4 d5', 'c4 e5 Nc3 Nf6', 'Nf3 d5 g3 Nf6', 'd4 f5 g3 Nf6', 'e4 d5 exd5 Qxd5', 'd4 d5 Bf4 Nf6', 'e4 Nf6 e5 Nd5'];
type Mover = (fen: string) => Promise<string>;

async function worker() {
  const engine = await spawnEngine({ Hash: 16 });
  const anchors = new Map<string, UciEngine>();
  const mover = async (id: string): Promise<Mover> => {
    const level = BOT_LEVELS.find((l) => l.id === id);
    if (level) return async (fen) => (await chooseMove(engine, fen, { level, personality: 'balanced' })).uci;
    const e = anchors.get(id) ?? await spawnEngine({ Hash: 16, UCI_LimitStrength: true, UCI_Elo: Number(id.slice(3)) });
    anchors.set(id, e);
    // The stronger settings need more time to reach the depth at which they pick their move.
    const movetime = Number(id.slice(3)) < 2400 ? 100 : 250;
    return async (fen) => (await e.analyse({ fen, limits: { movetime }, multipv: 1 })).best!;
  };
  while (Date.now() < until) {
    const key = ([a, b]: [string, string]) => `${a} ${b}`;
    const started = (p: [string, string]) => (tally[key(p)]?.games ?? 0) + (playing[key(p)] ?? 0);
    const pair = active.reduce((m, p) => (started(p) < started(m) ? p : m));
    const n = started(pair);
    playing[key(pair)] = (playing[key(pair)] ?? 0) + 1;
    const white = n % 2; // each opening once with either colour
    const movers = await Promise.all(pair.map(mover));
    const c = new Chess();
    for (const s of OPENINGS[(n >> 1) % OPENINGS.length].split(' ')) c.move(s);
    while (!c.isGameOver() && c.history().length < 240) {
      const uci = await movers[(c.turn() === 'w') === (white === 0) ? 0 : 1](c.fen());
      c.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
    }
    let w = 0.5;
    if (c.isCheckmate()) w = c.turn() === 'w' ? 0 : 1;
    else if (!c.isGameOver()) {
      const s = (await engine.analyse({ fen: c.fen(), limits: { depth: 12 }, multipv: 1 })).lines[0].score;
      w = s.t === 'mate' ? (s.w === 'w' ? 1 : 0) : s.v > 400 ? 1 : s.v < -400 ? 0 : 0.5;
    }
    const t = (tally[key(pair)] ??= { score: 0, games: 0 });
    t.score += white === 0 ? w : 1 - w;
    t.games++;
    playing[key(pair)]--;
    writeFileSync(file, JSON.stringify(tally, null, 1));
  }
  engine.terminate();
  anchors.forEach((e) => e.terminate());
}
await Promise.all(Array.from({ length: Math.min(4, availableParallelism()) }, worker));

const { r, err, games } = fit();
for (const g of games) console.log(`${g.a.padEnd(13)} ${g.b.padEnd(13)} ${g.score}/${g.games}`);
console.log();
for (const l of levels) console.log(`${l.id.padEnd(13)} listed ${l.elo}   measured ${Math.round(r[l.id])} ± ${Math.round(err[l.id] * 2)}`);
