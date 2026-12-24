import { decay, DEFAULT_RATING, isProvisional, update } from '@tactic/shared/glicko2';
import type { Rating } from '@tactic/shared/glicko2';
import type { Queryable } from './db.ts';

export interface RatingRow extends Rating { games: number; wins: number; losses: number; draws: number; updatedAt: Date | null }

export async function getRating(q: Queryable, userId: string, category: string, lock = false): Promise<RatingRow> {
  const [r] = await q.q(`SELECT * FROM ratings WHERE user_id = $1 AND category = $2${lock ? ' FOR UPDATE' : ''}`, [userId, category]);
  if (!r) return { ...DEFAULT_RATING, games: 0, wins: 0, losses: 0, draws: 0, updatedAt: null };
  const idle = (Date.now() - new Date(r.updated_at).getTime()) / 86400000;
  return { ...decay({ rating: r.rating, rd: r.rd, vol: r.vol }, idle), games: r.games, wins: r.wins, losses: r.losses, draws: r.draws, updatedAt: r.updated_at };
}

export async function saveRating(q: Queryable, userId: string, category: string, next: Rating, prev: RatingRow, score: number, gameId: string | null) {
  await q.q(
    `INSERT INTO ratings (user_id, category, rating, rd, vol, games, wins, losses, draws, updated_at) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,now())
     ON CONFLICT (user_id, category) DO UPDATE SET rating=$3, rd=$4, vol=$5, games=$6, wins=$7, losses=$8, draws=$9, updated_at=now()`,
    [userId, category, next.rating, next.rd, next.vol, prev.games + 1, prev.wins + (score === 1 ? 1 : 0), prev.losses + (score === 0 ? 1 : 0), prev.draws + (score === 0.5 ? 1 : 0)]);
  await q.q('INSERT INTO rating_history (user_id, category, rating, game_id) VALUES ($1,$2,$3,$4)', [userId, category, Math.round(next.rating), gameId]);
}

export const publicRating = (r: RatingRow) => ({ rating: Math.round(r.rating), provisional: isProvisional(r), games: r.games, wins: r.wins, losses: r.losses, draws: r.draws });

export interface RatedOutcome { before: number; after: number; provisional: boolean }

/** Applies one ranked result to both players inside the caller's transaction. */
export async function rateGame(q: Queryable, category: string, white: string, black: string, whiteScore: 0 | 0.5 | 1, gameId: string): Promise<Record<'w' | 'b', RatedOutcome>> {
  // Lock in a fixed order so two simultaneous results cannot deadlock.
  const got: Record<string, RatingRow> = {};
  for (const id of [white, black].sort()) got[id] = await getRating(q, id, category, true);
  const w = got[white];
  const b = got[black];
  const w2 = update(w, [{ opponent: b, score: whiteScore }]);
  const b2 = update(b, [{ opponent: w, score: 1 - whiteScore }]);
  await saveRating(q, white, category, w2, w, whiteScore, gameId);
  await saveRating(q, black, category, b2, b, 1 - whiteScore, gameId);
  const out = (p: RatingRow, n: Rating) => ({ before: Math.round(p.rating), after: Math.round(n.rating), provisional: isProvisional({ rd: n.rd, games: p.games + 1 }) });
  return { w: out(w, w2), b: out(b, b2) };
}
