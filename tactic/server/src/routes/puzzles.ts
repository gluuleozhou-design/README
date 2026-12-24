import { readFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { Chess } from 'chess.js';
import type { FastifyInstance } from 'fastify';
import { CONCEPTS } from '@tactic/shared/explain';
import { update } from '@tactic/shared/glicko2';
import { uciToMove } from '@tactic/shared/san';
import { THEMES } from '@tactic/shared/tactics';
import type { Theme } from '@tactic/shared/tactics';
import { newId, requireUser } from '../auth.ts';
import type { Db, Row } from '../db.ts';
import { getRating, publicRating, saveRating } from '../ratings.ts';

interface Puzzle { id: string; fen: string; moves: string[]; rating: number; themes: Theme[]; source: string }
const all: Puzzle[] = gunzipSync(readFileSync(new URL('../../data/puzzles.tsv.gz', import.meta.url))).toString().split('\n').map((l) => {
  const [id, fen, moves, rating, themes, source] = l.split('\t');
  return { id, fen, moves: moves.split(' '), rating: Number(rating), themes: themes.split(',') as Theme[], source };
}).sort((a, b) => a.rating - b.rating);
const byId = new Map(all.map((p) => [p.id, p]));
const byTheme = new Map<string, Puzzle[]>();
for (const p of all) for (const t of p.themes) (byTheme.get(t) ?? byTheme.set(t, []).get(t)!).push(p);
const dailyPool = all.filter((p) => p.rating >= 1200 && p.rating <= 1700 && p.moves.length >= 4);

export const PUZZLE_THEMES = (Object.keys(THEMES) as Theme[]).filter((t) => byTheme.has(t)).map((t) => ({ id: t, name: THEMES[t], count: byTheme.get(t)!.length, about: CONCEPTS[t] }));

const lowerBound = (xs: Puzzle[], r: number) => {
  let lo = 0;
  let hi = xs.length;
  while (lo < hi) { const m = (lo + hi) >> 1; if (xs[m].rating < r) lo = m + 1; else hi = m; }
  return lo;
};
/** Random unseen puzzle near the target rating, widening until one is found. */
function pick(pool: Puzzle[], target: number, seen: Set<string>): Puzzle {
  for (const w of [75, 150, 300, 600, 3000]) {
    const slice = pool.slice(lowerBound(pool, target - w), lowerBound(pool, target + w)).filter((p) => !seen.has(p.id));
    if (slice.length) return slice[Math.floor(Math.random() * slice.length)];
  }
  return pool[Math.floor(Math.random() * pool.length)];
}
export function dailyPuzzle(day: string): Puzzle {
  let h = 2166136261;
  for (const ch of day) h = Math.imul(h ^ ch.charCodeAt(0), 16777619) >>> 0;
  return dailyPool[h % dailyPool.length];
}
export const today = () => new Date().toISOString().slice(0, 10);

/** Per-theme success of the newest 400 finished attempts, optionally only from the last `days`. */
export async function themeRecord(db: Db, userId: string, days = 36500): Promise<Map<Theme, { tried: number; solved: number }>> {
  const rows = await db.q(`SELECT puzzle_id, score FROM puzzle_attempts WHERE user_id=$1 AND done AND ended_at > now() - $2 * interval '1 day' ORDER BY started_at DESC LIMIT 400`, [userId, days]);
  const out = new Map<Theme, { tried: number; solved: number }>();
  for (const r of rows) for (const t of byId.get(r.puzzle_id)?.themes ?? []) {
    const e = out.get(t) ?? { tried: 0, solved: 0 };
    e.tried++;
    if (r.score === 1) e.solved++;
    out.set(t, e);
  }
  return out;
}

/** Chooses a theme for adaptive training: weak themes from puzzles and from the player's own games weigh more. */
async function adaptiveTheme(db: Db, userId: string): Promise<{ theme: Theme; why: string } | null> {
  if (Math.random() < 0.4) return null; // keep some variety, otherwise the theme gives the answer away
  const rec = await themeRecord(db, userId);
  const weights = new Map<Theme, { w: number; why: string }>();
  for (const [t, e] of rec) if (e.tried >= 4 && e.solved / e.tried < 0.65 && byTheme.has(t)) weights.set(t, { w: (0.75 - e.solved / e.tried) * 4, why: `You solve ${Math.round((e.solved / e.tried) * 100)}% of these.` });
  for (const r of await db.q(`SELECT theme, count(*)::int AS n FROM practice WHERE user_id=$1 AND theme IS NOT NULL AND box < 3 GROUP BY theme`, [userId])) {
    if (!byTheme.has(r.theme)) continue;
    const cur = weights.get(r.theme);
    weights.set(r.theme, { w: (cur?.w ?? 0) + Math.min(4, r.n), why: `You missed this ${r.n === 1 ? 'once' : `${r.n} times`} in your own games.` });
  }
  const list = [...weights];
  let x = Math.random() * list.reduce((s, [, v]) => s + v.w, 0);
  for (const [theme, v] of list) if ((x -= v.w) <= 0) return { theme, why: v.why };
  return null;
}

export async function puzzleStreaks(db: Db, userId: string) {
  const rows = await db.q(`SELECT score FROM puzzle_attempts WHERE user_id=$1 AND done AND kind <> 'daily' ORDER BY ended_at DESC LIMIT 1000`, [userId]);
  let current = 0;
  while (current < rows.length && rows[current].score === 1) current++;
  let best = 0;
  let run = 0;
  for (const r of rows) { run = r.score === 1 ? run + 1 : 0; best = Math.max(best, run); }
  const days = new Set((await db.q(`SELECT DISTINCT to_char(daily, 'YYYY-MM-DD') AS d FROM puzzle_attempts WHERE user_id=$1 AND daily IS NOT NULL AND done AND score > 0`, [userId])).map((r) => r.d));
  let daily = 0;
  const d = new Date();
  if (!days.has(today())) d.setUTCDate(d.getUTCDate() - 1);
  while (days.has(d.toISOString().slice(0, 10))) { daily++; d.setUTCDate(d.getUTCDate() - 1); }
  return { current, best, daily };
}

export function puzzleRoutes(app: FastifyInstance, db: Db) {
  app.get('/api/puzzles/themes', async () => ({ themes: PUZZLE_THEMES, total: all.length, source: 'Lichess puzzle database (CC0): positions from real games, verified with Stockfish' }));

  app.get('/api/puzzles/daily', async (req) => {
    const p = dailyPuzzle(today());
    const [mine] = req.user ? await db.q('SELECT done, score FROM puzzle_attempts WHERE user_id=$1 AND daily=$2 ORDER BY started_at LIMIT 1', [req.user.id, today()]) : [];
    const c = new Chess(p.fen);
    c.move(uciToMove(p.moves[0]));
    return { date: today(), fen: c.fen(), rating: p.rating, moves: p.moves.length / 2, done: !!mine?.done, solved: mine ? mine.score === 1 : null };
  });

  app.post<{ Body: { theme?: string; daily?: boolean; level?: number } }>('/api/puzzles/next', {
    schema: { body: { type: 'object', additionalProperties: false, properties: { theme: { type: 'string' }, daily: { type: 'boolean' }, level: { type: 'number', minimum: 400, maximum: 3000 } } } },
  }, async (req, reply) => {
    const u = req.user;
    const { theme, daily, level } = req.body;
    if (theme && !byTheme.has(theme)) return reply.code(400).send({ error: 'Unknown theme.' });
    const rating = u ? await getRating(db, u.id, 'puzzle') : null;
    let p: Puzzle;
    let why: string | null = null;
    if (daily) {
      p = dailyPuzzle(today());
      if (u) {
        const [open] = await db.q('SELECT * FROM puzzle_attempts WHERE user_id=$1 AND daily=$2 ORDER BY started_at LIMIT 1', [u.id, today()]);
        if (open && !open.done && open.progress === 1) return view(open, p, null);
      }
    } else {
      const seen = new Set(u ? (await db.q('SELECT puzzle_id FROM puzzle_attempts WHERE user_id=$1 ORDER BY started_at DESC LIMIT 3000', [u.id])).map((r) => r.puzzle_id as string) : []);
      const focus = !theme && u ? await adaptiveTheme(db, u.id) : null;
      why = focus?.why ?? null;
      const t = theme ?? focus?.theme;
      p = pick(t ? byTheme.get(t)! : all, rating?.rating ?? level ?? 1200, seen);
    }
    const id = newId(16);
    const [row] = await db.q(`INSERT INTO puzzle_attempts (id, user_id, puzzle_id, kind, daily) VALUES ($1,$2,$3,$4,$5) RETURNING *`,
      [id, u?.id ?? null, p.id, daily ? 'daily' : theme ? 'theme' : 'adaptive', daily ? today() : null]);
    return view(row, p, why);
  });

  // The solution stays on the server until the attempt is over.
  const view = (a: Row, p: Puzzle, why: string | null) => ({ attempt: a.id as string, fen: p.fen, setup: p.moves[0], solverMoves: p.moves.length / 2, kind: a.kind as string, why });

  const load = async (id: string, userId: string | null) => {
    const [a] = await db.q('SELECT * FROM puzzle_attempts WHERE id = $1', [id]);
    return a && a.user_id === userId ? { a, p: byId.get(a.puzzle_id)! } : null;
  };
  const finish = async (a: Row, p: Puzzle, userId: string | null, solved: boolean) => {
    const score = solved && !a.mistakes ? (a.hints === 0 ? 1 : a.hints === 1 ? 0.5 : 0) : 0;
    let rating: { before: number; after: number } | null = null;
    const repeat = userId ? await db.q('SELECT 1 FROM puzzle_attempts WHERE user_id=$1 AND puzzle_id=$2 AND done LIMIT 1', [userId, p.id]) : [];
    await db.tx(async (t) => {
      const [row] = await t.q('UPDATE puzzle_attempts SET done=true, score=$2, ended_at=now(), progress=$3 WHERE id=$1 AND NOT done RETURNING id', [a.id, score, p.moves.length]);
      if (!row || !userId || repeat.length) return;
      const prev = await getRating(t, userId, 'puzzle', true);
      const next = update(prev, [{ opponent: { rating: p.rating, rd: 60, vol: 0.06 }, score }]);
      await saveRating(t, userId, 'puzzle', next, prev, score, null);
      rating = { before: Math.round(prev.rating), after: Math.round(next.rating) };
      await t.q('UPDATE puzzle_attempts SET rating_before=$2, rating_after=$3 WHERE id=$1', [a.id, rating.before, rating.after]);
    });
    return {
      done: true, solved, score, rating, puzzleRating: p.rating, themes: p.themes.map((t) => ({ id: t, name: THEMES[t], about: CONCEPTS[t] })),
      solution: p.moves, game: `https://lichess.org/${p.source}`, streaks: userId ? await puzzleStreaks(db, userId) : null,
    };
  };

  app.post<{ Params: { id: string }; Body: { uci: string } }>('/api/puzzles/attempts/:id/move', {
    schema: { body: { type: 'object', required: ['uci'], additionalProperties: false, properties: { uci: { type: 'string', pattern: '^[a-h][1-8][a-h][1-8][qrbn]?$' } } } },
  }, async (req, reply) => {
    const got = await load(req.params.id, req.user?.id ?? null);
    if (!got) return reply.code(404).send({ error: 'Puzzle attempt not found.' });
    const { a, p } = got;
    if (a.done) return reply.code(409).send({ error: 'This puzzle is already finished.' });
    const c = new Chess(p.fen);
    for (const m of p.moves.slice(0, a.progress)) c.move(uciToMove(m));
    try { c.move(uciToMove(req.body.uci)); } catch { return reply.code(400).send({ error: 'Illegal move.' }); }
    // Any checkmate solves the puzzle, even if the database lists a different one.
    if (req.body.uci !== p.moves[a.progress] && !c.isCheckmate()) {
      await db.q('UPDATE puzzle_attempts SET mistakes = mistakes + 1 WHERE id = $1', [a.id]);
      return { ok: false, mistakes: a.mistakes + 1, nudge: nudge(p, a.progress, a.mistakes) };
    }
    if (c.isCheckmate() || a.progress + 2 >= p.moves.length) return { ok: true, ...(await finish(a, p, a.user_id, true)) };
    await db.q('UPDATE puzzle_attempts SET progress = progress + 2 WHERE id = $1', [a.id]);
    return { ok: true, done: false, reply: p.moves[a.progress + 1], left: (p.moves.length - a.progress - 1) / 2 };
  });

  app.post<{ Params: { id: string } }>('/api/puzzles/attempts/:id/hint', async (req, reply) => {
    const got = await load(req.params.id, req.user?.id ?? null);
    if (!got || got.a.done) return reply.code(404).send({ error: 'Puzzle attempt not found.' });
    const { a, p } = got;
    await db.q('UPDATE puzzle_attempts SET hints = hints + 1 WHERE id = $1', [a.id]);
    const t = mainTheme(p);
    if (a.hints === 0) return { level: 1, text: `Theme: ${THEMES[t].toLowerCase()}. ${CONCEPTS[t]}` };
    return { level: 2, text: 'Look at this piece.', square: p.moves[a.progress].slice(0, 2) };
  });

  app.post<{ Params: { id: string } }>('/api/puzzles/attempts/:id/reveal', async (req, reply) => {
    const got = await load(req.params.id, req.user?.id ?? null);
    if (!got || got.a.done) return reply.code(404).send({ error: 'Puzzle attempt not found.' });
    return finish(got.a, got.p, got.a.user_id, false);
  });

  app.get('/api/puzzles/stats', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [t] = await db.q(`SELECT count(*)::int AS tried, count(*) FILTER (WHERE score = 1)::int AS solved FROM puzzle_attempts WHERE user_id=$1 AND done`, [u.id]);
    const history = await db.q(`SELECT id, puzzle_id, score, rating_after, rating_before, ended_at, kind FROM puzzle_attempts WHERE user_id=$1 AND done ORDER BY ended_at DESC LIMIT 40`, [u.id]);
    const rec = await themeRecord(db, u.id);
    return {
      rating: publicRating(await getRating(db, u.id, 'puzzle')), ...t, streaks: await puzzleStreaks(db, u.id),
      themes: [...rec].map(([id, e]) => ({ id, name: THEMES[id], ...e })).sort((a, b) => b.tried - a.tried),
      history: history.map((h) => { const p = byId.get(h.puzzle_id)!; return { id: h.id, score: h.score, delta: h.rating_after != null ? h.rating_after - h.rating_before : null, at: h.ended_at, rating: p.rating, themes: p.themes.slice(0, 3).map((x) => THEMES[x]), fen: p.fen, moves: p.moves }; }),
      ratings: (await db.q(`SELECT rating, at FROM rating_history WHERE user_id=$1 AND category='puzzle' ORDER BY at DESC LIMIT 200`, [u.id])).reverse(),
    };
  });
}

const PRIORITY: Theme[] = ['backRank', 'zwischenzug', 'overload', 'removeDefender', 'deflection', 'attraction', 'trappedPiece', 'skewer', 'doubleCheck', 'discoveredAttack', 'fork', 'pin', 'mate', 'matingAttack', 'promotion', 'hangingPiece', 'defense', 'sacrifice', 'doubleAttack', 'combination', 'endgame'];
const mainTheme = (p: Puzzle) => PRIORITY.find((t) => p.themes.includes(t)) ?? p.themes[0];

/** A nudge after a wrong move. It narrows the search without naming the move. */
function nudge(p: Puzzle, ply: number, before: number): string {
  const c = new Chess(p.fen);
  for (const m of p.moves.slice(0, ply)) c.move(uciToMove(m));
  const m = c.move(uciToMove(p.moves[ply]));
  if (before === 0) return m.san.includes('+') || m.san.includes('#') ? 'Not that one. Is there a forcing move that starts with a check?' : m.captured ? 'Not that one. Look at the captures again, including the ones that seem to lose material.' : 'Not that one. The right move is quiet, but it creates a threat that cannot be met.';
  if (before === 1) return `Think about this idea: ${THEMES[mainTheme(p)].toLowerCase()}.`;
  const name = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' }[m.piece];
  return `The key move is played by a ${name}.`;
}
