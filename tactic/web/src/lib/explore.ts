import { epd } from '@tactic/shared/san';
import { get } from './api';

export type Source = 'masters' | 'players';
export interface ExploreMove { san: string; uci: string; white: number; draws: number; black: number; total: number; opening: { eco: string; name: string } | null }
export interface Explore { source: { games: number; label: string; origin: string }; opening: { eco: string; name: string } | null; total: number; moves: ExploreMove[] }
const memo = new Map<string, Promise<Explore>>();
export function exploreAt(fen: string, source: Source): Promise<Explore> {
  const k = `${source}|${epd(fen)}`;
  let p = memo.get(k);
  if (!p) {
    p = get<Explore>(`/api/openings/explore?source=${source}&fen=${encodeURIComponent(fen)}`);
    memo.set(k, p);
    p.catch(() => memo.delete(k));
  }
  return p;
}
