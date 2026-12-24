import { BookMarked, GraduationCap, Plus, Search, Trash2 } from 'lucide-react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Chess } from 'chess.js';
import { Link } from 'wouter';
import { formatScore } from '@tactic/shared/evaluation';
import { epd, uciToMove } from '@tactic/shared/san';
import type { Color } from '@tactic/shared/types';
import { Board } from '../components/Board';
import type { Arrow } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { ResultBar } from '../components/Charts';
import { MoveList } from '../components/MoveList';
import { OpeningTree } from '../components/OpeningTree';
import { Empty, Loading, Panel, Problem, Segmented, SignInGate } from '../components/ui';
import { api, post } from '../lib/api';
import { openingOf, useBook } from '../lib/book';
import { exploreAt } from '../lib/explore';
import type { Explore, Source } from '../lib/explore';
import { SUGGESTIONS } from '../lib/recommend';
import type { Experience, Style, Suggestion } from '../lib/recommend';
import { moveSound, play } from '../lib/sound';
import { fail, toast, useApi, useSession } from '../lib/store';
import { useAnalysis } from '../lib/useAnalysis';

interface RepMove { epd: string; uci: string; san: string; seen: number; known: number }
interface Rep { id: string; name: string; color: Color; moves: RepMove[] }
type Tab = 'explore' | 'find' | 'repertoire' | 'mine';

export const sanLine = (san: string): string[] => { const c = new Chess(); return san.replace(/\d+\.+\s*/g, '').trim().split(/\s+/).filter(Boolean).map((s) => { const m = c.move(s); return m.from + m.to + (m.promotion ?? ''); }); };

export default function Openings() {
  const q = useMemo(() => new URLSearchParams(location.search), []);
  const user = useSession((s) => s.user);
  const [line, setLine] = useState<string[]>(() => q.get('line')?.split(',').filter(Boolean) ?? []);
  const [ply, setPly] = useState(line.length);
  const [tab, setTab] = useState<Tab>(q.get('find') ? 'find' : 'explore');
  const [source, setSource] = useState<Source>('masters');
  const [orient, setOrient] = useState<Color>('w');
  const [drill, setDrill] = useState<Rep | null>(null);
  const reps = useApi<{ repertoires: Rep[]; limit: number | null }>(user ? '/api/repertoires' : null);
  const named = useBook();
  const pos = useMemo(() => { const c = new Chess(); const fens = [c.fen()]; const sans: string[] = []; for (const u of line) { try { sans.push(c.move(uciToMove(u)).san); fens.push(c.fen()); } catch { break; } } return { fens, sans }; }, [line]);
  const fen = pos.fens[Math.min(ply, pos.fens.length - 1)];
  const [hover, setHover] = useState<string | null>(null);

  const go = useCallback((more: string[]) => { setLine((l) => { const next = [...l.slice(0, ply), ...more]; return next; }); setPly(ply + more.length); setHover(null); play('move'); }, [ply]);
  const load = (ucis: string[], color?: Color) => { setLine(ucis); setPly(ucis.length); if (color) setOrient(color); setTab('explore'); };
  const opening = named ? openingOf(pos.fens.slice(0, ply + 1)) : null;
  const here = reps.data?.repertoires.flatMap((r) => r.moves.filter((m) => m.epd === epd(fen)).map((m) => ({ ...m, rep: r }))) ?? [];
  const arrows: Arrow[] = hover ? [{ from: hover.slice(0, 2), to: hover.slice(2, 4), tone: 'best' }] : here.map((m) => ({ from: m.uci.slice(0, 2), to: m.uci.slice(2, 4), tone: 'alt' as const }));

  if (drill) return <Drill rep={drill} close={() => { setDrill(null); reps.reload(); }} />;
  return (
    <div className="table openings">
      <div className="board-col">
        <div className="opening-name"><h1>{opening ?? (ply ? 'Unnamed position' : 'Opening Explorer')}</h1></div>
        <Board fen={fen} orientation={orient} movable="both" onMove={(u) => { moveSound(''); if (line[ply] === u) setPly(ply + 1); else go([u]); }} lastMove={ply ? line[ply - 1] : null} arrows={arrows} />
        <BoardNav ply={ply} max={line.length} go={setPly} flip={() => setOrient(orient === 'w' ? 'b' : 'w')}><Link className="btn quiet" href={`/analysis?line=${line.slice(0, ply).join(',')}`}>Analyse</Link></BoardNav>
        <div className="mini-moves"><MoveList moves={pos.sans.map((san) => ({ san }))} ply={ply} onSelect={setPly} /></div>
      </div>
      <aside className="side-col">
        <div className="tabs" role="tablist">{([['explore', 'Explore'], ['find', 'Find'], ['repertoire', 'Repertoire'], ['mine', 'Your games']] as [Tab, string][]).map(([k, n]) => <button key={k} role="tab" aria-selected={tab === k} className={tab === k ? 'on' : ''} onClick={() => setTab(k)}>{n}</button>)}</div>
        {tab === 'explore' && <Explorer fen={fen} source={source} setSource={setSource} go={go} hover={setHover} />}
        {tab === 'find' && <Find initial={q.get('find') ?? ''} source={source} load={load} />}
        {tab === 'repertoire' && (!user ? <SignInGate what="build a repertoire" /> : !reps.data ? <Loading /> : <Repertoires data={reps.data} reload={reps.reload} line={line.slice(0, ply)} here={here} go={go} drill={setDrill} />)}
        {tab === 'mine' && (user ? <Mine source={source} /> : <SignInGate what="compare your games" />)}
      </aside>
    </div>
  );
}

function Explorer({ fen, source, setSource, go, hover }: { fen: string; source: Source; setSource: (s: Source) => void; go: (m: string[]) => void; hover: (u: string | null) => void }) {
  const [state, setState] = useState<{ key: string; data: Explore | null; error: string | null }>({ key: '', data: null, error: null });
  const key = `${source}${fen}`;
  useEffect(() => { let live = true; exploreAt(fen, source).then((data) => live && setState({ key, data, error: null }), (e: Error) => live && setState({ key, data: null, error: e.message })); return () => { live = false; }; }, [key]);
  const { eval: ev } = useAnalysis(fen, true);
  const d = state.data;
  const best = ev?.lines[0];
  const san = useMemo(() => { if (!best?.moves[0]) return null; try { return new Chess(fen).move(uciToMove(best.moves[0])).san; } catch { return null; } }, [fen, best?.moves[0]]);
  return (
    <>
      <Panel title="Continuations" aside={<Segmented label="Games" value={source} onChange={setSource} options={[{ id: 'masters', name: 'Masters' }, { id: 'players', name: 'Rated players' }]} />}>
        {state.error ? <Problem text={state.error} /> : !d ? <Loading /> : d.moves.length ? (
          <table className={`explorer ${state.key === key ? '' : 'stale'}`}><thead><tr><th>Move</th><th>Games</th><th>White, draw, Black</th></tr></thead>
            <tbody>{d.moves.slice(0, 10).map((m) => { const e = ev?.lines.find((l) => l.moves[0] === m.uci); return <tr key={m.uci} onMouseEnter={() => hover(m.uci)} onMouseLeave={() => hover(null)} onClick={() => go([m.uci])}><td><button onFocus={() => hover(m.uci)} onBlur={() => hover(null)}><b>{m.san}</b></button>{e && <small title="Stockfish evaluation">{formatScore(e.score)}</small>}</td><td>{m.total.toLocaleString()}<small>{Math.round((m.total / d.total) * 100)}%</small></td><td><ResultBar tone="colors" labels={['White wins', 'Draw', 'Black wins']} w={m.white} d={m.draws} b={m.black} /></td></tr>; })}</tbody></table>
        ) : <p className="muted">No games in this database reached this position{source === 'masters' ? '. Try the rated players' : ''}.</p>}
        {san && best && <button className="engine-pick" onClick={() => go([best.moves[0]])}>Stockfish recommends <b>{san}</b> <span>{formatScore(best.score)}</span><small>depth {ev!.depth}</small></button>}
        {d && <p className="muted small">{d.total.toLocaleString()} of {d.source.games.toLocaleString()} games. {d.source.label}. {d.source.origin}.</p>}
      </Panel>
      <Panel title="Popular lines"><OpeningTree fen={fen} source={source} go={go} /></Panel>
    </>
  );
}

function Find({ initial, source, load }: { initial: string; source: Source; load: (ucis: string[], c?: Color) => void }) {
  const [text, setText] = useState(initial);
  const { data } = useApi<{ eco: string; name: string; pgn: string }[]>('/api/openings/list');
  const [style, setStyle] = useState<Style>('attacking');
  const [level, setLevel] = useState<Experience>('new');
  const [color, setColor] = useState<Color>('w');
  const words = text.toLowerCase().replace(/[’]/g, "'").split(/\s+/).filter(Boolean);
  const hits = useMemo(() => (words.length && data ? data.filter((o) => words.every((w) => `${o.eco} ${o.name}`.toLowerCase().includes(w))).sort((a, b) => a.name.length - b.name.length).slice(0, 40) : []), [text, data]);
  return (
    <>
      <Panel title="Find an opening"><label className="search"><Search size={17} /><input type="search" value={text} onChange={(e) => setText(e.target.value)} placeholder="Name or ECO code" aria-label="Opening name or ECO code" /></label>
        {words.length > 0 && <ul className="opening-hits">{hits.map((o) => <li key={o.eco + o.name + o.pgn}><button onClick={() => load(sanLine(o.pgn))}><b>{o.name}</b><small>{o.eco} · {o.pgn}</small></button></li>)}{data && !hits.length && <li className="muted">No opening matches.</li>}</ul>}</Panel>
      {!words.length && <Panel title="Openings that suit you">
        <div className="row wrap"><Segmented label="Colour" value={color} onChange={setColor} options={[{ id: 'w', name: 'White' }, { id: 'b', name: 'Black' }]} /><Segmented label="Style" value={style} onChange={setStyle} options={[{ id: 'attacking', name: 'Attacking' }, { id: 'solid', name: 'Solid' }, { id: 'positional', name: 'Positional' }]} /><Segmented label="Experience" value={level} onChange={setLevel} options={[{ id: 'new', name: 'New' }, { id: 'club', name: 'Club' }, { id: 'advanced', name: 'Advanced' }]} /></div>
        <ul className="suggest">{SUGGESTIONS.filter((s) => s.color === color && s.styles.includes(style) && s.levels.includes(level)).map((s) => <Suggested key={s.name} s={s} source={source} open={() => load(sanLine(s.san), s.color)} />)}</ul>
        {!SUGGESTIONS.some((s) => s.color === color && s.styles.includes(style) && s.levels.includes(level)) && <p className="muted">Nothing fits all three. Try another style.</p>}
      </Panel>}
    </>
  );
}
function Suggested({ s, source, open }: { s: Suggestion; source: Source; open: () => void }) {
  const [d, setD] = useState<{ w: number; d: number; b: number } | null>(null);
  useEffect(() => { let live = true; const c = new Chess(); for (const m of sanLine(s.san)) c.move(uciToMove(m)); exploreAt(c.fen(), source).then((e) => live && setD(e.moves.reduce((a, m) => ({ w: a.w + m.white, d: a.d + m.draws, b: a.b + m.black }), { w: 0, d: 0, b: 0 })), () => undefined); return () => { live = false; }; }, [s, source]);
  const n = d ? d.w + d.d + d.b : 0;
  return <li><button onClick={open}><b>{s.name}{s.against && <small>against {s.against}</small>}</b><span>{s.why}</span>{n > 0 && <><ResultBar tone="colors" labels={['White wins', 'Draw', 'Black wins']} {...d!} /><small>{n.toLocaleString()} games in the database</small></>}</button></li>;
}

function Repertoires({ data, reload, line, here, go, drill }: { data: { repertoires: Rep[]; limit: number | null }; reload: () => void; line: string[]; here: (RepMove & { rep: Rep })[]; go: (m: string[]) => void; drill: (r: Rep) => void }) {
  const [name, setName] = useState('');
  const [color, setColor] = useState<Color>('w');
  const create = async (e: React.FormEvent) => { e.preventDefault(); try { await post('/api/repertoires', { name, color }); setName(''); reload(); } catch (x) { fail(x); } };
  const add = async (r: Rep) => { try { await post(`/api/repertoires/${r.id}/line`, { moves: line }); toast(`Added to ${r.name}.`, 'good'); reload(); } catch (x) { fail(x); } };
  return (
    <>
      <Panel title="Your repertoires">
        {data.repertoires.length ? <ul className="reps">{data.repertoires.map((r) => { const own = r.moves.filter((m) => m.epd.split(' ')[1] === r.color); const known = own.filter((m) => m.known >= 2).length; return (
          <li key={r.id}><div><b><i className={`dot-${r.color}`} />{r.name}</b><small>{own.length} position{own.length === 1 ? '' : 's'}, {known} well known</small></div>
            <div className="row"><button className="btn primary" disabled={!own.length} onClick={() => drill(r)}><GraduationCap size={16} /> Drill</button><button className="btn" disabled={!line.length} title={line.length ? 'Add the moves on the board' : 'Play the line on the board first'} onClick={() => void add(r)}><Plus size={16} /> Add line</button><button className="icon-btn" aria-label={`Delete ${r.name}`} title="Delete" onClick={() => { if (confirm(`Delete “${r.name}” and its lines?`)) api('DELETE', `/api/repertoires/${r.id}`).then(reload, fail); }}><Trash2 size={16} /></button></div></li>); })}</ul>
          : <Empty title="No repertoire yet">Create one, play a line on the board and add it.</Empty>}
        <form className="row new-rep" onSubmit={create}><input required maxLength={60} value={name} onChange={(e) => setName(e.target.value)} placeholder="Name, such as White with e4" aria-label="Repertoire name" /><Segmented label="Colour" value={color} onChange={setColor} options={[{ id: 'w', name: 'White' }, { id: 'b', name: 'Black' }]} /><button className="btn">Create</button></form>
        {data.limit && data.repertoires.length >= data.limit && <p className="muted small">The free plan includes {data.limit}. <Link href="/premium">Premium</Link> has no limit.</p>}
      </Panel>
      <Panel title="In this position">{here.length ? <ul className="reps">{here.map((m) => <li key={m.rep.id + m.uci}><button className="link" onClick={() => go([m.uci])}><BookMarked size={15} /> <b>{m.san}</b> <small>{m.rep.name}</small></button><button className="icon-btn" aria-label={`Remove ${m.san}`} title="Remove this move" onClick={() => api('DELETE', `/api/repertoires/${m.rep.id}/line`, { epd: m.epd, uci: m.uci }).then(reload, fail)}><Trash2 size={15} /></button></li>)}</ul> : <p className="muted">None of your repertoires has a move here.</p>}</Panel>
    </>
  );
}

/** Walks the repertoire from the start; the other side plays any prepared reply, weak spots first. */
function Drill({ rep, close }: { rep: Rep; close: () => void }) {
  const [moves, setMoves] = useState<string[]>([]);
  const [wrong, setWrong] = useState<string | null>(null);
  const [score, setScore] = useState({ right: 0, total: 0 });
  const [missed, setMissed] = useState(false);
  const known = useMemo(() => new Map(rep.moves.map((m) => [m.epd + m.uci, m.known])), [rep]);
  const fen = useMemo(() => { const c = new Chess(); moves.forEach((m) => c.move(uciToMove(m))); return c.fen(); }, [moves]);
  const options = rep.moves.filter((m) => m.epd === epd(fen));
  const mine = fen.split(' ')[1] === rep.color;
  const over = !options.length;
  useEffect(() => {
    if (mine || over) return;
    const t = setTimeout(() => {
      const w = options.map((o) => 1 / (1 + (known.get(o.epd + o.uci) ?? 0)));
      let x = Math.random() * w.reduce((a, b) => a + b, 0);
      const pick = options.find((_, i) => (x -= w[i]) <= 0) ?? options[0];
      known.set(pick.epd + pick.uci, (known.get(pick.epd + pick.uci) ?? 0) + 1);
      moveSound(pick.san);
      setMoves((m) => [...m, pick.uci]);
    }, 450);
    return () => clearTimeout(t);
  }, [fen, mine, over]);
  const answer = (uci: string) => {
    const want = options[0];
    const ok = uci === want.uci;
    if (!missed) { setScore((s) => ({ right: s.right + (ok ? 1 : 0), total: s.total + 1 })); post(`/api/repertoires/${rep.id}/drill`, { epd: want.epd, uci: want.uci, correct: ok }).catch(fail); }
    if (ok) { moveSound(want.san); setMissed(false); setWrong(null); setMoves([...moves, uci]); } else { play('bad'); setMissed(true); setWrong(uci); }
  };
  return (
    <div className="table">
      <div className="board-col"><Board fen={fen} orientation={rep.color} movable={mine && !over ? rep.color : null} onMove={answer} lastMove={moves.at(-1) ?? null} arrows={wrong && mine && options[0] ? [{ from: options[0].uci.slice(0, 2), to: options[0].uci.slice(2, 4), tone: 'best' }] : []} /></div>
      <aside className="side-col"><Panel title={rep.name} aside={<span className="muted">{score.right} of {score.total}</span>}>
        <p role="status">{over ? 'End of the line.' : wrong ? `Your repertoire plays ${options[0]?.san} here. Play it to go on.` : mine ? 'Play your prepared move.' : 'Waiting for the reply.'}</p>
        <div className="row">{over && <button className="btn primary" onClick={() => { setMoves([]); setWrong(null); setMissed(false); }}>Next line</button>}<button className="btn" onClick={close}>Finish</button></div>
      </Panel></aside>
    </div>
  );
}

interface Report { record: { opening: string; color: Color; games: number; score: number; accuracy: number | null }[]; deviations: { gameId: string; ply: number; played: string; expected: string; repertoire: string; opening: string | null }[]; mistakes: { gameId: string; ply: number; san: string; best: string | null; opening: string }[] }
function Mine({ source: _ }: { source: Source }) {
  const { data, error } = useApi<Report>('/api/openings/report');
  if (error) return <Problem text={error} />;
  if (!data) return <Loading />;
  if (!data.record.length) return <Empty title="No games to compare" action={<Link className="btn" href="/bots">Play a bot</Link>}>Your results by opening appear here after a few games.</Empty>;
  const no = (p: number) => `${Math.floor(p / 2) + 1}${p % 2 ? '…' : '.'}`;
  return (
    <>
      <Panel title="How your openings score"><table className="results"><thead><tr><th>Opening</th><th>Games</th><th>Score</th><th>Accuracy</th></tr></thead><tbody>{data.record.slice(0, 12).map((r) => <tr key={r.opening + r.color}><th scope="row"><i className={`dot-${r.color}`} />{r.opening}</th><td>{r.games}</td><td>{r.score}%</td><td>{r.accuracy != null ? `${r.accuracy}%` : '–'}</td></tr>)}</tbody></table></Panel>
      <Panel title="Where you left your repertoire">{data.deviations.length ? <ul className="plain">{data.deviations.map((d) => <li key={d.gameId}><Link href={`/review/${d.gameId}?ply=${d.ply}`}>{no(d.ply)} {d.played} instead of <b>{d.expected}</b> <small className="muted">{d.repertoire}</small></Link></li>)}</ul> : <p className="muted">No game left a prepared line on your side.</p>}</Panel>
      <Panel title="Opening mistakes">{data.mistakes.length ? <ul className="plain">{data.mistakes.map((m) => <li key={m.gameId + m.ply}><Link href={`/review/${m.gameId}?ply=${m.ply}`}>{no(m.ply)} {m.san}{m.best && <>, better <b>{m.best}</b></>} <small className="muted">{m.opening}</small></Link></li>)}</ul> : <p className="muted">No early mistakes in your reviewed games.</p>}</Panel>
    </>
  );
}
