import { Chess } from 'chess.js';

export const START_FEN = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

export const uciToMove = (u: string) => ({ from: u.slice(0, 2), to: u.slice(2, 4), promotion: u[4] });

/** Converts a UCI line to SAN, stopping quietly at the first move that does not fit. */
export function lineToSan(fen: string, ucis: string[], max = 12): string[] {
  const c = new Chess(fen);
  const out: string[] = [];
  for (const u of ucis.slice(0, max)) {
    try {
      out.push(c.move(uciToMove(u)).san);
    } catch {
      break;
    }
  }
  return out;
}

/** Position identity for openings and caching: FEN without the move counters. */
export const epd = (fen: string) => fen.split(' ').slice(0, 4).join(' ');

/** "12. Nf3 d5 13. c4" */
export function numberedLine(fen: string, sans: string[]): string {
  const parts = fen.split(' ');
  let n = Number(parts[5] ?? 1);
  let white = parts[1] === 'w';
  return sans
    .map((s, i) => {
      const pre = white ? `${n}. ` : i === 0 ? `${n}... ` : '';
      if (!white) n++;
      white = !white;
      return pre + s;
    })
    .join(' ');
}
