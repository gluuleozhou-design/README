import {
  attackers, attacksFrom, captureGain, capturedBy, exchangeValue, fileOf, hanging, inCheck, kingSquare,
  legalAttackers, materialDiff, parseFen, parseUci, pinsBy, play, relRank, sliderDirs, step, VALUE, xrays,
} from './board.ts';
import type { Board, Mv } from './board.ts';
import type { Color, PieceType } from './types.ts';
import { other } from './types.ts';

export const THEMES = {
  fork: 'Fork',
  pin: 'Pin',
  skewer: 'Skewer',
  discoveredAttack: 'Discovered attack',
  doubleCheck: 'Double check',
  doubleAttack: 'Double attack',
  deflection: 'Deflection',
  attraction: 'Attraction',
  removeDefender: 'Removing the defender',
  overload: 'Overloaded defender',
  zwischenzug: 'Zwischenzug',
  sacrifice: 'Sacrifice',
  hangingPiece: 'Hanging piece',
  trappedPiece: 'Trapped piece',
  backRank: 'Back-rank weakness',
  mate: 'Checkmate',
  matingAttack: 'Mating attack',
  promotion: 'Promotion',
  defense: 'Defensive resource',
  endgame: 'Endgame technique',
  combination: 'Advanced combination',
} as const;
export type Theme = keyof typeof THEMES;

export interface Motif {
  theme: Theme;
  /** The piece doing the work, after the key move has been played. */
  by: number;
  targets: { sq: number; t: PieceType }[];
  /** For pins and skewers: the piece behind the front target. */
  behind?: { sq: number; t: PieceType };
  /** Half-move of the line on which the idea appears (0 = the move itself). */
  ply: number;
}

export interface Line {
  boards: Board[]; // boards[0] is the position before the first move
  moves: Mv[];
}

export function walk(fen: string, pv: string[], max = 10): Line {
  const boards = [parseFen(fen)];
  const moves: Mv[] = [];
  for (const u of pv.slice(0, max)) {
    const m = parseUci(u);
    moves.push(m);
    boards.push(play(boards[boards.length - 1], m));
  }
  return { boards, moves };
}

const at = (b: Board, s: number) => ({ sq: s, t: b.sq[s]!.t });

/**
 * Net material `side` gains across a line. If the line stops in the middle of an
 * exchange, the pending recapture is settled with static exchange evaluation.
 */
export function lineGain(line: Line, side: Color): number {
  const last = line.boards[line.boards.length - 1];
  let gain = materialDiff(last, side) - materialDiff(line.boards[0], side);
  const m = line.moves[line.moves.length - 1];
  if (m) {
    const mover = other(last.turn);
    const back = captureGain(last, m.to, last.turn);
    if (capturedBy(line.boards[line.boards.length - 2], m)) gain += mover === side ? -back : back;
  }
  return gain;
}

function forkOf(before: Board, after: Board, m: Mv, ply: number): Motif | null {
  const me = after.sq[m.to];
  if (!me) return null;
  const them = other(me.c);
  // A forking piece that can simply be taken is not forking anything.
  if (captureGain(after, m.to, them) > 0) return null;
  const targets = attacksFrom(after, m.to).filter((s) => {
    const q = after.sq[s];
    if (!q || q.c !== them || q.t === 'p') return false;
    if (q.t === 'k') return true;
    return VALUE[q.t] > VALUE[me.t] || VALUE[q.t] - captureGain(play({ ...after, turn: me.c }, { from: m.to, to: s }), s, them) > 0;
  });
  if (targets.length < 2) return null;
  const already = new Set(attacksFrom(before, m.from));
  if (targets.every((s) => already.has(s))) return null;
  targets.sort((a, b) => VALUE[after.sq[b]!.t] - VALUE[after.sq[a]!.t]);
  return { theme: 'fork', by: m.to, targets: targets.map((s) => at(after, s)), ply };
}

function lineTactics(before: Board, after: Board, side: Color, ply: number): Motif[] {
  const out: Motif[] = [];
  const key = (r: { slider: number; front: number; back: number }) => `${r.front}-${r.back}`;
  const oldPins = new Set(pinsBy(before, side).map(key));
  for (const r of pinsBy(after, side)) {
    if (oldPins.has(key(r)) || captureGain(after, r.slider, other(side)) > 0) continue;
    out.push({ theme: 'pin', by: r.slider, targets: [at(after, r.front)], behind: at(after, r.back), ply });
  }
  const oldRays = new Set(xrays(before, side).map(key));
  for (const r of xrays(after, side)) {
    const f = after.sq[r.front]!.t;
    const k = after.sq[r.back]!.t;
    if (oldRays.has(key(r)) || k === 'p' || k === 'k' || VALUE[f] <= VALUE[k]) continue;
    if (VALUE[f] <= VALUE[after.sq[r.slider]!.t] && f !== 'k') continue;
    if (captureGain(after, r.slider, other(side)) > 0) continue;
    const moved = { ...after, sq: after.sq.slice() };
    moved.sq[r.front] = null;
    if (captureGain(moved, r.back, side) <= 0) continue;
    out.push({ theme: 'skewer', by: r.slider, targets: [at(after, r.front)], behind: at(after, r.back), ply });
  }
  return out;
}

function discovered(before: Board, after: Board, m: Mv, side: Color, ply: number): Motif | null {
  const them = other(side);
  for (let i = 0; i < 64; i++) {
    const p = after.sq[i];
    if (!p || p.c !== side || i === m.to || !sliderDirs(p.t).length || before.sq[i]?.t !== p.t) continue;
    for (const d of sliderDirs(p.t)) {
      let through = false;
      for (let s = step(i, d); s >= 0; s = step(s, d)) {
        if (s === m.from) through = true;
        const q = after.sq[s];
        if (!q) continue;
        if (through && q.c === them && s !== m.to && (q.t === 'k' || (q.t !== 'p' && captureGain(after, s, side) > 0))) {
          return { theme: 'discoveredAttack', by: i, targets: [at(after, s)], ply };
        }
        break;
      }
    }
  }
  return null;
}

export function isBackRankMate(b: Board): boolean {
  const loser = b.turn;
  const k = kingSquare(b, loser);
  if (relRank(k, loser) !== 0) return false;
  const chk = attackers(b, k, other(loser));
  if (chk.length !== 1 || !'rq'.includes(b.sq[chk[0]]!.t) || chk[0] >> 3 !== k >> 3) return false;
  const up = loser === 'w' ? 1 : -1;
  return [-1, 0, 1].some((df) => {
    const s = step(k, [df, up]);
    return s >= 0 && b.sq[s]?.c === loser;
  });
}

/** An enemy piece that is attacked and has nowhere safe to go. */
export function trapped(b: Board, victimSide: Color): number[] {
  const out: number[] = [];
  for (let i = 0; i < 64; i++) {
    const p = b.sq[i];
    if (!p || p.c !== victimSide || VALUE[p.t] < 3 || p.t === 'k') continue;
    if (captureGain(b, i, other(victimSide)) <= 0) continue;
    const base = { ...b, turn: victimSide };
    const escape = attacksFrom(b, i).some((s) => {
      if (b.sq[s]?.c === victimSide) return false;
      const after = play(base, { from: i, to: s });
      return !inCheck(after, victimSide) && exchangeValue(base, { from: i, to: s }) >= 0;
    });
    if (!escape) out.push(i);
  }
  return out;
}

/** Defenders of `target` other than kings. */
const guards = (b: Board, target: number, side: Color) => attackers(b, target, side);

export interface MotifContext {
  fen: string;
  /** Principal variation beginning with the move in question. */
  pv: string[];
  /** The opponent's previous move, used to recognise in-between moves. */
  previous?: { uci: string; captured: boolean };
  mateIn?: number | null;
}

/**
 * Finds the tactical ideas in an engine line. Geometry alone proposes a motif;
 * the continuation has to confirm it (by winning a target, material or the king)
 * before it is reported, so a "fork" that wins nothing is not called a fork.
 */
export function findMotifs(ctx: MotifContext): Motif[] {
  if (!ctx.pv.length) return [];
  const line = walk(ctx.fen, ctx.pv);
  const { boards, moves } = line;
  const [b0, b1] = boards;
  const side = b0.turn;
  const them = other(side);
  const m0 = moves[0];
  const gain = lineGain(line, side);
  const out: Motif[] = [];
  const mating = ctx.mateIn != null && ctx.mateIn > 0;
  const add = (m: Motif | null) => {
    if (m && !out.some((x) => x.theme === m.theme)) out.push(m);
  };
  const capturedLater = (sq: number, from = 2) => moves.some((m, i) => i >= from && i % 2 === 0 && m.to === sq && capturedBy(boards[i], m));

  // Look at our first three moves: many combinations only show their point on move two.
  for (let i = 0; i < Math.min(moves.length, 5); i += 2) {
    const before = boards[i];
    const after = boards[i + 1];
    const m = moves[i];
    const cashes = (sqs: number[]) => sqs.some((s) => capturedLater(s, i + 2)) || (mating && i === 0);
    const f = forkOf(before, after, m, i);
    if (f && (gain >= 1 || mating) && (cashes(f.targets.filter((t) => t.t !== 'k').map((t) => t.sq)) || moves.length <= i + 2)) {
      add(f);
      if (after.sq[m.to]!.t !== 'n') add({ ...f, theme: 'doubleAttack' });
    }
    for (const l of lineTactics(before, after, side, i)) {
      if (l.theme === 'pin' && (gain >= 1 || i === 0)) {
        if (cashes([l.targets[0].sq]) || (i === 0 && l.behind!.t === 'k')) add(l);
      } else if (l.theme === 'skewer' && gain >= 1 && cashes([l.behind!.sq])) add(l);
    }
    const d = discovered(before, after, m, side, i);
    if (d && (gain >= 1 || mating)) {
      if (d.targets[0].t === 'k' || cashes([d.targets[0].sq]) || capturedBy(before, m)) add(d);
    }
    const k = kingSquare(after, them);
    if (attackers(after, k, side).length > 1) add({ theme: 'doubleCheck', by: m.to, targets: [at(after, k)], ply: i });
    if (gain >= 2) {
      const t = trapped(after, them).find((s) => !trapped(before, them).includes(s) && capturedLater(s, i + 2));
      if (t != null) add({ theme: 'trappedPiece', by: m.to, targets: [at(after, t)], ply: i });
    }
  }

  // Ideas that need the reply: moves[1] is the opponent's answer, moves[2] our follow-up.
  const [, m1, m2] = moves;
  if (m1 && m2 && (gain >= 1 || mating)) {
    const b2 = boards[2];
    const cap0 = capturedBy(b0, m0);
    const cap2 = capturedBy(b2, m2);
    const replier = b1.sq[m1.from];
    const tookBack = m1.to === m0.to;
    if (cap2 && m2.to !== m0.to) {
      const defs = guards(b0, m2.to, them);
      if (cap0 && defs.includes(m0.to)) {
        add({ theme: 'removeDefender', by: m0.to, targets: [{ sq: m2.to, t: cap2.t }], ply: 0 });
      } else if (tookBack && replier && defs.includes(m1.from) && !guards(b2, m2.to, them).includes(m1.to)) {
        const soleGuard = defs.length === 1 && cap0;
        add({ theme: soleGuard ? 'overload' : 'deflection', by: m0.to, targets: [{ sq: m2.to, t: cap2.t }], ply: 0 });
      } else if (replier && defs.includes(m1.from) && defs.length === 1 && !guards(b2, m2.to, them).includes(m1.to) && cap2.t !== 'p') {
        add({ theme: 'deflection', by: m0.to, targets: [{ sq: m2.to, t: cap2.t }], ply: 0 });
      }
    }
    if (tookBack && replier && 'kqr'.includes(replier.t) && exchangeValue(b0, m0) < 0) {
      const b3 = boards[3];
      const hit = replier.t === 'k' ? inCheck(b3, them) : attacksFrom(b3, m2.to).includes(m0.to);
      if (hit) add({ theme: 'attraction', by: m0.to, targets: [{ sq: m0.to, t: replier.t }], ply: 0 });
    }
    if (ctx.previous?.captured) {
      const x = parseUci(ctx.previous.uci).to;
      const couldRecapture = legalAttackers(b0, x, side).length > 0;
      if (couldRecapture && m0.to !== x && exchangeValue(b0, m0) >= 0 && capturedLater(x) && (inCheck(b1, them) || cap0)) {
        add({ theme: 'zwischenzug', by: m0.to, targets: b0.sq[x] ? [at(b0, x)] : [], ply: 0 });
      }
    }
  }

  const sac = exchangeValue(b0, m0);
  if (sac <= -2) add({ theme: 'sacrifice', by: m0.to, targets: [], ply: 0 });

  const cap = capturedBy(b0, m0);
  if (cap && cap.t !== 'p' && sac >= VALUE[cap.t]) {
    add({ theme: 'hangingPiece', by: m0.to, targets: [{ sq: m0.to, t: cap.t }], ply: 0 });
  }
  const promo = moves.findIndex((m, i) => i % 2 === 0 && m.promo);
  if (promo >= 0) add({ theme: 'promotion', by: moves[promo].to, targets: [], ply: promo });

  if (mating) {
    const end = boards[boards.length - 1];
    const k = at(end, kingSquare(end, them));
    const complete = moves.length >= ctx.mateIn! * 2 - 1;
    if (complete) {
      const last = boards[ctx.mateIn! * 2 - 1];
      if (last && isBackRankMate(last)) add({ theme: 'backRank', by: moves[ctx.mateIn! * 2 - 2].to, targets: [at(last, kingSquare(last, them))], ply: ctx.mateIn! * 2 - 2 });
    }
    add({ theme: ctx.mateIn === 1 ? 'mate' : 'matingAttack', by: m0.to, targets: [k], ply: 0 });
  }

  const order: Theme[] = [
    'mate', 'backRank', 'matingAttack', 'zwischenzug', 'fork', 'doubleCheck', 'discoveredAttack', 'skewer', 'attraction',
    'deflection', 'overload', 'removeDefender', 'trappedPiece', 'hangingPiece', 'pin', 'doubleAttack', 'promotion', 'sacrifice',
  ];
  return out.sort((a, b) => a.ply - b.ply || order.indexOf(a.theme) - order.indexOf(b.theme));
}

/** Static picture of what each side is currently threatening — used by the analysis board overlay. */
export interface ThreatMap {
  hanging: { sq: number; loss: number; c: Color }[];
  pins: { slider: number; front: number; back: number; by: Color }[];
  overloaded: { sq: number; c: Color; guarding: number[] }[];
  backRank: Color[];
}

export function threatMap(fen: string): ThreatMap {
  const b = parseFen(fen);
  const res: ThreatMap = { hanging: [], pins: [], overloaded: [], backRank: [] };
  for (const c of ['w', 'b'] as Color[]) {
    const foe = other(c);
    for (const h of hanging(b, c)) res.hanging.push({ ...h, c });
    for (const p of pinsBy(b, foe)) res.pins.push({ ...p, by: foe });
    // Overloaded: the only guard of two or more pieces that are both under attack.
    const load = new Map<number, number[]>();
    for (let i = 0; i < 64; i++) {
      const p = b.sq[i];
      if (!p || p.c !== c || p.t === 'k' || !attackers(b, i, foe).length) continue;
      const g = attackers(b, i, c);
      if (g.length === 1 && captureGain(b, i, foe) === 0) load.set(g[0], [...(load.get(g[0]) ?? []), i]);
    }
    for (const [sq, guarding] of load) if (guarding.length > 1) res.overloaded.push({ sq, c, guarding });
    if (backRankWeak(b, c)) res.backRank.push(c);
  }
  return res;
}

export function backRankWeak(b: Board, c: Color): boolean {
  const k = kingSquare(b, c);
  if (k < 0 || relRank(k, c) !== 0) return false;
  const foe = other(c);
  if (!b.sq.some((p) => p?.c === foe && (p.t === 'r' || p.t === 'q'))) return false;
  const up = c === 'w' ? 1 : -1;
  const luft = [-1, 0, 1].some((df) => {
    const s = step(k, [df, up]);
    return s >= 0 && !b.sq[s] && !attackers(b, s, foe).length;
  });
  if (luft) return false;
  const rank = k >> 3;
  const guard = b.sq.some((p, i) => p?.c === c && (p.t === 'r' || p.t === 'q') && i >> 3 === rank);
  return !guard && Math.abs(fileOf(k) - 3.5) > 1;
}
