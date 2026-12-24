import { useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { CLASS_LABEL, isSerious } from '@tactic/shared/review';
import type { GameReview } from '@tactic/shared/review';
import { formatScore } from '@tactic/shared/evaluation';

export function useWidth(): [React.RefObject<HTMLDivElement | null>, number] {
  const ref = useRef<HTMLDivElement>(null);
  const [w, setW] = useState(0);
  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setW(Math.round(e.contentRect.width)));
    if (ref.current) ro.observe(ref.current);
    return () => ro.disconnect();
  }, []);
  return [ref, w];
}

/** White's winning chances over the game. Click or drag to jump to a position. */
export function EvalGraph({ review, ply, onSelect, height = 120 }: { review: GameReview; ply: number; onSelect: (ply: number) => void; height?: number }) {
  const [ref, w] = useWidth();
  const [hover, setHover] = useState<number | null>(null);
  const n = review.wins.length - 1;
  const X = (i: number) => (n ? (i / n) * w : 0);
  const Y = (v: number) => height - (v / 100) * height;
  let last = 50;
  const pts = review.wins.map((v, i) => { last = v ?? last; return [X(i), Y(last)] as const; });
  const line = pts.map(([a, b]) => `${a.toFixed(1)},${b.toFixed(1)}`).join(' L');
  const from = (e: { clientX: number }) => { const r = ref.current!.getBoundingClientRect(); return Math.max(0, Math.min(n, Math.round(((e.clientX - r.left) / r.width) * n))); };
  const h = hover ?? null;
  const hm = h ? review.moves[h - 1] : null;
  return (
    <div className="evalgraph" ref={ref} style={{ height }} role="slider" aria-label="Game evaluation" aria-valuemin={0} aria-valuemax={n} aria-valuenow={ply} tabIndex={0}
      onPointerDown={(e) => { e.currentTarget.setPointerCapture(e.pointerId); onSelect(from(e)); }} onPointerMove={(e) => { const i = from(e); setHover(i); if (e.buttons) onSelect(i); }} onPointerLeave={() => setHover(null)}>
      {w > 0 && (
        <svg width={w} height={height} aria-hidden>
          <path className="area" d={`M0,${height} L${line} L${w},${height} Z`} />
          <line className="mid" x1={0} x2={w} y1={height / 2} y2={height / 2} />
          <path className="line" d={`M${line}`} />
          {h != null && <line className="cross" x1={X(h)} x2={X(h)} y1={0} y2={height} />}
          <line className="now" x1={X(ply)} x2={X(ply)} y1={0} y2={height} />
          {review.moves.map((m, i) => m && (isSerious(m.cls) || m.cls === 'brilliant' || m.cls === 'great') && <circle key={i} className={`dot cls-${m.cls}`} cx={X(i + 1)} cy={Math.max(6, Math.min(height - 6, pts[i + 1][1]))} r={5} />)}
        </svg>
      )}
      {h != null && hm && <div className="tip" style={{ left: Math.max(70, Math.min(w - 70, X(h))) }}><b>{Math.floor(hm.ply / 2) + 1}{hm.color === 'w' ? '.' : '…'} {hm.san}</b> {formatScore(hm.scoreAfter)}<br />{CLASS_LABEL[hm.cls]}</div>}
    </div>
  );
}

export interface Point { x: number; y: number; label: string }
/** A single series over time, so no legend is needed: the panel title names it. */
export function LineChart({ points, height = 200, unit = '', min, max }: { points: Point[]; height?: number; unit?: string; min?: number; max?: number }) {
  const [ref, w] = useWidth();
  const [hover, setHover] = useState<number | null>(null);
  const pad = { l: 44, r: 14, t: 12, b: 24 };
  const ys = points.map((p) => p.y);
  const lo0 = min ?? Math.min(...ys);
  const hi0 = max ?? Math.max(...ys);
  const span = Math.max(hi0 - lo0, 10);
  const step = [1, 2, 5, 10, 20, 25, 50, 100, 200, 500].find((s) => span / s <= 4.5) ?? 1000;
  const lo = Math.floor(lo0 / step) * step;
  const hi = Math.max(lo + step, Math.ceil(hi0 / step) * step);
  const x0 = points[0]?.x ?? 0;
  const x1 = points.at(-1)?.x ?? 1;
  const X = (x: number) => pad.l + (x1 === x0 ? 0.5 : (x - x0) / (x1 - x0)) * (w - pad.l - pad.r);
  const Y = (y: number) => pad.t + (1 - (y - lo) / (hi - lo)) * (height - pad.t - pad.b);
  const near = (cx: number) => points.reduce((b, p, i) => (Math.abs(X(p.x) - cx) < Math.abs(X(points[b].x) - cx) ? i : b), 0);
  const p = hover != null ? points[hover] : null;
  return (
    <div className="chart" ref={ref} style={{ height }} onPointerMove={(e) => setHover(near(e.clientX - ref.current!.getBoundingClientRect().left))} onPointerLeave={() => setHover(null)}>
      {w > 0 && (
        <svg width={w} height={height} role="img" aria-label={`Line chart from ${Math.round(points[0].y)}${unit} to ${Math.round(points.at(-1)!.y)}${unit}`}>
          {Array.from({ length: Math.round((hi - lo) / step) + 1 }, (_, i) => lo + i * step).map((t) => <g key={t}><line className="grid" x1={pad.l} x2={w - pad.r} y1={Y(t)} y2={Y(t)} /><text x={pad.l - 8} y={Y(t) + 4} textAnchor="end">{t}{unit}</text></g>)}
          <text x={pad.l} y={height - 6}>{points[0].label}</text>
          {points.length > 1 && <text x={w - pad.r} y={height - 6} textAnchor="end">{points.at(-1)!.label}</text>}
          {points.length > 1 && <path className="series" d={`M${points.map((q) => `${X(q.x).toFixed(1)},${Y(q.y).toFixed(1)}`).join(' L')}`} />}
          {(points.length < 25 ? points : [points.at(-1)!]).map((q, i) => <circle key={i} className="pt" cx={X(q.x)} cy={Y(q.y)} r={4} />)}
          {p && <><line className="cross" x1={X(p.x)} x2={X(p.x)} y1={pad.t} y2={height - pad.b} /><circle className="pt big" cx={X(p.x)} cy={Y(p.y)} r={5} /></>}
        </svg>
      )}
      {p && <div className="tip" style={{ left: Math.max(60, Math.min(w - 60, X(p.x))), top: 0 }}><b>{Math.round(p.y * 10) / 10}{unit}</b><br />{p.label}</div>}
    </div>
  );
}

/** Won / drawn / lost as one bar with 2px gaps; numbers stay readable as text beside it. */
export function ResultBar({ w, d, b, labels = ['Won', 'Drawn', 'Lost'], tone = 'outcome' }: { w: number; d: number; b: number; labels?: [string, string, string]; tone?: 'outcome' | 'colors' }) {
  const total = w + d + b || 1;
  const pct = (v: number) => Math.round((v / total) * 100);
  return (
    <div className={`resultbar ${tone}`} role="img" aria-label={`${labels[0]} ${pct(w)}%, ${labels[1]} ${pct(d)}%, ${labels[2]} ${pct(b)}%`}>
      {([[w, 'w', labels[0]], [d, 'd', labels[1]], [b, 'b', labels[2]]] as const).map(([v, k, l]) => v > 0 && <span key={k} className={k} style={{ flexGrow: v }} title={`${l}: ${v.toLocaleString()} (${pct(v)}%)`}>{pct(v) >= 12 ? `${pct(v)}%` : ''}</span>)}
    </div>
  );
}
export const Meter = ({ value, max = 100, tone = '' }: { value: number; max?: number; tone?: string }) => <div className={`meter ${tone}`}><i style={{ width: `${Math.max(0, Math.min(100, (value / max) * 100))}%` }} /></div>;
export const Stat = ({ label, value, note }: { label: string; value: ReactNode; note?: ReactNode }) => <div className="stat"><span>{label}</span><strong>{value}</strong>{note && <small>{note}</small>}</div>;
