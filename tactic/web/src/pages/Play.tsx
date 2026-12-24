import { Bot, Copy, Flag, Handshake, Link2, RotateCcw, Users, Wifi, WifiOff } from 'lucide-react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useLocation } from 'wouter';
import { Chess } from 'chess.js';
import { uciToMove } from '@tactic/shared/san';
import { CATEGORIES, TIME_CONTROLS } from '@tactic/shared/timeControls';
import type { Color } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import type { Ratings } from '../App';
import { Board } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { MoveList } from '../components/MoveList';
import { Clock, PlayerBar } from '../components/Table';
import { Modal, Panel, Segmented, Toggle } from '../components/ui';
import { remaining, shownMoves, useLive } from '../lib/live';
import type { Route } from '../lib/live';
import { toast, useApi, useSession } from '../lib/store';
import { resultText } from '../lib/types';

export default function Play() {
  const user = useSession((s) => s.user);
  const game = useLive((s) => s.game);
  return game ? <LiveGame key={game.id} /> : user ? <Lobby /> : (
    <div className="page"><div className="empty"><h3>Sign in to play people</h3><p>Online games are rated and saved. Bots need no account.</p><div className="row center"><Link className="btn primary" href="/register">Create account</Link><Link className="btn" href="/login">Sign in</Link><Link className="btn" href="/bots">Play a bot</Link></div></div></div>
  );
}

function Lobby() {
  const { seek, challenge, counts, status, findGame, send } = useLive();
  const { data: ratings } = useApi<Ratings>('/api/ratings');
  const [tc, setTc] = useState(() => localStorage.getItem('tactic.tc') ?? '5+0');
  const [mode, setMode] = useState<'ranked' | 'casual'>('ranked');
  const [wide, setWide] = useState(false);
  const [color, setColor] = useState<Color | 'random'>('random');
  const [now, setNow] = useState(Date.now());
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, []);
  const cat = TIME_CONTROLS.find((t) => t.id === tc)!.category;
  const r = ratings?.[cat];
  const url = challenge && `${location.origin}/join/${challenge.code}`;
  return (
    <div className="page play">
      <header className="page-head"><div><h1>Play</h1><p>{status === 'online' ? `${counts.online} online, ${counts.playing} playing` : 'Connecting to the server…'}</p></div></header>
      <div className="lobby">
        <Panel title="Time control">
          {CATEGORIES.map((c) => (
            <div className="tc-row" key={c}><div><b>{c}</b><small>{ratings ? `${ratings[c].rating}${ratings[c].provisional ? '?' : ''}` : ''}</small></div>
              <div className="tcs">{TIME_CONTROLS.filter((t) => t.category === c).map((t) => <button key={t.id} className={tc === t.id ? 'on' : ''} aria-pressed={tc === t.id} disabled={!!seek} onClick={() => { setTc(t.id); localStorage.setItem('tactic.tc', t.id); }}>{t.id}</button>)}</div></div>
          ))}
        </Panel>
        <div className="stack">
          <Panel title="Find an opponent">
            {seek ? (
              <div className="seeking" role="status">
                <div className="radar"><i /><i /></div>
                <h3>Looking for a {seek.mode} {seek.tc} game</h3>
                <p>{Math.max(0, Math.floor((now - seek.since) / 1000))} s so far. {seek.mode === 'ranked' ? <>Accepting ratings from <b>{seek.rating! - seek.window}</b> to <b>{seek.rating! + seek.window}</b>, never more than {seek.maxWindow} apart.</> : <>Matching within {seek.window} points.</>}</p>
                <p className="muted">{seek.waiting ? `${seek.waiting} other player${seek.waiting === 1 ? ' is' : 's are'} waiting for this time control, outside your current range.` : 'Nobody else is waiting for this time control yet.'}</p>
                <div className="row center"><button className="btn" onClick={() => send({ t: 'unseek' })}>Cancel</button><Link className="btn" href="/bots">Play a bot meanwhile</Link></div>
              </div>
            ) : (
              <>
                <Segmented label="Mode" value={mode} onChange={setMode} options={[{ id: 'ranked', name: 'Ranked' }, { id: 'casual', name: 'Casual' }]} />
                <p className="muted">{mode === 'ranked' ? (r?.provisional ? `Your ${cat} rating is provisional. ${Math.max(0, 10 - r.games)} placement games to go.` : `This game counts towards your ${cat} rating.`) : 'No rating change. Takebacks are allowed if your opponent agrees.'}</p>
                <label className="setting"><span><b>Allow wider matches</b><small>Opponents up to 400 points away instead of 200</small></span><Toggle label="Allow wider matches" on={wide} onChange={setWide} /></label>
                <button className="btn primary big wide" disabled={status !== 'online'} onClick={() => findGame(tc, mode, wide)}><Users size={18} /> Find a {tc} game</button>
              </>
            )}
          </Panel>
          <Panel title="Play a friend">
            {url ? (
              <><p>Send this link. The game starts when your friend opens it.</p><div className="copy"><input readOnly value={url} aria-label="Invitation link" onFocus={(e) => e.target.select()} /><button className="btn" onClick={() => navigator.clipboard.writeText(url).then(() => toast('Link copied.', 'good'), () => toast('Select the link and copy it by hand.'))}><Copy size={16} /> Copy</button></div>
                <button className="btn" onClick={() => { send({ t: 'challenge-cancel' }); useLive.setState({ challenge: null }); }}>Cancel invitation</button></>
            ) : (
              <><Segmented label="Your colour" value={color} onChange={setColor} options={[{ id: 'random', name: 'Random' }, { id: 'w', name: 'White' }, { id: 'b', name: 'Black' }]} /><button className="btn wide" disabled={status !== 'online'} onClick={() => send({ t: 'challenge', tc, color })}><Link2 size={16} /> Create a {tc} link</button></>
            )}
          </Panel>
          <Link href="/bots" className="panel link-panel"><Bot size={26} /><div><b>Play a bot</b><small>Eight levels, six styles, powered by Stockfish</small></div></Link>
        </div>
      </div>
    </div>
  );
}

const ROUTE: Record<Route, [string, string]> = {
  connecting: ['Opening a direct channel', 'Moves go through the server until the channel is ready.'],
  peer: ['Peer to peer', 'Moves travel directly between you over WebRTC. The server confirms each one.'],
  relay: ['Relayed peer channel', 'Moves travel over WebRTC through a relay, so neither player sees the other’s address.'],
  server: ['Through the server', 'No direct channel was possible. Play is unaffected.'],
};

function LiveGame() {
  const live = useLive();
  const { move, send, leave, findGame, rated, rematch, route, peerRtt, status } = live;
  const game = live.game!;
  const [, go] = useLocation();
  const { premoves, confirmResign } = useSession((s) => s.settings);
  const [flip, setFlip] = useState(false);
  const [asking, setAsking] = useState(false);
  const [view, setView] = useState<number | null>(null);
  const moves = shownMoves(live);
  const fens = useMemo(() => { const c = new Chess(game.startFen); return [c.fen(), ...moves.map((m) => { c.move(uciToMove(m.uci)); return c.fen(); })]; }, [moves.map((m) => m.uci).join(), game.startFen]);
  const ply = view ?? moves.length;
  useEffect(() => { setView(null); }, [moves.length]);
  useEffect(() => {
    if (game.end) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [game.end]);
  const you = game.you;
  const foe = other(you);
  const orient = flip ? foe : you;
  const turn: Color = moves.length % 2 ? 'b' : 'w';
  const readW = useCallback(() => (useLive.getState().game ? remaining(useLive.getState(), 'w') : 0), [game.moves.length, game.end, live.clockAt]);
  const readB = useCallback(() => (useLive.getState().game ? remaining(useLive.getState(), 'b') : 0), [game.moves.length, game.end, live.clockAt]);
  const warn = Math.min(30_000, Number(game.tc.split('+')[0]) * 60_000 * 0.1);
  const bar = (c: Color) => {
    const p = c === 'w' ? game.white : game.black;
    return (
      <PlayerBar name={p.name} rating={p.rating != null ? `${p.rating}${p.provisional ? '?' : ''}` : undefined} color={c} fen={fens[ply]}
        note={c === foe && !game.opponentOnline && !game.end ? <Away ms={game.forfeitIn} /> : null}>
        <Clock read={c === 'w' ? readW : readB} running={game.ticking && !game.end && turn === c} warn={warn} own={c === you} />
      </PlayerBar>
    );
  };
  const resign = () => { setAsking(false); send({ t: 'resign', id: game.id }); };
  const Net = status === 'online' ? Wifi : WifiOff;
  return (
    <div className="table">
      <div className="board-col">
        {bar(other(orient))}
        <Board fen={fens[ply]} orientation={orient} movable={!game.end && ply === moves.length ? you : null} premove={premoves} onMove={move} lastMove={ply ? moves[ply - 1].uci : null} />
        {bar(orient)}
      </div>
      <aside className="side-col">
        <Panel title={`${game.mode === 'ranked' ? 'Ranked' : 'Casual'} ${game.tc}`} aside={<span className={`net ${status === 'online' ? route : 'lost'}`} title={ROUTE[route][1]}><Net size={14} />{status === 'online' ? ROUTE[route][0] : 'Reconnecting'}{route === 'peer' && peerRtt != null && ` ${peerRtt} ms`}</span>} className="fill">
          <MoveList moves={moves} ply={ply} onSelect={setView} />
          <BoardNav ply={ply} max={moves.length} go={setView} flip={() => setFlip(!flip)} />
          {game.end ? (
            <div className="result">
              <h3>{resultText(game.end.result, game.end.reason, you)}</h3>
              {rated && <p>Your rating: {rated.before} → <b>{rated.after}{rated.provisional ? '?' : ''}</b> <span className={rated.after >= rated.before ? 'up' : 'down'}>({rated.after >= rated.before ? '+' : ''}{rated.after - rated.before})</span></p>}
              {game.end.result && <Link className="btn primary wide" href={`/review/${game.id}`}>Review game</Link>}
              <div className="row"><button className="btn" disabled={rematch === you} onClick={() => send({ t: 'rematch', id: game.id })}>{rematch === you ? 'Rematch offered' : rematch ? 'Accept rematch' : 'Rematch'}</button>
                <button className="btn" onClick={() => findGame(game.tc, game.mode, false)}>New opponent</button><button className="btn" onClick={() => { leave(); go('/play'); }}>Close</button></div>
            </div>
          ) : (
            <>
              {game.drawOffer === foe && <Offer text="Your opponent offers a draw." yes={() => send({ t: 'draw', id: game.id })} no={() => send({ t: 'draw-decline', id: game.id })} />}
              {game.takebackOffer === foe && <Offer text="Your opponent asks to take a move back." yes={() => send({ t: 'takeback', id: game.id })} no={() => send({ t: 'takeback-decline', id: game.id })} />}
              {!game.ticking && <p className="muted center">{turn === you && moves.length < 2 ? 'Make your first move within 30 seconds.' : 'Waiting for your opponent’s first move.'}</p>}
              <div className="row">
                <button className="btn" disabled={game.drawOffer === you || moves.length < 2} onClick={() => send({ t: 'draw', id: game.id })}><Handshake size={16} /> {game.drawOffer === you ? 'Draw offered' : 'Offer draw'}</button>
                {game.mode === 'casual' && <button className="btn" disabled={game.takebackOffer === you || !moves.length} onClick={() => send({ t: 'takeback', id: game.id })}><RotateCcw size={16} /> Takeback</button>}
                <button className="btn" onClick={() => (confirmResign && moves.length >= 2 ? setAsking(true) : resign())}><Flag size={16} /> {moves.length < 2 ? 'Abort' : 'Resign'}</button>
              </div>
            </>
          )}
        </Panel>
      </aside>
      {asking && <Modal title="Resign this game?" onClose={() => setAsking(false)}><p>Your opponent will be given the win.</p><div className="row"><button className="btn danger" onClick={resign}>Resign</button><button className="btn" onClick={() => setAsking(false)}>Keep playing</button></div></Modal>}
    </div>
  );
}
const Offer = ({ text, yes, no }: { text: string; yes: () => void; no: () => void }) => <div className="offer" role="alert"><span>{text}</span><button className="btn primary" onClick={yes}>Accept</button><button className="btn" onClick={no}>Decline</button></div>;
function Away({ ms }: { ms: number | null }) {
  const [end] = useState(() => performance.now() + (ms ?? 0));
  const [now, setNow] = useState(performance.now());
  useEffect(() => { const t = setInterval(() => setNow(performance.now()), 500); return () => clearInterval(t); }, []);
  return <>Disconnected{ms != null ? `, forfeits in ${Math.max(0, Math.ceil((end - now) / 1000))} s` : ''}</>;
}
