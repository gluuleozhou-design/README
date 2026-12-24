import { describe, expect, it } from 'vitest';
import type { MoveFact, ReviewedGame } from '../src/insights.ts';
import { buildProfile } from '../src/insights.ts';

const fact = (ply: number, p: Partial<MoveFact> = {}): MoveFact => ({
  ply, san: 'Nf3', cls: 'good', loss: 1, cpl: 10, acc: 92, phase: ply < 20 ? 'opening' : 'middlegame', piece: 'n', win: 52,
  missed: [], allowed: [], found: [], clock: null, book: false, ...p,
});
const game = (n: number, extra: MoveFact[] = [], g: Partial<ReviewedGame> = {}): ReviewedGame => ({
  gameId: `g${n}`, date: `2026-01-${String(n).padStart(2, '0')}`, color: 'w', base: null, opening: null, score: 0.5, accuracy: 85,
  facts: [...Array.from({ length: 30 }, (_, i) => fact(i * 2)), ...extra], ...g,
});
const missedFork = (ply = 60) => fact(ply, { cls: 'missedTactic', acc: 30, loss: 20, missed: ['fork'] });

describe('learning profile', () => {
  it('claims nothing from too few games', () => {
    const p = buildProfile([game(1, [missedFork()]), game(2, [missedFork()])], { duePractice: 2 });
    expect(p.weaknesses).toEqual([]);
    expect(p.plan).toEqual([]);
  });

  it('names a tactic that is missed again and again, with the moves as evidence', () => {
    const p = buildProfile([1, 2, 3, 4].map((n) => game(n, [missedFork()])), { duePractice: 0 });
    const w = p.weaknesses.find((x) => x.id === 'miss:fork')!;
    expect(w.detail).toContain('available 4 times and you missed it 4 times');
    expect(w.evidence.map((e) => e.gameId)).toEqual(['g4', 'g3', 'g2', 'g1']);
    expect(p.plan.find((t) => t.kind === 'puzzles')).toMatchObject({ theme: 'fork', target: 5 });
  });

  it('does not call a usually found tactic a weakness', () => {
    const found = [60, 62, 64, 66].map((ply) => fact(ply, { cls: 'best', acc: 100, found: ['fork'] }));
    const p = buildProfile([1, 2, 3].map((n) => game(n, [...found, missedFork(68)])), { duePractice: 0 });
    expect(p.weaknesses.find((x) => x.id === 'miss:fork')).toBeUndefined();
    expect(p.strengths.find((x) => x.id === 'fork')?.detail).toBe('You played 12 of the 15 chances you had.');
  });

  it('sees improvement between older and newer games', () => {
    const p = buildProfile([1, 2, 3, 4, 5, 6, 7, 8].map((n) => game(n, n <= 4 ? [missedFork()] : [])), { duePractice: 0 });
    expect(p.weaknesses.find((x) => x.id === 'miss:fork')?.trend).toBe('improving');
    expect(p.metrics.find((m) => m.key === 'missedPerGame')).toMatchObject({ value: 0, previous: 1 });
  });

  it('separates time trouble from normal play', () => {
    const rushed = Array.from({ length: 6 }, (_, i) => fact(60 + i * 2, { clock: 5000, ...(i % 2 ? { cls: 'blunder', acc: 5 } : {}) }));
    const p = buildProfile([1, 2, 3].map((n) => game(n, rushed, { base: 180 })), { duePractice: 0 });
    expect(p.weaknesses.map((w) => w.id)).toContain('time');
  });
});
