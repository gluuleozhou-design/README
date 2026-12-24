import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { VALUE } from '@tactic/shared/board';
import type { Color, PieceType } from '@tactic/shared/types';
import { play } from '../lib/sound';
import { Avatar, clockText } from './ui';

/** Captured pieces and the material lead, derived from the position itself. */
function Captured({ fen, color }: { fen: string; color: Color }) {
  const count = (c: Color, t: PieceType) => [...fen.split(' ')[0]].filter((ch) => ch === (c === 'w' ? t.toUpperCase() : t)).length;
  const foe: Color = color === 'w' ? 'b' : 'w';
  const full: Record<string, number> = { q: 1, r: 2, b: 2, n: 2, p: 8 };
  const types = ['q', 'r', 'b', 'n', 'p'] as PieceType[];
  const sum = (c: Color) => types.reduce((s, t) => s + count(c, t) * VALUE[t], 0);
  const lead = sum(color) - sum(foe);
  return <span className="captured">{types.map((t) => { const n = Math.max(0, full[t] - count(foe, t)); return n > 0 && <span key={t}>{Array.from({ length: n }, (_, i) => <i key={i} style={{ backgroundImage: `url(/pieces/${foe}${t.toUpperCase()}.svg)` }} />)}</span>; })}{lead > 0 && <small>+{lead}</small>}</span>;
}

export function PlayerBar({ name, rating, id, rev, bot, color, fen, note, children }: { name: string; rating?: ReactNode; id?: string | null; rev?: number; bot?: boolean; color: Color; fen: string; note?: ReactNode; children?: ReactNode }) {
  return <div className="playerbar"><Avatar user={{ id, name, rev, bot }} size={38} /><div><b>{name}{rating != null && <small>{rating}</small>}{note && <em>{note}</em>}</b><Captured fen={fen} color={color} /></div>{children}</div>;
}

/** Ticks on its own, so the rest of the page does not re-render ten times a second. */
export function Clock({ read, running, warn, own }: { read: () => number; running: boolean; warn?: number; own?: boolean }) {
  const [ms, setMs] = useState(read);
  useEffect(() => {
    setMs(read());
    if (!running) return;
    let warned = read() < (warn ?? 0);
    const t = setInterval(() => {
      const v = read();
      setMs(v);
      if (own && warn && !warned && v < warn) { warned = true; play('low'); }
    }, 100);
    return () => clearInterval(t);
  }, [read, running, warn, own]);
  return <div className={`clock ${running ? 'on' : ''} ${warn && ms < warn ? 'low' : ''}`} role="timer">{clockText(ms)}</div>;
}
