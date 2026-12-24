import { Chess, validateFen } from 'chess.js';
import { START_FEN, uciToMove } from '@tactic/shared/san';

/** A game with side lines. Plain data, so undo is just keeping old copies. */
export interface Node { id: number; parent: number | null; uci: string; san: string; fen: string; kids: number[]; main?: boolean }
export interface Tree { nodes: Record<number, Node>; cur: number; next: number; headers: Record<string, string> }

export const newTree = (fen = START_FEN): Tree => ({ nodes: { 0: { id: 0, parent: null, uci: '', san: '', fen, kids: [], main: true } }, cur: 0, next: 1, headers: {} });
export function addMove(t: Tree, uci: string, at = t.cur, main = false): Tree {
  const from = t.nodes[at];
  const known = from.kids.find((k) => t.nodes[k].uci === uci);
  if (known !== undefined) return { ...t, cur: known };
  const c = new Chess(from.fen);
  const m = c.move(uciToMove(uci));
  const node: Node = { id: t.next, parent: at, uci: m.from + m.to + (m.promotion ?? ''), san: m.san, fen: c.fen(), kids: [], main };
  return { ...t, nodes: { ...t.nodes, [at]: { ...from, kids: [...from.kids, node.id] }, [node.id]: node }, cur: node.id, next: t.next + 1 };
}
export const addLine = (t: Tree, ucis: string[], main = false) => ucis.reduce((s, u) => addMove(s, u, s.cur, main), t);
/** From the root to `id`. */
export function pathTo(t: Tree, id: number): Node[] {
  const out: Node[] = [];
  for (let n: Node | undefined = t.nodes[id]; n; n = n.parent === null ? undefined : t.nodes[n.parent]) out.unshift(n);
  return out;
}
/** The path to the current move, continued along the first line. */
export function lineThrough(t: Tree): Node[] {
  const out = pathTo(t, t.cur);
  for (let n = out.at(-1)!; n.kids.length;) { n = t.nodes[n.kids[0]]; out.push(n); }
  return out;
}
export function remove(t: Tree, id: number): Tree {
  const n = t.nodes[id];
  if (n.parent === null) return t;
  const nodes = { ...t.nodes };
  const drop = (i: number) => { nodes[i].kids.forEach(drop); delete nodes[i]; };
  drop(id);
  const p = nodes[n.parent];
  nodes[n.parent] = { ...p, kids: p.kids.filter((k) => k !== id) };
  return { ...t, nodes, cur: nodes[t.cur] ? t.cur : n.parent };
}
export function promote(t: Tree, id: number): Tree {
  let nodes = t.nodes;
  for (let n = nodes[id]; n.parent !== null; n = nodes[n.parent]) {
    const p = nodes[n.parent];
    nodes = { ...nodes, [p.id]: { ...p, kids: [n.id, ...p.kids.filter((k) => k !== n.id)] } };
  }
  return { ...t, nodes };
}
export const moveNumber = (fen: string, first: boolean) => { const f = fen.split(' '); return f[1] === 'w' ? `${f[5]}. ` : first ? `${f[5]}... ` : ''; };

export function toPgn(t: Tree): string {
  const root = t.nodes[0];
  const h: Record<string, string> = { Event: 'Analysis', Site: 'TACTIC', Date: new Date().toISOString().slice(0, 10).replaceAll('-', '.'), White: '?', Black: '?', Result: '*', ...t.headers };
  if (root.fen !== START_FEN) Object.assign(h, { SetUp: '1', FEN: root.fen });
  const write = (at: Node, first: boolean): string => {
    if (!at.kids.length) return '';
    const [main, ...rest] = at.kids.map((k) => t.nodes[k]);
    const side = rest.map((r) => ` (${moveNumber(at.fen, true)}${r.san}${write(r, false)})`).join('');
    const tail = write(main, rest.length > 0);
    return `${at === root ? '' : ' '}${moveNumber(at.fen, first)}${main.san}${side}${tail}`;
  };
  return `${Object.entries(h).map(([k, v]) => `[${k} "${v.replace(/["\\]/g, '')}"]`).join('\n')}\n\n${write(root, true).trim()} ${h.Result}\n`;
}

/** Reads a PGN with nested variations. chess.js keeps only the main line, so side lines are parsed here. */
export function fromPgn(pgn: string): Tree {
  const c = new Chess();
  c.loadPgn(pgn);
  const headers = Object.fromEntries(Object.entries(c.getHeaders()).filter(([k, v]) => v && k !== 'FEN' && k !== 'SetUp')) as Record<string, string>;
  let t: Tree = { ...newTree(c.getHeaders().FEN ?? START_FEN), headers };
  const body = pgn.replace(/^\s*\[[^\n]*\]\s*$/gm, '').replace(/\{[^}]*\}/g, ' ').replace(/;[^\n]*/g, ' ').replace(/\$\d+/g, ' ');
  const stack: number[] = [];
  for (const tok of body.match(/[()]|[^\s()]+/g) ?? []) {
    if (tok === '(') { stack.push(t.cur); t = { ...t, cur: t.nodes[t.cur].parent ?? 0 }; continue; }
    if (tok === ')') { t = { ...t, cur: stack.pop() ?? t.cur }; continue; }
    const san = tok.replace(/^\d+\.*/, '').replace(/[!?]+$/, '');
    if (!san || /^(1-0|0-1|1\/2-1\/2|\*|-1|-0|\/2-1\/2)$/.test(san) || /^(1-0|0-1|1\/2-1\/2|\*)$/.test(tok)) continue;
    const b = new Chess(t.nodes[t.cur].fen);
    const m = b.move(san);
    t = addMove(t, m.from + m.to + (m.promotion ?? ''), t.cur, !stack.length);
  }
  return { ...t, cur: 0 };
}
/** Null when the position can be analysed, otherwise the reason it cannot. */
export function fenProblem(fen: string): string | null {
  const v = validateFen(fen);
  if (!v.ok) return v.error?.replace(/^Invalid FEN: /, '') ?? 'This is not a valid position.';
  const c = new Chess(fen);
  const f = fen.split(' ');
  f[1] = f[1] === 'w' ? 'b' : 'w';
  f[3] = '-';
  try { if (new Chess(f.join(' ')).inCheck()) return `${c.turn() === 'w' ? 'Black' : 'White'} is in check, but it is not their move.`; } catch { return 'This position is not possible.'; }
  return null;
}
