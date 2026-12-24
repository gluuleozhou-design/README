export type Color = 'w' | 'b';
export type PieceType = 'p' | 'n' | 'b' | 'r' | 'q' | 'k';

export const other = (c: Color): Color => (c === 'w' ? 'b' : 'w');

/** Scores are always stored from White's point of view. */
export type Score =
  | { t: 'cp'; v: number }
  /** `v` is the number of moves to mate (0 = already mated), `w` is the side delivering it. */
  | { t: 'mate'; v: number; w: Color };

export interface PvLine {
  rank: number;
  depth: number;
  score: Score;
  /** UCI moves, starting with the move played from the analysed position. */
  moves: string[];
}

export type Terminal = 'checkmate' | 'stalemate' | 'draw';

export interface PositionEval {
  fen: string;
  depth: number;
  lines: PvLine[];
  terminal?: Terminal;
  /** The move the engine announced. Differs from the top line only when its strength is limited. */
  best?: string;
  nodes?: number;
  nps?: number;
}

export type GameResult = '1-0' | '0-1' | '1/2-1/2';
