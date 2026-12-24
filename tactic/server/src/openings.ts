import { readFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { Chess } from 'chess.js';
import { epd, START_FEN, uciToMove } from '@tactic/shared/san';

type Row = Record<string, [number, number, number]>;
export type Source = 'masters' | 'players';
interface Data {
  sources: Record<Source, { games: number; label: string; origin: string }>;
  names: Record<string, [string, string, string]>;
  masters: Record<string, Row>;
  players: Record<string, Row>;
}
const data = JSON.parse(gunzipSync(readFileSync(new URL('../data/openings.json.gz', import.meta.url))).toString()) as Data;

export const openingSources = data.sources;
export const openingAt = (fen: string) => {
  const n = data.names[epd(fen)];
  return n ? { eco: n[0], name: n[1] } : null;
};
/** Named positions, sent to clients so they can recognise book moves offline. */
export const openingNames = () => Object.fromEntries(Object.entries(data.names).map(([k, v]) => [k, [v[0], v[1]]]));
export const openingList = Object.values(data.names).map(([eco, name, pgn]) => ({ eco, name, pgn }));

export function explore(fen: string, source: Source) {
  const row = data[source][epd(fen)] ?? {};
  const c = new Chess(fen);
  const moves = Object.entries(row).flatMap(([san, [w, d, b]]) => {
    try {
      const m = c.move(san);
      const o = openingAt(c.fen());
      c.undo();
      return [{ san, uci: m.from + m.to + (m.promotion ?? ''), white: w, draws: d, black: b, total: w + d + b, opening: o }];
    } catch {
      return [];
    }
  }).sort((a, b) => b.total - a.total);
  return { source: data.sources[source], opening: openingAt(fen), total: moves.reduce((s, m) => s + m.total, 0), moves };
}

/** Deepest named opening reached by a game. */
export function identify(ucis: string[], startFen: string | null): { eco: string; name: string } | null {
  if (startFen && startFen !== START_FEN) return null;
  const c = new Chess();
  let last: { eco: string; name: string } | null = null;
  for (const u of ucis.slice(0, 36)) {
    c.move(uciToMove(u));
    last = openingAt(c.fen()) ?? last;
  }
  return last;
}
