import { Chess } from 'chess.js';
import type { FastifyInstance } from 'fastify';
import { BOT_LEVELS, PERSONALITIES } from '@tactic/shared/bots';
import { canMate } from '@tactic/shared/game';
import { isTactic } from '@tactic/shared/insights';
import type { MoveFact } from '@tactic/shared/insights';
import { START_FEN, uciToMove } from '@tactic/shared/san';
import type { Theme } from '@tactic/shared/tactics';
import { THEMES } from '@tactic/shared/tactics';
import { categorise } from '@tactic/shared/timeControls';
import { newId, requireUser } from '../auth.ts';
import type { User } from '../auth.ts';
import type { Db, Row } from '../db.ts';
import { identify } from '../openings.ts';

export const publicGame = (g: Row, viewer: string | null) => ({
  id: g.id, mode: g.mode, status: g.status, category: g.category, base: g.base, inc: g.inc,
  white: { id: g.white_id, name: g.white_name, rating: g.white_rating, diff: g.white_diff },
  black: { id: g.black_id, name: g.black_name, rating: g.black_rating, diff: g.black_diff },
  bot: g.bot, startFen: g.start_fen, moves: g.moves ? g.moves.split(' ') : [], sans: g.sans ? g.sans.split(' ') : [], clocks: g.clocks, plies: g.plies,
  result: g.result, reason: g.reason, eco: g.eco, opening: g.opening, createdAt: g.created_at, endedAt: g.ended_at, shared: g.shared,
  you: viewer ? (g.white_id === viewer ? 'w' : g.black_id === viewer ? 'b' : g.owner_id === viewer ? g.owner_color : null) : null,
  mine: !!viewer && [g.white_id, g.black_id, g.owner_id].includes(viewer),
  accuracy: g.accuracy ?? null, reviewed: g.reviewed ?? undefined,
});

const canSee = (g: Row, viewer: string | null) => g.status !== 'active' && (g.shared || g.mode === 'ranked' || g.mode === 'casual' || (!!viewer && [g.white_id, g.black_id, g.owner_id].includes(viewer)));

/** Replays UCI moves. Returns null when any move is illegal. */
function replay(ucis: string[], startFen: string | null): Chess | null {
  try {
    const c = new Chess(startFen ?? START_FEN);
    for (const u of ucis) c.move(uciToMove(u));
    return c;
  } catch {
    return null;
  }
}

export function toPgn(g: Row): string {
  const c = new Chess(g.start_fen ?? START_FEN);
  const tag = (k: string, v: unknown) => v != null && c.setHeader(k, String(v));
  tag('Event', g.mode === 'ranked' ? `TACTIC ranked ${g.category}` : g.mode === 'bot' ? 'TACTIC bot game' : g.mode === 'import' ? 'Imported game' : 'TACTIC casual game');
  tag('Site', 'TACTIC');
  tag('Date', new Date(g.created_at).toISOString().slice(0, 10).replaceAll('-', '.'));
  tag('White', g.white_name); tag('Black', g.black_name); tag('Result', g.result ?? '*');
  tag('WhiteElo', g.white_rating); tag('BlackElo', g.black_rating); tag('ECO', g.eco); tag('Opening', g.opening);
  if (g.base != null) tag('TimeControl', `${g.base}+${g.inc}`);
  if (g.start_fen) { tag('SetUp', '1'); tag('FEN', g.start_fen); }
  const clk = (ms: number) => { const s = Math.max(0, Math.round(ms / 1000)); return `[%clk ${Math.floor(s / 3600)}:${String(Math.floor(s / 60) % 60).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}]`; };
  (g.moves ? (g.moves as string).split(' ') : []).forEach((u, i) => {
    c.move(uciToMove(u));
    if (g.base != null && g.clocks?.[i] != null) c.setComment(clk(g.clocks[i]));
  });
  return c.pgn({ maxWidth: 100 });
}

const SELECT = `SELECT g.*, r.accuracy, (r.game_id IS NOT NULL) AS reviewed FROM games g LEFT JOIN reviews r ON r.game_id = g.id AND r.user_id = $1`;
const MINE = `(g.white_id = $1 OR g.black_id = $1 OR g.owner_id = $1)`;

export function gameRoutes(app: FastifyInstance, db: Db) {
  app.get<{ Querystring: { mode?: string; category?: string; result?: string; opening?: string; before?: string; limit?: number } }>('/api/games', {
    schema: { querystring: { type: 'object', properties: { mode: { type: 'string' }, category: { type: 'string' }, result: { type: 'string', enum: ['win', 'loss', 'draw'] }, opening: { type: 'string', maxLength: 80 }, before: { type: 'string', format: 'date-time' }, limit: { type: 'integer', minimum: 1, maximum: 50, default: 20 } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const p: unknown[] = [u.id];
    const w = [MINE, `g.status = 'finished'`];
    const add = (sql: string, v: unknown) => { p.push(v); w.push(sql.replaceAll('?', `$${p.length}`)); };
    const { mode, category, result, opening, before, limit } = req.query;
    if (mode) add('g.mode = ?', mode);
    if (category) add('g.category = ?', category);
    if (opening) add('g.opening ILIKE ?', `%${opening.replace(/[%_\\]/g, '\\$&')}%`);
    if (before) add('g.created_at < ?', before);
    const side = `CASE WHEN g.white_id = $1 THEN 'w' WHEN g.black_id = $1 THEN 'b' ELSE g.owner_color END`;
    if (result === 'draw') w.push(`g.result = '1/2-1/2'`);
    else if (result) w.push(`((${side} = 'w' AND g.result = '${result === 'win' ? '1-0' : '0-1'}') OR (${side} = 'b' AND g.result = '${result === 'win' ? '0-1' : '1-0'}'))`);
    p.push((limit ?? 20) + 1);
    const rows = await db.q(`${SELECT} WHERE ${w.join(' AND ')} ORDER BY g.created_at DESC LIMIT $${p.length}`, p);
    const more = rows.length > (limit ?? 20);
    return { games: rows.slice(0, limit ?? 20).map((g) => publicGame(g, u.id)), more };
  });

  const load = async (id: string, u: User | null) => {
    const [g] = await db.q(`${SELECT} WHERE g.id = $2`, [u?.id ?? '', id]);
    return g && canSee(g, u?.id ?? null) ? g : null;
  };
  app.get<{ Params: { id: string } }>('/api/games/:id', async (req, reply) => {
    const g = await load(req.params.id, req.user);
    return g ? publicGame(g, req.user?.id ?? null) : reply.code(404).send({ error: 'Game not found.' });
  });
  app.get<{ Params: { id: string } }>('/api/games/:id/pgn', async (req, reply) => {
    const g = await load(req.params.id, req.user);
    if (!g) return reply.code(404).send({ error: 'Game not found.' });
    return reply.type('application/x-chess-pgn').header('content-disposition', `attachment; filename="tactic-${g.id}.pgn"`).send(toPgn(g));
  });
  app.post<{ Params: { id: string } }>('/api/games/:id/share', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const rows = await db.q(`UPDATE games g SET shared = true WHERE g.id = $2 AND ${MINE} AND g.status = 'finished' RETURNING g.id`, [u.id, req.params.id]);
    return rows.length ? { ok: true } : reply.code(404).send({ error: 'Game not found.' });
  });
  app.delete<{ Params: { id: string } }>('/api/games/:id', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    // Games against people belong to both players, so only solo games can be removed.
    const rows = await db.q(`DELETE FROM games WHERE id = $1 AND owner_id = $2 AND mode IN ('bot','import') RETURNING id`, [req.params.id, u.id]);
    return rows.length ? { ok: true } : reply.code(404).send({ error: 'Only bot games and imported games can be deleted.' });
  });

  const uciList = { type: 'array', minItems: 1, maxItems: 600, items: { type: 'string', pattern: '^[a-h][1-8][a-h][1-8][qrbn]?$' } } as const;
  const insert = async (u: User, g: { mode: 'bot' | 'import'; ucis: string[]; startFen: string | null; result: string | null; reason: string | null; color: string | null; white: string; black: string; wr: number | null; br: number | null; base: number | null; inc: number | null; clocks: (number | null)[]; bot: unknown; date?: string }) => {
    const c = replay(g.ucis, g.startFen)!;
    const o = identify(g.ucis, g.startFen);
    const id = newId(10);
    await db.q(
      `INSERT INTO games (id, mode, status, category, base, inc, white_id, black_id, white_name, black_name, white_rating, black_rating, owner_id, owner_color, bot, start_fen, moves, sans, clocks, plies, result, reason, eco, opening, created_at, ended_at)
       VALUES ($1,$2,'finished',$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19,$20,$21,$22,$23,COALESCE($24::timestamptz, now()),now())`,
      [id, g.mode, g.base != null ? categorise(g.base, g.inc ?? 0) : null, g.base, g.inc, g.mode === 'bot' && g.color === 'w' ? u.id : null, g.mode === 'bot' && g.color === 'b' ? u.id : null,
        g.white.slice(0, 60), g.black.slice(0, 60), g.wr, g.br, u.id, g.color, g.bot ? JSON.stringify(g.bot) : null, g.startFen, g.ucis.join(' '), c.history().join(' '), JSON.stringify(g.clocks), g.ucis.length,
        g.result, g.reason, o?.eco ?? null, o?.name ?? null, g.date ?? null]);
    return id;
  };

  app.post<{ Body: { moves: string[]; clocks?: number[]; startFen?: string; color: 'w' | 'b'; level: string; elo: number; personality: string; base?: number; inc?: number; end: 'board' | 'resign' | 'timeout' | 'draw'; loser?: 'w' | 'b'; startedAt: string } }>('/api/games/bot', {
    schema: { body: { type: 'object', required: ['moves', 'color', 'level', 'elo', 'personality', 'end', 'startedAt'], additionalProperties: false, properties: {
      moves: uciList, clocks: { type: 'array', maxItems: 600, items: { type: 'number' } }, startFen: { type: 'string', maxLength: 100 }, color: { enum: ['w', 'b'] }, level: { type: 'string', maxLength: 20 }, elo: { type: 'integer', minimum: 100, maximum: 4000 },
      personality: { enum: Object.keys(PERSONALITIES) }, base: { type: 'integer', minimum: 0, maximum: 10800 }, inc: { type: 'integer', minimum: 0, maximum: 180 }, end: { enum: ['board', 'resign', 'timeout', 'draw'] }, loser: { enum: ['w', 'b'] }, startedAt: { type: 'string', format: 'date-time' } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const b = req.body;
    const c = replay(b.moves, b.startFen ?? null);
    if (!c) return reply.code(400).send({ error: 'The game contains an illegal move.' });
    let result: string;
    let reason: string;
    if (b.end === 'board') {
      if (!c.isGameOver()) return reply.code(400).send({ error: 'The game is not over on the board.' });
      result = c.isCheckmate() ? (c.turn() === 'w' ? '0-1' : '1-0') : '1/2-1/2';
      reason = c.isCheckmate() ? 'checkmate' : c.isStalemate() ? 'stalemate' : c.isInsufficientMaterial() ? 'insufficient' : c.isThreefoldRepetition() ? 'repetition' : 'fifty-move';
    } else if (b.end === 'draw') [result, reason] = ['1/2-1/2', 'agreement'];
    else {
      if (!b.loser) return reply.code(400).send({ error: 'Missing loser.' });
      const draw = b.end === 'timeout' && !canMate(c.fen(), b.loser === 'w' ? 'b' : 'w');
      result = draw ? '1/2-1/2' : b.loser === 'w' ? '0-1' : '1-0';
      reason = b.end === 'resign' ? 'resignation' : draw ? 'timeout-draw' : 'timeout';
    }
    const lvl = BOT_LEVELS.find((l) => l.id === b.level);
    const name = `${lvl?.name ?? 'Custom'} bot`;
    const you = b.color === 'w';
    const id = await insert(u, { mode: 'bot', ucis: b.moves, startFen: b.startFen ?? null, result, reason, color: b.color, white: you ? u.username : name, black: you ? name : u.username, wr: you ? null : b.elo, br: you ? b.elo : null, base: b.base ?? null, inc: b.inc ?? null, clocks: b.clocks ?? [], bot: { level: b.level, elo: b.elo, personality: b.personality }, date: b.startedAt });
    return { id, result, reason };
  });

  app.post<{ Body: { pgn: string; color?: 'w' | 'b' | null } }>('/api/games/import', {
    schema: { body: { type: 'object', required: ['pgn'], additionalProperties: false, properties: { pgn: { type: 'string', minLength: 4, maxLength: 60000 }, color: { type: ['string', 'null'], enum: ['w', 'b', null] } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const c = new Chess();
    try { c.loadPgn(req.body.pgn); } catch { return reply.code(400).send({ error: 'This PGN could not be read. Check that it contains one complete game.' }); }
    const hist = c.history({ verbose: true });
    if (!hist.length) return reply.code(400).send({ error: 'This PGN has no moves.' });
    if (hist.length > 600) return reply.code(400).send({ error: 'This game is too long to import.' });
    const h = c.getHeaders();
    const byFen = new Map(c.getComments().map((x) => [x.fen, x.comment ?? '']));
    const clocks = hist.map((m) => { const k = byFen.get(m.after)?.match(/\[%clk (\d+):(\d+):(\d+(?:\.\d+)?)\]/); return k ? Math.round((Number(k[1]) * 3600 + Number(k[2]) * 60 + Number(k[3])) * 1000) : null; });
    const tc = h.TimeControl?.match(/^(\d+)(?:\+(\d+))?$/);
    const num = (x?: string | null) => (x && /^\d{3,4}$/.test(x) ? Number(x) : null);
    const date = h.Date && /^\d{4}\.\d{2}\.\d{2}$/.test(h.Date) && !Number.isNaN(Date.parse(h.Date.replaceAll('.', '-'))) ? h.Date.replaceAll('.', '-') : undefined;
    const name = (s: string | null | undefined, d: string) => (s && s !== '?' ? s : d);
    const id = await insert(u, { mode: 'import', ucis: hist.map((m) => m.lan), startFen: h.FEN ?? null, result: ['1-0', '0-1', '1/2-1/2'].includes(h.Result ?? '') ? h.Result! : null, reason: null, color: req.body.color ?? null, white: name(h.White, 'White'), black: name(h.Black, 'Black'), wr: num(h.WhiteElo), br: num(h.BlackElo), base: tc ? Number(tc[1]) : null, inc: tc ? Number(tc[2] ?? 0) : null, clocks: clocks.some((x) => x != null) ? clocks : [], bot: null, date });
    return { id };
  });

  // ——— reviews ———

  app.get<{ Params: { id: string } }>('/api/games/:id/review', async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [r] = await db.q('SELECT mode, evals FROM reviews WHERE game_id=$1 AND user_id=$2', [req.params.id, u.id]);
    return r ?? reply.code(404).send({ error: 'Not reviewed yet.' });
  });

  /**
   * Reviews are computed by Stockfish in the player's browser and only feed that
   * player's own learning profile; they never influence ratings.
   */
  app.put<{ Params: { id: string }; Body: { color: 'w' | 'b'; mode: string; accuracy: number | null; acpl: number | null; facts: MoveFact[]; evals: unknown[] } }>('/api/games/:id/review', {
    bodyLimit: 3_000_000,
    schema: { body: { type: 'object', required: ['color', 'mode', 'facts', 'evals'], additionalProperties: false, properties: {
      color: { enum: ['w', 'b'] }, mode: { enum: ['quick', 'deep', 'maximum'] }, accuracy: { type: ['number', 'null'], minimum: 0, maximum: 100 }, acpl: { type: ['integer', 'null'], minimum: 0, maximum: 2000 }, evals: { type: 'array', maxItems: 601 },
      facts: { type: 'array', maxItems: 301, items: { type: 'object', required: ['ply', 'san', 'cls', 'loss', 'cpl', 'acc', 'phase', 'piece', 'win', 'missed', 'allowed', 'found'], properties: {
        ply: { type: 'integer', minimum: 0 }, san: { type: 'string', maxLength: 10 }, cls: { type: 'string', maxLength: 14 }, loss: { type: 'number', minimum: 0, maximum: 100 }, cpl: { type: 'number' }, acc: { type: 'number' }, phase: { enum: ['opening', 'middlegame', 'endgame'] }, piece: { enum: ['p', 'n', 'b', 'r', 'q', 'k'] }, win: { type: 'number' },
        missed: { type: 'array', maxItems: 20, items: { enum: Object.keys(THEMES) } }, allowed: { type: 'array', maxItems: 20, items: { enum: Object.keys(THEMES) } }, found: { type: 'array', maxItems: 20, items: { enum: Object.keys(THEMES) } },
        clock: { type: ['number', 'null'] }, book: { type: 'boolean' }, line: { type: 'array', maxItems: 8, items: { type: 'string', maxLength: 5 } }, fen: { type: 'string', maxLength: 100 }, best: { type: 'string', maxLength: 10 } } } } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [g] = await db.q(`SELECT * FROM games g WHERE id=$2 AND ${MINE} AND status='finished'`, [u.id, req.params.id]);
    if (!g) return reply.code(404).send({ error: 'Game not found.' });
    const b = req.body;
    const ucis = (g.moves as string).split(' ');
    const mySide = g.white_id === u.id ? 'w' : g.black_id === u.id ? 'b' : g.owner_color;
    if (b.evals.length !== ucis.length + 1) return reply.code(400).send({ error: 'The review does not match this game.' });
    if (mySide && mySide !== b.color) return reply.code(400).send({ error: 'The review is for the other side.' });
    const c = new Chess(g.start_fen ?? START_FEN);
    const fens = ucis.map((x) => { const f = c.fen(); c.move(uciToMove(x)); return f; });
    const sans = c.history();
    if (b.facts.some((f) => sans[f.ply] !== f.san)) return reply.code(400).send({ error: 'The review does not match this game.' });
    await db.tx(async (t) => {
      if (!mySide) await t.q('UPDATE games SET owner_color=$2 WHERE id=$1 AND owner_id=$3', [g.id, b.color, u.id]);
      await t.q(`INSERT INTO reviews (game_id, user_id, color, mode, accuracy, acpl, facts, evals) VALUES ($1,$2,$3,$4,$5,$6,$7,$8)
                 ON CONFLICT (game_id, user_id) DO UPDATE SET color=$3, mode=$4, accuracy=$5, acpl=$6, facts=$7, evals=$8, updated_at=now()`,
        [g.id, u.id, b.color, b.mode, b.accuracy ?? null, b.acpl ?? null, JSON.stringify(b.facts), JSON.stringify(b.evals)]);
      // Turn the worst moments into practice positions. Existing ones keep their progress.
      const worst = b.facts.filter((f) => f.line?.length && f.loss >= 10 && f.win > 15).sort((x, y) => y.loss - x.loss).slice(0, 5);
      const keep = worst.map((f) => f.ply);
      await t.q(`DELETE FROM practice WHERE user_id=$1 AND game_id=$2 AND last_at IS NULL AND NOT (ply = ANY($3::int[]))`, [u.id, g.id, keep]);
      for (const f of worst) {
        const fen = fens[f.ply];
        const probe = replay(f.line!, fen);
        if (!probe) continue;
        const theme: Theme | null = f.missed.find((x) => isTactic(x) && x !== 'doubleAttack') ?? f.missed[0] ?? f.allowed[0] ?? null;
        await t.q(`INSERT INTO practice (id, user_id, game_id, ply, fen, line, best, played, theme) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)
                   ON CONFLICT (user_id, game_id, ply) DO UPDATE SET line=$6, best=$7, theme=$9`,
          [newId(12), u.id, g.id, f.ply, fen, JSON.stringify(f.line), probe.history()[0], f.san, theme]);
      }
    });
    return { ok: true };
  });
}
