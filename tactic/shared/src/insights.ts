import type { Personality } from './bots.ts';
import type { MoveClass, ReviewedMove } from './review.ts';
import { isError, isSerious } from './review.ts';
import type { Phase } from './positional.ts';
import { CONCEPTS } from './explain.ts';
import type { Theme } from './tactics.ts';
import { THEMES } from './tactics.ts';
import type { Color, PieceType } from './types.ts';
import { parseFen, parseUci } from './board.ts';
import { winPercent } from './evaluation.ts';

/** What is stored per move of a reviewed game; enough to compute every insight. */
export interface MoveFact {
  ply: number;
  san: string;
  cls: MoveClass;
  loss: number;
  cpl: number;
  acc: number;
  phase: Phase;
  piece: PieceType;
  /** Win percentage before the move, for the mover. */
  win: number;
  missed: Theme[];
  allowed: Theme[];
  found: Theme[];
  clock: number | null;
  book: boolean;
  /** Present on serious errors, so the position can be practised later. */
  fen?: string;
  line?: string[];
  best?: string;
}

/** Themes that describe a position more than a tactic, so they do not count as chances found or missed. */
export const QUIET: Theme[] = ['endgame', 'defense', 'sacrifice', 'pin'];
export const isTactic = (t: Theme) => !QUIET.includes(t);

export function toFacts(moves: (ReviewedMove | null)[], color: Color): MoveFact[] {
  return moves.filter((m): m is ReviewedMove => !!m && m.color === color).map((m) => {
    const good = !isError(m.cls);
    return {
      ply: m.ply, san: m.san, cls: m.cls, loss: m.loss, cpl: m.cpl, acc: m.accuracy, phase: m.phase,
      piece: parseFen(m.fenBefore).sq[parseUci(m.uci).from]!.t, win: Math.round(winPercent(m.scoreBefore, color)),
      missed: m.missed, allowed: m.allowed, found: good ? m.played.filter(isTactic) : [], clock: m.clock ?? null, book: m.book,
      ...(isSerious(m.cls) && m.best ? { fen: m.fenBefore, line: m.best.line.slice(0, 6), best: m.best.san } : {}),
    };
  });
}

export interface ReviewedGame {
  gameId: string;
  date: string;
  color: Color;
  /** Base time in seconds, when the game had a clock. */
  base: number | null;
  opening: string | null;
  score: 0 | 0.5 | 1 | null;
  accuracy: number | null;
  facts: MoveFact[];
}

export interface Metric { key: string; label: string; value: number | null; previous: number | null; sample: number; help: string }
export interface Evidence { gameId: string; ply: number; san: string }
export interface Weakness { id: string; title: string; detail: string; severity: number; evidence: Evidence[]; theme?: Theme; trend: 'improving' | 'steady' | 'worse' | 'new' }
export interface Strength { id: string; title: string; detail: string }
export type PlanTask =
  | { id: string; kind: 'puzzles'; title: string; why: string; theme: Theme; target: number }
  | { id: string; kind: 'practice'; title: string; why: string; target: number }
  | { id: string; kind: 'bot'; title: string; why: string; personality: Personality; target: number }
  | { id: string; kind: 'opening'; title: string; why: string; opening: string; target: number }
  | { id: string; kind: 'review'; title: string; why: string; gameIds: string[]; target: number };
export interface LearningProfile { games: number; moves: number; metrics: Metric[]; weaknesses: Weakness[]; strengths: Strength[]; plan: PlanTask[] }

/** Insights need this many reviewed games before patterns mean anything. */
export const MIN_GAMES = 3;

type Row = MoveFact & { gameId: string; base: number | null };
const mean = (xs: number[]) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null);
const round = (x: number | null) => (x == null ? null : Math.round(x * 10) / 10);
const rate = (xs: Row[], f: (r: Row) => boolean) => (xs.length ? xs.filter(f).length / xs.length : 0);
const PIECES: Record<PieceType, string> = { p: 'pawns', n: 'knights', b: 'bishops', r: 'rooks', q: 'queen', k: 'king' };
const tension = (r: Row) => r.base != null && r.clock != null && r.clock < r.base * 1000 * 0.12;

const rowsOf = (gs: ReviewedGame[]): Row[] => gs.flatMap((g) => g.facts.map((f) => ({ ...f, gameId: g.gameId, base: g.base })));

function metricSet(gs: ReviewedGame[]) {
  const all = rowsOf(gs);
  const rows = all.filter((r) => !r.book);
  const tactical = rows.filter((r) => r.found.length || r.missed.some(isTactic));
  const phase = (p: Phase) => rows.filter((r) => r.phase === p);
  const quiet = rows.filter((r) => !r.found.length && !r.missed.length);
  const worse = rows.filter((r) => r.win < 40 && r.win > 5);
  const hurry = rows.filter(tension);
  const acc = (xs: Row[]) => round(mean(xs.map((x) => x.acc)));
  const m = (value: number | null, sample: number) => ({ value, sample });
  return {
    accuracy: m(round(mean(gs.map((g) => g.accuracy).filter((x): x is number => x != null))), gs.length),
    tactical: m(tactical.length ? Math.round(rate(tactical, (r) => r.found.length > 0) * 100) : null, tactical.length),
    opening: m(acc(phase('opening')), phase('opening').length),
    middlegame: m(acc(phase('middlegame')), phase('middlegame').length),
    endgame: m(acc(phase('endgame')), phase('endgame').length),
    positional: m(acc(quiet), quiet.length),
    defence: m(acc(worse), worse.length),
    hurry: m(acc(hurry), hurry.length),
    blunders: m(gs.length ? round(all.filter((r) => r.cls === 'blunder').length / gs.length) : null, gs.length),
    missedPerGame: m(gs.length ? round(all.filter((r) => r.cls === 'missedTactic' || r.cls === 'missedWin').length / gs.length) : null, gs.length),
    acpl: m(all.length ? Math.round(mean(all.map((r) => r.cpl))!) : null, all.length),
  };
}

const METRICS: [keyof ReturnType<typeof metricSet>, string, string][] = [
  ['accuracy', 'Overall accuracy', 'Average accuracy across your reviewed games.'],
  ['tactical', 'Tactical accuracy', 'Share of winning tactics on the board that you played.'],
  ['opening', 'Opening', 'Move accuracy after leaving book, before the middlegame.'],
  ['middlegame', 'Middlegame', 'Move accuracy with most pieces on the board.'],
  ['endgame', 'Endgame', 'Move accuracy with few pieces left.'],
  ['positional', 'Quiet positions', 'Move accuracy when no tactic was available.'],
  ['defence', 'Defending', 'Move accuracy when you were worse.'],
  ['hurry', 'Low on time', 'Move accuracy with under 12% of your clock left.'],
  ['blunders', 'Blunders per game', 'Moves that cost 20 or more winning-chance points.'],
  ['missedPerGame', 'Missed chances per game', 'Wins and tactics that were available and not played.'],
  ['acpl', 'Average centipawn loss', 'Hundredths of a pawn lost per move. Lower is better.'],
];

interface Found { id: string; hits: Row[]; pool: number; make: () => Omit<Weakness, 'trend' | 'evidence' | 'id'> }

function detect(gs: ReviewedGame[]): Found[] {
  const rows = rowsOf(gs).filter((r) => !r.book);
  if (!rows.length) return [];
  const overall = mean(rows.map((r) => r.acc))!;
  const errorRate = rate(rows, (r) => isSerious(r.cls));
  const out: Found[] = [];

  for (const theme of Object.keys(THEMES) as Theme[]) {
    if (!isTactic(theme) || theme === 'doubleAttack') continue;
    const name = THEMES[theme].toLowerCase();
    const missed = rows.filter((r) => isSerious(r.cls) && r.missed.includes(theme));
    const found = rows.filter((r) => r.found.includes(theme)).length;
    if (missed.length >= 3 && missed.length / (missed.length + found) >= 0.4) {
      out.push({ id: `miss:${theme}`, hits: missed, pool: rows.length, make: () => ({
        title: `Missing: ${name}`, theme, severity: missed.length * 1.2 * (missed.length / (missed.length + found)),
        detail: `This idea was available ${missed.length + found} times and you missed it ${missed.length} times. ${CONCEPTS[theme]}`,
      }) });
    }
    const allowed = rows.filter((r) => isSerious(r.cls) && r.allowed[0] === theme);
    if (allowed.length >= 3) {
      out.push({ id: `allow:${theme}`, hits: allowed, pool: rows.length, make: () => ({
        title: `Allowing: ${name}`, theme, severity: allowed.length,
        detail: `${allowed.length} of your serious mistakes let your opponent use this idea.`,
      }) });
    }
  }
  for (const p of ['opening', 'middlegame', 'endgame'] as Phase[]) {
    const sub = rows.filter((r) => r.phase === p);
    const a = mean(sub.map((r) => r.acc));
    if (sub.length >= 30 && a != null && a < overall - 4) {
      out.push({ id: `phase:${p}`, hits: sub.filter((r) => isSerious(r.cls)), pool: sub.length, make: () => ({
        title: `Weaker ${p} play`, severity: (overall - a) * 0.8, detail: `Your ${p} moves average ${Math.round(a)}% accuracy, against ${Math.round(overall)}% overall.`,
      }) });
    }
  }
  for (const pc of ['q', 'r', 'b', 'n', 'k', 'p'] as PieceType[]) {
    const sub = rows.filter((r) => r.piece === pc);
    const hits = sub.filter((r) => isSerious(r.cls) && r.allowed.length > 0);
    if (hits.length >= 4 && hits.length / sub.length > errorRate * 1.5) {
      out.push({ id: `piece:${pc}`, hits, pool: sub.length, make: () => ({
        title: `Overlooking replies after ${pc === 'q' || pc === 'k' ? 'moving your' : 'moving'} ${PIECES[pc]}`,
        severity: hits.length * 0.9, detail: `${Math.round((hits.length / sub.length) * 100)}% of these moves ran into a tactic, compared with a ${Math.round(errorRate * 100)}% serious error rate overall.`,
      }) });
    }
  }
  const hurry = rows.filter(tension);
  const hurryErr = hurry.filter((r) => isSerious(r.cls));
  if (hurry.length >= 15 && hurryErr.length >= 3 && hurryErr.length / hurry.length > errorRate * 1.5) {
    out.push({ id: 'time', hits: hurryErr, pool: hurry.length, make: () => ({
      title: 'Errors in time trouble', severity: hurryErr.length, detail: `With under 12% of your clock left, ${Math.round((hurryErr.length / hurry.length) * 100)}% of your moves are serious mistakes, against ${Math.round(errorRate * 100)}% normally.`,
    }) });
  }
  const worse = rows.filter((r) => r.win < 40 && r.win > 5);
  const wa = mean(worse.map((r) => r.acc));
  if (worse.length >= 20 && wa != null && wa < overall - 5) {
    out.push({ id: 'defence', hits: worse.filter((r) => isSerious(r.cls)), pool: worse.length, make: () => ({
      title: 'Missing defensive resources', severity: (overall - wa) * 0.7, detail: `When you are worse, your accuracy drops from ${Math.round(overall)}% to ${Math.round(wa)}%.`,
    }) });
  }
  const wins = rows.filter((r) => r.cls === 'missedWin');
  if (wins.length >= 3) {
    out.push({ id: 'convert', hits: wins, pool: rows.length, make: () => ({
      title: 'Letting winning positions slip', severity: wins.length * 1.3, detail: `You had a winning position and gave up most of the advantage ${wins.length} times.`,
    }) });
  }
  const byOpening = new Map<string, ReviewedGame[]>();
  for (const g of gs) if (g.opening) {
    const k = `${g.opening.split(':')[0]}|${g.color}`;
    byOpening.set(k, [...(byOpening.get(k) ?? []), g]);
  }
  for (const [k, list] of byOpening) {
    const [name, c] = k.split('|');
    const early = rowsOf(list).filter((r) => r.ply < 24);
    const a = mean(early.map((r) => r.acc));
    if (list.length >= 3 && a != null && a < overall - 5) {
      out.push({ id: `opening:${name}|${c}`, hits: early.filter((r) => isError(r.cls)), pool: early.length, make: () => ({
        title: `Trouble in the ${name}`, severity: (overall - a) * 0.8, detail: `As ${c === 'w' ? 'White' : 'Black'} you average ${Math.round(a)}% in the first twelve moves over ${list.length} games.`,
      }) });
    }
  }
  return out;
}

export function buildProfile(games: ReviewedGame[], extras: { duePractice: number }): LearningProfile {
  const sorted = [...games].sort((a, b) => a.date.localeCompare(b.date));
  const cut = Math.floor(sorted.length / 2);
  const older = sorted.length >= 6 ? sorted.slice(0, cut) : [];
  const recent = sorted.length >= 6 ? sorted.slice(cut) : sorted;
  const now = metricSet(recent);
  const then = older.length ? metricSet(older) : null;
  const metrics = METRICS.map(([key, label, help]) => ({ key, label, help, value: now[key].value, sample: now[key].sample, previous: then?.[key].value ?? null }));
  const rows = rowsOf(sorted);
  if (sorted.length < MIN_GAMES) return { games: sorted.length, moves: rows.length, metrics, weaknesses: [], strengths: [], plan: [] };

  const oldIds = new Set(older.map((g) => g.gameId));
  const oldRows = rowsOf(older).length || 1;
  const newRows = rowsOf(recent).length || 1;
  const weaknesses: Weakness[] = detect(sorted).map((f) => {
    // Compare how often it happens per move in the older and newer half of the games.
    const before = f.hits.filter((h) => oldIds.has(h.gameId)).length / oldRows;
    const after = f.hits.filter((h) => !oldIds.has(h.gameId)).length / newRows;
    const trend = !older.length ? 'new' : after < before * 0.7 ? 'improving' : after > before * 1.4 ? 'worse' : 'steady';
    return { id: f.id, ...f.make(), trend, evidence: f.hits.slice(-6).reverse().map((h) => ({ gameId: h.gameId, ply: h.ply, san: h.san })) } as Weakness;
  }).sort((a, b) => b.severity - a.severity).slice(0, 8);

  const overall = mean(rows.filter((r) => !r.book).map((r) => r.acc)) ?? 0;
  const strengths: Strength[] = [];
  for (const [key, label] of METRICS) {
    if (!['opening', 'middlegame', 'endgame', 'defence', 'hurry', 'positional'].includes(key)) continue;
    const s = metricSet(sorted)[key];
    if (s.value != null && s.sample >= 25 && s.value >= overall + 2.5) strengths.push({ id: key, title: label, detail: `${Math.round(s.value)}% accuracy, above your ${Math.round(overall)}% average.` });
  }
  for (const theme of Object.keys(THEMES) as Theme[]) {
    if (!isTactic(theme) || theme === 'doubleAttack') continue;
    const found = rows.filter((r) => r.found.includes(theme)).length;
    const missed = rows.filter((r) => isSerious(r.cls) && r.missed.includes(theme)).length;
    if (found >= 4 && found / (found + missed) >= 0.8) strengths.push({ id: theme, title: THEMES[theme], detail: `You played ${found} of the ${found + missed} chances you had.` });
  }

  return { games: sorted.length, moves: rows.length, metrics, weaknesses, strengths: strengths.slice(0, 5), plan: buildPlan(weaknesses, sorted, extras.duePractice) };
}

function buildPlan(ws: Weakness[], games: ReviewedGame[], due: number): PlanTask[] {
  const plan: PlanTask[] = [];
  const themes = new Set<Theme>();
  const puzzles = (theme: Theme, why: string) => {
    if (themes.has(theme)) return;
    themes.add(theme);
    plan.push({ id: `puzzles:${theme}`, kind: 'puzzles', theme, target: 5, title: `Solve 5 puzzles: ${THEMES[theme].toLowerCase()}`, why });
  };
  if (due > 0) plan.push({ id: 'practice', kind: 'practice', target: Math.min(5, due), title: `Replay ${Math.min(5, due)} position${due === 1 ? '' : 's'} from your own games`, why: 'These are moments you got wrong. Solving them later is what makes the idea stick.' });
  for (const w of ws) {
    if (w.theme) puzzles(w.theme, w.title);
    else if (w.id === 'phase:endgame') puzzles('endgame', w.title);
    else if (w.id === 'defence') {
      puzzles('defense', w.title);
      plan.push({ id: 'bot:aggressive', kind: 'bot', personality: 'aggressive', target: 1, title: 'Play a game against an aggressive bot', why: 'Practise holding on while someone attacks you.' });
    } else if (w.id === 'convert') plan.push({ id: 'bot:defensive', kind: 'bot', personality: 'defensive', target: 1, title: 'Play a game against a defensive bot', why: 'Practise breaking down someone who will not collapse by themselves.' });
    else if (w.id === 'phase:middlegame') plan.push({ id: 'bot:positional', kind: 'bot', personality: 'positional', target: 1, title: 'Play a game against a positional bot', why: w.title });
    else if (w.id.startsWith('opening:')) {
      const name = w.id.slice(8).split('|')[0];
      plan.push({ id: w.id, kind: 'opening', opening: name, target: 1, title: `Study the ${name}`, why: w.detail });
    }
  }
  const worst = [...games].filter((g) => g.facts.some((f) => isSerious(f.cls))).sort((a, b) => (a.accuracy ?? 100) - (b.accuracy ?? 100)).slice(0, 3);
  if (worst.length) plan.push({ id: 'review', kind: 'review', gameIds: worst.map((g) => g.gameId), target: worst.length, title: `Look again at your ${worst.length === 1 ? 'least accurate game' : `${worst.length} least accurate games`}`, why: 'Try to name the better move before you reveal it.' });
  return plan.slice(0, 8);
}
