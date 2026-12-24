import { useEffect } from 'react';
import type { ReactNode } from 'react';
import { ChevronFirst, ChevronLast, ChevronLeft, ChevronRight, RefreshCw } from 'lucide-react';

/** Arrow keys and buttons for stepping through a game. */
export function BoardNav({ ply, max, go, flip, children }: { ply: number; max: number; go: (ply: number) => void; flip?: () => void; children?: ReactNode }) {
  useEffect(() => {
    const on = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement).closest('input, textarea, select, dialog, [role=radiogroup]') || e.metaKey || e.ctrlKey || e.altKey) return;
      const to = { ArrowLeft: ply - 1, ArrowRight: ply + 1, Home: 0, End: max, ArrowUp: 0, ArrowDown: max }[e.key];
      if (to === undefined) { if (e.key === 'f' && flip) flip(); return; }
      e.preventDefault();
      if (to >= 0 && to <= max && to !== ply) go(to);
    };
    window.addEventListener('keydown', on);
    return () => window.removeEventListener('keydown', on);
  }, [ply, max, go, flip]);
  return (
    <div className="boardnav">
      <button className="icon-btn" aria-label="First position" disabled={ply <= 0} onClick={() => go(0)}><ChevronFirst size={20} /></button>
      <button className="icon-btn" aria-label="Previous move" disabled={ply <= 0} onClick={() => go(ply - 1)}><ChevronLeft size={20} /></button>
      <button className="icon-btn" aria-label="Next move" disabled={ply >= max} onClick={() => go(ply + 1)}><ChevronRight size={20} /></button>
      <button className="icon-btn" aria-label="Last position" disabled={ply >= max} onClick={() => go(max)}><ChevronLast size={20} /></button>
      {flip && <button className="icon-btn" aria-label="Flip board" title="Flip board (F)" onClick={flip}><RefreshCw size={18} /></button>}
      {children}
    </div>
  );
}
