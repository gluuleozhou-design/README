import type { Color, GameResult } from '@tactic/shared/types';
import type { EndReason } from '@tactic/shared/game';
import { REASON_TEXT } from '@tactic/shared/game';

export interface GameRecord {
  id: string; mode: 'ranked' | 'casual' | 'bot' | 'import'; status: string; category: string | null; base: number | null; inc: number | null;
  white: { id: string | null; name: string; rating: number | null; diff: number | null };
  black: { id: string | null; name: string; rating: number | null; diff: number | null };
  bot: { level: string; elo: number; personality: string } | null;
  startFen: string | null; moves: string[]; sans: string[]; clocks: (number | null)[]; plies: number; result: GameResult | null; reason: EndReason | null;
  eco: string | null; opening: string | null; createdAt: string; endedAt: string | null; shared: boolean; you: Color | null; mine: boolean; accuracy: number | null; reviewed?: boolean;
}
export const outcomeFor = (g: { result: string | null }, side: Color | null): 'win' | 'loss' | 'draw' | null =>
  !g.result || !side ? null : g.result === '1/2-1/2' ? 'draw' : (g.result === '1-0') === (side === 'w') ? 'win' : 'loss';
export const resultText = (result: string | null, reason: EndReason | null, you: Color | null): string => {
  if (!result) return reason === 'aborted' ? 'Game aborted' : 'Unfinished';
  const how = reason ? ` ${REASON_TEXT[reason]}` : '';
  if (result === '1/2-1/2') return `Draw${how}`;
  const o = outcomeFor({ result }, you);
  return `${o === 'win' ? 'You won' : o === 'loss' ? 'You lost' : result === '1-0' ? 'White won' : 'Black won'}${how}`;
};

/** A game that only exists in this tab: played as a guest, or not saved because the server was away. */
const LOCAL = 'tactic.localGame';
export const saveLocalGame = (g: GameRecord) => sessionStorage.setItem(LOCAL, JSON.stringify(g));
export const loadLocalGame = (): GameRecord | null => { try { return JSON.parse(sessionStorage.getItem(LOCAL) ?? 'null'); } catch { return null; } };
export const localRecord = (p: Partial<GameRecord> & Pick<GameRecord, 'moves' | 'sans' | 'white' | 'black' | 'you'>): GameRecord => ({
  id: 'local', mode: 'bot', status: 'finished', category: null, base: null, inc: null, bot: null, startFen: null, clocks: [], plies: p.moves.length, result: null, reason: null, eco: null, opening: null,
  createdAt: new Date().toISOString(), endedAt: null, shared: false, mine: true, accuracy: null, ...p,
});
export const side = (name: string, rating: number | null = null) => ({ id: null, name, rating, diff: null });
