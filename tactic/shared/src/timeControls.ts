export type Category = 'bullet' | 'blitz' | 'rapid' | 'classical';
export const CATEGORIES: Category[] = ['bullet', 'blitz', 'rapid', 'classical'];
export interface TimeControl { id: string; category: Category; base: number; inc: number } // seconds

const tc = (category: Category, min: number, inc: number): TimeControl => ({ id: `${min}+${inc}`, category, base: min * 60, inc });
export const TIME_CONTROLS: TimeControl[] = [
  tc('bullet', 1, 0), tc('bullet', 2, 1),
  tc('blitz', 3, 0), tc('blitz', 3, 2), tc('blitz', 5, 0), tc('blitz', 5, 3),
  tc('rapid', 10, 0), tc('rapid', 10, 5), tc('rapid', 15, 10),
  tc('classical', 30, 0),
];
export const timeControl = (id: string) => TIME_CONTROLS.find((t) => t.id === id);

/** Category for arbitrary clocks (imports), by estimated duration over 40 moves. */
export function categorise(base: number, inc: number): Category {
  const s = base + 40 * inc;
  return s < 180 ? 'bullet' : s < 600 ? 'blitz' : s < 1800 ? 'rapid' : 'classical';
}
