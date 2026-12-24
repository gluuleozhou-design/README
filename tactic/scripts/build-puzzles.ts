/**
 * Selects a balanced training set from the Lichess puzzle database (CC0). Every
 * puzzle there comes from a real game and was validated by Stockfish; this keeps
 * well-tested ones and spreads them evenly over themes and difficulty.
 * Usage: node scripts/build-puzzles.ts <lichess_db_puzzle.csv.zst>
 */
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { createInterface } from 'node:readline';
import { gzipSync } from 'node:zlib';
import { parseFen, parseUci, play } from '../shared/src/board.ts';
import type { Theme } from '../shared/src/tactics.ts';

const MAP: Record<string, Theme> = {
  fork: 'fork', pin: 'pin', skewer: 'skewer', discoveredAttack: 'discoveredAttack', discoveredCheck: 'discoveredAttack', doubleCheck: 'doubleCheck',
  deflection: 'deflection', attraction: 'attraction', capturingDefender: 'removeDefender', intermezzo: 'zwischenzug', sacrifice: 'sacrifice',
  hangingPiece: 'hangingPiece', trappedPiece: 'trappedPiece', backRankMate: 'backRank', mateIn1: 'mate', mateIn2: 'mate', mateIn3: 'mate', mateIn4: 'mate', mateIn5: 'mate',
  smotheredMate: 'mate', promotion: 'promotion', advancedPawn: 'promotion', defensiveMove: 'defense', endgame: 'endgame', kingsideAttack: 'matingAttack', exposedKing: 'matingAttack',
};
const PER_CELL = 110;
const cells = new Map<string, number>();
const seen = new Map<string, string>();
let rows = 0;
const t0 = Date.now();

const src = spawn('zstd', ['-dcq', process.argv[2]], { stdio: ['ignore', 'pipe', 'inherit'] });
for await (const line of createInterface({ input: src.stdout })) {
  rows++;
  const [id, fen, moves, rating, rd, pop, plays, themes, url] = line.split(',');
  if (Number(rd) > 85 || Number(pop) < 90 || Number(plays) < 800) continue;
  const tags = themes.split(' ');
  const ours = new Set<Theme>();
  for (const t of tags) if (MAP[t]) ours.add(MAP[t]);
  const seq = moves.split(' ');
  if (tags.includes('doubleCheck')) ours.add('doubleAttack');
  if (tags.includes('fork')) {
    const b = play(parseFen(fen), parseUci(seq[0]));
    if (b.sq[parseUci(seq[1]).from]?.t !== 'n') ours.add('doubleAttack');
  }
  const r = Number(rating);
  if (seq.length >= 6 && ours.size >= 2 && r >= 1900) ours.add('combination');
  if (!ours.size) continue;
  const band = Math.min(14, Math.floor(r / 200));
  const need = [...ours].filter((t) => (cells.get(`${t}:${band}`) ?? 0) < PER_CELL);
  if (!need.length) continue;
  // Broad themes fill up instantly; only admit a puzzle for a theme it is short of.
  for (const t of ours) cells.set(`${t}:${band}`, (cells.get(`${t}:${band}`) ?? 0) + 1);
  seen.set(id, [id, fen, moves, r, [...ours].join(','), url.replace('https://lichess.org/', ''), pop, plays].join('\t'));
}
const gz = gzipSync([...seen.values()].join('\n'), { level: 9 });
writeFileSync(new URL('../server/data/puzzles.tsv.gz', import.meta.url), gz);
const per: Record<string, number> = {};
for (const [k, n] of cells) per[k.split(':')[0]] = (per[k.split(':')[0]] ?? 0) + n;
console.log({ rows, kept: seen.size, kb: gz.length >> 10, ms: Date.now() - t0 }, per);
