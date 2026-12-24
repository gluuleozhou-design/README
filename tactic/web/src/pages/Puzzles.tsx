import { CalendarDays, ExternalLink, Flame, Lightbulb, SkipForward } from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Chess } from 'chess.js';
import { Link } from 'wouter';
import { lineToSan, numberedLine, uciToMove } from '@tactic/shared/san';
import type { Color } from '@tactic/shared/types';
import { Board, MiniBoard } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { LineChart, Meter, Stat } from '../components/Charts';
import { ago, Empty, Loading, Page, Panel, Segmented, SignInGate } from '../components/ui';
import { post } from '../lib/api';
import { moveSound, play } from '../lib/sound';
import { fail, useApi, useSession } from '../lib/store';

interface Attempt { attempt: string; fen: string; setup: string; solverMoves: number; kind: string; why: string | null }
interface Finish { solved: boolean; score: number; rating: { before: number; after: number } | null; puzzleRating: number; themes: { id: string; name: string; about: string }[]; solution: string[]; game: string; streaks: { current: number; best: number; daily: number } | null }
interface Stats { rating: { rating: number; provisional: boolean; games: number }; tried: number; solved: number; streaks: { current: number; best: number; daily: number }; themes: { id: string; name: string; tried: number; solved: number }[]; history: { id: string; score: number; delta: number | null; at: string; rating: number; themes: string[]; fen: string; moves: string[] }[]; ratings: { rating: number; at: string }[] }

export default function Puzzles() {
  const q = useMemo(() => new URLSearchParams(location.search), []);
  const [tab, setTab] = useState<'train' | 'progress'>('train');
  const [theme, setTheme] = useState<string | null>(q.get('theme'));
  const [daily, setDaily] = useState(q.get('daily') === '1');
  const user = useSession((s) => s.user);
  return (
    <Page title="Puzzles" className="wide" actions={<Segmented label="View" value={tab} onChange={setTab} options={[{ id: 'train', name: 'Train' }, { id: 'progress', name: 'Progress' }]} />}>
      {tab === 'train' ? <Trainer key={`${theme}${daily}`} theme={theme} setTheme={(t) => { setDaily(false); setTheme(t); }} daily={daily} setDaily={(d) => { setTheme(null); setDaily(d); }} /> : user ? <Progress pick={(t) => { setDaily(false); setTheme(t); setTab('train'); }} /> : <SignInGate what="see your puzzle progress" />}
    </Page>
  );
}

function Trainer({ theme, setTheme, daily, setDaily }: { theme: string | null; setTheme: (t: string | null) => void; daily: boolean; setDaily: (d: boolean) => void }) {
  const user = useSession((s) => s.user);
  const { data: themes } = useApi<{ themes: { id: string; name: string; count: number; about: string }[]; total: number; source: string }>('/api/puzzles/themes');
  const { data: stats, reload } = useApi<Stats>(user ? '/api/puzzles/stats' : null);
  const [level, setLevel] = useState(() => Number(localStorage.getItem('tactic.level')) || 1200);
  const [a, setA] = useState<Attempt | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [moves, setMoves] = useState<string[]>([]);
  const [phase, setPhase] = useState<'setup' | 'solve' | 'checking' | 'wrong' | 'done'>('setup');
  const [note, setNote] = useState<string | null>(null);
  const [hint, setHint] = useState<{ level: number; square?: string } | null>(null);
  const [end, setEnd] = useState<Finish | null>(null);
  const [ply, setPly] = useState<number | null>(null);
  const run = useRef(0);

  const next = useCallback(async () => {
    const mine = ++run.current;
    setA(null); setEnd(null); setMoves([]); setNote(null); setHint(null); setPly(null); setError(null); setPhase('setup');
    try {
      const got = await post<Attempt>('/api/puzzles/next', daily ? { daily: true } : { ...(theme ? { theme } : {}), ...(user ? {} : { level }) });
      if (run.current !== mine) return;
      setA(got);
      setTimeout(() => {
        if (run.current !== mine) return;
        setMoves([got.setup]);
        moveSound(lineToSan(got.fen, [got.setup])[0] ?? '');
        setPhase('solve');
      }, 650);
    } catch (e) { if (run.current === mine) setError((e as Error).message); }
  }, [theme, daily, user?.id, level]);
  useEffect(() => { void next(); return () => { run.current++; }; }, [next]);

  const fens = useMemo(() => { if (!a) return []; const c = new Chess(a.fen); const out = [c.fen()]; for (const m of moves) { c.move(uciToMove(m)); out.push(c.fen()); } return out; }, [a, moves]);
  const solver: Color = a ? (a.fen.split(' ')[1] === 'w' ? 'b' : 'w') : 'w';
  const at = ply ?? moves.length;

  const finish = (r: Finish) => { setEnd(r); setPhase('done'); setNote(null); setMoves(r.solution); setPly(r.solved ? r.solution.length : moves.length); play(r.solved ? 'good' : 'bad'); reload(); };
  const attempt = async (uci: string) => {
    if (!a || phase !== 'solve') return;
    const mine = run.current;
    const before = moves;
    setHint(null);
    setMoves([...before, uci]);
    setPhase('checking');
    try {
      const r = await post<{ ok: boolean; done?: boolean; reply?: string; nudge?: string; left?: number } & Partial<Finish>>(`/api/puzzles/attempts/${a.attempt}/move`, { uci });
      if (run.current !== mine) return;
      if (!r.ok) {
        play('bad');
        setPhase('wrong');
        setNote(r.nudge!);
        setTimeout(() => { if (run.current === mine) { setMoves(before); setPhase('solve'); } }, 650);
      } else if (r.done) {
        const f = r as unknown as Finish;
        // A different mate than the listed one still counts; keep what was played on the board.
        finish({ ...f, solution: f.solution[before.length] === uci ? f.solution : [...before, uci] });
      } else {
        moveSound('');
        setNote(`Right. ${r.left === 1 ? 'One more move' : `${r.left} more moves`}.`);
        setTimeout(() => { if (run.current === mine) { setMoves([...before, uci, r.reply!]); moveSound(''); setPhase('solve'); } }, 420);
      }
    } catch (e) { fail(e); if (run.current === mine) { setMoves(before); setPhase('solve'); } }
  };
  const askHint = async () => {
    if (!a) return;
    try { const h = await post<{ level: number; text: string; square?: string }>(`/api/puzzles/attempts/${a.attempt}/hint`); setHint(h); setNote(h.text); } catch (e) { fail(e); }
  };
  const reveal = async () => { if (a) try { finish(await post<Finish>(`/api/puzzles/attempts/${a.attempt}/reveal`)); } catch (e) { fail(e); } };
  const total = a?.solverMoves ?? 1;

  return (
    <div className="table puzzle">
      <div className="board-col">
        {error ? <div className="empty"><h3>No puzzle</h3><p>{error}</p><button className="btn" onClick={() => void next()}>Try again</button></div>
          : <Board fen={fens[at] ?? a?.fen ?? '8/8/8/8/8/8/8/8 w - - 0 1'} orientation={solver} movable={phase === 'solve' && ply === null ? solver : null} onMove={(u) => void attempt(u)} lastMove={at ? moves[at - 1] : null} marks={hint?.square ? { [hint.square]: 'hint' } : {}} />}
      </div>
      <aside className="side-col">
        <Panel title={daily ? 'Daily tactic' : theme ? themes?.themes.find((t) => t.id === theme)?.name ?? 'Theme' : 'Adaptive training'} aside={end ? <span className="muted">Rated {end.puzzleRating}</span> : <span className="muted">{total} move{total === 1 ? '' : 's'}</span>}>
          <div className={`verdict ${phase}`} role="status">
            {phase === 'done' && end ? <><h3>{end.solved ? (end.score === 1 ? 'Solved' : 'Solved with help') : 'Solution'}</h3>{end.rating && <p>Puzzle rating {end.rating.after} <span className={end.rating.after >= end.rating.before ? 'up' : 'down'}>({end.rating.after >= end.rating.before ? '+' : ''}{end.rating.after - end.rating.before})</span></p>}</>
              : <><h3><i className={`dot-${solver}`} />{solver === 'w' ? 'White' : 'Black'} to move</h3><p>{note ?? (phase === 'setup' ? 'Watch the last move.' : 'Find the strongest continuation.')}</p></>}
          </div>
          {end ? (
            <>
              <p className="pv">{a && numberedLine(a.fen, lineToSan(a.fen, moves, 30))}</p>
              <BoardNav ply={at} max={moves.length} go={setPly} />
              {[...end.themes].sort((a, b) => Number(b.id === theme) - Number(a.id === theme)).slice(0, 2).map((t) => <div className="concept" key={t.id}><Lightbulb size={18} /><div><b>{t.name}</b><p>{t.about}</p></div></div>)}
              <button className="btn primary big wide" onClick={() => (daily ? setDaily(false) : void next())}><SkipForward size={17} /> {daily ? 'Keep training' : 'Next puzzle'}</button>
              <div className="row"><Link className="btn quiet" href={`/analysis?fen=${encodeURIComponent(fens[1])}`}>Analyse</Link><a className="btn quiet" href={end.game} target="_blank" rel="noreferrer">Original game <ExternalLink size={14} /></a></div>
            </>
          ) : (
            <><div className="row"><button className="btn" disabled={phase !== 'solve' || hint?.level === 2} onClick={() => void askHint()}><Lightbulb size={16} /> {hint ? 'Stronger hint' : 'Hint'}</button><button className="btn" disabled={phase !== 'solve'} onClick={() => void reveal()}>Show solution</button></div>
              {a?.why && <p className="muted small">Chosen for you. {a.why}</p>}
              <p className="muted small">A clean solve gains rating. One hint counts half.</p></>
          )}
        </Panel>
        {stats && <div className="tiles"><Stat label="Puzzle rating" value={<>{stats.rating.rating}{stats.rating.provisional && '?'}</>} /><Stat label="Streak" value={<><Flame size={18} /> {stats.streaks.current}</>} note={`Best ${stats.streaks.best}`} /><Stat label="Daily streak" value={<><CalendarDays size={18} /> {stats.streaks.daily}</>} /></div>}
        {!user && <Panel><label className="range">Difficulty <b>{level}</b><input type="range" min={600} max={2400} step={100} value={level} onChange={(e) => { setLevel(Number(e.target.value)); localStorage.setItem('tactic.level', e.target.value); }} /></label><p className="muted small"><Link href="/register">Create an account</Link> and puzzles will adapt to you.</p></Panel>}
        <Panel title="Choose what to train" className="grow">
          <div className="chips"><button className={!theme && !daily ? 'on' : ''} onClick={() => setTheme(null)}>Adaptive</button><button className={daily ? 'on' : ''} onClick={() => setDaily(true)}>Daily</button>{themes?.themes.map((t) => <button key={t.id} className={theme === t.id ? 'on' : ''} title={`${t.about} ${t.count.toLocaleString()} puzzles`} onClick={() => setTheme(t.id)}>{t.name}</button>)}</div>
          {themes && <p className="muted small">{themes.total.toLocaleString()} puzzles. {themes.source}.</p>}
        </Panel>
      </aside>
    </div>
  );
}

function Progress({ pick }: { pick: (t: string) => void }) {
  const { data: s } = useApi<Stats>('/api/puzzles/stats');
  if (!s) return <Loading />;
  if (!s.tried) return <Empty title="No puzzles yet">Solve a few and your progress by theme shows up here.</Empty>;
  return (
    <div className="grid2">
      <div className="tiles span2"><Stat label="Rating" value={`${s.rating.rating}${s.rating.provisional ? '?' : ''}`} /><Stat label="Solved cleanly" value={`${Math.round((s.solved / s.tried) * 100)}%`} note={`${s.solved} of ${s.tried}`} /><Stat label="Best streak" value={s.streaks.best} /><Stat label="Daily streak" value={s.streaks.daily} /></div>
      <Panel title="Puzzle rating">{s.ratings.length ? <LineChart points={s.ratings.map((r, i) => ({ x: i, y: r.rating, label: new Date(r.at).toLocaleDateString() }))} /> : <p className="muted">Solve a rated puzzle first.</p>}</Panel>
      <Panel title="By theme"><ul className="themebars">{s.themes.map((t) => <li key={t.id}><button onClick={() => pick(t.id)}><span>{t.name}</span><Meter value={(t.solved / t.tried) * 100} /><small>{Math.round((t.solved / t.tried) * 100)}% of {t.tried}</small></button></li>)}</ul></Panel>
      <Panel title="History" className="span2"><div className="phistory">{s.history.map((h) => { const c = new Chess(h.fen); c.move(uciToMove(h.moves[0])); return <Link key={h.id} href={`/analysis?fen=${encodeURIComponent(c.fen())}`} title="Open on the analysis board"><MiniBoard fen={c.fen()} orientation={c.turn()} /><b className={h.score === 1 ? 'win' : h.score ? 'draw' : 'loss'}>{h.score === 1 ? 'Solved' : h.score ? 'With a hint' : 'Missed'}{h.delta != null ? ` ${h.delta >= 0 ? '+' : ''}${h.delta}` : ''}</b><small>{h.rating} · {h.themes[0]}</small><small>{ago(h.at)}</small></Link>; })}</div></Panel>
    </div>
  );
}
