import { createStore, get as idbGet, set as idbSet } from 'idb-keyval';
import { epd } from '@tactic/shared/san';
import type { PositionEval } from '@tactic/shared/types';
import { UciEngine } from '@tactic/shared/uci';
import type { SearchRequest } from '@tactic/shared/uci';
import { cores } from './store';

export type Build = 'lite-single' | 'lite' | 'full';
const FILES: Record<Build, string> = { 'lite-single': 'stockfish-19-lite-single.js', lite: 'stockfish-19-lite.js', full: 'stockfish-19.js' };
/** Threads need SharedArrayBuffer, which browsers only give to cross-origin isolated pages. */
export const canThread = typeof SharedArrayBuffer !== 'undefined' && crossOriginIsolated;

export async function startEngine(build: Build, options: Record<string, string | number> = {}): Promise<UciEngine> {
  const worker = new Worker(`/engine/${FILES[build]}`);
  const engine = new UciEngine({
    send: (l) => worker.postMessage(l),
    onLine: (h) => { worker.onmessage = (e) => String(e.data).split('\n').forEach((l) => l && h(l)); },
    terminate: () => worker.terminate(),
  });
  await new Promise<void>((ok, no) => {
    worker.onerror = (e) => { engine.dead = true; no(new Error(`The chess engine could not start. ${e.message ?? ''}`.trim())); };
    engine.init(options).then(ok, no);
  });
  return engine;
}

// ——— evaluation cache (IndexedDB) ———

const store = createStore('tactic-evals', 'evals');
const memory = new Map<string, PositionEval>();
const keyOf = (fen: string, multipv: number) => `${epd(fen)}|${multipv}`;

export async function cached(fen: string, multipv: number, depth: number): Promise<PositionEval | null> {
  // A search with more lines answers a request for fewer.
  for (const n of [multipv, 3, 5]) {
    if (n < multipv) continue;
    const k = keyOf(fen, n);
    const hit = memory.get(k) ?? (await idbGet<PositionEval>(k, store).catch(() => undefined));
    if (hit && hit.depth >= depth) {
      memory.set(k, hit);
      return { ...hit, fen };
    }
  }
  return null;
}
export function remember(e: PositionEval, multipv: number) {
  if (e.terminal || e.depth < 8) return;
  const k = keyOf(e.fen, multipv);
  if ((memory.get(k)?.depth ?? 0) >= e.depth) return;
  const slim: PositionEval = { fen: e.fen, depth: e.depth, lines: e.lines.map((l) => ({ ...l, moves: l.moves.slice(0, 14) })) };
  memory.set(k, slim);
  if (memory.size > 4000) memory.delete(memory.keys().next().value!);
  idbSet(k, slim, store).catch(() => undefined);
}

// ——— pool for reviews: one single-threaded engine per core, one position each ———

export class EnginePool {
  private engines: UciEngine[] = [];
  private starting: Promise<void> | null = null;
  readonly size = Math.max(1, Math.min(4, cores - 1));

  start(): Promise<void> {
    return (this.starting ??= Promise.all(Array.from({ length: this.size }, () => startEngine('lite-single', { Hash: 16 }))).then((e) => { this.engines = e; }, (e) => { this.starting = null; throw e; }));
  }
  /** Works through `jobs` in order, `size` at a time. */
  async run(jobs: number[], work: (engine: UciEngine, job: number) => Promise<void>, signal: AbortSignal) {
    await this.start();
    const queue = [...jobs];
    await Promise.all(this.engines.map(async (e) => {
      while (queue.length && !signal.aborted) await work(e, queue.shift()!);
    }));
    signal.throwIfAborted();
  }
  stop() { this.engines.forEach((e) => e.terminate()); this.engines = []; this.starting = null; }
}

// ——— shared single engines ———

let spare: Promise<UciEngine> | null = null;
/** A general engine for bots and answer checking. Stays alive between games. */
export const helperEngine = () => (spare ??= startEngine('lite-single', { Hash: 16 }).catch((e) => { spare = null; throw e; }));

/** Is `uci` as good as the best move? Used when a player retries a position. */
export async function judgeAttempt(fen: string, uci: string, known: string | null): Promise<{ ok: boolean; eval: PositionEval }> {
  const { winPercent, topScore } = await import('@tactic/shared/evaluation');
  const engine = await helperEngine();
  const req: SearchRequest = { fen, limits: { depth: 15 }, multipv: 2 };
  const before = (await cached(fen, 2, 15)) ?? (await engine.analyse(req));
  remember(before, 2);
  if (uci === known || uci === before.lines[0]?.moves[0]) return { ok: true, eval: before };
  const side = fen.split(' ')[1] as 'w' | 'b';
  const mine = await engine.analyse({ fen, limits: { depth: 15 }, multipv: 1, searchMoves: [uci] });
  return { ok: winPercent(topScore(before), side) - winPercent(topScore(mine), side) < 3, eval: mine };
}
