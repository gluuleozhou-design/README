import { ArrowRight, RotateCcw } from 'lucide-react';
import { useMemo, useState } from 'react';
import { Chess } from 'chess.js';
import { Link } from 'wouter';
import { CONCEPTS } from '@tactic/shared/explain';
import { lineToSan, numberedLine, uciToMove } from '@tactic/shared/san';
import { THEMES } from '@tactic/shared/tactics';
import type { Theme } from '@tactic/shared/tactics';
import type { Color } from '@tactic/shared/types';
import { Board } from '../components/Board';
import { Empty, Loading, Page, Panel, SignInGate } from '../components/ui';
import { post } from '../lib/api';
import { judgeAttempt } from '../lib/engine';
import { play } from '../lib/sound';
import { fail, useApi, useSession } from '../lib/store';

interface Item { id: string; gameId: string; ply: number; fen: string; line: string[]; best: string; played: string; theme: Theme | null; box: number; game: string }
/** Positions the player got wrong in their own games, returning at growing intervals. */
export default function Practice() {
  const user = useSession((s) => s.user);
  const game = useMemo(() => new URLSearchParams(location.search).get('game'), []);
  const [all, setAll] = useState(false);
  const { data } = useApi<{ items: Item[] }>(user ? `/api/practice?${game ? `game=${game}` : all ? 'all=1' : ''}` : null);
  const [i, setI] = useState(0);
  if (!user) return <Page title="Your mistakes"><SignInGate what="practise your own mistakes" /></Page>;
  if (!data) return <Loading />;
  const item = data.items[i];
  return (
    <Page title="Your mistakes" lead={game ? 'Positions from this game' : 'Positions you got wrong, repeated until they stick'} className="wide">
      {item ? <Exercise key={item.id} item={item} left={data.items.length - i - 1} next={() => setI(i + 1)} />
        : data.items.length ? <Empty title="Session finished" action={<Link className="btn primary" href="/learn">Back to Learn</Link>}>{`You worked through ${data.items.length} position${data.items.length === 1 ? '' : 's'}. They come back when it is time to check them again.`}</Empty>
        : <Empty title="Nothing is due" action={<div className="row center">{!game && !all && <button className="btn" onClick={() => setAll(true)}>Practise ahead</button>}<Link className="btn primary" href="/games">Review a game</Link></div>}>{game ? 'This game has no serious mistakes to practise.' : 'Review your games and the biggest mistakes are added here.'}</Empty>}
    </Page>
  );
}

function Exercise({ item, left, next }: { item: Item; left: number; next: () => void }) {
  const [tried, setTried] = useState<string | null>(null);
  const [state, setState] = useState<'ask' | 'checking' | 'wrong' | 'right' | 'shown'>('ask');
  const [fails, setFails] = useState(0);
  const side = item.fen.split(' ')[1] as Color;
  const [back, setBack] = useState<string | null>(null);
  const record = (solved: boolean) => post<{ nextInDays: number }>(`/api/practice/${item.id}`, { solved }).then((r) => setBack(solved ? `Comes back in ${r.nextInDays} day${r.nextInDays === 1 ? '' : 's'}.` : 'Comes back later today.'), fail);
  const attempt = async (uci: string) => {
    setTried(uci);
    setState('checking');
    try {
      const r = await judgeAttempt(item.fen, uci, item.line[0]);
      play(r.ok ? 'good' : 'bad');
      if (r.ok) { setState('right'); if (!fails) void record(true); } else { setState('wrong'); if (!fails) void record(false); setFails(fails + 1); }
    } catch (e) { fail(e); setTried(null); setState('ask'); }
  };
  const show = () => { if (!fails) void record(false); setTried(item.line[0]); setState('shown'); };
  const fen = useMemo(() => { if (!tried) return item.fen; const c = new Chess(item.fen); c.move(uciToMove(tried)); return c.fen(); }, [tried, item]);
  const open = state === 'right' || state === 'shown';
  return (
    <div className="table">
      <div className="board-col"><Board fen={fen} orientation={side} movable={state === 'ask' ? side : null} onMove={(u) => void attempt(u)} lastMove={tried} arrows={open ? [{ from: item.line[0].slice(0, 2), to: item.line[0].slice(2, 4), tone: 'best' }] : []} marks={fails >= 2 && state === 'ask' ? { [item.line[0].slice(0, 2)]: 'hint' } : {}} /></div>
      <aside className="side-col"><Panel title={`${side === 'w' ? 'White' : 'Black'} to move`} aside={<span className="muted">{left} more</span>}>
        <p role="status">{state === 'ask' ? `In ${item.game} you played ${item.played}. Find something better.` : state === 'checking' ? 'Checking your move…' : state === 'wrong' ? 'Not strong enough. Look once more.' : state === 'right' ? 'That is it.' : `${item.best} was the move.`}</p>
        {fails >= 1 && !open && item.theme && <p className="muted">Idea: {THEMES[item.theme].toLowerCase()}.</p>}
        {open && <p className="pv">{numberedLine(item.fen, lineToSan(item.fen, item.line))}</p>}
        {open && item.theme && <div className="concept"><div><b>{THEMES[item.theme]}</b><p>{CONCEPTS[item.theme]}</p></div></div>}
        {back && open && <p className="muted">{back}</p>}
        <div className="row">
          {state === 'wrong' && <button className="btn primary" onClick={() => { setTried(null); setState('ask'); }}><RotateCcw size={15} /> Try again</button>}
          {!open && <button className="btn" onClick={show}>Show the answer</button>}
          {open && <button className="btn primary" onClick={next}>Continue <ArrowRight size={16} /></button>}
          <Link className="btn quiet" href={`/review/${item.gameId}?ply=${item.ply}`}>See it in the game</Link>
        </div>
      </Panel></aside>
    </div>
  );
}
