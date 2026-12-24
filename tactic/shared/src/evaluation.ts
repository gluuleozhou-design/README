import type { Color, PositionEval, Score } from './types.ts';

/** Win probability model fitted by Lichess on rated games; input is centipawns. */
const cpToWin = (cp: number) => 100 / (1 + Math.exp(-0.00368208 * cp));

/** Expected score in percent (0–100) for `color`. */
export function winPercent(score: Score, color: Color): number {
  const white = score.t === 'mate' ? (score.w === 'w' ? 100 : 0) : cpToWin(Math.max(-1500, Math.min(1500, score.v)));
  return color === 'w' ? white : 100 - white;
}

/** Centipawns for `color`, with mates mapped to a large bounded number. */
export function toCp(score: Score, color: Color, cap = 1000): number {
  const white = score.t === 'mate' ? (score.w === 'w' ? cap : -cap) : Math.max(-cap, Math.min(cap, score.v));
  return color === 'w' ? white : -white;
}

/** Total order for scores from `color`'s point of view (shorter mates are better). */
export function scoreRank(score: Score, color: Color): number {
  if (score.t === 'cp') return color === 'w' ? score.v : -score.v;
  const m = 100000 - score.v;
  return score.w === color ? m : -m;
}

export const topScore = (e: PositionEval): Score => e.lines[0]?.score ?? { t: 'cp', v: 0 };

/** "+2.4", "0.0", "-1.8", "M3", "-M2" — from White's view unless `pov` says otherwise. */
export function formatScore(score: Score, pov: Color = 'w'): string {
  if (score.t === 'mate') {
    if (score.v === 0) return score.w === 'w' ? '1-0' : '0-1';
    return `${score.w === pov ? '' : '-'}M${score.v}`;
  }
  const v = (pov === 'w' ? score.v : -score.v) / 100;
  const s = Math.abs(v).toFixed(Math.abs(v) >= 10 ? 0 : 1);
  if (Number(s) === 0) return '0.0';
  return `${v > 0 ? '+' : '-'}${s}`;
}

export function describeScore(score: Score): string {
  if (score.t === 'mate') {
    const side = score.w === 'w' ? 'White' : 'Black';
    return score.v === 0 ? `${side} has delivered checkmate` : `${side} has a forced mate in ${score.v}`;
  }
  const a = Math.abs(score.v) / 100;
  if (a < 0.35) return 'The position is approximately equal';
  const side = score.v > 0 ? 'White' : 'Black';
  if (a < 1) return `${side} is slightly better`;
  if (a < 1.8) return `${side} has a clear advantage`;
  if (a < 4) return `${side} has a significant advantage`;
  return `${side} is winning`;
}

/** Accuracy of one move from the win-percentage it gave away. */
export function moveAccuracy(winBefore: number, winAfter: number): number {
  if (winAfter >= winBefore) return 100;
  return Math.max(0, Math.min(100, 103.1668100711649 * Math.exp(-0.04354415386753951 * (winBefore - winAfter)) - 3.166924740191411 + 1));
}

const stdev = (xs: number[]) => {
  const m = xs.reduce((a, b) => a + b, 0) / xs.length;
  return Math.sqrt(xs.reduce((a, b) => a + (b - m) ** 2, 0) / xs.length);
};

/**
 * Game accuracy: the average of a volatility-weighted mean and a harmonic mean,
 * so sharp moments count for more and one disaster is not averaged away.
 * `whiteWins` holds White's win percentage for every position, start included.
 */
export function gameAccuracy(whiteWins: number[], color: Color, startColor: Color = 'w'): number | null {
  const n = whiteWins.length - 1;
  if (n < 1) return null;
  const windowSize = Math.max(2, Math.min(8, Math.floor(n / 10)));
  const accs: { acc: number; weight: number }[] = [];
  for (let i = 0; i < n; i++) {
    const mover: Color = (i % 2 === 0) === (startColor === 'w') ? 'w' : 'b';
    if (mover !== color) continue;
    const a = mover === 'w' ? whiteWins[i] : 100 - whiteWins[i];
    const b = mover === 'w' ? whiteWins[i + 1] : 100 - whiteWins[i + 1];
    const from = Math.max(0, Math.min(i + 1 - Math.floor(windowSize / 2), whiteWins.length - windowSize));
    const weight = Math.max(0.5, Math.min(12, stdev(whiteWins.slice(from, from + windowSize))));
    accs.push({ acc: moveAccuracy(a, b), weight });
  }
  if (!accs.length) return null;
  const w = accs.reduce((s, x) => s + x.acc * x.weight, 0) / accs.reduce((s, x) => s + x.weight, 0);
  const h = accs.length / accs.reduce((s, x) => s + 1 / Math.max(1, x.acc), 0);
  return Math.round(((w + h) / 2) * 10) / 10;
}
