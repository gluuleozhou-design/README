import { Flag, Handshake, Lightbulb, RotateCcw } from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Chess } from 'chess.js';
import { useLocation } from 'wouter';
import { BOT_LEVELS, chooseMove, levelForElo, PERSONALITIES } from '@tactic/shared/bots';
import type { BotLevel, Personality } from '@tactic/shared/bots';
import { toCp } from '@tactic/shared/evaluation';
import { canMate } from '@tactic/shared/game';
import type { EndReason } from '@tactic/shared/game';
import { START_FEN, uciToMove } from '@tactic/shared/san';
import { TIME_CONTROLS } from '@tactic/shared/timeControls';
import type { Color, GameResult } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import { Board } from '../components/Board';
import type { Arrow } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { MoveList } from '../components/MoveList';
import { Clock, PlayerBar } from '../components/Table';
import { Panel, Segmented } from '../components/ui';
import { post } from '../lib/api';
import { helperEngine } from '../lib/engine';
import { moveSound, play } from '../lib/sound';
import { fail, toast, useSession } from '../lib/store';
import { localRecord, resultText, saveLocalGame, side } from '../lib/types';

interface Setup { level: BotLevel; personality: Personality; color: Color; tc: string | null; startFen: string }
interface Saved { setup: Setup; moves: string[]; clocks: number[]; clock: Record<Color, number>; startedAt: string }
const KEEP = 'tactic.botGame';
const PIECE: Record<string, string> = { beginner: 'bP', casual: 'bP', intermediate: 'bN', advanced: 'bB', expert: 'bR', master: 'bR', grandmaster: 'bQ', maximum: 'bK', custom: 'bN' };

export default function Bots() {
  const params = new URLSearchParams(location.search);
  const fen = params.get('fen');
  const [game, setGame] = useState<Saved | null>(() => {
    if (fen) return null;
    try { return JSON.parse(sessionStorage.getItem(KEEP) ?? 'null'); } catch { return null; }
  });
  const start = (setup: Setup) => {
    const base = setup.tc ? TIME_CONTROLS.find((t) => t.id === setup.tc)!.base * 1000 : 0;
    play('start');
    setGame({ setup, moves: [], clocks: [], clock: { w: base, b: base }, startedAt: new Date().toISOString() });
  };
  return game ? <BotGame key={game.startedAt} initial={game} leave={() => { sessionStorage.removeItem(KEEP); setGame(null); }} again={() => start(game.setup)} /> : <Choose start={start} fen={fen} style={params.get('style') as Personality | null} />;
}

function Choose({ start, fen, style }: { start: (s: Setup) => void; fen: string | null; style: Personality | null }) {
  const premium = useSession((s) => s.user?.plan === 'premium');
  const [id, setId] = useState(() => localStorage.getItem('tactic.bot') ?? 'casual');
  const [elo, setElo] = useState(1400);
  const [p, setP] = useState<Personality>(style && style in PERSONALITIES ? style : 'balanced');
  const [c, setC] = useState<Color | 'random'>(fen ? (fen.split(' ')[1] as Color) : 'random');
  const [tc, setTc] = useState('none');
  const custom = id === 'custom';
  const level = custom ? levelForElo(elo) : BOT_LEVELS.find((l) => l.id === id) ?? BOT_LEVELS[1];
  return (
    <div className="page">
      <header className="page-head"><div><h1>{fen ? 'Play from this position' : 'Play a bot'}</h1><p>Every bot is Stockfish, limited in how far it looks and how strictly it picks the best move.</p></div></header>
      <div className="bots">
        <div className="bot-grid" role="radiogroup" aria-label="Level">
          {BOT_LEVELS.map((l) => <button key={l.id} role="radio" aria-checked={id === l.id} className={id === l.id ? 'on' : ''} onClick={() => { setId(l.id); localStorage.setItem('tactic.bot', l.id); }}><img src={`/pieces/${PIECE[l.id]}.svg`} alt="" /><div><b>{l.name}</b><span>{l.id === 'maximum' ? 'full strength' : `about ${l.elo}`}</span><small>{l.blurb}</small></div></button>)}
          <button role="radio" aria-checked={custom} className={custom ? 'on' : ''} disabled={!premium} title={premium ? '' : 'Custom targets are part of Premium'} onClick={() => setId('custom')}><img src="/pieces/bN.svg" alt="" /><div><b>Custom rating</b><span>{premium ? `about ${elo}` : 'Premium'}</span><small>Pick any target between two calibrated levels.</small></div></button>
        </div>
        <Panel title={level.name} className="bot-setup">
          {custom && <label className="range">Target rating <b>{elo}</b><input type="range" min={BOT_LEVELS[0].elo} max={BOT_LEVELS[6].elo} step={50} value={elo} onChange={(e) => setElo(Number(e.target.value))} /></label>}
          <h3>Style</h3>
          <div className="chips" role="radiogroup" aria-label="Style">{(Object.keys(PERSONALITIES) as Personality[]).map((k) => <button key={k} role="radio" aria-checked={p === k} className={p === k ? 'on' : ''} onClick={() => setP(k)}>{PERSONALITIES[k].name}</button>)}</div>
          <p className="muted">{PERSONALITIES[p].blurb}</p>
          <h3>Your colour</h3>
          <Segmented label="Your colour" value={c} onChange={setC} options={[{ id: 'w', name: 'White' }, { id: 'random', name: 'Random' }, { id: 'b', name: 'Black' }]} />
          <h3>Clock</h3>
          <select aria-label="Clock" value={tc} onChange={(e) => setTc(e.target.value)}><option value="none">No clock</option>{TIME_CONTROLS.map((t) => <option key={t.id} value={t.id}>{t.id} {t.category}</option>)}</select>
          <button className="btn primary big wide" onClick={() => start({ level, personality: p, color: c === 'random' ? (Math.random() < 0.5 ? 'w' : 'b') : c, tc: tc === 'none' ? null : tc, startFen: fen ?? START_FEN })}>Start game</button>
          <p className="muted small">Ratings are approximate and come from engine-against-engine calibration.</p>
        </Panel>
      </div>
    </div>
  );
}

function BotGame({ initial, leave, again }: { initial: Saved; leave: () => void; again: () => void }) {
  const { setup } = initial;
  const { user } = useSession();
  const { premoves, autoReview } = useSession((s) => s.settings);
  const [, go] = useLocation();
  const [moves, setMoves] = useState(initial.moves);
  const [end, setEnd] = useState<{ result: GameResult; reason: EndReason; kind: 'board' | 'resign' | 'timeout' | 'draw'; loser?: Color } | null>(null);
  const [view, setView] = useState<number | null>(null);
  const [flip, setFlip] = useState(false);
  const [hint, setHint] = useState<Arrow[]>([]);
  const [thinking, setThinking] = useState(false);
  const [savedId, setSavedId] = useState<string | null>(null);
  const clock = useRef({ ...initial.clock });
  const clocks = useRef([...initial.clocks]);
  const since = useRef(performance.now());
  const lastEval = useRef(0);
  const you = setup.color;
  const bot = other(you);
  const tc = setup.tc ? TIME_CONTROLS.find((t) => t.id === setup.tc)! : null;

  const line = useMemo(() => { const c = new Chess(setup.startFen); const fens = [c.fen()]; const sans = moves.map((u) => { const s = c.move(uciToMove(u)).san; fens.push(c.fen()); return s; }); return { fens, sans, chess: c }; }, [moves, setup.startFen]);
  const turn = line.chess.turn();
  const ply = view ?? moves.length;
  const ticking = !!tc && !end && moves.length >= 2;
  const left = useCallback((c: Color) => Math.max(0, clock.current[c] - (ticking && turn === c ? performance.now() - since.current : 0)), [ticking, turn, moves.length, end]);

  const push = useCallback((uci: string) => {
    const c = new Chess(line.fens.at(-1));
    let san: string;
    try { san = c.move(uciToMove(uci)).san; } catch { return; }
    const mover = turn;
    if (tc) {
      if (moves.length >= 2) clock.current[mover] = Math.max(0, clock.current[mover] - (performance.now() - since.current)) + tc.inc * 1000;
      clocks.current.push(Math.round(clock.current[mover]));
    }
    since.current = performance.now();
    moveSound(san);
    setHint([]);
    setView(null);
    setMoves([...moves, uci]);
  }, [line, moves, tc, turn]);

  // Keep the running game across an accidental reload.
  useEffect(() => { document.querySelector('main')?.scrollTo(0, 0); }, []);
  useEffect(() => { if (!end) sessionStorage.setItem(KEEP, JSON.stringify({ ...initial, moves, clocks: clocks.current, clock: clock.current })); else sessionStorage.removeItem(KEEP); }, [moves, end, initial]);

  useEffect(() => {
    const c = line.chess;
    if (end || !c.isGameOver()) return;
    const mate = c.isCheckmate();
    setEnd({ kind: 'board', result: mate ? (c.turn() === 'w' ? '0-1' : '1-0') : '1/2-1/2', reason: mate ? 'checkmate' : c.isStalemate() ? 'stalemate' : c.isInsufficientMaterial() ? 'insufficient' : c.isThreefoldRepetition() ? 'repetition' : 'fifty-move' });
  }, [line, end]);

  useEffect(() => {
    if (!ticking) return;
    const t = setInterval(() => {
      if (left(turn) > 0) return;
      const draw = !canMate(line.fens.at(-1)!, other(turn));
      setEnd({ kind: 'timeout', loser: turn, result: draw ? '1/2-1/2' : turn === 'w' ? '0-1' : '1-0', reason: draw ? 'timeout-draw' : 'timeout' });
    }, 100);
    return () => clearInterval(t);
  }, [ticking, left, turn, line]);

  useEffect(() => {
    if (end || turn !== bot || line.chess.isGameOver()) return;
    const ctl = new AbortController();
    setThinking(true);
    const began = performance.now();
    (async () => {
      const engine = await helperEngine();
      const budget = tc ? left(bot) / 25 : Infinity;
      const level = setup.level.limits.movetime ? { ...setup.level, limits: { movetime: Math.max(60, Math.min(setup.level.limits.movetime, budget)) } } : setup.level;
      const r = await chooseMove(engine, line.fens.at(-1)!, { level, personality: setup.personality }, Math.random, ctl.signal);
      lastEval.current = toCp(r.considered[0].score, bot);
      // A reply in zero milliseconds feels wrong; wait a beat unless the clock is short.
      const pause = Math.min(budget, 350 + Math.random() * 500) - (performance.now() - began);
      if (pause > 0) await new Promise((ok) => setTimeout(ok, pause));
      if (!ctl.signal.aborted) { setThinking(false); push(r.uci); }
    })().catch((e: Error) => { if (e.name !== 'AbortError') { setThinking(false); fail(e); } });
    return () => ctl.abort();
  }, [moves.length, end, turn, bot]);

  // Store the finished game once.
  const stored = useRef(false);
  useEffect(() => {
    if (!end || stored.current) return;
    stored.current = true;
    play('end');
    const botSide = side(`${setup.level.name} bot`, setup.level.elo);
    const me = side(user?.username ?? 'You');
    saveLocalGame(localRecord({ moves, sans: line.sans, clocks: clocks.current, base: tc?.base ?? null, inc: tc?.inc ?? null, startFen: setup.startFen === START_FEN ? null : setup.startFen, result: end.result, reason: end.reason, you, white: you === 'w' ? me : botSide, black: you === 'w' ? botSide : me, bot: { level: setup.level.id, elo: setup.level.elo, personality: setup.personality } }));
    if (!user || !moves.length) return setSavedId('local');
    post<{ id: string }>('/api/games/bot', { moves, clocks: clocks.current, ...(setup.startFen === START_FEN ? {} : { startFen: setup.startFen }), color: you, level: setup.level.id, elo: setup.level.elo, personality: setup.personality, ...(tc ? { base: tc.base, inc: tc.inc } : {}), end: end.kind, ...(end.loser ? { loser: end.loser } : {}), startedAt: initial.startedAt })
      .then((r) => setSavedId(r.id), (e) => { fail(e); setSavedId('local'); });
  }, [end]);

  const takeback = () => {
    const n = turn === you ? 2 : 1;
    if (moves.length < n) return;
    clocks.current = clocks.current.slice(0, -n);
    since.current = performance.now();
    setThinking(false);
    setMoves(moves.slice(0, -n));
    setView(null);
  };
  const showHint = async () => {
    try {
      const r = await (await helperEngine()).analyse({ fen: line.fens.at(-1)!, limits: { depth: 14 }, multipv: 1 });
      const m = r.lines[0].moves[0];
      setHint([{ from: m.slice(0, 2), to: m.slice(2, 4), tone: 'best' }]);
    } catch (e) { fail(e); }
  };
  const offerDraw = () => {
    if (moves.length >= 20 && lastEval.current < 40) setEnd({ kind: 'draw', result: '1/2-1/2', reason: 'agreement' });
    else toast(`${setup.level.name} bot declines the draw.`);
  };
  const orient = flip ? bot : you;
  const readW = useCallback(() => left('w'), [left]);
  const readB = useCallback(() => left('b'), [left]);
  const bar = (c: Color) => (
    <PlayerBar name={c === you ? user?.username ?? 'You' : `${setup.level.name} bot`} id={c === you ? user?.id : null} rev={c === you ? user?.avatarRev : 0} bot={c === bot} color={c} fen={line.fens[ply]} rating={c === bot ? `~${setup.level.elo}` : undefined} note={c === bot && thinking && !end ? 'Thinking' : c === bot && !end ? PERSONALITIES[setup.personality].name : null}>
      {tc && <Clock read={c === 'w' ? readW : readB} running={ticking && turn === c} warn={Math.min(30_000, tc.base * 100)} own={c === you} />}
    </PlayerBar>
  );
  return (
    <div className="table">
      <div className="board-col">
        {bar(other(orient))}
        <Board fen={line.fens[ply]} orientation={orient} movable={!end && ply === moves.length ? you : null} premove={premoves} onMove={push} lastMove={ply ? moves[ply - 1] : null} arrows={ply === moves.length ? hint : []} />
        {bar(orient)}
      </div>
      <aside className="side-col">
        <Panel title={`${setup.level.name} bot`} aside={<span className="muted">{tc ? tc.id : 'No clock'}</span>} className="fill">
          <MoveList moves={line.sans.map((san) => ({ san }))} ply={ply} onSelect={setView} startsBlack={setup.startFen.split(' ')[1] === 'b'} firstNumber={Number(setup.startFen.split(' ')[5])} />
          <BoardNav ply={ply} max={moves.length} go={setView} flip={() => setFlip(!flip)} />
          {end ? (
            <div className="result">
              <h3>{resultText(end.result, end.reason, you)}</h3>
              <button className="btn primary wide" disabled={!savedId || !moves.length} onClick={() => go(`/review/${savedId}`)}>{autoReview ? 'Review game' : 'Open game'}</button>
              <div className="row"><button className="btn" onClick={again}>Play again</button><button className="btn" onClick={leave}>Change bot</button></div>
            </div>
          ) : (
            <div className="row">
              <button className="btn" onClick={takeback} disabled={!moves.length}><RotateCcw size={16} /> Takeback</button>
              <button className="btn" onClick={showHint} disabled={turn !== you}><Lightbulb size={16} /> Hint</button>
              <button className="btn" onClick={offerDraw} disabled={turn !== you || moves.length < 2}><Handshake size={16} /> Draw</button>
              <button className="btn" onClick={() => (moves.length ? setEnd({ kind: 'resign', loser: you, result: you === 'w' ? '0-1' : '1-0', reason: 'resignation' }) : leave())}><Flag size={16} /> Resign</button>
            </div>
          )}
        </Panel>
      </aside>
    </div>
  );
}
