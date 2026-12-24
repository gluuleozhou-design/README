import { useEffect, useState } from 'react';
import { Chess } from 'chess.js';
import { uciToMove } from '@tactic/shared/san';
import { useWidth } from './Charts';
import { exploreAt } from '../lib/explore';
import type { ExploreMove, Source } from '../lib/explore';

interface Twig { m: ExploreMove; path: string[]; share: number; kids: Twig[] }
const WIDTHS = [4, 2, 1];
async function grow(fen: string, source: Source, path: string[], level: number): Promise<Twig[]> {
  const e = await exploreAt(fen, source);
  return Promise.all(e.moves.slice(0, WIDTHS[level]).map(async (m) => {
    const c = new Chess(fen);
    c.move(uciToMove(m.uci));
    const p = [...path, m.uci];
    return { m, path: p, share: m.total / e.total, kids: level + 1 < WIDTHS.length ? await grow(c.fen(), source, p, level + 1) : [] };
  }));
}

/** The most played continuations, three half-moves deep. Thicker links were played more often. */
export function OpeningTree({ fen, source, go }: { fen: string; source: Source; go: (path: string[]) => void }) {
  const [ref, w] = useWidth();
  const [twigs, setTwigs] = useState<Twig[] | null>(null);
  useEffect(() => { let live = true; grow(fen, source, [], 0).then((t) => live && setTwigs(t), () => live && setTwigs([])); return () => { live = false; }; }, [fen, source]);
  if (twigs && !twigs.length) return <p className="muted">The database has no games from here.</p>;
  const row = 34;
  const colW = (w - 30) / 3;
  const nodes: { t: Twig; x: number; y: number; px: number; py: number; share: number }[] = [];
  let leaf = 0;
  const lay = (t: Twig, level: number, share: number): number => {
    const ys = t.kids.map((k) => lay(k, level + 1, share * t.share));
    const y = ys.length ? (ys[0] + ys[ys.length - 1]) / 2 : leaf++ * row + row / 2;
    const x = 30 + level * colW + colW * 0.3;
    nodes.push({ t, x, y, px: x - colW, py: 0, share: share * t.share });
    for (const n of nodes) if (t.kids.includes(n.t)) { n.px = x + colW * 0.5; n.py = y; }
    return y;
  };
  const roots = (twigs ?? []).map((t) => lay(t, 0, 1));
  const h = Math.max(1, leaf) * row;
  const mid = roots.length ? (roots[0] + roots[roots.length - 1]) / 2 : h / 2;
  for (const n of nodes) if (twigs?.includes(n.t)) { n.px = 8; n.py = mid; }
  return (
    <div className="optree" ref={ref} style={{ height: twigs ? h : 200 }}>
      {w > 0 && twigs && <><svg width={w} height={h} aria-hidden>{nodes.map((n, i) => <path key={i} d={`M${n.px},${n.py} C${(n.px + n.x) / 2},${n.py} ${(n.px + n.x) / 2},${n.y} ${n.x},${n.y}`} strokeWidth={Math.max(1.2, n.share * 12)} />)}<circle cx={8} cy={mid} r={5} /></svg>
        {nodes.map((n, i) => <button key={i} style={{ left: n.x, top: n.y - 13, maxWidth: colW * 0.6 }} title={`${n.t.m.opening?.name ?? n.t.m.san}: ${n.t.m.total.toLocaleString()} games, ${Math.round(n.t.share * 100)}% of the replies here`} onClick={() => go(n.t.path)}><b>{n.t.m.san}</b><small>{Math.round(n.t.share * 100)}%</small></button>)}</>}
    </div>
  );
}
