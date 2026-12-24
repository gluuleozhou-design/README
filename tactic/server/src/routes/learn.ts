import { Chess } from 'chess.js';
import type { FastifyInstance } from 'fastify';
import { buildProfile } from '@tactic/shared/insights';
import type { MoveFact, PlanTask, ReviewedGame } from '@tactic/shared/insights';
import { epd, START_FEN, uciToMove } from '@tactic/shared/san';
import { newId, requireUser } from '../auth.ts';
import type { Db, Row } from '../db.ts';
import { explore, openingAt, openingList, openingNames } from '../openings.ts';
import type { Source } from '../openings.ts';
import { themeRecord } from './puzzles.ts';

export const FREE_PLAN_TASKS = 3;
export const FREE_REPERTOIRES = 2;
/** Days until a practised position returns, by how often it was solved in a row. */
const INTERVALS = [0, 1, 4, 12, 35, 90];

export async function reviewedGames(db: Db, userId: string, limit = 60): Promise<ReviewedGame[]> {
  const rows = await db.q(`SELECT r.game_id, r.color, r.accuracy, r.facts, g.base, g.opening, g.result, g.created_at FROM reviews r JOIN games g ON g.id = r.game_id WHERE r.user_id=$1 ORDER BY g.created_at DESC LIMIT $2`, [userId, limit]);
  return rows.map((r) => ({
    gameId: r.game_id, date: new Date(r.created_at).toISOString(), color: r.color, base: r.base, opening: r.opening, accuracy: r.accuracy, facts: r.facts as MoveFact[],
    score: r.result === '1/2-1/2' ? 0.5 : r.result ? (((r.result === '1-0') === (r.color === 'w') ? 1 : 0) as 0 | 1) : null,
  }));
}

export function learnRoutes(app: FastifyInstance, db: Db) {
  const progress = async (userId: string, plan: PlanTask[]) => {
    const week = `now() - interval '7 days'`;
    const rec = await themeRecord(db, userId, 7);
    const [pr] = await db.q(`SELECT count(*)::int AS n FROM practice WHERE user_id=$1 AND last_at > ${week} AND box > 0`, [userId]);
    const bots = await db.q(`SELECT bot->>'personality' AS p, count(*)::int AS n FROM games WHERE owner_id=$1 AND mode='bot' AND ended_at > ${week} GROUP BY 1`, [userId]);
    const [drill] = await db.q(`SELECT count(*)::int AS n FROM repertoire_moves m JOIN repertoires r ON r.id = m.repertoire_id WHERE r.user_id=$1 AND m.known > 0`, [userId]);
    return plan.map((t) => ({ ...t, done: Math.min(t.target, t.kind === 'puzzles' ? rec.get(t.theme)?.solved ?? 0 : t.kind === 'practice' ? pr.n : t.kind === 'bot' ? bots.find((b) => b.p === t.personality)?.n ?? 0 : t.kind === 'opening' ? (drill.n > 0 ? 1 : 0) : 0) }));
  };

  app.get('/api/learn', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [due] = await db.q('SELECT count(*)::int AS n FROM practice WHERE user_id=$1 AND due_at <= now()', [u.id]);
    const profile = buildProfile(await reviewedGames(db, u.id), { duePractice: due.n });
    const plan = await progress(u.id, u.plan === 'premium' ? profile.plan : profile.plan.slice(0, FREE_PLAN_TASKS));
    const [open] = await db.q(`SELECT count(*)::int AS n FROM games g WHERE (white_id=$1 OR black_id=$1 OR owner_id=$1) AND status='finished' AND plies >= 10 AND NOT EXISTS (SELECT 1 FROM reviews r WHERE r.game_id=g.id AND r.user_id=$1)`, [u.id]);
    const history = await db.q(`SELECT category, rating, at FROM rating_history WHERE user_id=$1 ORDER BY at`, [u.id]);
    return { ...profile, plan, lockedTasks: u.plan === 'premium' ? 0 : Math.max(0, profile.plan.length - FREE_PLAN_TASKS), due: due.n, unreviewed: open.n, history };
  });

  // ——— practice on the player's own mistakes ———

  app.get<{ Querystring: { game?: string; all?: string } }>('/api/practice', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const { game, all } = req.query;
    const rows = await db.q(
      `SELECT p.*, g.white_name, g.black_name, g.created_at AS played_at FROM practice p JOIN games g ON g.id = p.game_id
        WHERE p.user_id=$1 AND ($2::text IS NULL OR p.game_id=$2) AND ($3 OR p.due_at <= now()) ORDER BY p.due_at LIMIT 50`, [u.id, game ?? null, !!game || all === '1']);
    return { items: rows.map((r: Row) => ({ id: r.id, gameId: r.game_id, ply: r.ply, fen: r.fen, line: r.line, best: r.best, played: r.played, theme: r.theme, box: r.box, dueAt: r.due_at, game: `${r.white_name} – ${r.black_name}`, playedAt: r.played_at })) };
  });
  app.post<{ Params: { id: string }; Body: { solved: boolean } }>('/api/practice/:id', {
    schema: { body: { type: 'object', required: ['solved'], additionalProperties: false, properties: { solved: { type: 'boolean' } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [p] = await db.q('SELECT box FROM practice WHERE id=$1 AND user_id=$2', [req.params.id, u.id]);
    if (!p) return reply.code(404).send({ error: 'Position not found.' });
    const box = req.body.solved ? Math.min(INTERVALS.length - 1, p.box + 1) : 0;
    const days = req.body.solved ? INTERVALS[box] : 0.01;
    await db.q(`UPDATE practice SET box=$2, last_at=now(), due_at = now() + $3 * interval '1 day' WHERE id=$1`, [req.params.id, box, days]);
    return { box, nextInDays: Math.round(days) };
  });

  // ——— openings ———

  app.get('/api/openings/names', async (_req, reply) => reply.header('cache-control', 'public, max-age=604800').send(openingNames()));
  app.get('/api/openings/list', async (_req, reply) => reply.header('cache-control', 'public, max-age=604800').send(openingList));
  app.get<{ Querystring: { fen: string; source?: Source } }>('/api/openings/explore', {
    schema: { querystring: { type: 'object', required: ['fen'], properties: { fen: { type: 'string', maxLength: 100 }, source: { enum: ['masters', 'players'], default: 'masters' } } } },
  }, async (req, reply) => {
    try { return explore(req.query.fen, req.query.source ?? 'masters'); } catch { return reply.code(400).send({ error: 'Invalid position.' }); }
  });

  app.get('/api/repertoires', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const reps = await db.q('SELECT id, name, color FROM repertoires WHERE user_id=$1 ORDER BY created_at', [u.id]);
    const moves = await db.q('SELECT m.* FROM repertoire_moves m JOIN repertoires r ON r.id=m.repertoire_id WHERE r.user_id=$1', [u.id]);
    return { repertoires: reps.map((r) => ({ ...r, moves: moves.filter((m) => m.repertoire_id === r.id).map(({ epd: e, uci, san, seen, known }) => ({ epd: e, uci, san, seen, known })) })), limit: u.plan === 'premium' ? null : FREE_REPERTOIRES };
  });
  app.post<{ Body: { name: string; color: 'w' | 'b' } }>('/api/repertoires', {
    schema: { body: { type: 'object', required: ['name', 'color'], additionalProperties: false, properties: { name: { type: 'string', minLength: 1, maxLength: 60 }, color: { enum: ['w', 'b'] } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [n] = await db.q('SELECT count(*)::int AS n FROM repertoires WHERE user_id=$1', [u.id]);
    if (u.plan !== 'premium' && n.n >= FREE_REPERTOIRES) return reply.code(402).send({ error: `The free plan includes ${FREE_REPERTOIRES} repertoires. Premium has no limit.` });
    const id = newId(10);
    await db.q('INSERT INTO repertoires (id, user_id, name, color) VALUES ($1,$2,$3,$4)', [id, u.id, req.body.name.trim(), req.body.color]);
    return { id };
  });
  const own = async (id: string, userId: string) => (await db.q('SELECT * FROM repertoires WHERE id=$1 AND user_id=$2', [id, userId]))[0];
  app.delete<{ Params: { id: string } }>('/api/repertoires/:id', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const rows = await db.q('DELETE FROM repertoires WHERE id=$1 AND user_id=$2 RETURNING id', [req.params.id, u.id]);
    return rows.length ? { ok: true } : reply.code(404).send({ error: 'Repertoire not found.' });
  });
  app.post<{ Params: { id: string }; Body: { moves: string[] } }>('/api/repertoires/:id/line', {
    schema: { body: { type: 'object', required: ['moves'], additionalProperties: false, properties: { moves: { type: 'array', minItems: 1, maxItems: 50, items: { type: 'string', maxLength: 5 } } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const rep = await own(req.params.id, u.id);
    if (!rep) return reply.code(404).send({ error: 'Repertoire not found.' });
    const c = new Chess();
    const rows: [string, string, string][] = [];
    try { for (const m of req.body.moves) { const key = epd(c.fen()); const mv = c.move(uciToMove(m)); rows.push([key, m, mv.san]); } } catch { return reply.code(400).send({ error: 'The line contains an illegal move.' }); }
    await db.tx(async (t) => {
      for (const [i, [key, uci, san]] of rows.entries()) {
        // One answer per position for the player's own side: a new choice replaces the old one.
        if ((i % 2 === 0) === (rep.color === 'w')) await t.q('DELETE FROM repertoire_moves WHERE repertoire_id=$1 AND epd=$2 AND uci<>$3', [rep.id, key, uci]);
        await t.q('INSERT INTO repertoire_moves (repertoire_id, epd, uci, san) VALUES ($1,$2,$3,$4) ON CONFLICT DO NOTHING', [rep.id, key, uci, san]);
      }
    });
    return { added: rows.length };
  });
  app.delete<{ Params: { id: string }; Body: { epd: string; uci: string } }>('/api/repertoires/:id/line', {
    schema: { body: { type: 'object', required: ['epd', 'uci'], additionalProperties: false, properties: { epd: { type: 'string', maxLength: 90 }, uci: { type: 'string', maxLength: 5 } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    if (!(await own(req.params.id, u.id))) return reply.code(404).send({ error: 'Repertoire not found.' });
    await db.q('DELETE FROM repertoire_moves WHERE repertoire_id=$1 AND epd=$2 AND uci=$3', [req.params.id, req.body.epd, req.body.uci]);
    return { ok: true };
  });
  app.post<{ Params: { id: string }; Body: { epd: string; uci: string; correct: boolean } }>('/api/repertoires/:id/drill', {
    schema: { body: { type: 'object', required: ['epd', 'uci', 'correct'], additionalProperties: false, properties: { epd: { type: 'string', maxLength: 90 }, uci: { type: 'string', maxLength: 5 }, correct: { type: 'boolean' } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    if (!(await own(req.params.id, u.id))) return reply.code(404).send({ error: 'Repertoire not found.' });
    await db.q(`UPDATE repertoire_moves SET seen=seen+1, known=CASE WHEN $4 THEN known+1 ELSE 0 END WHERE repertoire_id=$1 AND epd=$2 AND uci=$3`, [req.params.id, req.body.epd, req.body.uci, req.body.correct]);
    return { ok: true };
  });

  /** Where recent games left the repertoire, and which openings score well or badly. */
  app.get('/api/openings/report', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const games = await db.q(`SELECT g.id, g.moves, g.start_fen, g.result, g.opening, g.created_at, r.facts, CASE WHEN white_id=$1 THEN 'w' WHEN black_id=$1 THEN 'b' ELSE owner_color END AS side FROM games g LEFT JOIN reviews r ON r.game_id=g.id AND r.user_id=$1 WHERE (white_id=$1 OR black_id=$1 OR owner_id=$1) AND status='finished' ORDER BY created_at DESC LIMIT 200`, [u.id]);
    const book = await db.q('SELECT m.epd, m.uci, m.san, r.color, r.name FROM repertoire_moves m JOIN repertoires r ON r.id=m.repertoire_id WHERE r.user_id=$1', [u.id]);
    const deviations: { gameId: string; ply: number; fen: string; played: string; expected: string; repertoire: string; opening: string | null }[] = [];
    const mistakes: { gameId: string; ply: number; san: string; best: string | null; cls: string; opening: string }[] = [];
    const table = new Map<string, { opening: string; color: string; games: number; score: number; acc: number[] }>();
    for (const g of games) {
      if (!g.side || g.start_fen || !g.moves) continue;
      if (g.opening) {
        const name = g.opening.split(':')[0];
        const k = `${name}|${g.side}`;
        const e = table.get(k) ?? { opening: name, color: g.side, games: 0, score: 0, acc: [] as number[] };
        if (g.result) { e.games++; e.score += g.result === '1/2-1/2' ? 0.5 : (g.result === '1-0') === (g.side === 'w') ? 1 : 0; }
        const early = ((g.facts ?? []) as MoveFact[]).filter((f) => f.ply < 24);
        if (early.length) e.acc.push(early.reduce((s, f) => s + f.acc, 0) / early.length);
        table.set(k, e);
        for (const f of early) if (f.loss >= 8 && f.ply < 20 && mistakes.length < 12) mistakes.push({ gameId: g.id, ply: f.ply, san: f.san, best: f.best ?? null, cls: f.cls, opening: g.opening });
      }
      const mine = book.filter((b) => b.color === g.side);
      if (!mine.length || deviations.length >= 12) continue;
      const c = new Chess(START_FEN);
      for (const [i, m] of (g.moves as string).split(' ').slice(0, 40).entries()) {
        const at = mine.filter((b) => b.epd === epd(c.fen()));
        const fen = c.fen();
        const san = c.move(uciToMove(m)).san;
        if ((i % 2 === 0) !== (g.side === 'w')) continue;
        if (!at.length) break;
        if (!at.some((b) => b.uci === m)) { deviations.push({ gameId: g.id, ply: i, fen, played: san, expected: at[0].san, repertoire: at[0].name, opening: openingAt(fen)?.name ?? g.opening }); break; }
      }
    }
    const record = [...table.values()].filter((t) => t.games).map((t) => ({ opening: t.opening, color: t.color, games: t.games, score: Math.round((t.score / t.games) * 100), accuracy: t.acc.length ? Math.round(t.acc.reduce((a, b) => a + b, 0) / t.acc.length) : null })).sort((a, b) => b.games - a.games);
    return { record, deviations, mistakes };
  });
}
