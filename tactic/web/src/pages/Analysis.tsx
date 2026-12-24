import { BookOpen, Bot, Crosshair, Download, Eraser, FileInput, GitBranch, Pencil, Power, Redo2, SlidersHorizontal, Trash2, Undo2, Upload } from 'lucide-react';
import { Fragment, useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'wouter';
import { sqName } from '@tactic/shared/board';
import { describeScore, formatScore, topScore } from '@tactic/shared/evaluation';
import { purposes, voices } from '@tactic/shared/explain';
import { lineToSan, START_FEN } from '@tactic/shared/san';
import { findMotifs, threatMap } from '@tactic/shared/tactics';
import type { Color, PvLine } from '@tactic/shared/types';
import { other } from '@tactic/shared/types';
import { Board } from '../components/Board';
import type { Arrow, Mark } from '../components/Board';
import { BoardNav } from '../components/BoardNav';
import { EngineSettings } from '../components/EngineSettings';
import { EvalBar, Loading, Modal, Panel, Segmented, Toggle } from '../components/ui';
import { get, post } from '../lib/api';
import { openingOf, useBook } from '../lib/book';
import { helperEngine } from '../lib/engine';
import { moveSound } from '../lib/sound';
import { fail, toast, useSession } from '../lib/store';
import { addLine, addMove, fenProblem, fromPgn, lineThrough, moveNumber, newTree, pathTo, promote, remove, toPgn } from '../lib/tree';
import type { Tree } from '../lib/tree';
import { loadLocalGame } from '../lib/types';
import type { GameRecord } from '../lib/types';
import { useAnalysis } from '../lib/useAnalysis';

const KEEP = 'tactic.analysis';
export default function Analysis() {
  const q = useMemo(() => new URLSearchParams(location.search), []);
  const [tree, setTree] = useState<Tree | null>(() => {
    const fen = q.get('fen');
    if (fen) return fenProblem(fen) ? newTree() : newTree(fen);
    if (q.get('line')) { try { return addLine(newTree(), q.get('line')!.split(',')); } catch { return newTree(); } }
    if (q.get('game')) return null;
    try { return (JSON.parse(sessionStorage.getItem(KEEP) ?? 'null') as Tree | null) ?? newTree(); } catch { return newTree(); }
  });
  const [orient, setOrient] = useState<Color>('w');
  useEffect(() => {
    const id = q.get('game');
    if (!id) return;
    const open = (g: GameRecord | null) => {
      if (!g) return setTree(newTree());
      let t = addLine({ ...newTree(g.startFen ?? START_FEN), headers: { White: g.white.name, Black: g.black.name, Result: g.result ?? '*' } }, g.moves, true);
      t = { ...t, cur: Math.min(g.moves.length, Number(q.get('ply') ?? 0)) }; // ids follow the ply in a fresh tree
      if (g.you) setOrient(g.you);
      setTree(t);
    };
    if (id === 'local') open(loadLocalGame());
    else get<GameRecord>(`/api/games/${id}`).then(open, (e) => { fail(e); setTree(newTree()); });
  }, [q]);
  return tree ? <Desk initial={tree} orient={orient} setOrient={setOrient} game={q.get('game')} /> : <Loading label="Loading game" />;
}

type Dialog = 'import' | 'export' | 'engine' | null;
function Desk({ initial, orient, setOrient, game }: { initial: Tree; orient: Color; setOrient: (c: Color) => void; game: string | null }) {
  const user = useSession((s) => s.user);
  const lines = useSession((s) => s.settings.analysisLines);
  const view = useSession((s) => s.settings.evalView);
  // `past` and `future` hold whole trees; they share nodes, so this stays small.
  const [h, setH] = useState<{ past: Tree[]; now: Tree; future: Tree[] }>({ past: [], now: initial, future: [] });
  const t = h.now;
  const [on, setOn] = useState(true);
  const [threats, setThreats] = useState(false);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [editing, setEditing] = useState(false);
  const [origin] = useState(() => (game ? initial.cur : null));
  const node = t.nodes[t.cur];
  const turn = node.fen.split(' ')[1] as Color;
  const { eval: ev, busy, error } = useAnalysis(editing ? null : node.fen, on);
  const threat = useThreat(node.fen, threats && !editing);
  const named = useBook();

  useEffect(() => { sessionStorage.setItem(KEEP, JSON.stringify(t)); }, [t]);
  const change = useCallback((next: Tree) => setH((s) => (next === s.now ? s : { past: [...s.past.slice(-99), s.now], now: next, future: [] })), []);
  const jump = useCallback((id: number) => setH((s) => ({ ...s, now: { ...s.now, cur: id } })), []);
  const undo = () => setH((s) => (s.past.length ? { past: s.past.slice(0, -1), now: s.past.at(-1)!, future: [s.now, ...s.future] } : s));
  const redo = () => setH((s) => (s.future.length ? { past: [...s.past, s.now], now: s.future[0], future: s.future.slice(1) } : s));
  useEffect(() => {
    const on = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement).closest('input, textarea, dialog') || !(e.metaKey || e.ctrlKey)) return;
      const k = e.key.toLowerCase();
      if (k === 'z') { e.preventDefault(); if (e.shiftKey) redo(); else undo(); } else if (k === 'y') { e.preventDefault(); redo(); }
    };
    window.addEventListener('keydown', on);
    return () => window.removeEventListener('keydown', on);
  }, []);

  const line = lineThrough(t);
  const ply = pathTo(t, t.cur).length - 1;
  const onMove = useCallback((uci: string) => {
    const next = addMove(t, uci);
    moveSound(next.nodes[next.cur].san);
    if (t.nodes[next.cur]) jump(next.cur); else change(next);
  }, [t, change, jump]);
  const offMain = game && !node.main;
  const backTo = () => { const p = pathTo(t, t.cur); jump([...p].reverse().find((n) => n.main)?.id ?? origin ?? 0); };

  const arrows: Arrow[] = [];
  if (on && ev?.lines.length) ev.lines.slice(0, 3).forEach((l, i) => { if (l.moves[0]) arrows.unshift({ from: l.moves[0].slice(0, 2), to: l.moves[0].slice(2, 4), tone: i ? 'alt' : 'best', width: i ? 0.1 : 0.17 }); });
  const marks: Record<string, Mark> = {};
  if (threats && threat.map) {
    for (const x of threat.map.pins) marks[sqName(x.front)] = 'pin';
    for (const x of threat.map.hanging) marks[sqName(x.sq)] = 'danger';
    if (threat.move) arrows.push({ from: threat.move.slice(0, 2), to: threat.move.slice(2, 4), tone: 'threat' });
  }
  const opening = named ? openingOf(pathTo(t, t.cur).map((n) => n.fen)) : null;
  const score = ev ? topScore(ev) : null;

  if (editing) return <Editor fen={node.fen} orient={orient} flip={() => setOrient(other(orient))} close={() => setEditing(false)} use={(fen) => { change(newTree(fen)); setEditing(false); }} />;
  return (
    <div className="table analysis">
      <div className="board-row">
        <EvalBar score={score} orientation={orient} turn={turn} />
        <div className="board-col">
          <Board fen={node.fen} orientation={orient} movable="both" onMove={onMove} lastMove={node.uci || null} arrows={arrows} marks={marks} />
          <div className="under-board">
            <BoardNav ply={ply} max={line.length - 1} go={(p) => { if (p === ply + 1) moveSound(line[p].san); jump(line[p].id); }} flip={() => setOrient(other(orient))}>
              <button className="icon-btn" aria-label="Undo" title="Undo (Ctrl+Z)" disabled={!h.past.length} onClick={undo}><Undo2 size={18} /></button>
              <button className="icon-btn" aria-label="Redo" title="Redo (Ctrl+Y)" disabled={!h.future.length} onClick={redo}><Redo2 size={18} /></button>
            </BoardNav>
            <span className="muted">{turn === 'w' ? 'White' : 'Black'} to move</span>
          </div>
        </div>
      </div>
      <aside className="side-col">
        <Panel className="fill">
          <header className="engine-head">
            <button className={`icon-btn ${on ? 'lit' : ''}`} aria-pressed={on} aria-label="Engine" title={on ? 'Stop the engine' : 'Start the engine'} onClick={() => setOn(!on)}><Power size={18} /></button>
            <div>{on ? score ? <><b className="bigscore">{formatScore(score, view === 'turn' ? turn : 'w')}</b><small>{describeScore(score)}</small></> : <small>Starting Stockfish…</small> : <small>Engine is off</small>}</div>
            {on && ev && !ev.terminal && <small className="muted" title="Search depth">d{ev.depth}{busy ? '…' : ''}</small>}
            <button className="icon-btn" aria-label="Engine settings" title="Engine settings" onClick={() => setDialog('engine')}><SlidersHorizontal size={18} /></button>
          </header>
          {error && <p className="form-error">{error}</p>}
          {on && ev?.terminal && <p className="muted">{ev.terminal === 'checkmate' ? 'Checkmate.' : ev.terminal === 'stalemate' ? 'Stalemate.' : 'Drawn position.'}</p>}
          {on && !ev?.terminal && <div className="pvs">{Array.from({ length: lines }, (_, i) => ev?.lines[i]).map((l, i) => l ? <Candidate key={i} l={l} fen={node.fen} turn={turn} view={view} first={i === 0} previous={node.parent !== null ? node.uci : undefined} play={(n) => change(addLine(t, l.moves.slice(0, n)))} /> : i < (ev?.lines.length ?? lines) ? <div key={i} className="pv-row ghost" /> : null)}</div>}
          <label className="setting"><span><b>Threats</b><small>{threats ? threat.text : 'Loose pieces, pins and what the other side wants to do'}</small></span><Toggle label="Show threats" on={threats} onChange={setThreats} /></label>
          {opening && <p className="opening"><BookOpen size={15} /> <Link href={`/openings?line=${pathTo(t, t.cur).slice(1).map((n) => n.uci).join(',')}`}>{opening}</Link></p>}
          <div className="tree">{t.nodes[0].kids.length ? <Moves t={t} at={0} first jump={jump} /> : <p className="muted">Play a move on the board, or import a game.</p>}</div>
          {offMain && <button className="btn primary" onClick={backTo}><GitBranch size={16} /> Return to the game position</button>}
          {t.cur !== 0 && !offMain && t.nodes[node.parent!].kids[0] !== node.id && <button className="btn quiet" onClick={() => change(promote(t, t.cur))}>Make this the main line</button>}
          <div className="tools">
            <button className="btn quiet" onClick={() => setEditing(true)}><Pencil size={16} /> Set up</button>
            <button className="btn quiet" onClick={() => setDialog('import')}><FileInput size={16} /> Import</button>
            <button className="btn quiet" onClick={() => setDialog('export')}><Download size={16} /> Export</button>
            <Link className="btn quiet" href={`/bots?fen=${encodeURIComponent(node.fen)}`}><Bot size={16} /> Play it</Link>
            <button className="btn quiet" disabled={t.cur === 0} onClick={() => change(remove(t, t.cur))}><Trash2 size={16} /> Delete move</button>
            <button className="btn quiet" onClick={() => change(newTree())}><Eraser size={16} /> New</button>
          </div>
        </Panel>
      </aside>
      {dialog === 'engine' && <Modal title="Engine settings" onClose={() => setDialog(null)}><EngineSettings /></Modal>}
      {dialog === 'export' && <Export t={t} fen={node.fen} close={() => setDialog(null)} />}
      {dialog === 'import' && <Import close={() => setDialog(null)} use={(x) => { change(x); setDialog(null); }} signedIn={!!user} />}
    </div>
  );
}

/** Static weaknesses plus what the other side would play if it were their move. */
function useThreat(fen: string, on: boolean) {
  const [move, setMove] = useState<{ fen: string; uci: string; san: string } | null>(null);
  const map = useMemo(() => (on ? threatMap(fen) : null), [fen, on]);
  useEffect(() => {
    if (!on) return;
    const f = fen.split(' ');
    f[1] = f[1] === 'w' ? 'b' : 'w';
    f[3] = '-';
    const flipped = f.join(' ');
    // Skipping a turn is meaningless while in check.
    if (fenProblem(flipped)) return;
    const ctl = new AbortController();
    helperEngine().then((e) => e.analyse({ fen: flipped, limits: { depth: 12 }, multipv: 1, signal: ctl.signal })).then((r) => {
      const uci = r.lines[0]?.moves[0];
      if (uci) setMove({ fen, uci, san: lineToSan(flipped, [uci], 1)[0] });
    }).catch(() => undefined);
    return () => ctl.abort();
  }, [fen, on]);
  const cur = move?.fen === fen ? move : null;
  const parts: string[] = [];
  if (map?.hanging.length) parts.push(`Loose: ${map.hanging.map((x) => sqName(x.sq)).join(', ')}.`);
  if (map?.pins.length) parts.push(`Pinned: ${map.pins.map((x) => sqName(x.front)).join(', ')}.`);
  if (map?.overloaded.length) parts.push(`Overloaded: ${map.overloaded.map((x) => sqName(x.sq)).join(', ')}.`);
  if (map?.backRank.length) parts.push(`Weak back rank: ${map.backRank.map((c) => (c === 'w' ? 'White' : 'Black')).join(' and ')}.`);
  if (cur) parts.push(`${fen.split(' ')[1] === 'w' ? 'Black' : 'White'} would like to play ${cur.san}.`);
  return { map, move: cur?.uci ?? null, text: parts.join(' ') || 'Nothing is hanging or pinned.' };
}

function Candidate({ l, fen, turn, view, first, previous, play }: { l: PvLine; fen: string; turn: Color; view: string; first: boolean; previous?: string; play: (n: number) => void }) {
  const key = l.moves.slice(0, 12).join();
  const sans = useMemo(() => lineToSan(fen, l.moves, 12), [fen, key]);
  const why = useMemo(() => {
    if (!first || l.depth < 8) return null;
    const mateIn = l.score.t === 'mate' && l.score.w === turn ? l.score.v : null;
    const v = voices(turn, null);
    const list = purposes({ fen, uci: l.moves[0], pv: l.moves, motifs: findMotifs({ fen, pv: l.moves, mateIn }), mateIn, previousTo: undefined }, v.me.poss, v.opp.poss);
    return list.length ? `${sans[0]} ${list.slice(0, 2).join(' and ')}.` : null;
  }, [fen, key, first, l.depth >= 8, previous]);
  const f = fen.split(' ');
  let n = Number(f[5]);
  let w = turn === 'w';
  return (
    <div className="pv-row">
      <b className={l.score.t === 'mate' ? 'mate' : ''}>{formatScore(l.score, view === 'turn' ? turn : 'w')}</b>
      <div><p>{sans.map((s, i) => { const lab = w ? `${n}. ` : i === 0 ? `${n}... ` : ''; if (!w) n++; w = !w; return <Fragment key={i}>{lab && <i>{lab}</i>}<button onClick={() => play(i + 1)} title="Play up to this move">{s}</button> </Fragment>; })}</p>{why && <small>{why}</small>}</div>
    </div>
  );
}

function Moves({ t, at, first, jump }: { t: Tree; at: number; first?: boolean; jump: (id: number) => void }) {
  // Walk the main continuation in a loop; recurse only for side lines.
  const out: React.ReactNode[] = [];
  let show = !!first;
  for (let n = t.nodes[at]; n.kids.length;) {
    const [main, ...rest] = n.kids.map((k) => t.nodes[k]);
    const btn = (m: typeof main, lead: boolean) => <button key={m.id} className={`${t.cur === m.id ? 'on' : ''} ${m.main ? 'main' : ''}`} ref={t.cur === m.id ? (el) => el?.scrollIntoView({ block: 'nearest' }) : undefined} onClick={() => jump(m.id)}>{(() => { const x = moveNumber(n.fen, lead); return x ? <i>{x}</i> : null; })()}{m.san}</button>;
    out.push(btn(main, show));
    for (const r of rest) out.push(<span className="var" key={`v${r.id}`}>{btn(r, true)}<Moves t={t} at={r.id} jump={jump} /></span>);
    show = rest.length > 0;
    n = main;
  }
  return <>{out}</>;
}

const copy = (s: string) => navigator.clipboard.writeText(s).then(() => toast('Copied.', 'good'), () => toast('Select the text and copy it by hand.'));
function Export({ t, fen, close }: { t: Tree; fen: string; close: () => void }) {
  const pgn = useMemo(() => toPgn(t), [t]);
  return (
    <Modal title="Export" onClose={close} wide>
      <label className="field">Position (FEN)<div className="copy"><input readOnly value={fen} onFocus={(e) => e.target.select()} /><button className="btn" onClick={() => void copy(fen)}>Copy</button></div></label>
      <label className="field">Game with variations (PGN)<textarea readOnly rows={10} value={pgn} onFocus={(e) => e.target.select()} /></label>
      <div className="row"><button className="btn" onClick={() => void copy(pgn)}>Copy PGN</button><a className="btn" download="analysis.pgn" href={`data:application/x-chess-pgn;charset=utf-8,${encodeURIComponent(pgn)}`}><Download size={16} /> Download</a></div>
    </Modal>
  );
}
export function Import({ close, use, signedIn }: { close: () => void; use: (t: Tree) => void; signedIn: boolean }) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const isFen = /^\s*[1-8pnbrqkPNBRQK]+(\/[1-8pnbrqkPNBRQK]+){7}\s/.test(`${text} `);
  const open = () => {
    try {
      if (isFen) {
        const f = text.trim().split(/\s+/);
        const fen = [f[0], f[1] ?? 'w', f[2] ?? '-', f[3] ?? '-', f[4] ?? '0', f[5] ?? '1'].join(' ');
        const p = fenProblem(fen);
        if (p) return setError(p);
        return use(newTree(fen));
      }
      use(fromPgn(text));
    } catch (e) { setError(`This could not be read. ${(e as Error).message}`); }
  };
  const save = async () => {
    try { const { id } = await post<{ id: string }>('/api/games/import', { pgn: text }); location.assign(`/review/${id}`); } catch (e) { setError((e as Error).message); }
  };
  return (
    <Modal title="Import a game or position" onClose={close} wide>
      <label className="field">Paste a PGN or a FEN<textarea rows={10} autoFocus value={text} onChange={(e) => { setText(e.target.value); setError(null); }} placeholder="1. e4 e5 2. Nf3 …" spellCheck={false} /></label>
      <label className="btn"><Upload size={16} /> Open a .pgn file<input type="file" accept=".pgn,text/plain" hidden onChange={async (e) => { const f = e.target.files?.[0]; if (f) setText(await f.text()); }} /></label>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="row"><button className="btn primary" disabled={!text.trim()} onClick={open}>Open on the board</button>{signedIn && !isFen && <button className="btn" disabled={!text.trim()} onClick={() => void save()}>Save and review</button>}</div>
    </Modal>
  );
}

const TOOLS = ['K', 'Q', 'R', 'B', 'N', 'P'];
function Editor({ fen, orient, flip, close, use }: { fen: string; orient: Color; flip: () => void; close: () => void; use: (fen: string) => void }) {
  const parts = fen.split(' ');
  const [squares, setSquares] = useState<Record<string, string>>(() => read(parts[0]));
  const [turn, setTurn] = useState<Color>(parts[1] as Color);
  const [castle, setCastle] = useState(parts[2] === '-' ? '' : parts[2]);
  const [tool, setTool] = useState<string>('move');
  const [held, setHeld] = useState<string | null>(null);
  // Only offer castling that the king and rook squares allow.
  const can = (c: string) => ({ K: squares.e1 === 'K' && squares.h1 === 'R', Q: squares.e1 === 'K' && squares.a1 === 'R', k: squares.e8 === 'k' && squares.h8 === 'r', q: squares.e8 === 'k' && squares.a8 === 'r' })[c]!;
  const rights = [...'KQkq'].filter((c) => castle.includes(c) && can(c)).join('') || '-';
  const out = `${write(squares)} ${turn} ${rights} - 0 1`;
  const problem = fenProblem(out);
  const press = (sq: string, button: number) => {
    setSquares((s) => {
      const n = { ...s };
      if (button === 2 || tool === 'erase') delete n[sq];
      else if (tool === 'move') {
        if (held) { if (held !== sq && n[held]) { n[sq] = n[held]; delete n[held]; } setHeld(null); } else if (n[sq]) setHeld(sq);
      } else if (n[sq] === tool) delete n[sq];
      else n[sq] = tool;
      return n;
    });
  };
  const pick = (p: string) => <button key={p} className={tool === p ? 'on' : ''} aria-pressed={tool === p} aria-label={`Place ${p === p.toUpperCase() ? 'white' : 'black'} ${p}`} style={{ backgroundImage: `url(/pieces/${p === p.toUpperCase() ? 'w' : 'b'}${p.toUpperCase()}.svg)` }} onClick={() => { setTool(p); setHeld(null); }} />;
  return (
    <div className="table analysis">
      <div className="board-row"><div className="board-col"><Board fen={out} orientation={orient} onSquare={press} marks={held ? { [held]: 'hint' } : {}} /></div></div>
      <aside className="side-col"><Panel title="Set up a position" className="fill">
        <div className="palette">{TOOLS.map((p) => pick(p))}{TOOLS.map((p) => pick(p.toLowerCase()))}</div>
        <Segmented label="Tool" value={tool === 'erase' || tool === 'move' ? tool : 'place'} onChange={(v) => { if (v !== 'place') setTool(v); else setTool('P'); setHeld(null); }} options={[{ id: 'move', name: 'Move pieces' }, { id: 'place', name: 'Place' }, { id: 'erase', name: 'Erase' }]} />
        <p className="muted small">{tool === 'move' ? 'Press a piece, then its new square.' : 'Press squares to change them. Right-click always erases.'}</p>
        <Segmented label="Side to move" value={turn} onChange={setTurn} options={[{ id: 'w', name: 'White to move' }, { id: 'b', name: 'Black to move' }]} />
        <fieldset className="castle"><legend>Castling</legend>{([['K', 'White short'], ['Q', 'White long'], ['k', 'Black short'], ['q', 'Black long']] as const).map(([c, n]) => <label key={c}><input type="checkbox" disabled={!can(c)} checked={castle.includes(c) && can(c)} onChange={(e) => setCastle(e.target.checked ? castle + c : castle.replace(c, ''))} />{n}</label>)}</fieldset>
        <div className="row"><button className="btn" onClick={() => { setSquares(read(START_FEN.split(' ')[0])); setTurn('w'); setCastle('KQkq'); }}>Start position</button><button className="btn" onClick={() => setSquares({ e1: 'K', e8: 'k' })}><Eraser size={16} /> Clear</button><button className="btn" onClick={flip}>Flip</button></div>
        <label className="field">FEN<input readOnly value={out} onFocus={(e) => e.target.select()} /></label>
        {problem && <p className="form-error" role="status">{problem}</p>}
        <div className="row"><button className="btn primary" disabled={!!problem} onClick={() => use(out)}><Crosshair size={16} /> Analyse this position</button><button className="btn" onClick={close}>Cancel</button></div>
      </Panel></aside>
    </div>
  );
}
function read(rows: string): Record<string, string> {
  const out: Record<string, string> = {};
  rows.split('/').forEach((row, r) => { let f = 0; for (const ch of row) { if (/\d/.test(ch)) f += Number(ch); else out['abcdefgh'[f++] + (8 - r)] = ch; } });
  return out;
}
const write = (s: Record<string, string>) => Array.from({ length: 8 }, (_, r) => [...'abcdefgh'].map((f) => s[f + (8 - r)] ?? '1').join('').replace(/1+/g, (x) => String(x.length))).join('/');
