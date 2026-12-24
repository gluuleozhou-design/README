import { readFileSync } from 'node:fs';
import type { AddressInfo } from 'node:net';
import { gunzipSync } from 'node:zlib';
import Stripe from 'stripe';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import WebSocket from 'ws';
import type { ClientMessage, GameSnapshot, ServerMessage } from '@tactic/shared/protocol';
import { buildApp } from '../src/app.ts';
import type { App } from '../src/app.ts';
import { loadConfig } from '../src/config.ts';
import { openDb } from '../src/db.ts';
import type { Db } from '../src/db.ts';
import { scoreGame } from '../src/fairplay.ts';
import { searchWindow } from '../src/hub.ts';

let db: Db;
let app: App;
let base: string;
const config = { ...loadConfig({}), fairPlay: false, stripe: { secret: 'sk_test_x', price: 'price_x', webhook: 'whsec_test' }, ice: [{ urls: 'stun:stun.example.org' }, { urls: 'turn:turn.example.org', username: 'u', credential: 'c' }] };

async function boot() {
  app = await buildApp(db, config);
  await app.http.listen({ port: 0, host: '127.0.0.1' });
  base = `http://127.0.0.1:${(app.http.server.address() as AddressInfo).port}`;
}
beforeAll(async () => {
  const url = process.env.TEST_DATABASE_URL ?? null;
  db = await openDb(url, null);
  if (url) await db.q('TRUNCATE users CASCADE');
  await boot();
});
afterAll(() => app.close());

class Client {
  cookie = '';
  name: string;
  ws!: WebSocket;
  inbox: ServerMessage[] = [];
  private wake: (() => void)[] = [];
  constructor(name: string) { this.name = name; }
  async api<T = any>(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<{ status: number; body: T }> {
    const r = await fetch(base + path, { method, headers: { ...(body !== undefined ? { 'content-type': 'application/json' } : {}), cookie: this.cookie, ...headers }, body: body !== undefined ? JSON.stringify(body) : undefined });
    const set = r.headers.get('set-cookie');
    if (set) this.cookie = set.split(';')[0];
    const text = await r.text();
    return { status: r.status, body: r.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text };
  }
  async register() {
    const r = await this.api('POST', '/api/auth/register', { username: this.name, email: `${this.name}@example.org`, password: 'correct horse' });
    expect(r.status).toBe(200);
    return this;
  }
  async connect() {
    this.ws = new WebSocket(base.replace('http', 'ws') + '/ws', { headers: { cookie: this.cookie } });
    this.ws.on('message', (d) => {
      const m = JSON.parse(String(d)) as ServerMessage;
      if (m.t === 'ping') return this.ws.send(JSON.stringify({ t: 'pong', n: m.n }));
      this.inbox.push(m);
      this.wake.splice(0).forEach((f) => f());
    });
    await new Promise((ok, no) => { this.ws.once('open', ok); this.ws.once('error', no); });
    return this;
  }
  send(m: ClientMessage) { this.ws.send(JSON.stringify(m)); }
  async next<T extends ServerMessage['t']>(t: T, where: (m: Extract<ServerMessage, { t: T }>) => boolean = () => true): Promise<Extract<ServerMessage, { t: T }>> {
    const until = Date.now() + 8000;
    for (;;) {
      const i = this.inbox.findIndex((m) => m.t === t && where(m as never));
      if (i >= 0) return this.inbox.splice(0, i + 1).at(-1) as never;
      if (Date.now() > until) throw new Error(`${this.name} never received ${t}; got ${JSON.stringify(this.inbox).slice(0, 400)}`);
      await new Promise<void>((ok) => { this.wake.push(ok); setTimeout(ok, 250); });
    }
  }
}

async function pair(a: Client, b: Client, mode: 'ranked' | 'casual', tc = '3+0'): Promise<{ white: Client; black: Client; game: GameSnapshot }> {
  a.inbox = [];
  b.inbox = [];
  a.send({ t: 'seek', tc, mode, wide: false });
  b.send({ t: 'seek', tc, mode, wide: false });
  const [ga, gb] = await Promise.all([a.next('game'), b.next('game')]);
  expect(ga.game.id).toBe(gb.game.id);
  return ga.game.you === 'w' ? { white: a, black: b, game: ga.game } : { white: b, black: a, game: gb.game };
}

describe('accounts', () => {
  it('registers, signs in and out, and stores no plain secrets', async () => {
    const c = await new Client('Alma').register();
    expect((await c.api('GET', '/api/me')).body.user.username).toBe('Alma');
    expect((await new Client('ALMA').api('POST', '/api/auth/register', { username: 'ALMA', email: 'z@example.org', password: 'whatever1' })).status).toBe(409);
    const [row] = await db.q('SELECT password FROM users WHERE username_key=$1', ['alma']);
    expect(row.password).toMatch(/^scrypt\$/);
    const [s] = await db.q('SELECT token_hash FROM sessions LIMIT 1');
    expect(c.cookie).not.toContain(s.token_hash);
    expect((await c.api('POST', '/api/auth/login', { login: 'alma', password: 'nope nope' })).status).toBe(401);
    await c.api('POST', '/api/auth/logout', {});
    expect((await c.api('GET', '/api/me')).body.user).toBeNull();
    expect((await c.api('POST', '/api/auth/login', { login: 'alma@example.org', password: 'correct horse' })).status).toBe(200);
  });
  it('limits API calls per account, not page loads or neighbours', async () => {
    const [c, d] = [await new Client('Greedy').register(), await new Client('Neighbour').register()];
    const many = async (path: string, n: number) => { const codes = new Set<number>(); for (let i = 0; i < n; i += 50) for (const r of await Promise.all(Array.from({ length: 50 }, () => c.api('GET', path)))) codes.add(r.status); return codes; };
    expect((await many('/icon.svg', 700)).has(429)).toBe(false);
    expect((await many('/api/status', 700)).has(429)).toBe(true);
    expect((await d.api('GET', '/api/status')).status).toBe(200);
  });
  it('refuses cross-site writes and anonymous sockets', async () => {
    const c = new Client('x');
    expect((await c.api('POST', '/api/puzzles/next', {}, { origin: 'https://evil.example' })).status).toBe(403);
    await expect(c.connect()).rejects.toThrow(/401/);
  });
});

describe('ranked play', () => {
  let a: Client;
  let b: Client;
  beforeAll(async () => { [a, b] = await Promise.all(['Boris', 'Clara'].map(async (n) => (await new Client(n).register()).connect())); });

  it('pairs, validates, rejects cheating attempts, ends by mate and updates Glicko-2', async () => {
    const { white, black, game } = await pair(a, b, 'ranked');
    expect(game.ice).toEqual({ servers: [config.ice[1]], relayOnly: true }); // no direct route without consent
    expect((await a.api('GET', '/api/status')).body).toEqual({ online: 2, playing: 2 });
    expect(Object.keys(game.black).sort()).toEqual(['id', 'name', 'provisional', 'rating']);
    black.send({ t: 'move', id: game.id, uci: 'e7e5', ply: 0 });
    expect((await black.next('rejected')).reason).toBe('not-your-turn');
    white.send({ t: 'move', id: game.id, uci: 'e2e5', ply: 0 });
    expect((await white.next('rejected')).reason).toBe('illegal');
    for (const [i, u] of ['f2f3', 'e7e5', 'g2g4', 'd8h4'].entries()) {
      (i % 2 ? black : white).send({ t: 'move', id: game.id, uci: u, ply: i });
      await Promise.all([white, black].map((c) => c.next('moved', (m) => m.ply === i + 1)));
    }
    const [w, l] = await Promise.all([black.next('ended'), white.next('ended')]);
    expect(w.end).toEqual({ result: '0-1', reason: 'checkmate' });
    expect(w.ratings!.after).toBeGreaterThan(1200);
    expect(l.ratings!.after).toBeLessThan(1200);
    expect(w.ratings!.provisional).toBe(true);
    const r = (await black.api('GET', '/api/ratings')).body;
    expect(r.blitz).toMatchObject({ games: 1, wins: 1 });
    expect(r.rapid.games).toBe(0);
    const g = (await black.api('GET', `/api/games/${game.id}`)).body;
    expect(g).toMatchObject({ result: '0-1', reason: 'checkmate', sans: ['f3', 'e5', 'g4', 'Qh4#'] });
    expect((await black.api('GET', `/api/games/${game.id}/pgn`)).body).toMatch(/1\. f3 .*Qh4# .*0-1/s);
    expect((await db.q(`SELECT count(*)::int AS n FROM fairplay_events WHERE kind='illegal-move'`))[0].n).toBe(1);
  });

  it('rematch swaps colours; draws need both; takebacks are refused when ranked', async () => {
    const last = (await a.api('GET', '/api/games')).body.games[0];
    a.send({ t: 'rematch', id: last.id });
    await b.next('rematch', (m) => !!m.by);
    b.send({ t: 'rematch', id: last.id });
    const [ga, gb] = await Promise.all([a.next('game'), b.next('game')]);
    expect(ga.game.you).not.toBe(last.you);
    const [w, bl] = ga.game.you === 'w' ? [a, b] : [b, a];
    const id = gb.game.id;
    w.send({ t: 'move', id, uci: 'e2e4', ply: 0 });
    await bl.next('moved');
    bl.send({ t: 'move', id, uci: 'e7e5', ply: 1 });
    await w.next('moved', (m) => m.ply === 2);
    w.send({ t: 'takeback', id });
    expect((await w.next('error')).message).toMatch(/casual/);
    w.send({ t: 'draw', id });
    expect((await bl.next('offer')).drawOffer).toBe('w');
    bl.send({ t: 'draw', id });
    expect((await w.next('ended')).end.reason).toBe('agreement');
  });

  it('relays signalling only to the opponent and survives reconnects and restarts', async () => {
    await db.q('UPDATE ratings SET rating = 1200');
    const { white, black, game } = await pair(a, b, 'casual', '5+3');
    white.send({ t: 'rtc', id: game.id, data: { kind: 'offer', sdp: 'v=0' } });
    expect((await black.next('rtc')).data).toEqual({ kind: 'offer', sdp: 'v=0' });
    white.send({ t: 'move', id: game.id, uci: 'd2d4', ply: 0 });
    await black.next('moved');
    black.ws.close();
    const gone = await white.next('presence', (m) => !m.online);
    expect(gone.forfeitIn).toBeGreaterThan(1000);
    await black.connect();
    expect((await black.next('game')).game.moves.map((m) => m.san)).toEqual(['d4']);
    await white.next('presence', (m) => m.online);
    // Restart the server mid-game: the position comes back from the database.
    await app.hub.close();
    await app.http.close();
    await boot();
    await Promise.all([white.connect(), black.connect()]);
    expect((await white.next('game')).game).toMatchObject({ id: game.id, tc: '5+3' });
    black.send({ t: 'move', id: game.id, uci: 'd7d5', ply: 1 });
    await white.next('moved', (m) => m.ply === 2);
    white.send({ t: 'resign', id: game.id });
    const [e] = await Promise.all([black.next('ended'), white.next('ended')]);
    expect(e.end).toEqual({ result: '0-1', reason: 'resignation' });
    expect(e.ratings).toBeNull(); // casual games never touch ratings
  });

  it('challenge links start a casual game', async () => {
    a.send({ t: 'challenge', tc: '10+0', color: 'w' });
    const { code } = await a.next('challenge');
    b.send({ t: 'challenge-accept', code });
    const g = await a.next('game');
    expect(g.game).toMatchObject({ you: 'w', mode: 'casual', category: 'rapid' });
    a.send({ t: 'resign', id: g.game.id });
    for (const { end } of await Promise.all([a.next('ended'), b.next('ended')])) expect(end).toEqual({ result: null, reason: 'aborted' });
  });

  it('keeps distant ratings apart and widens gradually', async () => {
    expect(searchWindow(0, 200)).toBe(50);
    expect(searchWindow(6000, 200)).toBe(100);
    expect(searchWindow(600_000, 200)).toBe(200);
    expect(searchWindow(0, 200, true)).toBe(150);
    a.inbox = [];
    b.inbox = [];
    const [u] = await db.q('SELECT id FROM users WHERE username_key=$1', ['clara']);
    await db.q(`INSERT INTO ratings (user_id, category, rating, rd, vol, games) VALUES ($1,'bullet',1900,60,0.06,40)`, [u.id]);
    a.send({ t: 'seek', tc: '1+0', mode: 'ranked', wide: true });
    b.send({ t: 'seek', tc: '1+0', mode: 'ranked', wide: true });
    await new Promise((ok) => setTimeout(ok, 2200));
    expect([...a.inbox, ...b.inbox].some((m) => m.t === 'game')).toBe(false);
    const s = await a.next('seeking', (m) => m.waiting === 1);
    expect(s).toMatchObject({ maxWindow: 400, waiting: 1 });
    a.send({ t: 'unseek' });
    b.send({ t: 'unseek' });
  });
});

describe('solo play and learning', () => {
  let c: Client;
  beforeAll(async () => { c = await new Client('Dora').register(); });

  it('stores bot games only when they are legal and really over', async () => {
    const game = { moves: ['e2e4', 'e7e5', 'd1h5', 'b8c6', 'f1c4', 'g8f6', 'h5f7'], color: 'b', level: 'casual', elo: 850, personality: 'balanced', end: 'board', startedAt: new Date().toISOString() };
    expect((await c.api('POST', '/api/games/bot', { ...game, moves: ['e2e5'] })).status).toBe(400);
    expect((await c.api('POST', '/api/games/bot', { ...game, moves: ['e2e4'] })).status).toBe(400);
    const r = await c.api('POST', '/api/games/bot', game);
    expect(r.body).toMatchObject({ result: '1-0', reason: 'checkmate' });
    expect((await new Client('n').api('GET', `/api/games/${r.body.id}`)).status).toBe(404); // private until shared
    await c.api('POST', `/api/games/${r.body.id}/share`, {});
    expect((await new Client('n').api('GET', `/api/games/${r.body.id}`)).status).toBe(200);

    const fact = { ply: 5, san: 'Nf6', cls: 'blunder', loss: 60, cpl: 900, acc: 5, phase: 'opening', piece: 'n', win: 48, missed: [], allowed: ['mate'], found: [], clock: null, book: false, best: 'g6', line: ['g7g6', 'h5f3'] };
    const review = { color: 'b', mode: 'quick', accuracy: 40, acpl: 300, facts: [fact], evals: Array(8).fill({}) };
    expect((await c.api('PUT', `/api/games/${r.body.id}/review`, { ...review, facts: [{ ...fact, san: 'Nh6' }] })).status).toBe(400);
    expect((await c.api('PUT', `/api/games/${r.body.id}/review`, review)).status).toBe(200);
    const due = (await c.api('GET', '/api/practice')).body.items;
    expect(due).toHaveLength(1);
    expect(due[0]).toMatchObject({ best: 'g6', played: 'Nf6', theme: 'mate' });
    expect((await c.api('POST', `/api/practice/${due[0].id}`, { solved: true })).body.box).toBe(1);
    expect((await c.api('GET', '/api/practice')).body.items).toHaveLength(0);
    const s = (await c.api('GET', '/api/stats?opponent=bot')).body;
    expect(s).toMatchObject({ total: 1, losses: 1, reviewed: 1, blundersPerGame: 1 });
    expect((await c.api('GET', '/api/learn')).body.games).toBe(1);
  });

  it('imports PGN with clocks and exports it again', async () => {
    const pgn = '[White "Ann"]\n[Black "Ben"]\n[Result "1-0"]\n[TimeControl "600+5"]\n[Date "2024.03.02"]\n\n1. e4 {[%clk 0:09:58]} c5 {[%clk 0:09:55]} 2. Nf3 {[%clk 0:09:50]} d6 {[%clk 0:09:41]} 1-0';
    const r = await c.api('POST', '/api/games/import', { pgn, color: 'w' });
    const g = (await c.api('GET', `/api/games/${r.body.id}`)).body;
    expect(g).toMatchObject({ category: 'rapid', clocks: [598000, 595000, 590000, 581000], you: 'w', eco: 'B50' });
    expect((await c.api('GET', `/api/games/${r.body.id}/pgn`)).body).toContain('[%clk 0:09:58]');
    expect((await c.api('POST', '/api/games/import', { pgn: 'not a game at all' })).status).toBe(400);
    expect((await c.api('DELETE', `/api/games/${r.body.id}`)).status).toBe(200);
  });

  it('runs a puzzle without leaking the answer', async () => {
    const book = new Map(gunzipSync(readFileSync(new URL('../data/puzzles.tsv.gz', import.meta.url))).toString().split('\n').map((l) => { const f = l.split('\t'); return [f[1], f[2].split(' ')]; }));
    const p = (await c.api('POST', '/api/puzzles/next', { theme: 'fork' })).body;
    expect(JSON.stringify(p)).not.toMatch(/rating|themes|solution/);
    const sol = book.get(p.fen)!;
    let last: any;
    for (let i = 1; i < sol.length; i += 2) {
      last = (await c.api('POST', `/api/puzzles/attempts/${p.attempt}/move`, { uci: sol[i] })).body;
      expect(last.ok).toBe(true);
    }
    expect(last).toMatchObject({ done: true, solved: true, score: 1 });
    expect(last.rating.after).toBeGreaterThan(last.rating.before);
    expect(last.streaks.current).toBe(1);
    const q = (await c.api('POST', '/api/puzzles/next', {})).body;
    expect((await new Client('n').api('POST', `/api/puzzles/attempts/${q.attempt}/move`, { uci: 'e2e4' })).status).toBe(404);
    expect((await c.api('POST', `/api/puzzles/attempts/${q.attempt}/hint`, {})).body).toMatchObject({ level: 1 });
    expect((await c.api('POST', `/api/puzzles/attempts/${q.attempt}/reveal`, {})).body).toMatchObject({ solved: false, score: 0 });
    expect((await c.api('GET', '/api/puzzles/stats')).body).toMatchObject({ tried: 2, solved: 1 });
  });

  it('serves real opening data and keeps repertoires', async () => {
    const start = encodeURIComponent('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
    const e = (await c.api('GET', `/api/openings/explore?fen=${start}`)).body;
    expect(e.total).toBeGreaterThan(50_000);
    expect(e.moves.slice(0, 2).map((m: any) => m.san).sort()).toEqual(['d4', 'e4']);
    const rep = (await c.api('POST', '/api/repertoires', { name: 'My Sicilian', color: 'b' })).body;
    expect((await c.api('POST', `/api/repertoires/${rep.id}/line`, { moves: ['e2e4', 'c7c5', 'g1f3', 'd7d6'] })).body.added).toBe(4);
    await c.api('POST', `/api/repertoires/${rep.id}/line`, { moves: ['e2e4', 'c7c5', 'g1f3', 'b8c6'] });
    const got = (await c.api('GET', '/api/repertoires')).body.repertoires[0];
    expect(got.moves.map((m: any) => m.san).sort()).toEqual(['Nc6', 'Nf3', 'c5', 'e4']);
    await c.api('POST', '/api/repertoires', { name: 'Two', color: 'w' });
    expect((await c.api('POST', '/api/repertoires', { name: 'Three', color: 'w' })).status).toBe(402);
  });

  it('activates Premium only from a correctly signed Stripe event', async () => {
    const { user } = (await c.api('GET', '/api/me')).body;
    const payload = JSON.stringify({ id: 'evt_1', object: 'event', type: 'checkout.session.completed', data: { object: { client_reference_id: user.id, customer: 'cus_1', payment_status: 'paid' } } });
    const post = (sig: string, body = payload) => fetch(`${base}/api/premium/webhook`, { method: 'POST', headers: { 'content-type': 'application/json', 'stripe-signature': sig }, body });
    expect((await post('t=1,v1=bad')).status).toBe(400);
    expect((await c.api('GET', '/api/report')).status).toBe(402);
    const sign = (b: string) => new Stripe('sk_test_x').webhooks.generateTestHeaderString({ payload: b, secret: 'whsec_test' });
    expect((await post(sign(payload))).status).toBe(200);
    expect((await c.api('GET', '/api/me')).body.user.plan).toBe('premium');
    expect((await c.api('GET', '/api/report')).body).toMatch(/^# Performance report: Dora/);
    const end = JSON.stringify({ id: 'evt_2', object: 'event', type: 'customer.subscription.deleted', data: { object: { customer: 'cus_1', status: 'canceled' } } });
    await post(sign(end), end);
    expect((await c.api('GET', '/api/me')).body.user.plan).toBe('free');
  });

  it('profiles hide private games from others', async () => {
    const other = (await new Client('n').api('GET', '/api/users/dora')).body;
    expect(other.stats.total).toBe(0);
    expect(other).not.toHaveProperty('email');
    expect((await c.api('GET', '/api/users/Dora')).body.stats.total).toBe(1);
    expect((await c.api('GET', '/api/leaderboard?category=blitz')).body.players).toEqual([]);
  });
});

describe('fair play scoring', () => {
  it('needs enough real decisions before it says anything', () => {
    expect(scoreGame([], [], [], [], 'w')).toBeNull();
  });
});
