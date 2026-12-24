import { CLASS_LABEL } from '@tactic/shared/review';
import type { MoveClass } from '@tactic/shared/review';

/** Shape and glyph carry the meaning; colour only reinforces it. */
const GLYPH: Record<MoveClass, string> = {
  brilliant: '!!', great: '!', best: '★', excellent: '✓', good: '•', inaccuracy: '?!', mistake: '?', missedTactic: '◎', missedWin: '✕', blunder: '??',
};
export function ClassIcon({ cls, size = 18 }: { cls: MoveClass; size?: number }) {
  return <span className={`cls cls-${cls}`} style={{ width: size, height: size, fontSize: size * (GLYPH[cls].length > 1 ? 0.5 : 0.6) }} title={CLASS_LABEL[cls]} aria-label={CLASS_LABEL[cls]}>{GLYPH[cls]}</span>;
}
