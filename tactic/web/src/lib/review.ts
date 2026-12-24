import { useEffect, useRef, useState } from 'react';
import { buildReview, criticalPositions } from '@tactic/shared/review';
import type { GameMove, GameReview } from '@tactic/shared/review';
import type { Color, PositionEval } from '@tactic/shared/types';
import { terminalEval } from '@tactic/shared/uci';
import { inBook, loadBook } from './book';
import { cached, EnginePool, remember } from './engine';
import type { AnalysisMode } from './store';

interface Pass { label: string; depth: number; multipv: number; which: 'all' | 'critical'; max?: number; /** Longest time for one position in ms; a few sharp ones would otherwise take most of the wait. */ cap?: number }
/** Every mode starts with the same fast sweep, so something useful appears within a second or two. */
export const PASSES: Record<AnalysisMode, Pass[]> = {
  quick: [
    { label: 'First look', depth: 10, multipv: 2, which: 'all' },
    { label: 'Checking key moments', depth: 15, multipv: 3, which: 'critical', max: 16, cap: 1200 },
  ],
  deep: [
    { label: 'First look', depth: 10, multipv: 2, which: 'all' },
    { label: 'Checking key moments', depth: 18, multipv: 3, which: 'critical', max: 24 },
    { label: 'Going deeper', depth: 16, multipv: 3, which: 'all' },
  ],
  maximum: [
    { label: 'First look', depth: 10, multipv: 2, which: 'all' },
    { label: 'Checking key moments', depth: 21, multipv: 4, which: 'critical', max: 30 },
    { label: 'Full depth', depth: 20, multipv: 3, which: 'all' },
  ],
};

export interface ReviewState { review: GameReview | null; evals: (PositionEval | null)[]; progress: number; label: string; done: boolean; error: string | null; minDepth: number }

let pool: EnginePool | null = null;
let idle: ReturnType<typeof setTimeout> | undefined;
const takePool = () => { clearTimeout(idle); return (pool ??= new EnginePool()); };
/** Engines hold memory, so let them go a minute after the last review. */
const releasePool = () => { clearTimeout(idle); idle = setTimeout(() => { pool?.stop(); pool = null; }, 60_000); };

export function useReview(moves: GameMove[] | null, viewer: Color | null, mode: AnalysisMode, saved: { mode: AnalysisMode; evals: (PositionEval | null)[] } | null | undefined, onDone: (r: GameReview, evals: PositionEval[]) => void) {
  const [state, setState] = useState<ReviewState>({ review: null, evals: [], progress: 0, label: 'Starting engine', done: false, error: null, minDepth: 0 });
  const finish = useRef(onDone);
  finish.current = onDone;
  const kept = useRef<{ moves: GameMove[]; evals: (PositionEval | null)[] } | null>(null);

  useEffect(() => {
    // `undefined` means the saved review is still loading.
    if (!moves || saved === undefined) return;
    const ctl = new AbortController();
    const fens = [moves[0].fenBefore, ...moves.map((m) => m.fenAfter)];
    const rank: AnalysisMode[] = ['quick', 'deep', 'maximum'];
    const evals: (PositionEval | null)[] = kept.current?.moves === moves ? [...kept.current.evals] : saved?.evals.length === fens.length ? saved.evals.map((e) => (e ? { ...e } : null)) : fens.map(() => null);
    fens.forEach((f, i) => { evals[i] ??= terminalEval(f); });
    kept.current = { moves, evals };
    const opts = { viewer, isBook: inBook, startFen: fens[0] };
    let review: GameReview | undefined;
    const dirty = new Set<number>();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let meta = { progress: 0, label: 'Starting engine' };

    const publish = (done = false) => {
      clearTimeout(timer);
      timer = undefined;
      review = buildReview(moves, evals, opts, review, review ? dirty : undefined);
      dirty.clear();
      const depths = evals.filter((e) => e && !e.terminal).map((e) => e!.depth);
      setState({ review, evals: [...evals], ...meta, done, error: null, minDepth: depths.length ? Math.min(...depths) : 0 });
    };
    const soon = () => { timer ??= setTimeout(() => publish(), 160); };

    (async () => {
      await loadBook();
      if (ctl.signal.aborted) return;
      if (saved && rank.indexOf(saved.mode) >= rank.indexOf(mode) && evals.every(Boolean)) {
        meta = { progress: 1, label: 'Review ready' };
        return publish(true);
      }
      publish();
      const p = takePool();
      const passes = PASSES[mode];
      // Later passes cost more per position; weight the bar so it moves evenly.
      const cost = (x: Pass, n: number) => n * 1.7 ** ((x.depth - 10) / 2) * x.multipv;
      const estimate = passes.map((x) => cost(x, x.which === 'all' ? fens.length : Math.min(x.max!, Math.ceil(fens.length * 0.35))));
      const total = estimate.reduce((a, b) => a + b, 0);
      let before = 0;
      for (const [k, pass] of passes.entries()) {
        const jobs = pass.which === 'all' ? fens.map((_, i) => i) : criticalPositions(moves, evals).slice(0, pass.max);
        const todo = jobs.filter((i) => !evals[i]?.terminal && !(evals[i] && evals[i]!.depth >= pass.depth && evals[i]!.lines.length >= Math.min(pass.multipv, evals[i]!.lines.length)));
        let n = 0;
        meta = { progress: before / total, label: pass.label };
        await p.run(todo, async (engine, i) => {
          const hit = await cached(fens[i], pass.multipv, pass.depth);
          const e = hit ?? (await engine.analyse({ fen: fens[i], limits: { depth: pass.depth, movetime: pass.cap }, multipv: pass.multipv, signal: ctl.signal }));
          if (!hit) remember(e, pass.multipv);
          if (!evals[i] || e.depth >= evals[i]!.depth) evals[i] = e;
          dirty.add(i);
          n++;
          meta = { progress: (before + (estimate[k] * n) / todo.length) / total, label: pass.label };
          soon();
        }, ctl.signal);
        before += estimate[k];
        publish();
      }
      meta = { progress: 1, label: 'Review ready' };
      publish(true);
      releasePool();
      finish.current(review!, evals as PositionEval[]);
    })().catch((e: Error) => {
      if (e.name === 'AbortError' || ctl.signal.aborted) return;
      setState((s) => ({ ...s, error: e.message }));
    });
    return () => { ctl.abort(); clearTimeout(timer); releasePool(); };
  }, [moves, viewer, mode, saved]);
  return state;
}
