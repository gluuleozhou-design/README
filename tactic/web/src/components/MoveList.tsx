import { memo, useEffect, useRef } from 'react';
import type { MoveClass } from '@tactic/shared/review';
import { ClassIcon } from './ClassIcon';

interface Item { san: string; cls?: MoveClass | null }
/** `ply` is the number of moves shown on the board, so move i is current when ply === i + 1. */
export const MoveList = memo(function MoveList({ moves, ply, onSelect, startsBlack = false, firstNumber = 1 }: { moves: Item[]; ply: number; onSelect: (ply: number) => void; startsBlack?: boolean; firstNumber?: number }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current?.querySelector<HTMLElement>('.on');
    const box = ref.current;
    if (!box) return;
    if (!el) { box.scrollTop = 0; return; }
    if (el.offsetTop < box.scrollTop + 30 || el.offsetTop > box.scrollTop + box.clientHeight - 60) box.scrollTop = el.offsetTop - box.clientHeight / 2;
  }, [ply, moves.length]);
  const shift = startsBlack ? 1 : 0;
  const rows: number[] = [];
  for (let i = -shift; i < moves.length; i += 2) rows.push(i);
  const cell = (i: number) => {
    const m = moves[i];
    if (!m) return <span className="gap">{i < 0 ? '…' : ''}</span>;
    return <button className={ply === i + 1 ? 'on' : ''} onClick={() => onSelect(i + 1)}>{m.san}{m.cls && !['best', 'excellent', 'good'].includes(m.cls) && <ClassIcon cls={m.cls} size={16} />}</button>;
  };
  return (
    <div className="movelist" ref={ref}>
      {rows.map((i, r) => <div key={i}><span className="n">{firstNumber + r}</span>{cell(i)}{cell(i + 1)}</div>)}
      {!moves.length && <p className="muted">Moves appear here.</p>}
    </div>
  );
});
