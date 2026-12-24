import { attackers, attacksFrom, fileOf, kingSquare, material, parseFen, relRank, sqName, step } from './board.ts';
import type { Board } from './board.ts';
import type { Color } from './types.ts';
import { other } from './types.ts';

export interface SideReport {
  material: number;
  mobility: number;
  center: number;
  development: number; // minor pieces off their home squares (0–4)
  kingShield: number; // pawns in front of the king (0–3)
  kingPressure: number; // enemy attacks on squares around the king
  openFilesAtKing: number;
  isolated: number[];
  doubled: number[];
  passed: number[];
  rooksOnOpenFiles: number[];
  outposts: number[];
  bishopPair: boolean;
  castled: boolean;
}
export interface PositionReport { w: SideReport; b: SideReport; phase: Phase }
export type Phase = 'opening' | 'middlegame' | 'endgame';

const pawnFiles = (b: Board, c: Color) => {
  const files: number[][] = Array.from({ length: 8 }, () => []);
  b.sq.forEach((p, i) => p?.t === 'p' && p.c === c && files[fileOf(i)].push(i));
  return files;
};

export function phaseOf(b: Board, ply: number): Phase {
  const heavy = b.sq.filter((p) => p && p.t !== 'p' && p.t !== 'k').length;
  const queens = b.sq.filter((p) => p?.t === 'q').length;
  if (heavy <= 6 || (queens === 0 && heavy <= 7)) return 'endgame';
  let home = 0;
  for (const c of ['w', 'b'] as Color[]) home += 4 - developed(b, c);
  return ply < 24 && home >= 2 && heavy >= 12 ? 'opening' : ply < 12 ? 'opening' : 'middlegame';
}

const HOME: Record<Color, [number, string][]> = {
  w: [[1, 'n'], [6, 'n'], [2, 'b'], [5, 'b']],
  b: [[57, 'n'], [62, 'n'], [58, 'b'], [61, 'b']],
};
const developed = (b: Board, c: Color) => HOME[c].filter(([s, t]) => !(b.sq[s]?.t === t && b.sq[s]?.c === c)).length;

function side(b: Board, c: Color): SideReport {
  const foe = other(c);
  const mine = pawnFiles(b, c);
  const theirs = pawnFiles(b, foe);
  const k = kingSquare(b, c);
  const up = c === 'w' ? 1 : -1;
  const isolated: number[] = [];
  const doubled: number[] = [];
  const passed: number[] = [];
  mine.forEach((sqs, f) => {
    if (sqs.length > 1) doubled.push(...sqs);
    for (const s of sqs) {
      if (!(mine[f - 1]?.length || mine[f + 1]?.length)) isolated.push(s);
      const blocked = [f - 1, f, f + 1].some((g) => theirs[g]?.some((t) => relRank(t, c) > relRank(s, c)));
      if (!blocked) passed.push(s);
    }
  });
  let shield = 0;
  let openAtKing = 0;
  let pressure = 0;
  if (k >= 0) {
    for (const df of [-1, 0, 1]) {
      const f = fileOf(k) + df;
      if (f < 0 || f > 7) continue;
      const near = [1, 2].some((n) => {
        const s = k + df + up * 8 * n;
        return s >= 0 && s < 64 && b.sq[s]?.t === 'p' && b.sq[s]!.c === c;
      });
      if (near) shield++;
      if (!mine[f].length) openAtKing++;
      for (const dr of [-1, 0, 1]) {
        const s = step(k, [df, dr]);
        if (s >= 0) pressure += attackers(b, s, foe).filter((x) => b.sq[x]!.t !== 'p' && b.sq[x]!.t !== 'k').length;
      }
    }
  }
  let mobility = 0;
  let center = 0;
  const outposts: number[] = [];
  const rooks: number[] = [];
  let bishops = 0;
  b.sq.forEach((p, i) => {
    if (!p || p.c !== c) return;
    if (p.t === 'b') bishops++;
    if ('nbrq'.includes(p.t)) mobility += attacksFrom(b, i).filter((s) => b.sq[s]?.c !== c).length;
    if (p.t === 'r' && !mine[fileOf(i)].length && !theirs[fileOf(i)].length) rooks.push(i);
    if (p.t === 'n' && relRank(i, c) >= 3 && relRank(i, c) <= 5) {
      const guarded = attackers(b, i, c).some((s) => b.sq[s]!.t === 'p');
      const chased = [fileOf(i) - 1, fileOf(i) + 1].some((g) => theirs[g]?.some((t) => relRank(t, c) > relRank(i, c)));
      if (guarded && !chased) outposts.push(i);
    }
  });
  for (const s of [27, 28, 35, 36]) {
    if (b.sq[s]?.c === c && b.sq[s]!.t === 'p') center += 2;
    center += attackers(b, s, c).length;
  }
  const kf = k >= 0 ? fileOf(k) : 4;
  return {
    material: material(b, c), mobility, center, development: developed(b, c), kingShield: shield, kingPressure: pressure,
    openFilesAtKing: openAtKing, isolated, doubled, passed, rooksOnOpenFiles: rooks, outposts, bishopPair: bishops >= 2,
    castled: k >= 0 && relRank(k, c) === 0 && (kf >= 6 || kf <= 2),
  };
}

export function positionReport(fen: string, ply = 40): PositionReport {
  const b = parseFen(fen);
  return { w: side(b, 'w'), b: side(b, 'b'), phase: phaseOf(b, ply) };
}

export interface Change { good: boolean; weight: number; topic: 'king' | 'pawns' | 'center' | 'activity' | 'development' | 'files' | 'outpost' | 'passed'; text: string }

/**
 * Lists what one move changed, from the mover's side. `your`/`their` are the
 * possessives to use, so the same facts can address the player or describe a game.
 */
export function describeChanges(fenBefore: string, fenAfter: string, mover: Color, your: string, their: string): Change[] {
  const a = positionReport(fenBefore);
  const z = positionReport(fenAfter);
  const foe = other(mover);
  const me = [a[mover], z[mover]] as const;
  const op = [a[foe], z[foe]] as const;
  const queens = parseFen(fenAfter).sq.some((p) => p?.t === 'q' && p.c === foe);
  const out: Change[] = [];
  const push = (good: boolean, weight: number, topic: Change['topic'], text: string) => out.push({ good, weight, topic, text });
  const fresh = (now: number[], was: number[]) => now.filter((s) => !was.includes(s));

  if (!me[0].castled && me[1].castled && me[1].kingShield >= 2) push(true, 5, 'king', `brings ${your} king to safety and connects the rooks`);
  if (queens && me[1].kingShield < me[0].kingShield && a.phase !== 'endgame') push(false, 4, 'king', `loosens the pawn cover in front of ${your} king`);
  if (op[1].kingPressure - op[0].kingPressure >= 2) push(true, 3, 'king', `adds pressure on the squares around ${their} king`);
  if (me[1].kingPressure - me[0].kingPressure >= 2 && queens) push(false, 3, 'king', `gives ${their} pieces more access to ${your} king`);
  const iso = fresh(me[1].isolated, me[0].isolated);
  if (me[1].isolated.length > me[0].isolated.length && iso.length) push(false, 2.5, 'pawns', `leaves an isolated pawn on ${sqName(iso[0])}`);
  if (me[1].doubled.length > me[0].doubled.length) push(false, 2, 'pawns', `doubles ${your} pawns on the ${'abcdefgh'[fileOf(fresh(me[1].doubled, me[0].doubled)[0] ?? me[1].doubled[0])]}-file`);
  if (op[1].isolated.length > op[0].isolated.length) push(true, 2, 'pawns', `leaves ${their} pawn on ${sqName(fresh(op[1].isolated, op[0].isolated)[0] ?? op[1].isolated[0])} isolated`);
  if (op[1].doubled.length > op[0].doubled.length) push(true, 2, 'pawns', `damages ${their} pawn structure`);
  const pass = me[1].passed.length - me[0].passed.length;
  if (pass > 0) push(true, 3, 'passed', `creates a passed pawn on ${sqName(fresh(me[1].passed, me[0].passed)[0] ?? me[1].passed[0])}`);
  if (op[1].passed.length > op[0].passed.length) push(false, 3, 'passed', `gives ${their} side a passed pawn on ${sqName(fresh(op[1].passed, op[0].passed)[0] ?? op[1].passed[0])}`);
  const rook = fresh(me[1].rooksOnOpenFiles, me[0].rooksOnOpenFiles);
  if (rook.length) push(true, 2.5, 'files', `puts a rook on the open ${'abcdefgh'[fileOf(rook[0])]}-file`);
  const outpost = fresh(me[1].outposts, me[0].outposts);
  if (outpost.length) push(true, 3, 'outpost', `plants a knight on ${sqName(outpost[0])}, where no pawn can chase it away`);
  if (me[1].development > me[0].development && a.phase === 'opening') push(true, 2, 'development', 'develops a new piece');
  if (me[1].center - me[0].center >= 2) push(true, 2, 'center', 'strengthens control of the central squares');
  if (me[1].center - me[0].center <= -2) push(false, 2, 'center', 'gives up control of the central squares');
  if (me[1].mobility - me[0].mobility >= 4) push(true, 1.5, 'activity', `makes ${your} pieces more active`);
  if (me[1].mobility - me[0].mobility <= -4) push(false, 1.5, 'activity', `leaves ${your} pieces more passive`);
  if (op[1].mobility - op[0].mobility <= -4) push(true, 1.5, 'activity', `restricts ${their} pieces`);
  return out.sort((x, y) => y.weight - x.weight);
}
