import { Chess } from 'chess.js';
import { START_FEN, uciToMove } from './san.ts';
import type { Color, GameResult } from './types.ts';
import { other } from './types.ts';

export type EndReason =
  | 'checkmate' | 'resignation' | 'timeout' | 'stalemate' | 'repetition' | 'fifty-move' | 'insufficient'
  | 'agreement' | 'abandonment' | 'timeout-draw' | 'aborted';
export const REASON_TEXT: Record<EndReason, string> = {
  checkmate: 'by checkmate', resignation: 'by resignation', timeout: 'on time', stalemate: 'by stalemate', repetition: 'by repetition',
  'fifty-move': 'by the fifty-move rule', insufficient: 'by insufficient material', agreement: 'by agreement', abandonment: 'by abandonment',
  'timeout-draw': 'on time, but the opponent cannot mate', aborted: 'Game aborted',
};

export interface GameEnd { result: GameResult | null; reason: EndReason }
export interface PlayedMove { uci: string; san: string; /** mover's clock after the move, ms */ clock: number; at: number }
export type MoveError = 'over' | 'not-your-turn' | 'illegal' | 'flagged' | 'stale';

const win = (c: Color): GameResult => (c === 'w' ? '1-0' : '0-1');

/** Can `color` still theoretically deliver mate? Used when the opponent runs out of time. */
export function canMate(fen: string, color: Color): boolean {
  const pcs = fen.split(' ')[0].replace(/[^a-zA-Z]/g, '');
  const mine = [...pcs].filter((p) => (color === 'w' ? p < 'a' : p >= 'a')).map((p) => p.toLowerCase()).filter((p) => p !== 'k');
  if (!mine.length) return false;
  if (mine.length > 1 || 'pqr'.includes(mine[0])) return true;
  // A lone minor piece only mates when the opponent has something blocking its own king.
  return [...pcs].filter((p) => (color === 'w' ? p >= 'a' : p < 'a')).length > 1;
}

/**
 * The authoritative game. It knows the rules, both clocks and the draw offer, and
 * nothing about networking or storage. Time is always passed in, never read.
 */
export class GameState {
  readonly chess: Chess;
  readonly moves: PlayedMove[] = [];
  readonly startFen: string;
  readonly inc: number;
  clock: Record<Color, number>;
  turnStarted: number;
  drawOffer: Color | null = null;
  takebackOffer: Color | null = null;
  end: GameEnd | null = null;

  constructor(opts: { base: number; inc: number; now: number; startFen?: string }) {
    this.startFen = opts.startFen ?? START_FEN;
    this.chess = new Chess(this.startFen);
    this.inc = opts.inc * 1000;
    this.clock = { w: opts.base * 1000, b: opts.base * 1000 };
    this.turnStarted = opts.now;
  }

  get turn(): Color { return this.chess.turn(); }
  /** Clocks start once both sides have made a move, so a slow connection at the start costs nothing. */
  get ticking(): boolean { return !this.end && this.moves.length >= 2; }

  remaining(c: Color, now: number): number {
    if (!this.ticking || c !== this.turn) return this.clock[c];
    return Math.max(0, this.clock[c] - (now - this.turnStarted));
  }

  /** `lag` is a server-measured network allowance, already capped by the caller. */
  move(by: Color, uci: string, now: number, opts: { lag?: number; ply?: number } = {}): MoveError | null {
    if (this.end) return 'over';
    if (by !== this.turn) return 'not-your-turn';
    if (opts.ply != null && opts.ply !== this.moves.length) return 'stale';
    const lag = opts.lag ?? 0;
    if (this.ticking && now - lag - this.turnStarted >= this.clock[by]) {
      this.flag(now);
      return 'flagged';
    }
    let san: string;
    try {
      san = this.chess.move(uciToMove(uci)).san;
    } catch {
      return 'illegal';
    }
    if (this.moves.length >= 2) {
      const spent = Math.max(0, now - lag - this.turnStarted);
      this.clock[by] = this.clock[by] - spent + this.inc;
    }
    this.moves.push({ uci, san, clock: this.clock[by], at: now });
    this.turnStarted = now;
    if (this.drawOffer === other(by)) this.drawOffer = null;
    this.takebackOffer = null;
    this.checkBoard();
    return null;
  }

  private checkBoard() {
    const c = this.chess;
    if (c.isCheckmate()) this.end = { result: win(other(c.turn())), reason: 'checkmate' };
    else if (c.isStalemate()) this.end = { result: '1/2-1/2', reason: 'stalemate' };
    else if (c.isInsufficientMaterial()) this.end = { result: '1/2-1/2', reason: 'insufficient' };
    else if (c.isThreefoldRepetition()) this.end = { result: '1/2-1/2', reason: 'repetition' };
    else if (c.isDrawByFiftyMoves()) this.end = { result: '1/2-1/2', reason: 'fifty-move' };
  }

  /** Ends the game if the side to move is out of time. */
  flag(now: number): boolean {
    if (!this.ticking || this.remaining(this.turn, now) > 0) return false;
    const loser = this.turn;
    this.clock[loser] = 0;
    this.end = canMate(this.chess.fen(), other(loser)) ? { result: win(other(loser)), reason: 'timeout' } : { result: '1/2-1/2', reason: 'timeout-draw' };
    return true;
  }

  resign(by: Color): boolean {
    if (this.end) return false;
    this.end = this.moves.length < 2 ? { result: null, reason: 'aborted' } : { result: win(other(by)), reason: 'resignation' };
    return true;
  }

  abandon(by: Color): boolean {
    if (this.end) return false;
    if (this.moves.length < 2) this.end = { result: null, reason: 'aborted' };
    else this.end = canMate(this.chess.fen(), other(by)) ? { result: win(other(by)), reason: 'abandonment' } : { result: '1/2-1/2', reason: 'abandonment' };
    return true;
  }

  offerDraw(by: Color): 'offered' | 'agreed' | null {
    if (this.end || this.moves.length < 2) return null;
    if (this.drawOffer === other(by)) {
      this.end = { result: '1/2-1/2', reason: 'agreement' };
      return 'agreed';
    }
    this.drawOffer = by;
    return 'offered';
  }

  /** Takes back to the requesting player's last turn. */
  takeback(by: Color, now: number): 'offered' | 'done' | null {
    if (this.end || !this.moves.some((_, i) => (i % 2 === 0) === (by === 'w'))) return null;
    if (this.takebackOffer !== other(by)) {
      this.takebackOffer = by;
      return 'offered';
    }
    const asker = this.takebackOffer;
    this.takebackOffer = null;
    this.drawOffer = null;
    const n = this.turn === asker ? 2 : 1;
    this.clock[this.turn] = this.remaining(this.turn, now);
    for (let i = 0; i < n && this.moves.length; i++) {
      this.chess.undo();
      this.moves.pop();
    }
    this.turnStarted = now;
    return 'done';
  }
}
