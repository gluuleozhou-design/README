import { useEffect, useRef, useState } from 'react';
import type { PositionEval } from '@tactic/shared/types';
import type { UciEngine } from '@tactic/shared/uci';
import { cached, canThread, remember, startEngine } from './engine';
import { useSession } from './store';
import type { AnalysisMode } from './store';

export const ANALYSIS_DEPTH: Record<AnalysisMode, number> = { quick: 14, deep: 24, maximum: 60 };

/** Live analysis of one position. Changing the position stops the old search and starts the next at once. */
export function useAnalysis(fen: string | null, on: boolean) {
  const { analysisEngine, analysisLines, analysisThreads, analysisHash, analysisMode } = useSession((s) => s.settings);
  const [out, setOut] = useState<{ eval: PositionEval | null; busy: boolean; error: string | null; name: string }>({ eval: null, busy: false, error: null, name: '' });
  const engine = useRef<{ key: string; ready: Promise<UciEngine> } | null>(null);
  const build = analysisEngine === 'full' && canThread ? 'full' : canThread ? 'lite' : 'lite-single';
  const threads = canThread ? analysisThreads : 1;
  const key = `${build}|${threads}|${analysisHash}`;

  useEffect(() => () => { void engine.current?.ready.then((e) => e.terminate(), () => undefined); engine.current = null; }, []);
  useEffect(() => {
    if (!fen || !on) { setOut((s) => ({ ...s, eval: fen === s.eval?.fen ? s.eval : null, busy: false })); return; }
    if (engine.current?.key !== key) {
      void engine.current?.ready.then((e) => e.terminate(), () => undefined);
      engine.current = { key, ready: startEngine(build, { Hash: analysisHash, ...(threads > 1 ? { Threads: threads } : {}) }) };
    }
    const mine = engine.current;
    const ctl = new AbortController();
    const depth = ANALYSIS_DEPTH[analysisMode];
    let shown = 0;
    let pending: PositionEval | null = null;
    let frame = 0;
    const paint = () => { frame = 0; if (pending && !ctl.signal.aborted) setOut({ eval: pending, busy: true, error: null, name: build }); };
    setOut((s) => ({ ...s, eval: null, busy: true, error: null }));
    (async () => {
      const hit = await cached(fen, analysisLines, Math.min(depth, 12));
      if (ctl.signal.aborted) return;
      if (hit) { shown = hit.depth; setOut({ eval: { ...hit, lines: hit.lines.slice(0, analysisLines) }, busy: true, error: null, name: build }); if (hit.depth >= depth) return setOut((s) => ({ ...s, busy: false })); }
      const e = await mine.ready;
      const r = await e.analyse({ fen, limits: { depth }, multipv: analysisLines, signal: ctl.signal, onUpdate: (p) => {
        if (p.depth < shown || ctl.signal.aborted) return;
        shown = p.depth;
        pending = { ...p, lines: [...p.lines] };
        frame ||= requestAnimationFrame(paint);
        if (p.depth >= 12 && p.lines.length && p.lines.every((l) => l.depth === p.depth)) remember(pending, analysisLines);
      } });
      cancelAnimationFrame(frame);
      remember(r, analysisLines);
      setOut({ eval: { ...r, lines: [...r.lines] }, busy: false, error: null, name: build });
    })().catch((e: Error) => {
      if (ctl.signal.aborted || e.name === 'AbortError') return;
      engine.current = null;
      setOut((s) => ({ ...s, busy: false, error: e.message }));
    });
    return () => { ctl.abort(); cancelAnimationFrame(frame); };
  }, [fen, on, key, analysisLines, analysisMode]);
  return out;
}
