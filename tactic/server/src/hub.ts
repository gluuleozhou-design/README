import type { WebSocket } from 'ws';
import { GameState } from '@tactic/shared/game';
import { isProvisional } from '@tactic/shared/glicko2';
import type { ClientMessage, GameMode, GameSnapshot, PublicPlayer, ServerMessage } from '@tactic/shared/protocol';
import { timeControl } from '@tactic/shared/timeControls';
import type { Category, TimeControl } from '@tactic/shared/timeControls';
import type { Color } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import { newId } from './auth.ts';
import type { User } from './auth.ts';
import type { Config } from './config.ts';
import type { Db } from './db.ts';
import { identify } from './openings.ts';
import { getRating, rateGame } from './ratings.ts';

interface Conn { ws: WebSocket; user: User; rtt: number; ping: { n: number; at: number } | null; tokens: number; refill: number; missed: number }
interface Seek { user: User; tc: TimeControl; mode: GameMode; rating: number; provisional: boolean; since: number; maxWindow: number }
interface Side { user: { id: string; name: string }; rating: number | null; provisional: boolean }
interface Live {
  id: string; mode: GameMode; tc: TimeControl; state: GameState; sides: Record<Color, Side>;
  timer: NodeJS.Timeout | null; forfeit: Partial<Record<Color, { at: number; timer: NodeJS.Timeout }>>;
  rematch: Color | null; saving: Promise<unknown>; illegal: Record<Color, number>; direct: boolean;
}

export const DEFAULT_WINDOW = 200;
export const WIDE_WINDOW = 400;
/**
 * Rating difference accepted after waiting `ms`: starts narrow and widens every three seconds.
 * `loose` searches (casual games, or a rating that is still provisional) begin wider, because
 * a tight match means little there.
 */
export const searchWindow = (ms: number, max: number, loose = false) => Math.min(max, (loose ? 150 : 50) + 25 * Math.floor(ms / 3000));
const windowOf = (s: Seek, now: number) => searchWindow(now - s.since, s.maxWindow, s.provisional || s.mode === 'casual');
const LAG_CAP = 100;
const FIRST_MOVE_MS = 30_000;
const GRACE: Record<Category, number> = { bullet: 15_000, blitz: 30_000, rapid: 60_000, classical: 120_000 };

export class Hub {
  private db: Db;
  private config: Config;
  private conns = new Map<string, Set<Conn>>();
  private seeks = new Map<string, Seek>();
  private games = new Map<string, Live>();
  private playing = new Map<string, string>();
  private lastColor = new Map<string, Color>();
  private challenges = new Map<string, { user: User; tc: TimeControl; color: Color | 'random' }>();
  private timers: NodeJS.Timeout[] = [];
  onRankedEnd: (() => void) | null = null;

  constructor(db: Db, config: Config) {
    this.db = db;
    this.config = config;
    this.timers.push(setInterval(() => this.matchmake(), 1000), setInterval(() => this.heartbeat(), 5000));
  }

  /** Rebuilds games that were running when the server stopped. Downtime is not charged to anyone. */
  async restore() {
    for (const g of await this.db.q(`SELECT * FROM games WHERE status = 'active'`)) {
      const tc = timeControl(`${g.base / 60}+${g.inc}`);
      if (!tc || !g.white_id || !g.black_id) {
        await this.db.q(`UPDATE games SET status = 'aborted', ended_at = now() WHERE id = $1`, [g.id]);
        continue;
      }
      const now = Date.now();
      const state = new GameState({ base: tc.base, inc: tc.inc, now });
      const clocks = g.clocks as number[];
      (g.moves ? (g.moves as string).split(' ') : []).forEach((u, i) => {
        state.move(i % 2 ? 'b' : 'w', u, now);
        state.clock[i % 2 ? 'b' : 'w'] = clocks[i];
        state.moves[i].clock = clocks[i];
      });
      const side = (id: string, name: string, rating: number | null): Side => ({ user: { id, name }, rating, provisional: false });
      const live = this.addLive(g.id, g.mode, tc, state, { w: side(g.white_id, g.white_name, g.white_rating), b: side(g.black_id, g.black_name, g.black_rating) }, false);
      for (const c of ['w', 'b'] as Color[]) this.startForfeit(live, c, 60_000);
    }
  }

  get counts() { return { online: this.conns.size, playing: this.playing.size }; }
  isPlayingRanked(userId: string) {
    const g = this.games.get(this.playing.get(userId) ?? '');
    return !!g && g.mode === 'ranked' && !g.state.end;
  }

  // ——— connections ———

  connect(ws: WebSocket, user: User) {
    const conn: Conn = { ws, user, rtt: 0, ping: null, tokens: 40, refill: Date.now(), missed: 0 };
    const set = this.conns.get(user.id) ?? new Set();
    set.add(conn);
    this.conns.set(user.id, set);
    ws.on('message', (raw) => {
      const now = Date.now();
      conn.tokens = Math.min(40, conn.tokens + ((now - conn.refill) / 1000) * 20);
      conn.refill = now;
      if (--conn.tokens < 0) return ws.close(1008, 'Too many messages');
      let msg: ClientMessage;
      try { msg = JSON.parse(String(raw)); } catch { return ws.close(1003, 'Bad message'); }
      this.handle(conn, msg).catch((e) => {
        console.error('Message handling failed:', e);
        this.send(conn, { t: 'error', message: 'Something went wrong on the server.' });
      });
    });
    ws.on('close', () => this.disconnect(conn));
    ws.on('error', () => ws.terminate());
    this.send(conn, { t: 'hello', ...this.counts });
    this.pingOne(conn);
    const live = this.games.get(this.playing.get(user.id) ?? '');
    if (live) {
      const c = this.colorOf(live, user.id)!;
      const f = live.forfeit[c];
      if (f) { clearTimeout(f.timer); delete live.forfeit[c]; }
      this.send(conn, { t: 'game', game: this.snapshot(live, c) });
      this.toUser(live.sides[other(c)].user.id, { t: 'presence', id: live.id, online: true, forfeitIn: null });
    }
  }

  private disconnect(conn: Conn) {
    const set = this.conns.get(conn.user.id);
    set?.delete(conn);
    if (set?.size) return;
    this.conns.delete(conn.user.id);
    this.seeks.delete(conn.user.id);
    for (const [code, c] of this.challenges) if (c.user.id === conn.user.id) this.challenges.delete(code);
    const live = this.games.get(this.playing.get(conn.user.id) ?? '');
    if (live && !live.state.end) this.startForfeit(live, this.colorOf(live, conn.user.id)!, GRACE[live.tc.category]);
  }

  private startForfeit(live: Live, c: Color, ms: number) {
    if (this.conns.has(live.sides[c].user.id)) return;
    live.forfeit[c] = { at: Date.now() + ms, timer: setTimeout(() => { if (live.state.abandon(c)) void this.finish(live); }, ms) };
    this.toUser(live.sides[other(c)].user.id, { t: 'presence', id: live.id, online: false, forfeitIn: ms });
  }

  private heartbeat() {
    for (const set of this.conns.values()) for (const c of set) {
      if (c.ping) {
        if (++c.missed >= 3) { c.ws.terminate(); continue; }
      } else c.missed = 0;
      this.pingOne(c);
    }
  }
  private pingOne(c: Conn) {
    c.ping = { n: Math.floor(Math.random() * 1e9), at: Date.now() };
    this.send(c, { t: 'ping', n: c.ping.n });
  }
  private send(c: Conn, m: ServerMessage) { if (c.ws.readyState === 1) c.ws.send(JSON.stringify(m)); }
  private toUser(id: string, m: ServerMessage) { for (const c of this.conns.get(id) ?? []) this.send(c, m); }
  private toBoth(l: Live, m: ServerMessage) { this.toUser(l.sides.w.user.id, m); this.toUser(l.sides.b.user.id, m); }
  private colorOf(l: Live, userId: string): Color | null { return l.sides.w.user.id === userId ? 'w' : l.sides.b.user.id === userId ? 'b' : null; }

  // ——— messages ———

  private async handle(conn: Conn, m: ClientMessage) {
    const { user } = conn;
    switch (m.t) {
      case 'pong':
        if (conn.ping?.n === m.n) {
          const sample = Date.now() - conn.ping.at;
          conn.rtt = conn.rtt ? conn.rtt * 0.7 + sample * 0.3 : sample;
          conn.ping = null;
          conn.missed = 0;
        }
        return;
      case 'seek': {
        const tc = timeControl(String(m.tc));
        if (!tc || (m.mode !== 'ranked' && m.mode !== 'casual')) return this.send(conn, { t: 'error', message: 'Unknown time control.' });
        if (this.playing.has(user.id)) return this.send(conn, { t: 'error', message: 'Finish your current game first.' });
        const r = await getRating(this.db, user.id, tc.category);
        if (!this.conns.has(user.id) || this.playing.has(user.id)) return;
        this.seeks.set(user.id, { user, tc, mode: m.mode, rating: r.rating, provisional: isProvisional(r), since: Date.now(), maxWindow: m.wide ? WIDE_WINDOW : DEFAULT_WINDOW });
        this.reportSeek(this.seeks.get(user.id)!);
        this.matchmake();
        return;
      }
      case 'unseek':
        this.seeks.delete(user.id);
        return this.toUser(user.id, { t: 'unseeked' });
      case 'challenge': {
        const tc = timeControl(String(m.tc));
        if (!tc) return this.send(conn, { t: 'error', message: 'Unknown time control.' });
        for (const [code, c] of this.challenges) if (c.user.id === user.id) this.challenges.delete(code);
        const code = newId(8);
        this.challenges.set(code, { user, tc, color: m.color === 'w' || m.color === 'b' ? m.color : 'random' });
        return this.send(conn, { t: 'challenge', code, tc: tc.id });
      }
      case 'challenge-cancel':
        for (const [code, c] of this.challenges) if (c.user.id === user.id) this.challenges.delete(code);
        return;
      case 'challenge-accept': {
        const c = this.challenges.get(String(m.code));
        if (!c) return this.send(conn, { t: 'challenge-gone', reason: 'This invitation is no longer open. Ask for a new link.' });
        if (c.user.id === user.id) return this.send(conn, { t: 'challenge-gone', reason: 'This is your own invitation. Send the link to a friend.' });
        if (this.playing.has(user.id) || this.playing.has(c.user.id)) return this.send(conn, { t: 'challenge-gone', reason: 'One of you is already in a game.' });
        this.challenges.delete(String(m.code));
        const theirs: Color = c.color === 'random' ? (Math.random() < 0.5 ? 'w' : 'b') : c.color;
        await this.startGame('casual', c.tc, theirs === 'w' ? c.user : user, theirs === 'w' ? user : c.user);
        return;
      }
    }

    const live = this.games.get(String(m.id));
    const color = live && this.colorOf(live, user.id);
    if (!live || !color) return this.send(conn, { t: 'error', message: 'That game is not running.' });
    const { state } = live;
    const now = Date.now();
    const offers = (declined?: 'draw' | 'takeback') => this.toBoth(live, { t: 'offer', id: live.id, drawOffer: state.drawOffer, takebackOffer: state.takebackOffer, declined });

    switch (m.t) {
      case 'move': {
        const err = state.move(color, String(m.uci), now, { ply: Number(m.ply), lag: Math.min(LAG_CAP, conn.rtt / 2) });
        if (err === 'flagged') return this.finish(live);
        if (err) {
          if (err === 'illegal') {
            live.illegal[color]++;
            if (live.mode === 'ranked') await this.db.q('INSERT INTO fairplay_events (user_id, game_id, kind, detail) VALUES ($1,$2,$3,$4)', [user.id, live.id, 'illegal-move', `ply ${state.moves.length}: ${String(m.uci).slice(0, 8)}`]);
          }
          this.send(conn, { t: 'rejected', id: live.id, reason: err });
          return this.send(conn, { t: 'game', game: this.snapshot(live, color) });
        }
        const last = state.moves[state.moves.length - 1];
        this.toBoth(live, { t: 'moved', id: live.id, ply: state.moves.length, move: { uci: last.uci, san: last.san, clock: last.clock }, clock: { ...state.clock }, serverNow: now, ticking: state.ticking });
        if (state.end) return this.finish(live);
        this.arm(live);
        this.persist(live);
        return;
      }
      case 'resign':
        if (state.resign(color)) await this.finish(live);
        return;
      case 'draw': {
        const r = state.offerDraw(color);
        if (r === 'agreed') return this.finish(live);
        if (r) offers();
        return;
      }
      case 'draw-decline':
        if (state.drawOffer === other(color)) { state.drawOffer = null; offers('draw'); }
        return;
      case 'takeback': {
        if (live.mode === 'ranked') return this.send(conn, { t: 'error', message: 'Takebacks are only available in casual games.' });
        const r = state.takeback(color, now);
        if (r === 'done') {
          for (const c of ['w', 'b'] as Color[]) this.toUser(live.sides[c].user.id, { t: 'game', game: this.snapshot(live, c) });
          this.arm(live);
          this.persist(live);
        } else if (r) offers();
        return;
      }
      case 'takeback-decline':
        if (state.takebackOffer === other(color)) { state.takebackOffer = null; offers('takeback'); }
        return;
      case 'rematch': {
        if (!state.end) return;
        if (live.rematch === other(color)) {
          const [w, b] = [live.sides.b.user, live.sides.w.user];
          const cw = [...(this.conns.get(w.id) ?? [])][0];
          const cb = [...(this.conns.get(b.id) ?? [])][0];
          if (!cw || !cb || this.playing.has(w.id) || this.playing.has(b.id)) return this.send(conn, { t: 'rematch', id: live.id, by: null, declined: true });
          this.games.delete(live.id);
          await this.startGame(live.mode, live.tc, cw.user, cb.user);
          return;
        }
        live.rematch = color;
        return this.toBoth(live, { t: 'rematch', id: live.id, by: color });
      }
      case 'rematch-decline':
        live.rematch = null;
        return this.toBoth(live, { t: 'rematch', id: live.id, by: null, declined: true });
      case 'sync':
        return this.send(conn, { t: 'game', game: this.snapshot(live, color) });
      case 'rtc': {
        // Signalling only ever flows between the two players of a running game.
        const d = m.data;
        const ok = d && ((['offer', 'answer'].includes(d.kind) && typeof (d as { sdp: unknown }).sdp === 'string') || d.kind === 'ice');
        if (ok && JSON.stringify(d).length < 20_000) this.toUser(live.sides[other(color)].user.id, { t: 'rtc', id: live.id, data: d });
        return;
      }
    }
  }

  // ——— matchmaking ———

  private reportSeek(s: Seek) {
    const waiting = [...this.seeks.values()].filter((x) => x.tc.id === s.tc.id && x.mode === s.mode).length - 1;
    this.toUser(s.user.id, { t: 'seeking', tc: s.tc.id, mode: s.mode, since: s.since, window: windowOf(s, Date.now()), maxWindow: s.maxWindow, rating: Math.round(s.rating), waiting });
  }

  private matchmake() {
    const now = Date.now();
    const pools = new Map<string, Seek[]>();
    for (const s of this.seeks.values()) {
      const k = `${s.tc.id}|${s.mode}`;
      pools.set(k, [...(pools.get(k) ?? []), s]);
    }
    for (const pool of pools.values()) {
      // Longest wait first; each takes the closest opponent that both windows allow.
      pool.sort((a, b) => a.since - b.since);
      const taken = new Set<Seek>();
      for (const a of pool) {
        if (taken.has(a)) continue;
        const wa = windowOf(a, now);
        const b = pool.filter((x) => x !== a && !taken.has(x) && Math.abs(x.rating - a.rating) <= Math.min(wa, windowOf(x, now)))
          .sort((x, y) => Math.abs(x.rating - a.rating) - Math.abs(y.rating - a.rating))[0];
        if (b) {
          taken.add(a).add(b);
          this.seeks.delete(a.user.id);
          this.seeks.delete(b.user.id);
          const [la, lb] = [this.lastColor.get(a.user.id), this.lastColor.get(b.user.id)];
          const aWhite = la === lb ? Math.random() < 0.5 : la ? la === 'b' : lb === 'w';
          this.startGame(a.mode, a.tc, aWhite ? a.user : b.user, aWhite ? b.user : a.user).catch((e) => console.error('Could not start game:', e));
        } else this.reportSeek(a);
      }
    }
  }

  // ——— games ———

  private async startGame(mode: GameMode, tc: TimeControl, white: User, black: User) {
    const id = newId(10);
    // Reserve both players before the first await so nobody is paired twice.
    this.playing.set(white.id, id);
    this.playing.set(black.id, id);
    this.seeks.delete(white.id);
    this.seeks.delete(black.id);
    try {
      const [rw, rb] = await Promise.all([getRating(this.db, white.id, tc.category), getRating(this.db, black.id, tc.category)]);
      const side = (u: User, r: typeof rw): Side => ({ user: { id: u.id, name: u.username }, rating: Math.round(r.rating), provisional: isProvisional(r) });
      const sides = { w: side(white, rw), b: side(black, rb) };
      await this.db.q(
        `INSERT INTO games (id, mode, status, category, base, inc, white_id, black_id, white_name, black_name, white_rating, black_rating) VALUES ($1,$2,'active',$3,$4,$5,$6,$7,$8,$9,$10,$11)`,
        [id, mode, tc.category, tc.base, tc.inc, white.id, black.id, white.username, black.username, sides.w.rating, sides.b.rating]);
      const direct = await this.bothAllowDirect(white.id, black.id);
      const live = this.addLive(id, mode, tc, new GameState({ base: tc.base, inc: tc.inc, now: Date.now() }), sides, direct);
      this.lastColor.set(white.id, 'w').set(black.id, 'b');
      for (const c of ['w', 'b'] as Color[]) {
        this.toUser(sides[c].user.id, { t: 'game', game: this.snapshot(live, c) });
        if (!this.conns.has(sides[c].user.id)) this.startForfeit(live, c, GRACE[tc.category]);
      }
    } catch (e) {
      this.playing.delete(white.id);
      this.playing.delete(black.id);
      throw e;
    }
  }

  private async bothAllowDirect(a: string, b: string) {
    const rows = await this.db.q('SELECT settings FROM users WHERE id IN ($1, $2)', [a, b]);
    return rows.length === 2 && rows.every((r) => r.settings?.directConnections === true);
  }

  private addLive(id: string, mode: GameMode, tc: TimeControl, state: GameState, sides: Live['sides'], direct: boolean): Live {
    const live: Live = { id, mode, tc, state, sides, timer: null, forfeit: {}, rematch: null, saving: Promise.resolve(), illegal: { w: 0, b: 0 }, direct };
    this.games.set(id, live);
    this.playing.set(sides.w.user.id, id);
    this.playing.set(sides.b.user.id, id);
    this.arm(live);
    return live;
  }

  /** Schedules the moment the side to move runs out of time (or fails to start). */
  private arm(live: Live) {
    if (live.timer) clearTimeout(live.timer);
    const { state } = live;
    if (state.end) return;
    const ms = state.ticking ? state.remaining(state.turn, Date.now()) + LAG_CAP : FIRST_MOVE_MS;
    live.timer = setTimeout(() => {
      if (state.end) return;
      if (state.ticking ? state.flag(Date.now()) : state.resign(state.turn)) void this.finish(live);
      else this.arm(live);
    }, ms + 5);
  }

  private snapshot(l: Live, you: Color): GameSnapshot {
    const now = Date.now();
    const p = (c: Color): PublicPlayer => ({ id: l.sides[c].user.id, name: l.sides[c].user.name, rating: l.sides[c].rating, provisional: l.sides[c].provisional });
    const foe = other(you);
    const turn = this.config.ice.filter((s) => [s.urls].flat().some((u) => u.startsWith('turn')));
    return {
      id: l.id, mode: l.mode, tc: l.tc.id, category: l.tc.category, you, white: p('w'), black: p('b'), startFen: l.state.startFen,
      moves: l.state.moves.map(({ uci, san, clock }) => ({ uci, san, clock })), clock: { w: l.state.remaining('w', now), b: l.state.remaining('b', now) },
      ticking: l.state.ticking, serverNow: now, drawOffer: l.state.drawOffer, takebackOffer: l.state.takebackOffer, end: l.state.end,
      opponentOnline: this.conns.has(l.sides[foe].user.id), forfeitIn: l.forfeit[foe] ? Math.max(0, l.forfeit[foe]!.at - now) : null,
      // A direct route reveals each player's IP address to the other. Use a relay when there is one;
      // otherwise hand out STUN only if both players opted in.
      ice: l.direct ? { servers: this.config.ice, relayOnly: false } : { servers: turn, relayOnly: turn.length > 0 },
    };
  }

  private persist(live: Live) {
    const ms = live.state.moves;
    const row = [live.id, ms.map((m) => m.uci).join(' '), ms.map((m) => m.san).join(' '), JSON.stringify(ms.map((m) => m.clock)), ms.length];
    live.saving = live.saving.then(() => this.db.q(`UPDATE games SET moves=$2, sans=$3, clocks=$4, plies=$5 WHERE id=$1 AND status='active'`, row)).catch((e) => console.error('Saving game failed:', e));
  }

  private async finish(live: Live) {
    const { state } = live;
    const end = state.end!;
    if (live.timer) clearTimeout(live.timer);
    for (const c of ['w', 'b'] as Color[]) if (live.forfeit[c]) clearTimeout(live.forfeit[c]!.timer);
    this.persist(live);
    await live.saving;
    const { w, b } = live.sides;
    const opening = identify(state.moves.map((m) => m.uci), null);
    let rated: Awaited<ReturnType<typeof rateGame>> | null = null;
    try {
      rated = await this.db.tx(async (t) => {
        const done = await t.q(`UPDATE games SET status=$2, result=$3, reason=$4, eco=$5, opening=$6, ended_at=now() WHERE id=$1 AND status='active' RETURNING id`,
          [live.id, end.result ? 'finished' : 'aborted', end.result, end.reason, opening?.eco ?? null, opening?.name ?? null]);
        if (!done.length || live.mode !== 'ranked' || !end.result) return null;
        const r = await rateGame(t, live.tc.category, w.user.id, b.user.id, end.result === '1-0' ? 1 : end.result === '0-1' ? 0 : 0.5, live.id);
        await t.q('UPDATE games SET white_diff=$2, black_diff=$3 WHERE id=$1', [live.id, r.w.after - r.w.before, r.b.after - r.b.before]);
        return r;
      });
    } catch (e) {
      console.error('Recording result failed:', e);
    }
    for (const c of ['w', 'b'] as Color[]) {
      const uid = live.sides[c].user.id;
      if (this.playing.get(uid) === live.id) this.playing.delete(uid);
      this.toUser(uid, { t: 'ended', id: live.id, end, clock: { ...state.clock }, ratings: rated?.[c] ?? null });
    }
    if (live.mode === 'ranked' && end.result) this.onRankedEnd?.();
    // Keep the finished game around briefly for rematches.
    setTimeout(() => this.games.delete(live.id), 5 * 60_000).unref();
  }

  async close() {
    this.timers.forEach(clearInterval);
    for (const l of this.games.values()) {
      if (l.timer) clearTimeout(l.timer);
      for (const f of Object.values(l.forfeit)) clearTimeout(f!.timer);
      await l.saving;
    }
    for (const set of this.conns.values()) for (const c of set) c.ws.close(1001, 'Server restarting');
  }
}
