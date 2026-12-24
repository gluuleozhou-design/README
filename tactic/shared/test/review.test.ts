import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { spawnEngine } from '../../server/src/engine/node.ts';
import { buildReview, expandGame } from '../src/review.ts';
import type { GameReview } from '../src/review.ts';
import type { UciEngine } from '../src/uci.ts';
import { parseInfo } from '../src/uci.ts';

let engines: UciEngine[];
beforeAll(async () => { engines = await Promise.all([1, 2, 3].map(() => spawnEngine())); });
afterAll(() => engines.forEach((e) => e.terminate()));

async function review(moves: string, viewer: 'w' | 'b', startFen?: string): Promise<GameReview> {
  const g = expandGame(moves.split(' '), startFen);
  const fens = [g[0].fenBefore, ...g.map((m) => m.fenAfter)];
  const evals = await Promise.all(fens.map((fen, i) => engines[i % engines.length].analyse({ fen, limits: { depth: 13 }, multipv: 3 })));
  return buildReview(g, evals, { viewer, startFen });
}

describe('UCI parsing', () => {
  it('reads scores, bounds and lines', () => {
    expect(parseInfo('info depth 12 seldepth 18 multipv 2 score cp -31 lowerbound nodes 9 nps 5 time 1 pv e2e4 e7e5')).toEqual({ depth: 12, multipv: 2, score: { t: 'cp', v: -31 }, bound: true, nodes: 9, nps: 5, pv: ['e2e4', 'e7e5'] });
    expect(parseInfo('info string NNUE evaluation')).toBeNull();
  });
});

describe('game review with Stockfish', () => {
  it("scholar's mate: blames the move that allowed it", async () => {
    const r = await review('e4 e5 Qh5 Nc6 Bc4 Nf6 Qxf7#', 'b');
    const nf6 = r.moves[5]!;
    expect(nf6.cls).toBe('blunder');
    expect(nf6.explanation.short).toMatch(/Qxf7#.*checkmate/);
    expect(r.moves[6]!.cls).toBe('best');
    expect(r.accuracy.w!).toBeGreaterThan(r.accuracy.b!);
  });

  it('Opera Game: finds the finishing sacrifice', async () => {
    const r = await review('e4 e5 Nf3 d6 d4 Bg4 dxe5 Bxf3 Qxf3 dxe5 Bc4 Nf6 Qb3 Qe7 Nc3 c6 Bg5 b5 Nxb5 cxb5 Bxb5+ Nbd7 O-O-O Rd8 Rxd7 Rxd7 Rd1 Qe6 Bxd7+ Nxd7 Qb8+ Nxb8 Rd8#', 'w');
    expect(['brilliant', 'great', 'best']).toContain(r.moves[30]!.cls); // Qb8+
    expect(r.moves[30]!.explanation.short).toMatch(/mate in 2/);
    expect(r.moves[17]!.loss).toBeGreaterThan(5); // ...b5
  });

  it('abandoned defender is explained by what was lost', async () => {
    // Black's knight on f6 guards d5. Moving it to h5 drops the bishop.
    const r = await review('Nh5 Rxd5', 'b', '6k1/pp3ppp/5n2/3b4/8/6P1/PP3P1P/3R2K1 b - - 0 1');
    expect(r.moves[0]!.cls).toBe('blunder');
    expect(r.moves[0]!.explanation.short).toMatch(/was protecting your bishop on d5/);
  });

  it('separates a missed win from a self-inflicted blunder', async () => {
    // White can fork king and queen with Nc7+; quiet Kh1 lets it go.
    const r = await review('Kh1 Qd8', 'w', 'q3k3/pp3ppp/8/3N4/8/8/PP3PPP/3R2K1 w - - 0 1');
    expect(['missedWin', 'blunder', 'missedTactic', 'mistake']).toContain(r.moves[0]!.cls);
    expect(r.moves[0]!.missed).toContain('fork');
    expect(r.moves[0]!.explanation.best).toBe('Nc7+');
  });
});
