import { Chess } from 'chess.js';
import { memo, useEffect, useMemo, useRef, useState } from 'react';
import type { PointerEvent as RPointer } from 'react';
import type { MoveClass } from '@tactic/shared/review';
import type { Color, PieceType } from '@tactic/shared/types';
import { useSession } from '../lib/store';
import { ClassIcon } from './ClassIcon';

export interface Arrow { from: string; to: string; tone?: 'best' | 'alt' | 'bad' | 'threat' | 'user'; width?: number }
export type Mark = 'hint' | 'target' | 'danger' | 'good' | 'pin' | 'user';
interface Props {
  fen: string;
  orientation?: Color;
  /** Which side the user may move: a colour, both, or nobody. */
  movable?: Color | 'both' | null;
  onMove?: (uci: string) => void;
  lastMove?: string | null;
  arrows?: Arrow[];
  marks?: Record<string, Mark>;
  badge?: { square: string; cls: MoveClass } | null;
  premove?: boolean;
  /** Free placement for the position editor: called for any square press. */
  onSquare?: (sq: string, button: number) => void;
}

interface Placed { id: number; key: string; sq: string }
const FILES = 'abcdefgh';
const PIECE_NAMES: Record<string, string> = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' };

function parse(fen: string): Map<string, string> {
  const out = new Map<string, string>();
  fen.split(' ')[0].split('/').forEach((row, r) => {
    let f = 0;
    for (const ch of row) {
      if (ch >= '1' && ch <= '8') f += Number(ch);
      else out.set(FILES[f++] + (8 - r), (ch < 'a' ? 'w' : 'b') + ch.toUpperCase());
    }
  });
  return out;
}
let nextId = 1;
/** Matches pieces between two positions so each keeps its element and can glide to its new square. */
function reconcile(prev: Placed[], fen: string): Placed[] {
  const want = parse(fen);
  const out: Placed[] = [];
  const spare: Placed[] = [];
  for (const p of prev) {
    if (want.get(p.sq) === p.key) { out.push(p); want.delete(p.sq); } else spare.push(p);
  }
  const dist = (a: string, b: string) => Math.abs(a.charCodeAt(0) - b.charCodeAt(0)) + Math.abs(Number(a[1]) - Number(b[1]));
  for (const [sq, key] of want) {
    const near = spare.filter((p) => p.key === key).sort((a, b) => dist(a.sq, sq) - dist(b.sq, sq))[0];
    if (near) { spare.splice(spare.indexOf(near), 1); out.push({ ...near, sq }); } else out.push({ id: nextId++, key, sq });
  }
  return out.sort((a, b) => a.id - b.id);
}

export const Board = memo(function Board({ fen, orientation = 'w', movable = null, onMove, lastMove, arrows = [], marks = {}, badge, premove = false, onSquare }: Props) {
  const theme = useSession((s) => s.settings.boardTheme);
  const { coordinates, showLegal, animations, autoQueen } = useSession((s) => s.settings);
  const root = useRef<HTMLDivElement>(null);
  const placedRef = useRef<Placed[]>([]);
  const placed = useMemo(() => (placedRef.current = reconcile(placedRef.current, fen)), [fen]);
  const [selected, setSelected] = useState<string | null>(null);
  const [promo, setPromo] = useState<{ from: string; to: string } | null>(null);
  const [queued, setQueued] = useState<{ from: string; to: string } | null>(null);
  const [drawn, setDrawn] = useState<{ arrows: Arrow[]; marks: Record<string, Mark> }>({ arrows: [], marks: {} });
  const drag = useRef<{ from: string; el: HTMLElement; wasSelected: boolean; moved: boolean } | null>(null);
  const right = useRef<string | null>(null);
  const snap = useRef<string | null>(null); // piece dropped by hand: skip its glide

  const chess = useMemo(() => { try { return new Chess(fen); } catch { return null; } }, [fen]);
  const turn = (fen.split(' ')[1] ?? 'w') as Color;
  const canMove = (sq: string) => {
    const k = placed.find((p) => p.sq === sq)?.key[0];
    if (!k || !movable) return false;
    return movable === 'both' ? k === turn : k === movable;
  };
  const myTurn = movable === 'both' || movable === turn;
  const targets = useMemo(() => (selected && chess && myTurn ? new Set(chess.moves({ square: selected as never, verbose: true }).map((m) => m.to as string)) : new Set<string>()), [selected, chess, myTurn]);
  const checked = useMemo(() => (chess?.inCheck() ? placed.find((p) => p.key === `${turn}K`)?.sq : null), [chess, placed, turn]);

  const x = (sq: string) => (orientation === 'w' ? FILES.indexOf(sq[0]) : 7 - FILES.indexOf(sq[0]));
  const y = (sq: string) => (orientation === 'w' ? 8 - Number(sq[1]) : Number(sq[1]) - 1);
  const at = (e: { clientX: number; clientY: number }): string | null => {
    const r = root.current!.getBoundingClientRect();
    const cx = Math.floor(((e.clientX - r.left) / r.width) * 8);
    const cy = Math.floor(((e.clientY - r.top) / r.height) * 8);
    if (cx < 0 || cx > 7 || cy < 0 || cy > 7) return null;
    return orientation === 'w' ? FILES[cx] + (8 - cy) : FILES[7 - cx] + (cy + 1);
  };
  const place = (sq: string) => `translate(${x(sq) * 100}%, ${y(sq) * 100}%)`;

  useEffect(() => { setSelected(null); setPromo(null); setDrawn({ arrows: [], marks: {} }); }, [fen]);
  // A queued premove is played the moment it becomes legal, and dropped if it is not.
  const send = useRef(onMove);
  send.current = onMove;
  useEffect(() => {
    if (!queued || !chess || !myTurn) return;
    setQueued(null);
    const m = chess.moves({ square: queued.from as never, verbose: true }).find((z) => z.to === queued.to);
    if (m) send.current?.(m.from + m.to + (m.promotion ? 'q' : ''));
  }, [fen, queued, chess, myTurn]);

  const attempt = (from: string, to: string, byHand: boolean): boolean => {
    if (from === to) return false;
    if (!myTurn) {
      if (premove) { setQueued({ from, to }); setSelected(null); return true; }
      return false;
    }
    const ms = chess?.moves({ square: from as never, verbose: true }).filter((m) => m.to === to) ?? [];
    if (!ms.length) return false;
    if (byHand) snap.current = to;
    setSelected(null);
    if (ms[0].promotion && !autoQueen) setPromo({ from, to });
    else onMove?.(from + to + (ms[0].promotion ? 'q' : ''));
    return true;
  };

  const down = (e: RPointer) => {
    const sq = at(e);
    if (!sq) return;
    if (onSquare) { e.preventDefault(); onSquare(sq, e.button); return; }
    if (e.button === 2) { right.current = sq; return; }
    if (e.button !== 0) return;
    if (drawn.arrows.length || Object.keys(drawn.marks).length) setDrawn({ arrows: [], marks: {} });
    if (queued) setQueued(null);
    if (promo) return;
    if (selected && selected !== sq && attempt(selected, sq, false)) return;
    if (!canMove(sq)) { setSelected(null); return; }
    e.preventDefault();
    const el = root.current!.querySelector<HTMLElement>(`[data-sq="${sq}"]`);
    if (!el) return;
    root.current!.setPointerCapture(e.pointerId);
    drag.current = { from: sq, el, wasSelected: selected === sq, moved: false };
    setSelected(sq);
  };
  const move = (e: RPointer) => {
    const d = drag.current;
    if (!d) return;
    const r = root.current!.getBoundingClientRect();
    const size = r.width / 8;
    const px = e.clientX - r.left - size / 2;
    const py = e.clientY - r.top - size / 2;
    if (!d.moved && Math.hypot(px - x(d.from) * size, py - y(d.from) * size) < size * 0.55 && at(e) === d.from) return;
    d.moved = true;
    d.el.classList.add('dragging');
    d.el.style.transform = `translate(${px}px, ${py}px) scale(1.08)`;
    const over = at(e);
    root.current!.style.setProperty('--hx', over ? String(x(over)) : '-9');
    root.current!.style.setProperty('--hy', over ? String(y(over)) : '-9');
  };
  const up = (e: RPointer) => {
    if (right.current) {
      const from = right.current;
      right.current = null;
      const to = at(e);
      if (!to) return;
      setDrawn((s) => {
        if (from === to) {
          const next = { ...s.marks };
          if (next[to]) delete next[to]; else next[to] = 'user';
          return { ...s, marks: next };
        }
        const same = s.arrows.some((a) => a.from === from && a.to === to);
        return { ...s, arrows: same ? s.arrows.filter((a) => !(a.from === from && a.to === to)) : [...s.arrows, { from, to, tone: 'user' }] };
      });
      return;
    }
    const d = drag.current;
    drag.current = null;
    root.current!.style.setProperty('--hx', '-9');
    if (!d) return;
    d.el.classList.remove('dragging');
    if (!d.moved) { if (d.wasSelected) setSelected(null); return; }
    const to = at(e);
    const ok = !!to && attempt(d.from, to, true);
    d.el.style.transform = place(ok && myTurn ? to! : d.from);
  };

  const all = { ...marks, ...drawn.marks };
  const highlight = [lastMove?.slice(0, 2), lastMove?.slice(2, 4)].filter(Boolean) as string[];
  const label = `Chess board, ${turn === 'w' ? 'White' : 'Black'} to move${checked ? ', in check' : ''}. ${placed.map((p) => `${p.key[0] === 'w' ? 'White' : 'Black'} ${PIECE_NAMES[p.key[1].toLowerCase()]} ${p.sq}`).join(', ')}`;

  return (
    <div className={`board theme-${theme} ${animations ? '' : 'still'}`} ref={root} role="img" aria-label={label} onPointerDown={down} onPointerMove={move} onPointerUp={up}
      onPointerCancel={() => { const d = drag.current; drag.current = null; right.current = null; if (d) { d.el.classList.remove('dragging'); d.el.style.transform = place(d.from); } }} onContextMenu={(e) => e.preventDefault()}>
      <div className="squares" />
      <div className="hover-square" />
      {highlight.map((s, i) => <i key={`l${i}`} className="sq last" style={{ transform: place(s) }} />)}
      {queued && [queued.from, queued.to].map((s) => <i key={`q${s}`} className="sq queued" style={{ transform: place(s) }} />)}
      {selected && <i className="sq selected" style={{ transform: place(selected) }} />}
      {checked && <i className="sq check" style={{ transform: place(checked) }} />}
      {Object.entries(all).map(([s, m]) => <i key={`m${s}`} className={`sq mark-${m}`} style={{ transform: place(s) }} />)}
      {coordinates && <Coordinates flip={orientation === 'b'} />}
      {placed.map((p) => {
        const quick = snap.current === p.sq;
        if (quick) snap.current = null;
        return <div key={p.id} data-sq={p.sq} className={`piece ${quick ? 'snap' : ''} ${canMove(p.sq) ? 'grab' : ''}`} style={{ transform: place(p.sq), backgroundImage: `url(/pieces/${p.key}.svg)` }} />;
      })}
      {showLegal && [...targets].map((s) => <i key={`t${s}`} className={`dest ${placed.some((p) => p.sq === s) ? 'take' : ''}`} style={{ transform: place(s) }} />)}
      <Arrows list={[...arrows, ...drawn.arrows]} x={x} y={y} />
      {badge && <div className="badge" style={{ transform: place(badge.square) }}><ClassIcon cls={badge.cls} size={26} /></div>}
      {promo && (
        <div className="promo" onPointerDown={(e) => { e.stopPropagation(); setPromo(null); }}>
          <div className={y(promo.to) > 3 ? 'from-bottom' : ''} style={{ left: `${x(promo.to) * 12.5}%` }}>
            {(['q', 'n', 'r', 'b'] as PieceType[]).map((t) => (
              <button key={t} aria-label={`Promote to ${PIECE_NAMES[t]}`} style={{ backgroundImage: `url(/pieces/${turn}${t.toUpperCase()}.svg)` }} onPointerDown={(e) => { e.stopPropagation(); }} onClick={() => { setPromo(null); onMove?.(promo.from + promo.to + t); }} />
            ))}
          </div>
        </div>
      )}
    </div>
  );
});

function Coordinates({ flip }: { flip: boolean }) {
  const files = flip ? [...FILES].reverse() : [...FILES];
  return (
    <div className="coords" aria-hidden>
      {files.map((f, i) => <span key={f} className={i % 2 ? 'on-light' : 'on-dark'} style={{ left: `${i * 12.5 + 10.4}%`, bottom: '0.5%' }}>{f}</span>)}
      {files.map((_, i) => <span key={i} className={i % 2 ? 'on-dark' : 'on-light'} style={{ left: '0.7%', top: `${i * 12.5 + 0.7}%` }}>{flip ? i + 1 : 8 - i}</span>)}
    </div>
  );
}

function Arrows({ list, x, y }: { list: Arrow[]; x: (s: string) => number; y: (s: string) => number }) {
  if (!list.length) return null;
  return (
    <svg className="arrows" viewBox="0 0 8 8" aria-hidden>
      {list.map((a, i) => {
        const [x1, y1, x2, y2] = [x(a.from) + 0.5, y(a.from) + 0.5, x(a.to) + 0.5, y(a.to) + 0.5];
        const len = Math.hypot(x2 - x1, y2 - y1) || 1;
        const [ux, uy] = [(x2 - x1) / len, (y2 - y1) / len];
        const w = a.width ?? 0.16;
        const head = w * 2.4;
        const [sx, sy] = [x1 + ux * 0.28, y1 + uy * 0.28];
        const [ex, ey] = [x2 - ux * 0.12, y2 - uy * 0.12];
        const [bx, by] = [ex - ux * head, ey - uy * head];
        return (
          <g key={`${a.from}${a.to}${a.tone}${i}`} className={`arrow ${a.tone ?? 'best'}`}>
            <line x1={sx} y1={sy} x2={bx} y2={by} strokeWidth={w} />
            <polygon points={`${ex},${ey} ${bx - uy * head * 0.62},${by + ux * head * 0.62} ${bx + uy * head * 0.62},${by - ux * head * 0.62}`} />
          </g>
        );
      })}
    </svg>
  );
}

/** A small, still board for lists and previews. */
export const MiniBoard = memo(function MiniBoard({ fen, orientation = 'w', lastMove }: { fen: string; orientation?: Color; lastMove?: string | null }) {
  const theme = useSession((s) => s.settings.boardTheme);
  const pos = (sq: string) => { const f = FILES.indexOf(sq[0]); const r = Number(sq[1]) - 1; return `translate(${(orientation === 'w' ? f : 7 - f) * 100}%, ${(orientation === 'w' ? 7 - r : r) * 100}%)`; };
  return (
    <div className={`board mini still theme-${theme}`} aria-hidden>
      <div className="squares" />
      {lastMove && [lastMove.slice(0, 2), lastMove.slice(2, 4)].map((s) => <i key={s} className="sq last" style={{ transform: pos(s) }} />)}
      {[...parse(fen)].map(([sq, k]) => <div key={sq} className="piece" style={{ transform: pos(sq), backgroundImage: `url(/pieces/${k}.svg)` }} />)}
    </div>
  );
});
