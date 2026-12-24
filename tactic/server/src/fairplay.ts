import { winPercent } from '@tactic/shared/evaluation';
import { expandGame } from '@tactic/shared/review';
import type { Color, PositionEval } from '@tactic/shared/types';
import type { UciEngine } from '@tactic/shared/uci';
import type { Db } from './db.ts';
import { spawnEngine } from './engine/node.ts';
import { openingAt } from './openings.ts';

/**
 * Compares ranked games with engine choices after they end. The numbers are
 * evidence for a human reviewer (see `npm run fairplay`); nobody is punished
 * automatically, because strong play and cheating overlap in a single game.
 */
export interface FairScore { moves: number; top1: number; acpl: number; timeCv: number | null; score: number }

export function scoreGame(evals: PositionEval[], ucis: string[], fens: string[], spent: (number | null)[], color: Color): FairScore | null {
  let n = 0;
  let top = 0;
  let cpl = 0;
  const times: number[] = [];
  for (let i = color === 'w' ? 0 : 1; i < ucis.length; i += 2) {
    const e = evals[i];
    const [a, b] = e.lines;
    // Skip book, forced and already decided positions: everyone finds those moves.
    if (openingAt(fens[i + 1]) || !a || !b) continue;
    const win = winPercent(a.score, color);
    if (win > 92 || win < 8 || winPercent(a.score, color) - winPercent(b.score, color) > 35) continue;
    n++;
    if (a.moves[0] === ucis[i]) top++;
    const cp = (x: PositionEval) => { const s = x.lines[0].score; const v = s.t === 'cp' ? s.v : s.w === 'w' ? 1000 : -1000; return color === 'w' ? v : -v; };
    cpl += Math.min(500, Math.max(0, cp(e) - cp(evals[i + 1])));
    const t = spent[i];
    if (t != null) times.push(t);
  }
  if (n < 12) return null;
  const mean = times.reduce((s, x) => s + x, 0) / (times.length || 1);
  const cv = times.length >= 10 && mean > 0 ? Math.sqrt(times.reduce((s, x) => s + (x - mean) ** 2, 0) / times.length) / mean : null;
  const top1 = top / n;
  const acpl = cpl / n;
  // 0–100: high agreement, tiny losses and metronomic timing each contribute.
  const clamp = (x: number) => Math.max(0, Math.min(1, x));
  const score = 100 * (0.5 * clamp((top1 - 0.5) / 0.35) + 0.35 * clamp((30 - acpl) / 25) + 0.15 * (cv == null ? 0 : clamp((0.7 - cv) / 0.5)));
  return { moves: n, top1, acpl, timeCv: cv, score: Math.round(score) };
}

export class FairPlayWorker {
  private db: Db;
  private engine: UciEngine | null = null;
  private busy = false;
  private stopped = false;
  constructor(db: Db) { this.db = db; }

  poke() { if (!this.busy && !this.stopped) void this.run(); }

  private async run() {
    this.busy = true;
    try {
      while (!this.stopped) {
        const [g] = await this.db.q(`SELECT * FROM games WHERE mode='ranked' AND status='finished' AND NOT fair_checked ORDER BY ended_at LIMIT 1`);
        if (!g) break;
        if (g.plies >= 30) await this.check(g);
        await this.db.q('UPDATE games SET fair_checked = true WHERE id = $1', [g.id]);
      }
    } catch (e) {
      if (!this.stopped) console.error('Fair play check failed:', e);
    } finally {
      this.engine?.terminate();
      this.engine = null;
      this.busy = false;
    }
  }

  private async check(g: Record<string, any>) {
    this.engine ??= await spawnEngine({ Hash: 16 });
    const moves = expandGame((g.moves as string).split(' '));
    const fens = [moves[0].fenBefore, ...moves.map((m) => m.fenAfter)];
    const evals: PositionEval[] = [];
    for (const fen of fens) evals.push(await this.engine.analyse({ fen, limits: { depth: 12 }, multipv: 2 }));
    const clocks = g.clocks as number[];
    const spent = clocks.map((c, i) => (i >= 4 ? clocks[i - 2] + g.inc * 1000 - c : null));
    for (const [color, uid] of [['w', g.white_id], ['b', g.black_id]] as const) {
      const s = uid && scoreGame(evals, moves.map((m) => m.uci), fens, spent, color);
      if (s) await this.db.q('INSERT INTO fairplay_reports (game_id, user_id, moves, top1, acpl, time_cv, score) VALUES ($1,$2,$3,$4,$5,$6,$7) ON CONFLICT DO NOTHING', [g.id, uid, s.moves, s.top1, s.acpl, s.timeCv, s.score]);
    }
  }
  stop() { this.stopped = true; this.engine?.terminate(); }
}
