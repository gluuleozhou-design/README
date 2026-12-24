import { Chess } from 'chess.js';
import { describe, expect, it } from 'vitest';
import { BOT_LEVELS, chooseMove, levelForElo } from '../src/bots.ts';
import { canMate, GameState } from '../src/game.ts';
import { decay, expectedScore, update } from '../src/glicko2.ts';
import type { Analyser } from '../src/uci.ts';
import { formatScore, winPercent } from '../src/evaluation.ts';

describe('glicko-2', () => {
  it("reproduces the worked example from Glickman's paper", () => {
    const r = update({ rating: 1500, rd: 200, vol: 0.06 }, [
      { opponent: { rating: 1400, rd: 30, vol: 0.06 }, score: 1 },
      { opponent: { rating: 1550, rd: 100, vol: 0.06 }, score: 0 },
      { opponent: { rating: 1700, rd: 300, vol: 0.06 }, score: 0 },
    ]);
    expect(r.rating).toBeCloseTo(1464.06, 1);
    expect(r.rd).toBeCloseTo(151.52, 1);
    expect(r.vol).toBeCloseTo(0.05999, 4);
  });
  it('grows uncertainty with inactivity and rewards upsets more', () => {
    const p = { rating: 1500, rd: 60, vol: 0.06 };
    expect(decay(p, 300).rd).toBeGreaterThan(90);
    const up = update(p, [{ opponent: { ...p, rating: 1700 }, score: 1 }]).rating - 1500;
    const even = update(p, [{ opponent: p, score: 1 }]).rating - 1500;
    expect(up).toBeGreaterThan(even);
    expect(expectedScore(p, p)).toBeCloseTo(0.5);
  });
});

describe('authoritative game', () => {
  const start = () => new GameState({ base: 60, inc: 1, now: 0 });
  it('rejects illegal, out-of-turn and stale moves', () => {
    const g = start();
    expect(g.move('b', 'e7e5', 1)).toBe('not-your-turn');
    expect(g.move('w', 'e2e5', 1)).toBe('illegal');
    expect(g.move('w', 'e2e4', 1, { ply: 3 })).toBe('stale');
    expect(g.move('w', 'e2e4', 1, { ply: 0 })).toBeNull();
  });
  it('charges time only after both have moved, adds increment and flags', () => {
    const g = start();
    g.move('w', 'e2e4', 9000);
    g.move('b', 'e7e5', 20000);
    expect(g.clock).toEqual({ w: 60000, b: 60000 });
    g.move('w', 'g1f3', 25000);
    expect(g.clock.w).toBe(56000);
    expect(g.move('b', 'b8c6', 25000 + 60001)).toBe('flagged');
    expect(g.end).toEqual({ result: '1-0', reason: 'timeout' });
  });
  it('detects mate, repetition and agreed draws; aborts empty games', () => {
    const g = start();
    ['f2f3', 'e7e5', 'g2g4', 'd8h4'].forEach((m, i) => expect(g.move(i % 2 ? 'b' : 'w', m, i)).toBeNull());
    expect(g.end).toEqual({ result: '0-1', reason: 'checkmate' });
    const r = start();
    ['g1f3', 'g8f6', 'f3g1', 'f6g8', 'g1f3', 'g8f6', 'f3g1', 'f6g8'].forEach((m, i) => r.move(i % 2 ? 'b' : 'w', m, i));
    expect(r.end?.reason).toBe('repetition');
    const d = start();
    expect(d.offerDraw('w')).toBeNull();
    d.move('w', 'e2e4', 1); d.move('b', 'e7e5', 2);
    expect(d.offerDraw('w')).toBe('offered');
    expect(d.offerDraw('w')).toBe('offered');
    expect(d.offerDraw('b')).toBe('agreed');
    const a = start();
    a.resign('w');
    expect(a.end).toEqual({ result: null, reason: 'aborted' });
  });
  it('takes back to the asking side to move', () => {
    const g = start();
    g.move('w', 'e2e4', 1); g.move('b', 'e7e5', 2);
    g.takeback('w', 3);
    expect(g.takeback('b', 4)).toBe('done');
    expect(g.moves.length).toBe(0);
    expect(g.turn).toBe('w');
  });
  it('knows when a flag is only a draw', () => {
    expect(canMate('8/8/8/4k3/8/8/4K3/8 w - - 0 1', 'w')).toBe(false);
    expect(canMate('8/8/8/4k3/8/8/4K1P1/8 w - - 0 1', 'w')).toBe(true);
    expect(canMate('8/8/8/4k3/8/8/4K1N1/8 w - - 0 1', 'w')).toBe(false);
  });
});

describe('bots', () => {
  const fake = (scores: [string, number][]): Analyser => ({
    analyse: async ({ fen }) => ({ fen, depth: 5, lines: scores.map(([m, v], i) => ({ rank: i + 1, depth: 5, score: { t: 'cp', v }, moves: [m] })) }),
    setOptions: async () => undefined,
  });
  it('full strength plays the top move and weak levels vary but stay legal', async () => {
    const fen = new Chess().fen();
    const e = fake([['e2e4', 40], ['d2d4', 35], ['a2a3', 0], ['g2g4', -120]]);
    const max = BOT_LEVELS.at(-1)!;
    expect((await chooseMove(e, fen, { level: max, personality: 'balanced' })).uci).toBe('e2e4');
    const seen = new Set<string>();
    for (let i = 0; i < 60; i++) seen.add((await chooseMove(e, fen, { level: BOT_LEVELS[0], personality: 'balanced' })).uci);
    expect(seen.size).toBeGreaterThan(1);
    for (const u of seen) expect(['e2e4', 'd2d4', 'a2a3', 'g2g4']).toContain(u);
  });
  it('interpolates custom targets', () => {
    expect(levelForElo(1200).limits.depth).toBe(4);
    expect(levelForElo(400).temperature).toBe(BOT_LEVELS[0].temperature);
    expect(levelForElo(3500).multipv).toBe(1);
  });
});

describe('scores', () => {
  it('formats consistently for both perspectives', () => {
    expect(formatScore({ t: 'cp', v: 243 })).toBe('+2.4');
    expect(formatScore({ t: 'cp', v: 243 }, 'b')).toBe('-2.4');
    expect(formatScore({ t: 'cp', v: -3 })).toBe('0.0');
    expect(formatScore({ t: 'mate', v: 3, w: 'b' })).toBe('-M3');
    expect(formatScore({ t: 'mate', v: 3, w: 'b' }, 'b')).toBe('M3');
    expect(winPercent({ t: 'cp', v: 0 }, 'w')).toBe(50);
  });
});
