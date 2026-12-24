import type { GameEnd } from './game.ts';
import type { Category } from './timeControls.ts';
import type { Color } from './types.ts';

export type GameMode = 'ranked' | 'casual';
export interface PublicPlayer { id: string; name: string; rating: number | null; provisional: boolean }
export interface WireMove { uci: string; san: string; clock: number }

/** Everything a player may know about the game they are in. */
export interface GameSnapshot {
  id: string;
  mode: GameMode;
  tc: string;
  category: Category;
  you: Color;
  white: PublicPlayer;
  black: PublicPlayer;
  startFen: string;
  moves: WireMove[];
  clock: Record<Color, number>;
  ticking: boolean;
  serverNow: number;
  drawOffer: Color | null;
  takebackOffer: Color | null;
  end: GameEnd | null;
  opponentOnline: boolean;
  /** Milliseconds until a disconnected opponent forfeits. */
  forfeitIn: number | null;
  ice: { servers: { urls: string | string[]; username?: string; credential?: string }[]; relayOnly: boolean };
}

export type ClientMessage =
  | { t: 'seek'; tc: string; mode: GameMode; wide: boolean }
  | { t: 'unseek' }
  | { t: 'move'; id: string; uci: string; ply: number }
  | { t: 'resign' | 'draw' | 'draw-decline' | 'takeback' | 'takeback-decline' | 'rematch' | 'rematch-decline' | 'sync'; id: string }
  | { t: 'challenge'; tc: string; color: Color | 'random' }
  | { t: 'challenge-cancel' }
  | { t: 'challenge-accept'; code: string }
  | { t: 'rtc'; id: string; data: RtcSignal }
  | { t: 'pong'; n: number };

export type RtcSignal = { kind: 'offer' | 'answer'; sdp: string } | { kind: 'ice'; candidate: unknown };

export type ServerMessage =
  | { t: 'hello'; online: number; playing: number }
  | { t: 'seeking'; tc: string; mode: GameMode; since: number; window: number; rating: number | null; maxWindow: number; waiting: number }
  | { t: 'unseeked'; reason?: string }
  | { t: 'game'; game: GameSnapshot }
  | { t: 'moved'; id: string; ply: number; move: WireMove; clock: Record<Color, number>; serverNow: number; ticking: boolean }
  | { t: 'rejected'; id: string; reason: string }
  | { t: 'offer'; id: string; drawOffer: Color | null; takebackOffer: Color | null; declined?: 'draw' | 'takeback' }
  | { t: 'presence'; id: string; online: boolean; forfeitIn: number | null }
  | { t: 'ended'; id: string; end: GameEnd; clock: Record<Color, number>; ratings: { before: number; after: number; provisional: boolean } | null }
  | { t: 'rematch'; id: string; by: Color | null; declined?: boolean }
  | { t: 'challenge'; code: string; tc: string }
  | { t: 'challenge-gone'; reason: string }
  | { t: 'rtc'; id: string; data: RtcSignal }
  | { t: 'ping'; n: number }
  | { t: 'error'; message: string };

/** Messages on the WebRTC data channel. They only ever speed up display; the server decides. */
export type PeerMessage = { t: 'move'; ply: number; uci: string } | { t: 'ping'; at: number } | { t: 'pong'; at: number };
