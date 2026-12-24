import { Chess } from 'chess.js';
import { create } from 'zustand';
import type { ClientMessage, GameMode, GameSnapshot, PeerMessage, RtcSignal, ServerMessage, WireMove } from '@tactic/shared/protocol';
import { uciToMove } from '@tactic/shared/san';
import type { Color } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import { moveSound, play } from './sound';
import { toast } from './store';

export type Route = 'server' | 'connecting' | 'peer' | 'relay';
interface Live {
  status: 'offline' | 'connecting' | 'online';
  counts: { online: number; playing: number };
  seek: Extract<ServerMessage, { t: 'seeking' }> | null;
  challenge: { code: string; tc: string } | null;
  challengeError: string | null;
  game: GameSnapshot | null;
  /** Moves shown before the server has confirmed them (mine, or received over WebRTC). */
  pending: WireMove[];
  /** performance.now() when the clocks were last set. */
  clockAt: number;
  rated: { before: number; after: number; provisional: boolean } | null;
  rematch: Color | null;
  route: Route;
  peerRtt: number | null;
  connect(): void;
  disconnect(): void;
  send(m: ClientMessage): boolean;
  move(uci: string): boolean;
  leave(): void;
  findGame(tc: string, mode: GameMode, wide: boolean): void;
}

let ws: WebSocket | null = null;
let wanted = false;
let retry = 0;
let retryTimer: ReturnType<typeof setTimeout> | undefined;
let peer: Peer | null = null;

export const shownMoves = (s: { game: GameSnapshot | null; pending: WireMove[] }) => (s.game ? [...s.game.moves, ...s.pending] : []);
const board = (g: GameSnapshot, moves: WireMove[]) => {
  const c = new Chess(g.startFen);
  for (const m of moves) c.move(uciToMove(m.uci));
  return c;
};

export const useLive = create<Live>((set, get) => ({
  status: 'offline', counts: { online: 0, playing: 0 }, seek: null, challenge: null, challengeError: null, game: null, pending: [], clockAt: 0, rated: null, rematch: null, route: 'server', peerRtt: null,
  connect() {
    wanted = true;
    if (ws && ws.readyState <= 1) return;
    clearTimeout(retryTimer);
    set({ status: 'connecting' });
    const sock = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`);
    ws = sock;
    sock.onopen = () => { retry = 0; set({ status: 'online' }); };
    sock.onmessage = (e) => receive(JSON.parse(e.data as string) as ServerMessage);
    sock.onclose = () => {
      if (ws !== sock) return;
      ws = null;
      set({ status: 'offline', seek: null, challenge: null });
      if (wanted) retryTimer = setTimeout(() => get().connect(), Math.min(15_000, 500 * 2 ** retry++) * (0.7 + Math.random() * 0.6));
    };
  },
  disconnect() {
    wanted = false;
    clearTimeout(retryTimer);
    ws?.close();
    ws = null;
    peer?.close();
    peer = null;
    set({ status: 'offline', seek: null, challenge: null, game: null, pending: [], rated: null });
  },
  send(m) {
    if (ws?.readyState !== 1) { toast('Reconnecting to the server…', 'error'); return false; }
    ws.send(JSON.stringify(m));
    return true;
  },
  move(uci) {
    const { game, send } = get();
    if (!game || game.end) return false;
    const shown = shownMoves(get());
    const c = board(game, shown);
    if (c.turn() !== game.you) return false;
    let san: string;
    try { san = c.move(uciToMove(uci)).san; } catch { return false; }
    if (!send({ t: 'move', id: game.id, uci, ply: shown.length })) return false;
    peer?.send({ t: 'move', ply: shown.length, uci });
    set({ pending: [...get().pending, { uci, san, clock: remaining(get(), game.you) }] });
    moveSound(san);
    return true;
  },
  leave() {
    peer?.close();
    peer = null;
    set({ game: null, pending: [], rated: null, rematch: null, route: 'server' });
  },
  findGame(tc, mode, wide) {
    if (get().game?.end) get().leave();
    set({ rated: null, rematch: null });
    get().send({ t: 'seek', tc, mode, wide });
  },
}));

export function remaining(s: Pick<Live, 'game' | 'pending' | 'clockAt'>, c: Color): number {
  const g = s.game!;
  const turn: Color = (g.moves.length + s.pending.length) % 2 === 0 ? 'w' : 'b';
  if (!g.ticking || g.end || turn !== c || s.pending.length) return g.clock[c];
  return Math.max(0, g.clock[c] - (performance.now() - s.clockAt));
}

function receive(m: ServerMessage) {
  const { getState: get, setState: set } = useLive;
  const { game } = get();
  switch (m.t) {
    case 'ping': ws?.send(JSON.stringify({ t: 'pong', n: m.n })); return;
    case 'hello': set({ counts: { online: m.online, playing: m.playing } }); return;
    case 'seeking': set({ seek: m }); return;
    case 'unseeked': set({ seek: null }); return;
    case 'error': toast(m.message, 'error'); return;
    case 'challenge': set({ challenge: { code: m.code, tc: m.tc } }); return;
    case 'challenge-gone': set({ challengeError: m.reason }); return;
    case 'game': {
      const isNew = game?.id !== m.game.id;
      set({ game: m.game, pending: [], clockAt: performance.now(), seek: null, challenge: null, challengeError: null, ...(isNew ? { rated: null, rematch: null } : {}) });
      if (isNew && !m.game.moves.length) play('start');
      if (!m.game.end && (isNew || !peer || peer.dead)) {
        peer?.close();
        peer = new Peer(m.game);
      }
      return;
    }
    case 'moved': {
      if (!game || game.id !== m.id) return;
      if (m.ply <= game.moves.length) return;
      if (m.ply !== game.moves.length + 1) { get().send({ t: 'sync', id: m.id }); return; }
      const guess = get().pending[0];
      const same = guess?.uci === m.move.uci;
      if (!same) moveSound(m.move.san);
      set({ game: { ...game, moves: [...game.moves, m.move], clock: m.clock, ticking: m.ticking, serverNow: m.serverNow, drawOffer: null, takebackOffer: null }, pending: same ? get().pending.slice(1) : [], clockAt: performance.now() });
      return;
    }
    case 'rejected': set({ pending: [] }); if (m.reason !== 'stale') toast('The server did not accept that move.', 'error'); return;
    case 'offer':
      if (game?.id !== m.id) return;
      set({ game: { ...game, drawOffer: m.drawOffer, takebackOffer: m.takebackOffer } });
      if (m.declined) toast(m.declined === 'draw' ? 'Draw declined.' : 'Takeback declined.');
      return;
    case 'presence': if (game?.id === m.id) set({ game: { ...game, opponentOnline: m.online, forfeitIn: m.forfeitIn } }); return;
    case 'ended':
      if (game?.id !== m.id) return;
      set({ game: { ...game, end: m.end, clock: m.clock, drawOffer: null, takebackOffer: null }, pending: [], rated: m.ratings, clockAt: performance.now() });
      play('end');
      peer?.close();
      peer = null;
      return;
    case 'rematch':
      if (game?.id !== m.id) return;
      set({ rematch: m.by });
      if (m.declined) toast('No rematch this time.');
      return;
    case 'rtc': if (game?.id === m.id) void peer?.signal(m.data); return;
  }
}

/**
 * A WebRTC data channel between the two players. Moves are sent to the server and
 * the peer at the same time; the peer copy usually arrives first and is shown at
 * once, but only the server's copy counts. If no channel can be opened, play
 * simply continues through the server.
 */
class Peer {
  private pc: RTCPeerConnection | null = null;
  private ch: RTCDataChannel | null = null;
  private queue: unknown[] = [];
  private game: GameSnapshot;
  private timers: ReturnType<typeof setInterval>[] = [];
  dead = false;

  constructor(game: GameSnapshot) {
    this.game = game;
    if (typeof RTCPeerConnection === 'undefined') { this.dead = true; return; }
    useLive.setState({ route: 'connecting', peerRtt: null });
    const pc = new RTCPeerConnection({ iceServers: game.ice.servers, iceTransportPolicy: game.ice.relayOnly ? 'relay' : 'all' });
    this.pc = pc;
    pc.onicecandidate = (e) => { if (e.candidate) this.tell({ kind: 'ice', candidate: e.candidate.toJSON() }); };
    pc.onconnectionstatechange = () => { if (['failed', 'closed', 'disconnected'].includes(pc.connectionState)) this.fallback(); };
    pc.ondatachannel = (e) => this.attach(e.channel);
    // White opens the channel; Black answers. If White reconnects, a fresh offer replaces the old one.
    if (game.you === 'w') {
      this.attach(pc.createDataChannel('moves', { ordered: true }));
      void pc.setLocalDescription().then(() => this.tell({ kind: 'offer', sdp: pc.localDescription!.sdp }));
    }
    this.timers.push(setTimeout(() => { if (useLive.getState().route === 'connecting') this.fallback(); }, 12_000));
  }
  private tell(data: RtcSignal) { if (!this.dead) useLive.getState().send({ t: 'rtc', id: this.game.id, data }); }

  async signal(d: RtcSignal): Promise<void> {
    if (!this.pc || this.dead) {
      if (d.kind !== 'offer') return;
      peer = new Peer(this.game);
      return peer.signal(d);
    }
    const pc = this.pc;
    try {
      if (d.kind === 'ice') {
        if (pc.remoteDescription) await pc.addIceCandidate(d.candidate as RTCIceCandidateInit);
        else this.queue.push(d.candidate);
        return;
      }
      if (d.kind === 'answer' && pc.signalingState !== 'have-local-offer') return;
      await pc.setRemoteDescription({ type: d.kind, sdp: d.sdp });
      for (const c of this.queue.splice(0)) await pc.addIceCandidate(c as RTCIceCandidateInit);
      if (d.kind === 'offer') {
        await pc.setLocalDescription();
        this.tell({ kind: 'answer', sdp: pc.localDescription!.sdp });
      }
    } catch {
      this.fallback();
    }
  }

  private attach(ch: RTCDataChannel) {
    this.ch = ch;
    ch.onopen = async () => {
      const stats = await this.pc!.getStats();
      let relay = false;
      stats.forEach((s) => { if (s.type === 'candidate-pair' && s.nominated) relay ||= stats.get(s.localCandidateId)?.candidateType === 'relay'; });
      useLive.setState({ route: relay ? 'relay' : 'peer' });
      const ping = () => this.send({ t: 'ping', at: performance.now() });
      ping();
      this.timers.push(setInterval(ping, 4000));
    };
    ch.onclose = () => this.fallback();
    ch.onmessage = (e) => {
      let m: PeerMessage;
      try { m = JSON.parse(String(e.data)); } catch { return; }
      if (m.t === 'ping') return this.send({ t: 'pong', at: m.at });
      if (m.t === 'pong') return useLive.setState({ peerRtt: Math.max(0, Math.round(performance.now() - m.at)) });
      if (m.t !== 'move') return;
      // Never trust the peer: right turn, right ply, legal move, or it is ignored.
      const s = useLive.getState();
      if (!s.game || s.game.id !== this.game.id || s.game.end) return;
      const shown = shownMoves(s);
      if (m.ply !== shown.length) return;
      const c = board(s.game, shown);
      if (c.turn() !== other(s.game.you)) return;
      try {
        const mv = c.move(uciToMove(String(m.uci)));
        moveSound(mv.san);
        useLive.setState({ pending: [...s.pending, { uci: m.uci, san: mv.san, clock: remaining(s, other(s.game.you)) }] });
      } catch { /* illegal: wait for the server */ }
    };
  }
  send(m: PeerMessage) { if (this.ch?.readyState === 'open') this.ch.send(JSON.stringify(m)); }
  private fallback() {
    if (this.dead) return;
    this.close();
    if (useLive.getState().game?.id === this.game.id) useLive.setState({ route: 'server', peerRtt: null });
  }
  close() {
    this.dead = true;
    this.timers.forEach(clearInterval);
    this.ch?.close();
    this.pc?.close();
  }
}
