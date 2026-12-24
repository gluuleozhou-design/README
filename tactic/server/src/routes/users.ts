import type { FastifyInstance } from 'fastify';
import { BOT_LEVELS } from '@tactic/shared/bots';
import { DEFAULT_RATING, PLACEMENT_GAMES, PROVISIONAL_RD } from '@tactic/shared/glicko2';
import { buildProfile, QUIET } from '@tactic/shared/insights';
import { CATEGORIES } from '@tactic/shared/timeControls';
import { requireUser } from '../auth.ts';
import type { Db, Row } from '../db.ts';
import { getRating, publicRating } from '../ratings.ts';
import { reviewedGames } from './learn.ts';
import { puzzleStreaks } from './puzzles.ts';

const SIDE = `CASE WHEN g.white_id=$1 THEN 'w' WHEN g.black_id=$1 THEN 'b' ELSE g.owner_color END`;
const mean = (xs: number[]) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null);
const outcome = (g: Row): 1 | 0 | 0.5 => (g.result === '1/2-1/2' ? 0.5 : (g.result === '1-0') === (g.side === 'w') ? 1 : 0);

export interface StatFilter { category?: string; days?: number; opponent?: 'human' | 'bot' | 'import'; opening?: string; mode?: 'ranked' | 'casual' }

export async function statistics(db: Db, userId: string, f: StatFilter) {
  const p: unknown[] = [userId];
  const w = [`(g.white_id=$1 OR g.black_id=$1 OR g.owner_id=$1)`, `g.status='finished'`, 'g.result IS NOT NULL'];
  const add = (sql: string, v: unknown) => { p.push(v); w.push(sql.replaceAll('?', `$${p.length}`)); };
  if (f.category) add('g.category=?', f.category);
  if (f.days) add(`g.created_at > now() - ? * interval '1 day'`, f.days);
  if (f.mode) add('g.mode=?', f.mode);
  if (f.opponent === 'human') w.push(`g.mode IN ('ranked','casual')`);
  else if (f.opponent) add('g.mode=?', f.opponent);
  if (f.opening) add(`split_part(g.opening, ':', 1)=?`, f.opening);
  const rows = (await db.q(
    `SELECT g.id, g.mode, g.category, g.base, g.inc, g.result, g.reason, g.opening, g.plies, g.created_at, g.ended_at, g.white_rating, g.black_rating, g.white_name, g.black_name, ${SIDE} AS side, r.accuracy, r.acpl,
            (SELECT count(*)::int FROM jsonb_array_elements(r.facts) x WHERE x->>'cls'='blunder') AS blunders,
            (SELECT count(*)::int FROM jsonb_array_elements(r.facts) x WHERE NOT (x->>'book')::boolean AND jsonb_array_length(x->'found') > 0) AS found,
            (SELECT count(*)::int FROM jsonb_array_elements(r.facts) x WHERE NOT (x->>'book')::boolean AND jsonb_array_length(x->'found') = 0
               AND EXISTS (SELECT 1 FROM jsonb_array_elements_text(x->'missed') t WHERE t NOT IN (${QUIET.map((q) => `'${q}'`).join(',')}))) AS missed,
            jsonb_array_length(r.facts) AS moves, (SELECT sum((x->>'cpl')::numeric)::float FROM jsonb_array_elements(r.facts) x) AS lost
       FROM games g LEFT JOIN reviews r ON r.game_id=g.id AND r.user_id=$1 WHERE ${w.join(' AND ')} ORDER BY g.created_at DESC LIMIT 5000`, p)).filter((g) => g.side);
  const wins = rows.filter((g) => outcome(g) === 1).length;
  const draws = rows.filter((g) => outcome(g) === 0.5).length;
  const reviewed = rows.filter((g) => g.accuracy != null);
  const timed = rows.filter((g) => g.mode !== 'import' && g.ended_at);
  const openings = new Map<string, { name: string; games: number; wins: number; draws: number }>();
  for (const g of rows) if (g.opening) {
    const name = g.opening.split(':')[0];
    const e = openings.get(name) ?? { name, games: 0, wins: 0, draws: 0 };
    e.games++;
    if (outcome(g) === 1) e.wins++;
    if (outcome(g) === 0.5) e.draws++;
    openings.set(name, e);
  }
  const best = rows.filter((g) => outcome(g) === 1 && g.mode !== 'import').map((g) => ({ g, r: g.side === 'w' ? g.black_rating : g.white_rating })).filter((x) => x.r != null).sort((a, b) => b.r - a.r)[0];
  const top = [...reviewed].filter((g) => g.plies >= 30).sort((a, b) => b.accuracy - a.accuracy)[0];
  const by = (key: (g: Row) => string) => {
    const m = new Map<string, { games: number; wins: number; draws: number; losses: number }>();
    for (const g of rows) {
      const e = m.get(key(g)) ?? { games: 0, wins: 0, draws: 0, losses: 0 };
      const o = outcome(g);
      e.games++; if (o === 1) e.wins++; else if (o === 0) e.losses++; else e.draws++;
      m.set(key(g), e);
    }
    return Object.fromEntries(m);
  };
  const moves = reviewed.reduce((s, g) => s + (g.moves ?? 0), 0);
  const chances = reviewed.reduce((s, g) => s + g.found + g.missed, 0);
  return {
    total: rows.length, wins, draws, losses: rows.length - wins - draws, reviewed: reviewed.length,
    winRate: rows.length ? Math.round((wins / rows.length) * 1000) / 10 : null,
    accuracy: mean(reviewed.map((g) => g.accuracy)), acpl: moves ? Math.round(reviewed.reduce((s, g) => s + (g.lost ?? 0), 0) / moves) : null,
    durationSec: mean(timed.map((g) => (new Date(g.ended_at).getTime() - new Date(g.created_at).getTime()) / 1000).filter((x) => x >= 0 && x < 4 * 3600)),
    blundersPerGame: mean(reviewed.map((g) => g.blunders)), tacticsFound: chances ? Math.round((reviewed.reduce((s, g) => s + g.found, 0) / chances) * 100) : null, tacticalChances: chances,
    bestWin: best ? { gameId: best.g.id, opponent: best.g.side === 'w' ? best.g.black_name : best.g.white_name, rating: best.r } : null,
    bestAccuracy: top ? { gameId: top.id, accuracy: top.accuracy } : null,
    byColor: by((g) => g.side), byCategory: by((g) => g.category ?? 'untimed'), byReason: by((g) => g.reason ?? 'unknown'),
    openings: [...openings.values()].sort((a, b) => b.games - a.games).slice(0, 20),
    accuracySeries: reviewed.slice(0, 60).reverse().map((g) => ({ gameId: g.id, at: g.created_at, accuracy: g.accuracy })),
  };
}

export async function achievements(db: Db, userId: string) {
  const [g] = await db.q(`SELECT count(*) FILTER (WHERE mode IN ('ranked','casual'))::int AS online, count(*) FILTER (WHERE mode='ranked')::int AS ranked,
      count(*) FILTER (WHERE mode <> 'import' AND ((white_id=$1 AND result='1-0') OR (black_id=$1 AND result='0-1')))::int AS wins,
      count(*) FILTER (WHERE mode <> 'import' AND reason='checkmate' AND ((white_id=$1 AND result='1-0') OR (black_id=$1 AND result='0-1')))::int AS mates
      FROM games WHERE (white_id=$1 OR black_id=$1) AND status='finished'`, [userId]);
  const bots = new Set((await db.q(`SELECT DISTINCT bot->>'level' AS l FROM games WHERE owner_id=$1 AND mode='bot' AND ((white_id=$1 AND result='1-0') OR (black_id=$1 AND result='0-1'))`, [userId])).map((r) => r.l));
  const [r] = await db.q(`SELECT count(*)::int AS n, max(accuracy) AS top FROM reviews WHERE user_id=$1`, [userId]);
  const [z] = await db.q('SELECT count(*)::int AS n FROM puzzle_attempts WHERE user_id=$1 AND done AND score=1', [userId]);
  const [pr] = await db.q('SELECT count(*)::int AS n FROM practice WHERE user_id=$1 AND box >= 3', [userId]);
  const s = await puzzleStreaks(db, userId);
  const bestBot = BOT_LEVELS.map((l) => l.id).filter((l) => bots.has(l)).length;
  const a = (id: string, title: string, detail: string, value: number, target: number) => ({ id, title, detail, value: Math.min(value, target), target, earned: value >= target });
  return [
    a('first-win', 'First win', 'Win a game', g.wins, 1), a('ten-wins', 'Ten wins', 'Win ten games', g.wins, 10), a('mate', 'Finisher', 'Deliver checkmate five times', g.mates, 5),
    a('ranked', 'On the ladder', 'Finish your placement games in any time control', g.ranked, PLACEMENT_GAMES), a('bots', 'Bot climber', 'Beat bots on four different levels', bestBot, 4),
    a('review', 'Student of the game', 'Review ten games', r.n, 10), a('sharp', 'Sharp', 'Reach 90% accuracy in a reviewed game', Math.floor(r.top ?? 0), 90),
    a('puzzles', 'Pattern hunter', 'Solve 50 puzzles cleanly', z.n, 50), a('streak', 'In rhythm', 'Solve ten puzzles in a row', s.best, 10), a('daily', 'Seven days', 'Solve the daily puzzle seven days running', s.daily, 7),
    a('fixed', 'Lesson learned', 'Master five of your own mistakes', pr.n, 5),
  ];
}

export function userRoutes(app: FastifyInstance, db: Db, counts: () => { online: number; playing: number }) {
  app.get('/api/status', async () => counts());

  app.patch<{ Body: { bio?: string; settings?: Record<string, unknown> } }>('/api/me', {
    schema: { body: { type: 'object', additionalProperties: false, properties: { bio: { type: 'string', maxLength: 280 }, settings: { type: 'object', additionalProperties: true, maxProperties: 30 } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const { bio, settings } = req.body;
    if (settings && JSON.stringify(settings).length > 4000) return reply.code(400).send({ error: 'Settings are too large.' });
    const [r] = await db.q('UPDATE users SET bio=COALESCE($2, bio), settings = settings || COALESCE($3::jsonb, \'{}\'::jsonb) WHERE id=$1 RETURNING bio, settings', [u.id, bio ?? null, settings ? JSON.stringify(settings) : null]);
    return r;
  });

  app.put<{ Body: Buffer }>('/api/me/avatar', { bodyLimit: 200_000 }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const b = req.body;
    // Trust the bytes, not the declared type.
    const type = !Buffer.isBuffer(b) ? null : b.subarray(0, 4).toString('latin1') === 'RIFF' && b.subarray(8, 12).toString('latin1') === 'WEBP' ? 'image/webp' : b[0] === 0x89 && b.subarray(1, 4).toString('latin1') === 'PNG' ? 'image/png' : b[0] === 0xff && b[1] === 0xd8 ? 'image/jpeg' : null;
    if (!type) return reply.code(400).send({ error: 'Use a PNG, JPEG or WebP image.' });
    const [r] = await db.q('UPDATE users SET avatar=$2, avatar_type=$3, avatar_rev=avatar_rev+1 WHERE id=$1 RETURNING avatar_rev', [u.id, b, type]);
    return { avatarRev: r.avatar_rev };
  });
  app.delete('/api/me/avatar', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    await db.q('UPDATE users SET avatar=NULL, avatar_type=NULL, avatar_rev=0 WHERE id=$1', [u.id]);
    return { avatarRev: 0 };
  });
  app.get<{ Params: { id: string } }>('/api/users/:id/avatar', async (req, reply) => {
    const [r] = await db.q('SELECT avatar, avatar_type FROM users WHERE id=$1', [req.params.id]);
    if (!r?.avatar) return reply.code(404).send({ error: 'No picture.' });
    return reply.type(r.avatar_type).header('cache-control', 'public, max-age=86400').header('x-content-type-options', 'nosniff').send(Buffer.from(r.avatar));
  });

  app.get<{ Params: { name: string } }>('/api/users/:name', async (req, reply) => {
    const [t] = await db.q('SELECT id, username, bio, avatar_rev, created_at FROM users WHERE username_key=$1', [req.params.name.toLowerCase()]);
    if (!t) return reply.code(404).send({ error: 'Player not found.' });
    const mine = req.user?.id === t.id;
    const ratings = Object.fromEntries(await Promise.all([...CATEGORIES, 'puzzle'].map(async (c) => [c, publicRating(await getRating(db, t.id, c))])));
    // Others see results against people; bot games, imports and training stay private.
    const s = await statistics(db, t.id, mine ? {} : { opponent: 'human' });
    const recent = await db.q(`SELECT g.id, g.mode, g.category, g.result, g.reason, g.opening, g.white_name, g.black_name, g.white_rating, g.black_rating, g.created_at, g.plies, ${SIDE} AS side FROM games g WHERE (g.white_id=$1 OR g.black_id=$1 OR ($2 AND g.owner_id=$1)) AND g.status='finished' AND ($2 OR g.mode IN ('ranked','casual')) ORDER BY g.created_at DESC LIMIT 10`, [t.id, mine]);
    return {
      id: t.id, username: t.username, bio: t.bio, avatarRev: t.avatar_rev, createdAt: t.created_at, mine, ratings,
      stats: { total: s.total, wins: s.wins, draws: s.draws, losses: s.losses, winRate: s.winRate, accuracy: mine ? s.accuracy : null }, openings: s.openings.slice(0, 5), recent, achievements: await achievements(db, t.id),
    };
  });

  app.get<{ Querystring: StatFilter }>('/api/stats', {
    schema: { querystring: { type: 'object', additionalProperties: false, properties: { category: { type: 'string', maxLength: 20 }, days: { type: 'integer', minimum: 1, maximum: 3650 }, opponent: { enum: ['human', 'bot', 'import'] }, opening: { type: 'string', maxLength: 80 }, mode: { enum: ['ranked', 'casual'] } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const s = await statistics(db, u.id, req.query);
    const ratings = await db.q(`SELECT category, rating, at FROM rating_history WHERE user_id=$1 AND category <> 'puzzle' AND ($2::int IS NULL OR at > now() - $2 * interval '1 day') ORDER BY at`, [u.id, req.query.days ?? null]);
    return { ...s, ratings };
  });

  app.get('/api/ratings', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    return Object.fromEntries(await Promise.all([...CATEGORIES, 'puzzle'].map(async (c) => [c, publicRating(await getRating(db, u.id, c))])));
  });

  app.get<{ Querystring: { category?: string } }>('/api/leaderboard', {
    schema: { querystring: { type: 'object', properties: { category: { enum: [...CATEGORIES], default: 'blitz' } } } },
  }, async (req) => {
    const category = req.query.category ?? 'blitz';
    const rows = await db.q(`SELECT u.id, u.username, u.avatar_rev, r.rating, r.games, r.wins, r.losses, r.draws FROM ratings r JOIN users u ON u.id=r.user_id WHERE r.category=$1 AND r.games >= $2 AND r.rd <= $3 ORDER BY r.rating DESC LIMIT 100`, [category, PLACEMENT_GAMES, PROVISIONAL_RD]);
    return { category, start: DEFAULT_RATING.rating, placement: PLACEMENT_GAMES, players: rows.map((r, i) => ({ rank: i + 1, id: r.id, username: r.username, avatarRev: r.avatar_rev, rating: Math.round(r.rating), games: r.games, wins: r.wins, losses: r.losses, draws: r.draws })) };
  });

  /** Premium: a written performance report built from the same data as the learning profile. */
  app.get('/api/report', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    if (u.plan !== 'premium') return reply.code(402).send({ error: 'Performance reports are part of Premium.' });
    const s = await statistics(db, u.id, {});
    const l = buildProfile(await reviewedGames(db, u.id, 200), { duePractice: 0 });
    const f = (x: number | null, d = 0) => (x == null ? 'n/a' : x.toFixed(d));
    const out = [
      `# Performance report: ${u.username}`, '', `Generated ${new Date().toISOString().slice(0, 10)}. Based on ${s.total} games, ${s.reviewed} of them reviewed.`, '',
      '## Results', '', '| | Games | Won | Drawn | Lost |', '|---|---|---|---|---|', `| All | ${s.total} | ${s.wins} | ${s.draws} | ${s.losses} |`,
      ...Object.entries(s.byColor).map(([c, e]) => `| ${c === 'w' ? 'White' : 'Black'} | ${e.games} | ${e.wins} | ${e.draws} | ${e.losses} |`), ...Object.entries(s.byCategory).map(([c, e]) => `| ${c} | ${e.games} | ${e.wins} | ${e.draws} | ${e.losses} |`), '',
      '## Measures', '', '| Measure | Now | Earlier | Sample |', '|---|---|---|---|', ...l.metrics.map((m) => `| ${m.label} | ${f(m.value, 1)} | ${f(m.previous, 1)} | ${m.sample} |`), '',
      '## Recurring weaknesses', '', ...(l.weaknesses.length ? l.weaknesses.map((x) => `- **${x.title}** (${x.trend}): ${x.detail}`) : ['Not enough reviewed games to say.']), '',
      '## Strengths', '', ...(l.strengths.length ? l.strengths.map((x) => `- **${x.title}**: ${x.detail}`) : ['Not enough reviewed games to say.']), '',
      '## Openings', '', '| Opening | Games | Score |', '|---|---|---|', ...s.openings.map((o) => `| ${o.name} | ${o.games} | ${Math.round(((o.wins + o.draws / 2) / o.games) * 100)}% |`), '',
      '## Training plan', '', ...l.plan.map((t) => `- ${t.title}. ${t.why}`), '',
    ];
    return reply.type('text/markdown; charset=utf-8').header('content-disposition', 'attachment; filename="tactic-report.md"').send(out.join('\n'));
  });
}
