import { Chess } from 'chess.js';
import type { Color, PositionEval, PvLine, Score } from './types.ts';
import { other } from './types.ts';

/** Anything that can carry UCI lines: a browser Worker or a Node child process. */
export interface UciTransport {
  send(line: string): void;
  onLine(handler: (line: string) => void): void;
  terminate(): void;
}

export interface SearchLimits {
  depth?: number;
  movetime?: number;
  nodes?: number;
}

export interface SearchRequest {
  fen: string;
  limits: SearchLimits;
  multipv?: number;
  searchMoves?: string[];
  onUpdate?: (partial: PositionEval) => void;
  signal?: AbortSignal;
}

/** The slice of an engine that bots, review and calibration depend on. */
export interface Analyser {
  analyse(req: SearchRequest): Promise<PositionEval>;
  setOptions(options: Record<string, string | number | boolean>): Promise<void>;
}

export interface UciInfo {
  depth: number;
  multipv: number;
  score: { t: 'cp' | 'mate'; v: number };
  bound: boolean;
  nodes?: number;
  nps?: number;
  pv: string[];
}

export function parseInfo(line: string): UciInfo | null {
  if (!line.startsWith('info ')) return null;
  const tok = line.split(/\s+/);
  let depth = 0;
  let multipv = 1;
  let score: UciInfo['score'] | null = null;
  let bound = false;
  let nodes: number | undefined;
  let nps: number | undefined;
  let pv: string[] = [];
  for (let i = 1; i < tok.length; i++) {
    switch (tok[i]) {
      case 'depth': depth = Number(tok[++i]); break;
      case 'multipv': multipv = Number(tok[++i]); break;
      case 'nodes': nodes = Number(tok[++i]); break;
      case 'nps': nps = Number(tok[++i]); break;
      case 'lowerbound':
      case 'upperbound': bound = true; break;
      case 'score': {
        const t = tok[++i];
        if (t === 'cp' || t === 'mate') score = { t, v: Number(tok[++i]) };
        break;
      }
      case 'string': return null;
      case 'pv': pv = tok.slice(i + 1); i = tok.length; break;
    }
  }
  return score && pv.length ? { depth, multipv, score, bound, nodes, nps, pv } : null;
}

/** UCI reports scores for the side to move; we store them for White. */
export function toWhiteScore(raw: { t: 'cp' | 'mate'; v: number }, turn: Color): Score {
  if (raw.t === 'cp') return { t: 'cp', v: turn === 'w' ? raw.v : -raw.v || 0 };
  return { t: 'mate', v: Math.abs(raw.v), w: raw.v > 0 ? turn : other(turn) };
}

export function terminalEval(fen: string): PositionEval | null {
  const c = new Chess(fen);
  if (c.isCheckmate()) {
    return { fen, depth: 99, terminal: 'checkmate', lines: [{ rank: 1, depth: 99, moves: [], score: { t: 'mate', v: 0, w: other(c.turn()) } }] };
  }
  if (c.isStalemate() || c.isInsufficientMaterial()) {
    return { fen, depth: 99, terminal: c.isStalemate() ? 'stalemate' : 'draw', lines: [{ rank: 1, depth: 99, moves: [], score: { t: 'cp', v: 0 } }] };
  }
  return null;
}

const abortError = () => new DOMException('Search aborted', 'AbortError');

/**
 * Serialises searches on one engine process. A search is only started once the
 * previous `bestmove` has arrived, which is what keeps UCI output unambiguous.
 */
export class UciEngine implements Analyser {
  private transport: UciTransport;
  private listener: ((line: string) => void) | null = null;
  private tail: Promise<unknown> = Promise.resolve();
  private multipv = 1;
  name = 'UCI engine';
  dead = false;

  constructor(transport: UciTransport) {
    this.transport = transport;
    transport.onLine((line) => this.listener?.(line));
  }

  private until(command: string, done: (line: string) => boolean): Promise<void> {
    return new Promise((resolve) => {
      this.listener = (line) => {
        if (done(line)) {
          this.listener = null;
          resolve();
        }
      };
      this.transport.send(command);
    });
  }

  private enqueue<T>(job: () => Promise<T>): Promise<T> {
    const run = this.tail.then(job, job);
    this.tail = run.catch(() => undefined);
    return run;
  }

  init(options: Record<string, string | number | boolean> = {}): Promise<void> {
    return this.enqueue(async () => {
      await this.until('uci', (l) => {
        if (l.startsWith('id name ')) this.name = l.slice(8);
        return l.startsWith('uciok');
      });
      await this.applyOptions(options);
    });
  }

  private applyOptions(options: Record<string, string | number | boolean>): Promise<void> {
    for (const [k, v] of Object.entries(options)) this.transport.send(`setoption name ${k} value ${v}`);
    return this.until('isready', (l) => l.startsWith('readyok'));
  }

  setOptions(options: Record<string, string | number | boolean>): Promise<void> {
    return this.enqueue(() => this.applyOptions(options));
  }

  newGame(): Promise<void> {
    return this.enqueue(() => {
      this.transport.send('ucinewgame');
      return this.until('isready', (l) => l.startsWith('readyok'));
    });
  }

  analyse(req: SearchRequest): Promise<PositionEval> {
    return this.enqueue(async () => {
      if (this.dead || req.signal?.aborted) throw abortError();
      const over = terminalEval(req.fen);
      if (over) return over;
      const turn = req.fen.split(' ')[1] as Color;
      const want = req.multipv ?? 1;
      if (want !== this.multipv) {
        await this.applyOptions({ MultiPV: want });
        this.multipv = want;
      }
      return new Promise<PositionEval>((resolve, reject) => {
        const lines = new Map<number, PvLine>();
        const result: PositionEval = { fen: req.fen, depth: 0, lines: [] };
        const snapshot = () => {
          // MultiPV ranks arrive one by one, so a snapshot can mix two depths; keep it ordered by rank.
          result.lines = [...lines.values()].sort((a, b) => a.rank - b.rank);
          result.depth = result.lines[0]?.depth ?? 0;
          return result;
        };
        const onAbort = () => this.transport.send('stop');
        this.listener = (line) => {
          const info = parseInfo(line);
          if (info) {
            if (info.bound && lines.has(info.multipv)) return;
            lines.set(info.multipv, { rank: info.multipv, depth: info.depth, score: toWhiteScore(info.score, turn), moves: info.pv });
            result.nodes = info.nodes;
            result.nps = info.nps;
            if (req.onUpdate && !req.signal?.aborted) req.onUpdate({ ...snapshot(), lines: [...snapshot().lines] });
            return;
          }
          if (line.startsWith('bestmove')) {
            this.listener = null;
            req.signal?.removeEventListener('abort', onAbort);
            if (req.signal?.aborted) return reject(abortError());
            snapshot();
            const best = line.split(' ')[1];
            if (best && best !== '(none)') result.best = best;
            if (result.lines.length === 0 && best && best !== '(none)') {
              result.lines = [{ rank: 1, depth: 0, score: { t: 'cp', v: 0 }, moves: [best] }];
            }
            resolve(result);
          }
        };
        req.signal?.addEventListener('abort', onAbort, { once: true });
        this.transport.send(`position fen ${req.fen}`);
        const l = req.limits;
        const go = ['go'];
        if (l.depth) go.push('depth', String(l.depth));
        if (l.movetime) go.push('movetime', String(l.movetime));
        if (l.nodes) go.push('nodes', String(l.nodes));
        if (go.length === 1) go.push('infinite');
        if (req.searchMoves?.length) go.push('searchmoves', ...req.searchMoves);
        this.transport.send(go.join(' '));
      });
    });
  }

  terminate() {
    this.dead = true;
    this.transport.terminate();
  }
}
