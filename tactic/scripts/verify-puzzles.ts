/** Re-checks a random sample of the bundled puzzles with our own Stockfish. Usage: node scripts/verify-puzzles.ts [n] */
import { readFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { Chess } from 'chess.js';
import { spawnEngine } from '../server/src/engine/node.ts';
import { scoreRank, winPercent } from '../shared/src/evaluation.ts';
import { uciToMove } from '../shared/src/san.ts';

const n = Number(process.argv[2] ?? 200);
const all = gunzipSync(readFileSync(new URL('../server/data/puzzles.tsv.gz', import.meta.url))).toString().split('\n');
const sample = Array.from({ length: n }, () => all[Math.floor(Math.random() * all.length)].split('\t'));
const engines = await Promise.all([0, 1, 2].map(() => spawnEngine()));
let ok = 0;
const bad: string[] = [];
await Promise.all(engines.map(async (e, k) => {
  for (let i = k; i < sample.length; i += engines.length) {
    const [id, fen, moves] = sample[i];
    const seq = moves.split(' ');
    const c = new Chess(fen);
    c.move(uciToMove(seq[0]));
    const r = await e.analyse({ fen: c.fen(), limits: { depth: 16 }, multipv: 2 });
    const top = [...r.lines].sort((a, b) => scoreRank(b.score, c.turn()) - scoreRank(a.score, c.turn()));
    const line = top.find((l) => l.moves[0] === seq[1]);
    const good = line && winPercent(top[0].score, c.turn()) - winPercent(line.score, c.turn()) < 3;
    if (good) ok++;
    else bad.push(id);
  }
}));
console.log(`${ok}/${n} solutions confirmed at depth 16`, bad.slice(0, 20));
engines.forEach((e) => e.terminate());
