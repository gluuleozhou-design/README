import { Bot, ChevronDown, Dumbbell, Lightbulb, Microscope, Play as PlayIcon, RotateCcw, Share2, Target, Undo2 } from 'lucide-react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Chess } from 'chess.js';
import { Link } from 'wouter';
import { describeScore, formatScore } from '@tactic/shared/evaluation';
import { CONCEPTS } from '@tactic/shared/explain';
import { toFacts } from '@tactic/shared/insights';
import { CLASSES, CLASS_LABEL, expandGame, isError, isSerious } from '@tactic/shared/review';
import type { GameReview, ReviewedMove } from '@tactic/shared/review';
import { numberedLine, START_FEN, uciToMove } from '@tactic/shared/san';
import { THEMES } from '@tactic/shared/tactics';
import type { Color, PositionEval } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import { Board } from '../components/Board';
import type { Arrow, Mark } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { EvalGraph } from '../components/Charts';
import { ClassIcon } from '../components/ClassIcon';
import { shareGame } from '../components/GameRow';
import { MoveList } from '../components/MoveList';
import { PlayerBar } from '../components/Table';
import { clockText, EvalBar, Loading, Panel, Problem, Segmented } from '../components/ui';
import { api } from '../lib/api';
import { judgeAttempt } from '../lib/engine';
import { useReview } from '../lib/review';
import { moveSound, play } from '../lib/sound';
import { fail, useApi, useSession } from '../lib/store';
import type { AnalysisMode } from '../lib/store';
import { loadLocalGame, resultText } from '../lib/types';
import type { GameRecord } from '../lib/types';

const MODES: { id: AnalysisMode; name: string; title: string }[] = [
  { id: 'quick', name: 'Quick', title: 'Useful within seconds. Key moments are checked at greater depth.' },
  { id: 'deep', name: 'Deep', title: 'Every move is checked again at greater depth. Usually a minute or so.' },
  { id: 'maximum', name: 'Maximum', title: 'Full depth for every move. Can take several minutes.' },
];
type Mode = { kind: 'game' } | { kind: 'line'; title: string; from: string; fens: string[]; ucis: string[]; at: number; playing: boolean } | { kind: 'retry'; m: ReviewedMove; tried: string | null; fails: number; state: 'ask' | 'checking' | 'wrong' | 'right'; note: string };

export default function Review({ id }: { id: string }) {
  const user = useSession((s) => s.user);
  const isLocal = id === 'local';
  const { data, error, reload } = useApi<GameRecord>(isLocal ? null : `/api/games/${id}`);
  const local = useMemo(() => (isLocal ? loadLocalGame() : null), [isLocal]);
  const game = isLocal ? local : data;
  const wantsSaved = !isLocal && !!user && !!data?.mine;
  const saved = useApi<{ mode: AnalysisMode; evals: (PositionEval | null)[] }>(wantsSaved ? `/api/games/${id}/review` : null);
  if (isLocal && !local) return <div className="page"><Problem text="This game was only kept in this tab and is no longer available. Create an account to keep your games." /></div>;
  if (error && !data) return <div className="page"><Problem text={error} retry={reload} /></div>;
  if (!game) return <Loading label="Loading game" />;
  if (!game.moves.length) return <div className="page"><Problem text="This game has no moves to review." /></div>;
  return <Session game={game} saved={!wantsSaved ? null : saved.loading ? undefined : saved.data} />;
}

function Session({ game, saved }: { game: GameRecord; saved: { mode: AnalysisMode; evals: (PositionEval | null)[] } | null | undefined }) {
  const user = useSession((s) => s.user);
  const settings = useSession((s) => s.settings);
  const start = game.startFen ?? START_FEN;
  const moves = useMemo(() => expandGame(game.moves, start, game.clocks), [game, start]);
  const fens = useMemo(() => [moves[0].fenBefore, ...moves.map((m) => m.fenAfter)], [moves]);
  const [viewer, setViewer] = useState<Color | null>(game.you);
  const [mode, setMode] = useState<AnalysisMode>(settings.reviewMode);
  const [started, setStarted] = useState(settings.autoReview);
  const [flip, setFlip] = useState(false);
  const [ply, setPly] = useState(() => { const p = new URLSearchParams(location.search).get('ply'); return p ? Math.min(moves.length, Number(p) + 1) : 0; });
  const [view, setView] = useState<Mode>({ kind: 'game' });
  const [showAll, setShowAll] = useState(false);
  const orient: Color = flip ? other(viewer ?? 'w') : viewer ?? 'w';

  const save = useCallback((r: GameReview, evals: PositionEval[]) => {
    play('good');
    if (game.id === 'local' || !game.mine || !user || !viewer) return;
    api('PUT', `/api/games/${game.id}/review`, { color: viewer, mode, accuracy: r.accuracy[viewer], acpl: r.acpl[viewer], facts: toFacts(r.moves, viewer), evals: evals.map((e) => ({ fen: e.fen, depth: e.depth, lines: e.lines.map((l) => ({ ...l, moves: l.moves.slice(0, 14) })), ...(e.terminal ? { terminal: e.terminal } : {}) })) }).catch(fail);
  }, [game, user, viewer, mode]);
  const { review, progress, label, done, error, minDepth } = useReview(started ? moves : null, viewer, mode, saved, save);

  const go = useCallback((p: number) => {
    setView({ kind: 'game' });
    setPly((cur) => { if (p === cur + 1) moveSound(moves[cur].san); return p; });
  }, [moves]);
  const m = ply ? review?.moves[ply - 1] ?? null : null;

  // ——— lines and retries ———
  const showLine = (title: string, from: string, ucis: string[]) => {
    const c = new Chess(from);
    const list = [from];
    const ok: string[] = [];
    for (const u of ucis.slice(0, 10)) { try { c.move(uciToMove(u)); } catch { break; } list.push(c.fen()); ok.push(u); }
    setView({ kind: 'line', title, from, fens: list, ucis: ok, at: 0, playing: true });
  };
  useEffect(() => {
    if (view.kind !== 'line' || !view.playing) return;
    if (view.at >= view.ucis.length) return setView({ ...view, playing: false });
    const t = setTimeout(() => { play('move'); setView({ ...view, at: view.at + 1 }); }, view.at ? 950 : 500);
    return () => clearTimeout(t);
  }, [view]);
  const retry = (x: ReviewedMove) => { setPly(x.ply + 1); setView({ kind: 'retry', m: x, tried: null, fails: 0, state: 'ask', note: '' }); };
  const attempt = async (uci: string) => {
    if (view.kind !== 'retry') return;
    const x = view.m;
    setView({ ...view, tried: uci, state: 'checking' });
    try {
      const r = await judgeAttempt(x.fenBefore, uci, x.best?.uci ?? null);
      const exact = uci === x.best?.uci;
      play(r.ok ? 'good' : 'bad');
      setView((v) => (v.kind !== 'retry' || v.tried !== uci ? v : r.ok
        ? { ...v, state: 'right', note: exact ? `${x.best!.san} is the move. ${x.explanation.bestWhy ?? ''}` : `That works too, and is about as strong as ${x.best?.san}.` }
        : { ...v, state: 'wrong', fails: v.fails + 1, note: uci === x.uci ? `That is the move from the game.` : `Not quite. That leaves ${formatScore(r.eval.lines[0]?.score ?? { t: 'cp', v: 0 })}.` }));
    } catch (e) { fail(e); setView((v) => (v.kind === 'retry' ? { ...v, state: 'ask', tried: null } : v)); }
  };

  // ——— what the board shows ———
  let fen = fens[ply];
  let last: string | null = ply ? moves[ply - 1].uci : null;
  let arrows: Arrow[] = [];
  let marks: Record<string, Mark> = {};
  if (view.kind === 'line') {
    fen = view.fens[view.at];
    last = view.at ? view.ucis[view.at - 1] : null;
    const n = view.ucis[view.at];
    if (n) arrows = [{ from: n.slice(0, 2), to: n.slice(2, 4), tone: 'best' }];
  } else if (view.kind === 'retry') {
    fen = view.m.fenBefore;
    last = view.m.ply ? moves[view.m.ply - 1].uci : null;
    if (view.tried && view.state !== 'ask') {
      const c = new Chess(fen);
      try { c.move(uciToMove(view.tried)); fen = c.fen(); last = view.tried; } catch { /* checked by the board */ }
    }
    if (view.state === 'ask' && view.fails >= 2 && view.m.best) marks = { [view.m.best.uci.slice(0, 2)]: 'hint' };
  } else if (m && isError(m.cls)) {
    if (m.best) arrows.push({ from: m.best.uci.slice(0, 2), to: m.best.uci.slice(2, 4), tone: 'best' });
    const r = m.reply.line[0];
    if (r && punished(m)) arrows.push({ from: r.slice(0, 2), to: r.slice(2, 4), tone: 'bad' });
  }
  const score = view.kind === 'game' ? review?.scores[ply] ?? null : view.kind === 'retry' ? view.m.scoreBefore : null;
  const clockAt = (c: Color) => { for (let i = ply - 1; i >= 0; i--) if (moves[i].color === c) return moves[i].clock ?? null; return game.base != null ? game.base * 1000 : null; };
  const bar = (c: Color) => {
    const p = c === 'w' ? game.white : game.black;
    const t = game.base != null ? clockAt(c) : null;
    return <PlayerBar name={p.name} rating={p.rating ?? undefined} bot={game.bot != null && c !== game.you} id={p.id} color={c} fen={fen} note={review?.accuracy[c] != null ? `${review.accuracy[c]!.toFixed(1)}% accuracy` : null}>{t != null && <div className="clock small">{clockText(t)}</div>}</PlayerBar>;
  };
  const moments = (review?.moves ?? []).filter((x): x is ReviewedMove => !!x && (isSerious(x.cls) || x.cls === 'brilliant' || x.cls === 'great') && (showAll || !viewer || x.color === viewer));
  const nextMoment = moments.find((x) => x.ply + 1 > ply);

  return (
    <div className="review">
      <div className="review-top">
        <div className="board-row">
          <EvalBar score={score} orientation={orient} turn={fen.split(' ')[1] as Color} />
          <div className="board-col">
            {bar(other(orient))}
            <Board fen={fen} orientation={orient} lastMove={last} arrows={arrows} marks={marks} badge={view.kind === 'game' && m ? { square: m.uci.slice(2, 4), cls: m.cls } : null}
              movable={view.kind === 'retry' && (view.state === 'ask') ? view.m.color : null} onMove={(u) => void attempt(u)} />
            {bar(orient)}
          </div>
        </div>
        <div className="moves-col panel">
          <MoveList moves={moves.map((x, i) => ({ san: x.san, cls: review?.moves[i]?.cls }))} ply={ply} onSelect={go} startsBlack={start.split(' ')[1] === 'b'} firstNumber={Number(start.split(' ')[5]) || 1} />
          <BoardNav ply={ply} max={moves.length} go={go} flip={() => setFlip(!flip)} />
        </div>
        <Panel className="coach">
          <div className="coach-head">
            <Segmented label="Analysis depth" value={mode} onChange={(x) => { setMode(x); setStarted(true); }} options={MODES} />
            {started && (done ? <span className="muted" title="Every position was searched at least this deep">Depth {minDepth}+</span> : <span className="muted" role="status">{label} {Math.round(progress * 100)}%</span>)}
          </div>
          {started && !done && <div className="progress" role="progressbar" aria-valuenow={Math.round(progress * 100)} aria-valuemin={0} aria-valuemax={100}><i style={{ transform: `scaleX(${Math.max(0.02, progress)})` }} /></div>}
          {error && <Problem text={error} retry={() => location.reload()} />}
          <div className="coach-body">
            {!started ? <div className="empty"><h3>{resultText(game.result, game.reason, game.you)}</h3><p>Stockfish will check every move and explain what mattered.</p><button className="btn primary" onClick={() => setStarted(true)}>Start review</button></div>
              : view.kind === 'retry' ? <Retry view={view} set={setView} line={showLine} back={() => setView({ kind: 'game' })} />
              : view.kind === 'line' ? (
                <div className="line-view"><h3>{view.title}</h3><p className="pv">{numberedLine(view.from, sansOf(view.from, view.ucis))}</p>
                  <div className="row"><button className="btn" disabled={!view.at} onClick={() => setView({ ...view, at: view.at - 1, playing: false })}>Back</button><button className="btn" disabled={view.at >= view.ucis.length} onClick={() => setView({ ...view, at: view.at + 1, playing: false })}>Next</button><button className="btn" onClick={() => setView({ ...view, at: 0, playing: true })}><RotateCcw size={15} /> Replay</button></div>
                  <button className="btn primary wide" onClick={() => setView({ kind: 'game' })}><Undo2 size={16} /> Return to the game</button></div>
              ) : ply === 0 ? <Overview game={game} review={review} viewer={viewer} setViewer={game.you || !game.mine ? undefined : setViewer} done={done} next={nextMoment ? () => go(nextMoment.ply + 1) : undefined} />
              : m ? <MoveCard key={m.ply} m={m} viewer={viewer} start={start} retry={() => retry(m)} line={showLine} next={nextMoment ? () => go(nextMoment.ply + 1) : undefined} />
              : <Loading label="Stockfish is looking at this move" />}
          </div>
          <footer className="coach-foot">
            <Link className="btn quiet" href={`/analysis?game=${game.id}&ply=${ply}`}><Microscope size={16} /> Analyse</Link>
            <Link className="btn quiet" href={`/bots?fen=${encodeURIComponent(fens[ply])}${game.bot ? `&style=${game.bot.personality}` : ''}`}><Bot size={16} /> Play from here</Link>
            {game.mine && game.id !== 'local' && <button className="btn quiet" onClick={() => void shareGame(game)}><Share2 size={16} /> Share</button>}
          </footer>
        </Panel>
      </div>
      {review && (
        <div className="review-bottom">
          <Panel title="Evaluation" aside={<span className="muted">White’s winning chances</span>}>
            <EvalGraph review={review} ply={ply} onSelect={go} />
            <div className="timeline" aria-hidden>{moves.map((x, i) => { const r = review.moves[i]; return <i key={i} className={`${r ? `cls-${r.cls}` : ''} ${ply === i + 1 ? 'on' : ''}`} title={`${x.san}${r ? `: ${CLASS_LABEL[r.cls]}` : ''}`} onClick={() => go(i + 1)} />; })}</div>
          </Panel>
          <Panel title="Key moments" aside={viewer && <button className="link" onClick={() => setShowAll(!showAll)}>{showAll ? 'Only my moves' : 'Both players'}</button>}>
            {moments.length ? <ul className="moments">{moments.map((x) => <li key={x.ply}><button className={ply === x.ply + 1 ? 'on' : ''} onClick={() => go(x.ply + 1)}><ClassIcon cls={x.cls} size={24} /><div><b>{moveNo(x, start)} {x.san}</b><span>{x.explanation.short}</span></div></button></li>)}</ul>
              : <p className="muted">{done ? 'No serious mistakes here. Look through the inaccuracies in the move list.' : 'Moments appear here as the analysis finds them.'}</p>}
          </Panel>
        </div>
      )}
    </div>
  );
}

/** A missed chance hands nothing over, so there is no refutation to show. */
const punished = (m: ReviewedMove) => m.cls === 'mistake' || m.cls === 'blunder';
const moveNo = (m: { fenBefore: string; color: Color }, _start: string) => `${m.fenBefore.split(' ')[5]}${m.color === 'w' ? '.' : '…'}`;
function sansOf(from: string, ucis: string[]): string[] { const c = new Chess(from); return ucis.map((u) => c.move(uciToMove(u)).san); }

function Overview({ game, review, viewer, setViewer, done, next }: { game: GameRecord; review: GameReview | null; viewer: Color | null; setViewer?: (c: Color | null) => void; done: boolean; next?: () => void }) {
  if (!review) return <Loading label="Starting the engine" />;
  const cols: Color[] = viewer === 'b' ? ['b', 'w'] : ['w', 'b'];
  const name = (c: Color) => (c === 'w' ? game.white.name : game.black.name);
  const acc = (c: Color) => review.accuracy[c];
  return (
    <div className="overview">
      <h3>{resultText(game.result, game.reason, game.you)}</h3>
      {game.opening && <p className="muted">{game.eco} {game.opening}</p>}
      {setViewer && <label className="side-pick">Which side did you play?<Segmented label="Your side" value={viewer ?? 'none'} onChange={(v) => setViewer(v === 'none' ? null : (v as Color))} options={[{ id: 'w', name: 'White' }, { id: 'b', name: 'Black' }, { id: 'none', name: 'Neither' }]} /></label>}
      <table className="counts">
        <thead><tr><th />{cols.map((c) => <th key={c} scope="col"><i className={`dot-${c}`} />{name(c)}</th>)}</tr></thead>
        <tbody>
          <tr className="acc"><th scope="row">Accuracy</th>{cols.map((c) => <td key={c}>{acc(c) != null ? `${acc(c)!.toFixed(1)}%` : '–'}</td>)}</tr>
          <tr><th scope="row" title="Average centipawn loss: pawns given away per move, times 100">Average loss</th>{cols.map((c) => <td key={c}>{review.acpl[c] ?? '–'}</td>)}</tr>
          {CLASSES.map((k) => <tr key={k} className={cols.every((c) => !review.counts[c][k]) ? 'zero' : ''}><th scope="row"><ClassIcon cls={k} />{CLASS_LABEL[k]}</th>{cols.map((c) => <td key={c}>{review.counts[c][k]}</td>)}</tr>)}
        </tbody>
      </table>
      {next && <button className="btn primary wide" onClick={next}><PlayIcon size={15} fill="currentColor" /> Go to the first key moment</button>}
      {done && game.mine && game.id !== 'local' && viewer && <Link className="btn wide" href={`/practice?game=${game.id}`}><Dumbbell size={16} /> Practise my mistakes</Link>}
      {game.id === 'local' && <p className="muted">This review is not saved. <Link href="/register">Create an account</Link> to keep games and track your progress.</p>}
    </div>
  );
}

function MoveCard({ m, viewer, start, retry, line, next }: { m: ReviewedMove; viewer: Color | null; start: string; retry: () => void; line: (title: string, from: string, ucis: string[]) => void; next?: () => void }) {
  const x = m.explanation;
  const bad = isError(m.cls);
  const missed = m.missed.filter((t) => t !== 'endgame');
  const rows: [string, string | undefined][] = [['What the move did', x.did], ['Why it falls short', x.problem], [viewer && viewer !== m.color ? 'How you can use it' : 'What your opponent can do', x.exploit], ['Best move', x.best], ['Why it works', x.bestWhy]];
  if (!viewer) rows[2][0] = 'What the other side can do';
  return (
    <article className="movecard">
      <header><ClassIcon cls={m.cls} size={34} /><div><h3>{moveNo(m, start)} {m.san}</h3><b className={`cls-text cls-${m.cls}`}>{CLASS_LABEL[m.cls]}</b>{m.book && <span className="tag">Book</span>}{m.forced && <span className="tag">Only move</span>}</div>
        <div className="scores"><b>{formatScore(m.scoreAfter)}</b><small>was {formatScore(m.scoreBefore)}</small></div></header>
      <p className="lead">{x.short}</p>
      <p className="muted small">{describeScore(m.scoreAfter)}</p>
      {bad && m.best && <div className="best"><div><small>Better was</small><b>{m.best.san}</b></div><button className="btn" onClick={() => line(`${m.best!.san} and what follows`, m.fenBefore, m.best!.line)}><PlayIcon size={14} fill="currentColor" /> Show line</button><button className="btn primary" onClick={retry}><Target size={15} /> Try it</button></div>}
      {!!missed.length && bad && (
        <section className="missed"><h4>Missed: {missed.map((t) => THEMES[t]).slice(0, 2).join(', ')}</h4><p>{CONCEPTS[missed[0]]}</p><Link href={`/puzzles?theme=${missed[0]}`}>Train {THEMES[missed[0]].toLowerCase()} puzzles</Link></section>
      )}
      {m.reply.line.length > 0 && punished(m) && <button className="btn quiet" onClick={() => line(`After ${m.san}`, m.fenAfter, m.reply.line)}>See how it gets punished: {m.reply.sans.slice(0, 3).join(' ')}</button>}
      <details open={isSerious(m.cls) || undefined}><summary>Explain in detail <ChevronDown size={16} /></summary>
        <dl>{rows.filter((r) => r[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
        {x.concept && <aside className="concept"><Lightbulb size={18} /><div><b>{x.concept.label}</b><p>{x.concept.text}</p></div></aside>}
      </details>
      <details><summary>Advanced <ChevronDown size={16} /></summary>
        {x.advanced.map((t) => <p key={t}>{t}</p>)}
        <table className="cands"><tbody>{m.candidates.map((c) => <tr key={c.uci} className={c.uci === m.uci ? 'on' : ''}><th scope="row">{formatScore(c.score)}</th><td>{numberedLine(m.fenBefore, c.sans)}</td></tr>)}</tbody></table>
        <p className="muted small">Depth {m.depth}. {m.cpl > 0 ? `Cost ${(m.cpl / 100).toFixed(2)} pawns and ${m.loss.toFixed(0)} points of winning chances.` : 'No loss against the best move.'} Move accuracy {m.accuracy.toFixed(0)}%.</p>
      </details>
      {next && <button className="btn wide" onClick={next}>Next key moment</button>}
    </article>
  );
}

function Retry({ view, set, line, back }: { view: Extract<Mode, { kind: 'retry' }>; set: (m: Mode) => void; line: (t: string, from: string, ucis: string[]) => void; back: () => void }) {
  const m = view.m;
  return (
    <div className="retry">
      <h3>{view.state === 'right' ? 'Correct' : 'Find a better move'}</h3>
      <p role="status">{view.state === 'ask' ? view.note || `${m.color === 'w' ? 'White' : 'Black'} played ${m.san} here. Play what you should have chosen, straight on the board.` : view.state === 'checking' ? 'Checking your move…' : view.note}</p>
      {view.fails >= 1 && view.state !== 'right' && m.missed[0] && <p className="muted">Idea: {THEMES[m.missed[0]].toLowerCase()}. {CONCEPTS[m.missed[0]]}</p>}
      {view.fails >= 2 && view.state === 'ask' && <p className="muted">The highlighted piece makes the key move.</p>}
      <div className="row">
        {view.state === 'wrong' && <button className="btn primary" onClick={() => set({ ...view, state: 'ask', tried: null, note: 'Try again.' })}><RotateCcw size={15} /> Try again</button>}
        {m.best && <button className="btn" onClick={() => line(`${m.best!.san} and what follows`, m.fenBefore, m.best!.line)}>{view.state === 'right' ? 'See the line' : 'Show the answer'}</button>}
        <button className={`btn ${view.state === 'right' ? 'primary' : ''}`} onClick={back}><Undo2 size={16} /> Back to the game</button>
      </div>
    </div>
  );
}
