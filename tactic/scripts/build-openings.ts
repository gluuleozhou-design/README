/**
 * Builds server/data/openings.json.gz from real data:
 *   names      – lichess-org/chess-openings (CC0)
 *   masters    – Lichess broadcast archive, over-the-board events (CC BY-SA 4.0)
 *   players    – Lichess rated games, one monthly archive (CC0)
 * Needs the `zstd` command (the archives are multi-frame, which Node's decompressor rejects).
 * Usage: node scripts/build-openings.ts <dir with *.tsv, broadcast and standard .pgn.zst files>
 */
import { spawn } from 'node:child_process';
import { readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { gzipSync } from 'node:zlib';
import { Chess } from 'chess.js';
import { epd } from '../shared/src/san.ts';

const dir = process.argv[2];
if (!dir) throw new Error('Pass the directory that holds the downloaded files');
const MAX_PLY = 24;

interface Node { w: number; d: number; b: number; kids: Map<string, Node> }
const node = (): Node => ({ w: 0, d: 0, b: 0, kids: new Map() });

async function load(files: string[], minElo: number, limit = Infinity): Promise<{ root: Node; games: number }> {
  const root = node();
  let games = 0;
  for (const f of files) {
    let tags: Record<string, string> = {};
    let body = '';
    const flush = () => {
      const res = tags.Result;
      const elo = Math.min(Number(tags.WhiteElo) || 0, Number(tags.BlackElo) || 0);
      const standard = (!tags.Variant || tags.Variant === 'Standard') && !tags.FEN;
      if (standard && elo >= minElo && ['1-0', '0-1', '1/2-1/2'].includes(res)) {
        const sans = body.replace(/\{[^}]*\}/g, ' ').replace(/\([^)]*\)/g, ' ').replace(/\$\d+/g, ' ').split(/\s+/)
          .filter((t) => t && !/^\d+\.*$/.test(t) && !/^(1-0|0-1|1\/2-1\/2|\*)$/.test(t))
          .map((t) => t.replace(/^\d+\.+/, '').replace(/[!?]+$/, '')).filter(Boolean).slice(0, MAX_PLY);
        if (sans.length >= 8) {
          games++;
          const k = res === '1-0' ? 'w' : res === '0-1' ? 'b' : 'd';
          let n = root;
          n[k]++;
          for (const s of sans) {
            let next = n.kids.get(s);
            if (!next) n.kids.set(s, (next = node()));
            next[k]++;
            n = next;
          }
        }
      }
      tags = {};
      body = '';
    };
    const rl = createInterface({ input: spawn('zstd', ['-dcq', join(dir, f)], { stdio: ['ignore', 'pipe', 'inherit'] }).stdout, crlfDelay: Infinity });
    for await (const line of rl) {
      if (line.startsWith('[')) {
        if (body) flush();
        const m = line.match(/^\[(\w+) "(.*)"\]/);
        if (m) tags[m[1]] = m[2];
      } else if (line) body += ' ' + line;
      if (games >= limit) break;
    }
    if (body) flush();
    if (games >= limit) break;
  }
  return { root, games };
}

type Row = Record<string, [number, number, number]>;
/** Replays the trie once and merges transpositions by position. */
function collapse(root: Node, min: number): Record<string, Row> {
  const pos = new Map<string, Row>();
  const c = new Chess();
  const go = (n: Node) => {
    const key = epd(c.fen());
    const row = pos.get(key) ?? {};
    pos.set(key, row);
    for (const [san, k] of n.kids) {
      if (k.w + k.d + k.b < min) continue;
      let mv;
      try { mv = c.move(san); } catch { continue; }
      const r = (row[mv.san] ??= [0, 0, 0]);
      r[0] += k.w; r[1] += k.d; r[2] += k.b;
      go(k);
      c.undo();
    }
  };
  go(root);
  return Object.fromEntries([...pos].filter(([, r]) => Object.keys(r).length));
}

const names: Record<string, [string, string, string]> = {};
for (const f of ['a', 'b', 'c', 'd', 'e']) {
  for (const line of readFileSync(join(dir, `${f}.tsv`), 'utf8').split('\n').slice(1)) {
    const [eco, name, pgn] = line.split('\t');
    if (!pgn) continue;
    const c = new Chess();
    for (const t of pgn.trim().split(/\s+/)) if (!/^\d+\./.test(t)) c.move(t);
    names[epd(c.fen())] = [eco, name, pgn.trim()];
  }
}
const all = readdirSync(dir);
const t0 = Date.now();
const masters = await load(all.filter((f) => f.startsWith('lichess_db_broadcast')).sort(), 2300);
console.log('masters', masters.games, Date.now() - t0);
const players = await load(all.filter((f) => f.startsWith('std_')), 0);
console.log('players', players.games, Date.now() - t0);
const out = {
  sources: {
    masters: { games: masters.games, label: 'Over-the-board games, both players 2300+', origin: 'Lichess broadcast archive (CC BY-SA 4.0)' },
    players: { games: players.games, label: 'Rated online games, all levels', origin: 'Lichess open database, June 2013 (CC0)' },
  },
  names,
  masters: collapse(masters.root, 3),
  players: collapse(players.root, 5),
};
const gz = gzipSync(JSON.stringify(out), { level: 9 });
writeFileSync(new URL('../server/data/openings.json.gz', import.meta.url), gz);
console.log({ names: Object.keys(names).length, masters: Object.keys(out.masters).length, players: Object.keys(out.players).length, kb: gz.length >> 10, ms: Date.now() - t0 });
