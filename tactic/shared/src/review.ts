import { Chess } from 'chess.js';
import { capturedBy, exchangeValue, hanging, materialDiff, parseFen, parseUci, play, VALUE } from './board.ts';
import { formatScore, gameAccuracy, moveAccuracy, toCp, topScore, winPercent } from './evaluation.ts';
import { explainMove } from './explain.ts';
import type { Explanation } from './explain.ts';
import { phaseOf } from './positional.ts';
import type { Phase } from './positional.ts';
import { lineToSan, numberedLine, START_FEN, uciToMove } from './san.ts';
import { findMotifs, lineGain, walk } from './tactics.ts';
import type { Motif, Theme } from './tactics.ts';
import type { Color, PositionEval, Score } from './types.ts';
import { other } from './types.ts';

export const CLASSES = ['brilliant', 'great', 'best', 'excellent', 'good', 'inaccuracy', 'mistake', 'missedTactic', 'missedWin', 'blunder'] as const;
export type MoveClass = (typeof CLASSES)[number];
export const CLASS_LABEL: Record<MoveClass, string> = {
  brilliant: 'Brilliant', great: 'Great', best: 'Best', excellent: 'Excellent', good: 'Good', inaccuracy: 'Inaccuracy',
  mistake: 'Mistake', missedTactic: 'Missed tactic', missedWin: 'Missed win', blunder: 'Blunder',
};
export const isError = (c: MoveClass) => c === 'inaccuracy' || c === 'mistake' || c === 'blunder' || c === 'missedWin' || c === 'missedTactic';
export const isSerious = (c: MoveClass) => isError(c) && c !== 'inaccuracy';

export interface GameMove { uci: string; san: string; fenBefore: string; fenAfter: string; color: Color; clock?: number }

export interface ReviewedMove {
  ply: number; // 0-based
  color: Color;
  san: string;
  uci: string;
  fenBefore: string;
  fenAfter: string;
  cls: MoveClass;
  book: boolean;
  forced: boolean;
  scoreBefore: Score;
  scoreAfter: Score;
  loss: number; // win-percentage points given up
  cpl: number; // centipawns given up, capped
  accuracy: number;
  best: { uci: string; san: string; line: string[]; sans: string[] } | null;
  reply: { line: string[]; sans: string[] };
  candidates: { uci: string; san: string; score: Score; sans: string[] }[];
  missed: Theme[];
  allowed: Theme[];
  played: Theme[];
  phase: Phase;
  clock?: number;
  depth: number;
  explanation: Explanation;
}

export interface GameReview {
  startFen: string;
  moves: (ReviewedMove | null)[];
  /** White's win percentage per position; null while not analysed yet. */
  wins: (number | null)[];
  scores: (Score | null)[];
  accuracy: { w: number | null; b: number | null };
  acpl: { w: number | null; b: number | null };
  counts: { w: Record<MoveClass, number>; b: Record<MoveClass, number> };
}

/** Expands a list of moves (SAN or UCI) into full positions. Throws on an illegal move. */
export function expandGame(moves: string[], startFen = START_FEN, clocks?: (number | null)[]): GameMove[] {
  const c = new Chess(startFen);
  return moves.map((m, i) => {
    const fenBefore = c.fen();
    const mv = /^[a-h][1-8][a-h][1-8][qrbn]?$/.test(m) ? c.move(uciToMove(m)) : c.move(m);
    return { uci: mv.from + mv.to + (mv.promotion ?? ''), san: mv.san, fenBefore, fenAfter: c.fen(), color: mv.color, clock: clocks?.[i] ?? undefined };
  });
}

/** How much material the move leaves en prise beyond what it takes. */
function offered(fen: string, uci: string): number {
  const b = parseFen(fen);
  const m = parseUci(uci);
  const won = capturedBy(b, m);
  const after = play(b, m);
  const worst = hanging(after, b.turn).filter((h) => after.sq[h.sq]!.t !== 'p')[0]?.loss ?? 0;
  return worst - (won ? VALUE[won.t] : 0) - (m.promo ? VALUE[m.promo] - 1 : 0);
}

/** A real sacrifice: the moved piece can be taken at a loss, or the expected line actually gives material up. */
function sacrificed(move: GameMove, before: PositionEval, after: PositionEval, isBest: boolean): boolean {
  if (exchangeValue(parseFen(move.fenBefore), parseUci(move.uci)) <= -2) return true;
  if (offered(move.fenBefore, move.uci) < 2) return false;
  const pv = isBest ? before.lines[0].moves : [move.uci, ...(after.lines[0]?.moves ?? [])];
  const { boards } = walk(move.fenBefore, pv, 4);
  const start = materialDiff(boards[0], move.color);
  return [2, 4].some((i) => boards[i] && materialDiff(boards[i], move.color) - start <= -2);
}

const mateFor = (s: Score, c: Color) => (s.t === 'mate' && s.w === c && s.v > 0 ? s.v : null);

export interface ClassifyInput {
  move: GameMove;
  previous?: GameMove;
  /** Evaluation before the opponent's last move, i.e. two positions back in time from `after`. */
  evalPrevious?: PositionEval | null;
  before: PositionEval;
  after: PositionEval;
}

export function classify({ move, previous, evalPrevious, before, after }: ClassifyInput): { cls: MoveClass; loss: number; cpl: number; forced: boolean } {
  const me = move.color;
  const bestScore = topScore(before);
  const bestUci = before.lines[0]?.moves[0];
  const isBest = bestUci === move.uci;
  const winBefore = winPercent(bestScore, me);
  // A move from the same search is judged by that search; otherwise by the next position's own search.
  const winAfter = winPercent(topScore(after), me);
  const loss = isBest ? 0 : Math.max(0, winBefore - winAfter);
  const cpl = isBest ? 0 : Math.max(0, toCp(bestScore, me) - toCp(topScore(after), me));
  const legal = new Chess(move.fenBefore).moves().length;
  const forced = legal === 1;
  const done = (cls: MoveClass) => ({ cls, loss, cpl, forced });

  if (after.terminal === 'checkmate') return done('best');
  if (forced) return done('best');

  if (loss < 2) {
    const second = before.lines[1];
    const secondWin = second ? winPercent(second.score, me) : null;
    if (sacrificed(move, before, after, isBest) && winAfter >= 50 && legal > 2 && secondWin != null && secondWin < 95 && before.depth >= 10) return done('brilliant');
    if (isBest) {
      const b = parseFen(move.fenBefore);
      const m = parseUci(move.uci);
      const recapture = previous && parseUci(previous.uci).to === m.to;
      const obvious = (capturedBy(b, m) && exchangeValue(b, m) >= 1) || hanging(b, me).some((h) => h.sq === m.from);
      if (secondWin != null && winBefore - secondWin >= 12 && winAfter >= 25 && legal > 2 && !recapture && !obvious) return done('great');
      return done('best');
    }
    return done('excellent');
  }
  if (loss < 5) return done('good');

  // Did the player break something, or fail to use a gift? If the position is still no worse than it was
  // before the opponent's last move, the opponent erred first and the chance was missed.
  const winPrev = evalPrevious ? winPercent(topScore(evalPrevious), me) : null;
  const onlyGaveBack = winPrev != null && winAfter >= winPrev - 5;
  if (winAfter >= 35) {
    if (winBefore >= 80 && loss >= 15 && (winAfter < 70 || (mateFor(bestScore, me) != null && winAfter < 80))) return done('missedWin');
    if (loss >= 8 && onlyGaveBack && !(isBest)) {
      const pv = before.lines[0]?.moves ?? [];
      const gain = lineGain(walk(move.fenBefore, pv), me);
      const played = lineGain(walk(move.fenBefore, [move.uci, ...(after.lines[0]?.moves ?? [])]), me);
      if (mateFor(bestScore, me) != null || gain - played >= 1.5) return done('missedTactic');
    }
  }
  if (loss < 10) return done('inaccuracy');
  return done(loss < 20 ? 'mistake' : 'blunder');
}

export interface ReviewOptions {
  startFen?: string;
  viewer: Color | null;
  isBook?: (fenAfter: string) => boolean;
}

export function reviewMove(moves: GameMove[], evals: (PositionEval | null)[], i: number, opts: ReviewOptions, inBook: boolean): ReviewedMove | null {
  const before = evals[i];
  const after = evals[i + 1];
  if (!before || !after) return null;
  const move = moves[i];
  const previous = moves[i - 1];
  const me = move.color;
  const { cls, loss, cpl, forced } = classify({ move, previous, evalPrevious: evals[i - 1], before, after });
  const bestLine = before.lines[0];
  const bestScore = topScore(before);
  const afterScore = topScore(after);
  const replyPv = after.lines[0]?.moves ?? [];
  const prevInfo = previous
    ? { uci: previous.uci, captured: !!capturedBy(parseFen(previous.fenBefore), parseUci(previous.uci)) }
    : undefined;
  const isBest = bestLine?.moves[0] === move.uci;
  const bestMateIn = mateFor(bestScore, me);
  const bestMotifs = bestLine ? findMotifs({ fen: move.fenBefore, pv: bestLine.moves, previous: prevInfo, mateIn: bestMateIn }) : [];
  const playedPv = isBest ? bestLine!.moves : [move.uci, ...replyPv];
  const playedMotifs: Motif[] = isBest ? bestMotifs : findMotifs({ fen: move.fenBefore, pv: playedPv, previous: prevInfo, mateIn: after.terminal === 'checkmate' ? 1 : null });
  const replyMateIn = mateFor(afterScore, other(me));
  const replyMotifs = findMotifs({ fen: move.fenAfter, pv: replyPv, previous: { uci: move.uci, captured: !!capturedBy(parseFen(move.fenBefore), parseUci(move.uci)) }, mateIn: replyMateIn });
  const candidates = before.lines.map((l) => ({ uci: l.moves[0], san: lineToSan(move.fenBefore, l.moves, 1)[0], score: l.score, sans: lineToSan(move.fenBefore, l.moves, 6) })).filter((c) => c.san);
  const serious = isError(cls);
  const explanation = explainMove({
    fenBefore: move.fenBefore, fenAfter: move.fenAfter, uci: move.uci, san: move.san, viewer: opts.viewer, cls, loss, winAfter: winPercent(afterScore, me),
    scoreBeforeText: formatScore(bestScore), scoreAfterText: formatScore(afterScore),
    bestUci: bestLine?.moves[0] ?? null, bestPv: bestLine?.moves ?? [], bestMotifs, bestMateIn,
    replyPv, replyMotifs, replyMateIn, playedMotifs, playedPv, previousTo: previous && prevInfo!.captured ? parseUci(previous.uci).to : undefined,
    alternatives: candidates.map((c) => ({ san: c.san, scoreText: formatScore(c.score), line: numberedLine(move.fenBefore, c.sans.slice(0, 4)) })),
    isBook: inBook,
  });
  const uniq = (ms: Motif[]) => [...new Set(ms.map((x) => x.theme))];
  return {
    ply: i, color: me, san: move.san, uci: move.uci, fenBefore: move.fenBefore, fenAfter: move.fenAfter,
    cls, book: inBook, forced, scoreBefore: bestScore, scoreAfter: afterScore, loss: Math.round(loss * 10) / 10, cpl: Math.round(cpl),
    accuracy: Math.round(moveAccuracy(winPercent(bestScore, me), isBest ? winPercent(bestScore, me) : winPercent(afterScore, me))),
    best: bestLine ? { uci: bestLine.moves[0], san: candidates[0]?.san ?? '', line: bestLine.moves.slice(0, 10), sans: lineToSan(move.fenBefore, bestLine.moves, 10) } : null,
    reply: { line: replyPv.slice(0, 8), sans: lineToSan(move.fenAfter, replyPv, 8) },
    candidates,
    missed: serious ? uniq(bestMotifs) : [],
    allowed: serious ? uniq(replyMotifs) : [],
    played: uniq(playedMotifs),
    phase: phaseOf(parseFen(move.fenBefore), i),
    clock: move.clock,
    depth: Math.min(before.depth, after.depth),
    explanation,
  };
}

const emptyCounts = () => Object.fromEntries(CLASSES.map((c) => [c, 0])) as Record<MoveClass, number>;

/** Builds the review from whatever evaluations exist so far, so it can be shown while analysis continues. */
export function buildReview(moves: GameMove[], evals: (PositionEval | null)[], opts: ReviewOptions, prior?: GameReview, dirty?: Set<number>): GameReview {
  const out: (ReviewedMove | null)[] = [];
  let bookOpen = true;
  for (let i = 0; i < moves.length; i++) {
    bookOpen = bookOpen && !!opts.isBook?.(moves[i].fenAfter);
    // Move i depends on positions i-1, i and i+1.
    const fresh = !dirty || !prior?.moves[i] || dirty.has(i - 1) || dirty.has(i) || dirty.has(i + 1);
    out.push(fresh ? reviewMove(moves, evals, i, opts, bookOpen) : prior!.moves[i]);
  }
  const wins = evals.map((e) => (e ? winPercent(topScore(e), 'w') : null));
  const complete = wins.every((w) => w != null);
  const start = moves[0]?.color ?? 'w';
  const acpl = (c: Color) => {
    const ms = out.filter((m): m is ReviewedMove => !!m && m.color === c);
    return ms.length ? Math.round(ms.reduce((s, m) => s + m.cpl, 0) / ms.length) : null;
  };
  const counts = { w: emptyCounts(), b: emptyCounts() };
  for (const m of out) if (m) counts[m.color][m.cls]++;
  return {
    startFen: opts.startFen ?? moves[0]?.fenBefore ?? START_FEN,
    moves: out, wins, scores: evals.map((e) => (e ? topScore(e) : null)),
    accuracy: complete ? { w: gameAccuracy(wins as number[], 'w', start), b: gameAccuracy(wins as number[], 'b', start) } : { w: null, b: null },
    acpl: { w: acpl('w'), b: acpl('b') },
    counts,
  };
}

/** Positions worth a deeper second look: swings, sharp choices and possible brilliancies. */
export function criticalPositions(moves: GameMove[], evals: (PositionEval | null)[]): number[] {
  const score = new Map<number, number>();
  const bump = (i: number, v: number) => i >= 0 && i < evals.length && !evals[i]?.terminal && score.set(i, Math.max(score.get(i) ?? 0, v));
  for (let i = 0; i < moves.length; i++) {
    const a = evals[i];
    const z = evals[i + 1];
    if (!a || !z) continue;
    const c = moves[i].color;
    const swing = a.lines[0]?.moves[0] === moves[i].uci ? 0 : winPercent(topScore(a), c) - winPercent(topScore(z), c);
    if (swing >= 4) {
      bump(i, swing);
      bump(i + 1, swing);
    }
    if (a.lines[1] && a.lines[0].moves[0] === moves[i].uci) {
      const gap = winPercent(a.lines[0].score, c) - winPercent(a.lines[1].score, c);
      if (gap >= 9) bump(i, gap / 2);
    }
    if (offered(moves[i].fenBefore, moves[i].uci) >= 2 && swing < 6) {
      bump(i, 10);
      bump(i + 1, 10);
    }
  }
  return [...score.entries()].sort((x, y) => y[1] - x[1]).map(([i]) => i);
}
