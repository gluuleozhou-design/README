/** Prints a full review of a game. Usage: node scripts/review-pgn.ts "e4 e5 …" [w|b] [depth] */
import { availableParallelism } from 'node:os';
import { spawnEngine } from '../server/src/engine/node.ts';
import { formatScore } from '../shared/src/evaluation.ts';
import { buildReview, CLASS_LABEL, expandGame } from '../shared/src/review.ts';

const [, , line, viewer = 'w', depth = '14'] = process.argv;
const g = expandGame(line.replace(/\d+\.+/g, ' ').trim().split(/\s+/));
const engines = await Promise.all(Array.from({ length: Math.min(4, availableParallelism()) }, () => spawnEngine()));
const fens = [g[0].fenBefore, ...g.map((m) => m.fenAfter)];
const t = Date.now();
const evals = await Promise.all(fens.map((fen, i) => engines[i % engines.length].analyse({ fen, limits: { depth: Number(depth) }, multipv: 3 })));
const r = buildReview(g, evals, { viewer: viewer as 'w' | 'b' });
for (const m of r.moves) {
  console.log(`${Math.floor(m!.ply / 2) + 1}${m!.color === 'w' ? '.' : '…'} ${m!.san}  [${CLASS_LABEL[m!.cls]}] ${formatScore(m!.scoreAfter)}  missed=${m!.missed} allowed=${m!.allowed}\n     ${m!.explanation.short}`);
  if (process.env.FULL && m!.explanation.problem) console.log(m!.explanation);
}
console.log(r.accuracy, r.acpl, `${Date.now() - t}ms for ${fens.length} positions`);
engines.forEach((e) => e.terminate());
