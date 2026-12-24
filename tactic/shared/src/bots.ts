import { Chess } from 'chess.js';
import { capturedBy, exchangeValue, hanging, inCheck, material, parseFen, parseUci, play, relRank, VALUE } from './board.ts';
import { scoreRank, winPercent } from './evaluation.ts';
import { positionReport } from './positional.ts';
import type { Color, PvLine } from './types.ts';
import { other } from './types.ts';
import type { Analyser, SearchLimits } from './uci.ts';

export type Personality = 'balanced' | 'aggressive' | 'defensive' | 'positional' | 'tactical' | 'unpredictable';
export const PERSONALITIES: Record<Personality, { name: string; blurb: string }> = {
  balanced: { name: 'Balanced', blurb: 'No strong preference. Plays the position in front of it.' },
  aggressive: { name: 'Aggressive', blurb: 'Goes for your king and keeps the initiative, even at some risk.' },
  defensive: { name: 'Defensive', blurb: 'Keeps its king safe, trades when ahead and gives you little to attack.' },
  positional: { name: 'Positional', blurb: 'Cares about pawn structure, outposts and slow pressure.' },
  tactical: { name: 'Tactical', blurb: 'Prefers forcing moves and complicated positions.' },
  unpredictable: { name: 'Unpredictable', blurb: 'Varies its choices between moves of similar strength.' },
};

export interface BotLevel {
  id: string;
  name: string;
  /** Approximate strength, measured with scripts/calibrate-bots.ts. Not a FIDE or online rating.
   * Maximum is Stockfish's own ceiling, above everything the measurement can compare it with. */
  elo: number;
  blurb: string;
  /** Stockfish's own strength limiter; null runs the engine unrestricted. */
  uciElo: number | null;
  limits: SearchLimits;
  multipv: number;
  /** Win-percentage spread within which a weaker move may be chosen (0 = always the top move). */
  temperature: number;
  /** Chance of judging a position by a one-ply look, the way beginners overlook replies. */
  oversight: number;
}

export const BOT_LEVELS: BotLevel[] = [
  { id: 'beginner', name: 'Beginner', elo: 550, blurb: 'Knows the rules and grabs what it sees, but often misses your threats.', uciElo: null, limits: { depth: 1 }, multipv: 14, temperature: 14, oversight: 0.5 },
  { id: 'casual', name: 'Casual', elo: 1000, blurb: 'Develops sensibly and drops a piece now and then.', uciElo: null, limits: { depth: 3 }, multipv: 10, temperature: 7, oversight: 0.15 },
  { id: 'intermediate', name: 'Intermediate', elo: 1250, blurb: 'Sees simple tactics and punishes loose pieces.', uciElo: null, limits: { depth: 4 }, multipv: 8, temperature: 5, oversight: 0.09 },
  { id: 'advanced', name: 'Advanced', elo: 1850, blurb: 'Solid club play. Mistakes are positional more than tactical.', uciElo: null, limits: { depth: 6 }, multipv: 6, temperature: 3, oversight: 0.03 },
  { id: 'expert', name: 'Expert', elo: 2350, blurb: 'Rarely blunders and converts small advantages.', uciElo: null, limits: { depth: 7 }, multipv: 5, temperature: 2.4, oversight: 0.012 },
  { id: 'master', name: 'Master', elo: 2800, blurb: 'Deep calculation with few inaccuracies.', uciElo: null, limits: { depth: 8 }, multipv: 5, temperature: 1.7, oversight: 0 },
  { id: 'grandmaster', name: 'Grandmaster', elo: 3100, blurb: 'Near-perfect tactics. Expect to be ground down.', uciElo: null, limits: { depth: 10 }, multipv: 4, temperature: 0.9, oversight: 0 },
  { id: 'maximum', name: 'Maximum Strength', elo: 3200, blurb: 'Stockfish without limits.', uciElo: null, limits: { movetime: 1500 }, multipv: 1, temperature: 0, oversight: 0 },
];

export interface BotConfig { level: BotLevel; personality: Personality }

/** Interpolates a level for a target rating between the calibrated ones. */
export function levelForElo(elo: number): BotLevel {
  const ls = BOT_LEVELS.slice(0, -1);
  if (elo >= BOT_LEVELS[BOT_LEVELS.length - 1].elo) return BOT_LEVELS[BOT_LEVELS.length - 1];
  const i = Math.max(0, Math.min(ls.length - 2, ls.findIndex((l) => l.elo > elo) - 1));
  const [a, b] = elo >= ls[ls.length - 1].elo ? [ls[ls.length - 1], ls[ls.length - 1]] : [ls[i], ls[i + 1]];
  const k = a === b ? 0 : Math.max(0, Math.min(1, (elo - a.elo) / (b.elo - a.elo)));
  const mix = (x: number, y: number) => x + (y - x) * k;
  return {
    id: 'custom', name: `Custom ${elo}`, elo, blurb: 'Interpolated between calibrated levels.', uciElo: null,
    limits: { depth: Math.round(mix(a.limits.depth!, b.limits.depth!)) }, multipv: Math.round(mix(a.multipv, b.multipv)),
    temperature: mix(a.temperature, b.temperature), oversight: mix(a.oversight, b.oversight),
  };
}

/** How well a candidate fits a style, in win-percentage points (roughly -3 … +4). */
export function styleBonus(fen: string, uci: string, personality: Personality): number {
  if (personality === 'balanced' || personality === 'unpredictable') return 0;
  const b0 = parseFen(fen);
  const m = parseUci(uci);
  const me = b0.turn;
  const foe = other(me);
  const b1 = play(b0, m);
  const p = b0.sq[m.from]!;
  const won = capturedBy(b0, m);
  const check = inCheck(b1, foe);
  const fenAfter = afterFen(fen, uci);
  const a = positionReport(fen);
  const z = positionReport(fenAfter);
  const sac = exchangeValue(b0, m) < 0;
  switch (personality) {
    case 'aggressive':
      return (check ? 1.5 : 0) + (z[me === 'w' ? 'b' : 'w'].kingPressure - a[me === 'w' ? 'b' : 'w'].kingPressure) * 0.6
        + (relRank(m.to, me) >= 4 ? 0.6 : 0) + (sac ? 1.2 : 0) + (p.t === 'p' && relRank(m.to, me) >= 3 ? 0.4 : 0) - (won && VALUE[won.t] === VALUE[p.t] ? 0.8 : 0);
    case 'defensive': {
      const ahead = material(b0, me) - material(b0, foe);
      return (z[me].kingShield - a[me].kingShield) * 1.2 + (z[me].castled && !a[me].castled ? 2.5 : 0)
        - (z[me].kingPressure - a[me].kingPressure) * 0.6 - hanging(b1, me).length * 0.5 + (won && ahead >= 0 && VALUE[won.t] >= VALUE[p.t] ? 1 : 0) - (sac ? 2 : 0);
    }
    case 'positional':
      return (z[me].outposts.length - a[me].outposts.length) * 1.5 + (z[me].passed.length - a[me].passed.length)
        - (z[me].isolated.length - a[me].isolated.length) * 0.9 - (z[me].doubled.length - a[me].doubled.length) * 0.6
        + (z[foe].isolated.length - a[foe].isolated.length) * 0.8 + (z[me].center - a[me].center) * 0.25 + (z[me].mobility - a[me].mobility) * 0.08
        + (z[me].rooksOnOpenFiles.length - a[me].rooksOnOpenFiles.length);
    case 'tactical':
      return (check ? 1.4 : 0) + (won ? 0.7 : 0) + hanging(b1, foe).length * 0.6 + (sac ? 1 : 0) + (m.promo ? 1 : 0);
  }
}

function afterFen(fen: string, uci: string): string {
  const c = new Chess(fen);
  c.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
  return c.fen();
}

export interface BotMove { uci: string; /** the engine's candidates, for "why did it play that" */ considered: PvLine[]; oversight: boolean }

/**
 * Picks a move from the engine's own candidate list. Weaker levels see less
 * (shallow search) and choose less sharply (temperature); they never play a move
 * the engine did not evaluate, so every move is legal and has a reason.
 */
export async function chooseMove(engine: Analyser, fen: string, cfg: BotConfig, rnd: () => number = Math.random, signal?: AbortSignal): Promise<BotMove> {
  const { level, personality } = cfg;
  const me = fen.split(' ')[1] as Color;
  const oversight = rnd() < level.oversight;
  // Style needs a choice to act on, even at full strength.
  const multipv = Math.max(level.multipv, personality === 'balanced' ? 1 : 4);
  const res = await engine.analyse({ fen, limits: level.limits, multipv: oversight ? 40 : multipv, signal });
  const lines = res.lines.filter((l) => l.moves.length);
  if (!lines.length) throw new Error('The engine returned no move');
  const best = [...lines].sort((a, b) => scoreRank(b.score, me) - scoreRank(a.score, me));
  const top = best[0];

  if (oversight) {
    // Judge moves by what they do right now: material taken, piece activity. The reply is not considered.
    const b = parseFen(fen);
    const seen = best.map((l) => {
      const m = parseUci(l.moves[0]);
      const won = capturedBy(b, m);
      const after = play(b, m);
      return { l, v: (won ? VALUE[won.t] * 1.5 : 0) + (inCheck(after, other(me)) ? 0.8 : 0) + (relRank(m.to, me) - relRank(m.from, me)) * 0.15 + rnd() * 2.2 };
    });
    seen.sort((x, y) => y.v - x.v);
    return { uci: seen[0].l.moves[0], considered: best, oversight: true };
  }

  // Never pass up a mate that this level can actually see.
  if (top.score.t === 'mate' && top.score.w === me && top.score.v <= 2) return { uci: top.moves[0], considered: best, oversight: false };
  const styleWindow = personality === 'balanced' ? 0 : personality === 'unpredictable' ? 3 : 4;
  const temp = Math.max(level.temperature, personality === 'unpredictable' ? 1.5 : 0);
  const topWin = winPercent(top.score, me);
  const scored = best.map((l) => {
    const drop = topWin - winPercent(l.score, me);
    const style = drop <= Math.max(styleWindow, level.temperature) ? styleBonus(fen, l.moves[0], personality) : 0;
    return { l, drop, v: -drop + style };
  }).filter((x) => x.drop <= Math.max(styleWindow, temp * 3));
  if (temp <= 0.01) {
    scored.sort((a, b) => b.v - a.v);
    return { uci: scored[0].l.moves[0], considered: best, oversight: false };
  }
  const peak = Math.max(...scored.map((s) => s.v));
  const weights = scored.map((s) => Math.exp((s.v - peak) / temp));
  let r = rnd() * weights.reduce((a, b) => a + b, 0);
  for (let i = 0; i < scored.length; i++) {
    r -= weights[i];
    if (r <= 0) return { uci: scored[i].l.moves[0], considered: best, oversight: false };
  }
  return { uci: scored[0].l.moves[0], considered: best, oversight: false };
}
