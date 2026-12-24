import type { Color, PieceType } from './types.ts';
import { other } from './types.ts';

/**
 * A small mailbox board used for static tactical analysis. Move legality is
 * chess.js's job; this exists because exchange evaluation, x-rays and pins need
 * cheap "what if" boards that chess.js does not expose.
 */
export interface Pc { t: PieceType; c: Color }
export type Cell = Pc | null;

export interface Board {
  sq: Cell[]; // a1 = 0 … h8 = 63
  turn: Color;
  ep: number; // -1 when absent
}

export const VALUE: Record<PieceType, number> = { p: 1, n: 3, b: 3, r: 5, q: 9, k: 100 };
export const NAME: Record<PieceType, string> = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' };

export const sqName = (i: number) => 'abcdefgh'[i & 7] + ((i >> 3) + 1);
export const sqIndex = (s: string) => s.charCodeAt(0) - 97 + (Number(s[1]) - 1) * 8;
export const fileOf = (i: number) => i & 7;
export const rankOf = (i: number) => i >> 3;
/** Rank counted from the given side's own back rank (0–7). */
export const relRank = (i: number, c: Color) => (c === 'w' ? i >> 3 : 7 - (i >> 3));

export function parseFen(fen: string): Board {
  const [placement, turn, , ep] = fen.split(' ');
  const sq: Cell[] = new Array(64).fill(null);
  placement.split('/').forEach((row, r) => {
    let f = 0;
    for (const ch of row) {
      if (ch >= '1' && ch <= '8') f += Number(ch);
      else sq[(7 - r) * 8 + f++] = { t: ch.toLowerCase() as PieceType, c: ch < 'a' ? 'w' : 'b' };
    }
  });
  return { sq, turn: turn as Color, ep: ep && ep !== '-' ? sqIndex(ep) : -1 };
}

export interface Mv { from: number; to: number; promo?: PieceType }
export const parseUci = (u: string): Mv => ({ from: sqIndex(u), to: sqIndex(u.slice(2)), promo: u[4] as PieceType | undefined });

/** Plays a move without checking legality. Handles castling, en passant and promotion. */
export function play(b: Board, m: Mv): Board {
  const sq = b.sq.slice();
  const p = sq[m.from];
  let ep = -1;
  sq[m.from] = null;
  if (p?.t === 'p') {
    if (m.to === b.ep && fileOf(m.from) !== fileOf(m.to) && !sq[m.to]) sq[m.to + (p.c === 'w' ? -8 : 8)] = null;
    if (Math.abs(m.to - m.from) === 16) ep = (m.to + m.from) / 2;
  }
  if (p?.t === 'k' && Math.abs(fileOf(m.to) - fileOf(m.from)) === 2) {
    const right = m.to > m.from;
    const rf = right ? m.to + 1 : m.to - 2;
    sq[right ? m.to - 1 : m.to + 1] = sq[rf];
    sq[rf] = null;
  }
  sq[m.to] = p && m.promo ? { t: m.promo, c: p.c } : p;
  return { sq, turn: other(b.turn), ep };
}

export function capturedBy(b: Board, m: Mv): Pc | null {
  const direct = b.sq[m.to];
  const p = b.sq[m.from];
  if (direct && p && direct.c !== p.c) return direct;
  if (p?.t === 'p' && m.to === b.ep && fileOf(m.from) !== fileOf(m.to)) return { t: 'p', c: other(p.c) };
  return null;
}

const DIAG = [[1, 1], [1, -1], [-1, 1], [-1, -1]] as const;
const ORTH = [[1, 0], [-1, 0], [0, 1], [0, -1]] as const;
const KNIGHT = [[1, 2], [2, 1], [-1, 2], [-2, 1], [1, -2], [2, -1], [-1, -2], [-2, -1]] as const;
const KING = [...DIAG, ...ORTH];
export type Dir = readonly [number, number];
export const sliderDirs = (t: PieceType): readonly Dir[] => (t === 'b' ? DIAG : t === 'r' ? ORTH : t === 'q' ? KING : []);

export const step = (i: number, d: Dir): number => {
  const f = (i & 7) + d[0];
  const r = (i >> 3) + d[1];
  return f < 0 || f > 7 || r < 0 || r > 7 ? -1 : r * 8 + f;
};

/** Every square the piece on `from` attacks or defends. */
export function attacksFrom(b: Board, from: number): number[] {
  const p = b.sq[from];
  if (!p) return [];
  const out: number[] = [];
  if (p.t === 'p') {
    const dr = p.c === 'w' ? 1 : -1;
    for (const df of [-1, 1]) {
      const s = step(from, [df, dr]);
      if (s >= 0) out.push(s);
    }
    return out;
  }
  if (p.t === 'n' || p.t === 'k') {
    for (const d of p.t === 'n' ? KNIGHT : KING) {
      const s = step(from, d);
      if (s >= 0) out.push(s);
    }
    return out;
  }
  for (const d of sliderDirs(p.t)) {
    for (let s = step(from, d); s >= 0; s = step(s, d)) {
      out.push(s);
      if (b.sq[s]) break;
    }
  }
  return out;
}

export function attackers(b: Board, target: number, by: Color): number[] {
  const out: number[] = [];
  const pr = by === 'w' ? -1 : 1;
  for (const df of [-1, 1]) {
    const s = step(target, [df, pr]);
    if (s >= 0 && b.sq[s]?.t === 'p' && b.sq[s]!.c === by) out.push(s);
  }
  for (const d of KNIGHT) {
    const s = step(target, d);
    if (s >= 0 && b.sq[s]?.t === 'n' && b.sq[s]!.c === by) out.push(s);
  }
  for (const d of KING) {
    const diag = d[0] !== 0 && d[1] !== 0;
    let first = true;
    for (let s = step(target, d); s >= 0; s = step(s, d), first = false) {
      const p = b.sq[s];
      if (!p) continue;
      if (p.c === by && (p.t === 'q' || p.t === (diag ? 'b' : 'r') || (first && p.t === 'k'))) out.push(s);
      break;
    }
  }
  return out;
}

export function kingSquare(b: Board, c: Color): number {
  return b.sq.findIndex((p) => p?.t === 'k' && p.c === c);
}

export function inCheck(b: Board, c: Color): boolean {
  const k = kingSquare(b, c);
  return k >= 0 && attackers(b, k, other(c)).length > 0;
}

/** Attackers of `target` that could actually capture there without exposing their own king. */
export function legalAttackers(b: Board, target: number, by: Color): number[] {
  return attackers(b, target, by).filter((from) => !inCheck(play(b, { from, to: target }), by));
}

const cheapest = (b: Board, squares: number[]) =>
  squares.reduce((best, s) => (best < 0 || VALUE[b.sq[s]!.t] < VALUE[b.sq[best]!.t] ? s : best), -1);

/** Material `by` wins by starting captures on `target`, assuming best play by both sides (never negative). */
export function captureGain(b: Board, target: number, by: Color): number {
  const victim = b.sq[target];
  if (!victim || victim.c === by) return 0;
  const from = cheapest(b, legalAttackers(b, target, by));
  if (from < 0) return 0;
  return Math.max(0, VALUE[victim.t] - captureGain(play(b, { from, to: target }), target, other(by)));
}

/** Static exchange value of one specific move for the side making it (can be negative). */
export function exchangeValue(b: Board, m: Mv): number {
  const p = b.sq[m.from];
  if (!p) return 0;
  const won = capturedBy(b, m);
  const promo = m.promo ? VALUE[m.promo] - 1 : 0;
  return (won ? VALUE[won.t] : 0) + promo - captureGain(play(b, m), m.to, other(p.c));
}

/** Pieces of `side` the opponent can currently win by capturing, most valuable loss first. */
export function hanging(b: Board, side: Color): { sq: number; loss: number }[] {
  const out: { sq: number; loss: number }[] = [];
  for (let i = 0; i < 64; i++) {
    const p = b.sq[i];
    if (!p || p.c !== side || p.t === 'k') continue;
    const loss = captureGain(b, i, other(side));
    if (loss > 0) out.push({ sq: i, loss });
  }
  return out.sort((x, y) => y.loss - x.loss);
}

export function material(b: Board, c: Color): number {
  return b.sq.reduce((s, p) => s + (p && p.c === c && p.t !== 'k' ? VALUE[p.t] : 0), 0);
}
export const materialDiff = (b: Board, c: Color) => material(b, c) - material(b, other(c));

export interface Ray { slider: number; front: number; back: number }
/** Lines where a slider of `by` hits an enemy piece with a second enemy piece directly behind it. */
export function xrays(b: Board, by: Color): Ray[] {
  const out: Ray[] = [];
  for (let i = 0; i < 64; i++) {
    const p = b.sq[i];
    if (!p || p.c !== by) continue;
    for (const d of sliderDirs(p.t)) {
      let front = -1;
      for (let s = step(i, d); s >= 0; s = step(s, d)) {
        const q = b.sq[s];
        if (!q) continue;
        if (q.c === by) break;
        if (front < 0) front = s;
        else {
          out.push({ slider: i, front, back: s });
          break;
        }
      }
    }
  }
  return out;
}
export const pinsBy = (b: Board, by: Color) =>
  xrays(b, by).filter((r) => {
    const f = b.sq[r.front]!.t;
    const k = b.sq[r.back]!.t;
    return f !== 'k' && (k === 'k' ? f !== 'p' : f !== 'p' && VALUE[k] > VALUE[f] && VALUE[k] > VALUE[b.sq[r.slider]!.t]);
  });
