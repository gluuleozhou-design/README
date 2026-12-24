import {
  attackers, captureGain, capturedBy, exchangeValue, hanging, inCheck, legalAttackers, NAME, parseFen, parseUci, pinsBy, play, sqName, VALUE,
} from './board.ts';
import type { Board, Mv } from './board.ts';
import { describeChanges } from './positional.ts';
import { lineToSan, numberedLine } from './san.ts';
import { lineGain, walk } from './tactics.ts';
import type { Motif, Theme } from './tactics.ts';
import type { Color, PieceType } from './types.ts';
import { other } from './types.ts';

export interface Voice {
  /** Sentence subject: "You", "White" */
  Subj: string;
  /** Mid-sentence possessive: "your", "White's" */
  poss: string;
}
const cap = (s: string) => s[0].toUpperCase() + s.slice(1);

export function voices(mover: Color, viewer: Color | null): { me: Voice; opp: Voice } {
  const named = (c: Color): Voice => (c === 'w' ? { Subj: 'White', poss: "White's" } : { Subj: 'Black', poss: "Black's" });
  if (!viewer) return { me: named(mover), opp: named(other(mover)) };
  const you: Voice = { Subj: 'You', poss: 'your' };
  const foe: Voice = { Subj: 'Your opponent', poss: "your opponent's" };
  return mover === viewer ? { me: you, opp: foe } : { me: foe, opp: you };
}
/** Subject form in the middle of a sentence. */
const mid = (v: Voice) => (v.Subj.startsWith('You') ? v.Subj.toLowerCase() : v.Subj);

const piece = (t: PieceType, sq: number) => `${NAME[t]} on ${sqName(sq)}`;
const list = (xs: string[]) => (xs.length < 2 ? xs.join('') : `${xs.slice(0, -1).join(', ')} and ${xs[xs.length - 1]}`);

export function materialWords(points: number): string {
  const p = Math.round(points);
  if (p <= 1) return 'a pawn';
  if (p === 2) return 'material worth about two pawns';
  if (p === 3) return 'a piece';
  if (p === 5) return 'a rook';
  if (p === 9) return 'a queen';
  return `about ${p} points of material`;
}

/** Verb phrase for a motif, e.g. "forks your king and rook on a8". `theirs` owns the targets. */
export function motifPhrase(m: Motif, theirs: string, mateIn?: number | null): string {
  const t = m.targets[0];
  switch (m.theme) {
    case 'fork':
    case 'doubleAttack':
      return `forks ${theirs} ${list(m.targets.slice(0, 3).map((x) => piece(x.t, x.sq)))}`;
    case 'pin':
      return `pins ${theirs} ${piece(t.t, t.sq)} to the ${NAME[m.behind!.t]} on ${sqName(m.behind!.sq)}`;
    case 'skewer':
      return `skewers ${theirs} ${piece(t.t, t.sq)}, exposing the ${piece(m.behind!.t, m.behind!.sq)} behind it`;
    case 'discoveredAttack':
      return `uncovers an attack on ${theirs} ${piece(t.t, t.sq)}`;
    case 'doubleCheck':
      return 'gives check with two pieces at once, so only a king move can answer it';
    case 'removeDefender':
      return `removes the piece guarding ${theirs} ${piece(t.t, t.sq)}`;
    case 'deflection':
      return `pulls away the defender of ${theirs} ${piece(t.t, t.sq)}`;
    case 'overload':
      return `overloads the only defender of ${theirs} ${piece(t.t, t.sq)}`;
    case 'attraction':
      return `lures ${theirs} ${NAME[t.t]} to ${sqName(t.sq)}, where the next move hits it`;
    case 'zwischenzug':
      return t ? `inserts a forcing move before recapturing on ${sqName(t.sq)}` : 'inserts a forcing move before recapturing';
    case 'hangingPiece':
      return `takes ${theirs} undefended ${piece(t.t, t.sq)}`;
    case 'trappedPiece':
      return `traps ${theirs} ${piece(t.t, t.sq)}, which has no safe square left`;
    case 'backRank':
      return `exploits the weak back rank, where ${theirs} king has no escape square`;
    case 'mate':
      return 'is checkmate';
    case 'matingAttack':
      return mateIn ? `forces mate in ${mateIn}` : 'starts a forced mating attack';
    case 'promotion':
      return 'forces a pawn through to promotion';
    case 'sacrifice':
      return 'gives up material for something bigger';
    default:
      return 'improves the position';
  }
}

export const CONCEPTS: Record<Theme, string> = {
  fork: 'One piece attacks two targets at once, and only one of them can be saved. Look for squares that touch two loose pieces.',
  doubleAttack: 'Two threats with one move. Checks and undefended pieces are the usual ingredients.',
  pin: 'A pinned piece cannot move without exposing something more valuable. Attack it again while it is stuck.',
  skewer: 'The valuable piece is in front and has to move, which gives up whatever stands behind it.',
  discoveredAttack: 'Moving one piece opens the line of another. The piece that moves gets a free turn.',
  doubleCheck: 'Two checks at once cannot be blocked or captured, so the king must move.',
  removeDefender: 'Before attacking a protected piece, ask what protects it and whether that guard can be captured.',
  deflection: 'Force a defender to leave its post, then take what it was guarding.',
  overload: 'A piece with two jobs can only do one. Make it choose.',
  attraction: 'Give something up to drag a king or major piece onto a bad square.',
  zwischenzug: 'Recapturing can wait. If a bigger threat is available first, play it.',
  hangingPiece: 'Before every move, check which pieces are undefended, on both sides.',
  trappedPiece: 'A piece without safe squares is as good as lost. Count its exits before going after it.',
  backRank: 'A king boxed in by its own pawns is vulnerable on the back rank. One pawn move gives it air.',
  mate: 'Always check whether a forcing move ends the game on the spot.',
  matingAttack: 'With the king exposed, look at every check first, then captures, then threats.',
  promotion: 'An advanced passed pawn ties down pieces and can decide the game by itself.',
  sacrifice: 'Material only matters if there is time to use it. Calculate the forcing line to the end.',
  defense: 'When under pressure, look for the move that meets the biggest threat first.',
  endgame: 'In the endgame, king activity and passed pawns outweigh small material differences.',
  combination: 'Several ideas are linked together. Find the forcing move that starts the chain.',
};

export interface Explanation {
  /** One or two sentences: what matters about this move. */
  short: string;
  did: string;
  problem?: string;
  exploit?: string;
  best?: string;
  bestWhy?: string;
  concept?: { label: string; text: string };
  advanced: string[];
}

export interface PurposeContext {
  fen: string;
  uci: string;
  pv: string[];
  motifs: Motif[];
  mateIn?: number | null;
  previousTo?: number;
}

/** Why a move is good, as verb phrases ("wins a pawn", "protects your bishop on c4"), strongest first. */
export function purposes(ctx: PurposeContext, my: string, their: string): string[] {
  const b0 = parseFen(ctx.fen);
  const m = parseUci(ctx.uci);
  const me = b0.turn;
  const them = other(me);
  const b1 = play(b0, m);
  const p = b0.sq[m.from]!;
  const out: string[] = [];
  const sans = lineToSan(ctx.fen, ctx.pv, 8);
  const gain = lineGain(walk(ctx.fen, ctx.pv), me);

  const recapture = ctx.previousTo === m.to;
  // Taking back is not "winning an undefended piece".
  const direct = ctx.motifs.filter((x) => x.ply === 0 && x.theme !== 'sacrifice' && !(recapture && x.theme === 'hangingPiece'));
  const sac = ctx.motifs.find((x) => x.theme === 'sacrifice');
  for (const x of direct.slice(0, 1)) out.push(motifPhrase(x, their, ctx.mateIn));
  const idea = direct.find((x) => !['mate', 'matingAttack', 'pin'].includes(x.theme));
  if (sac && direct.length) out.unshift(`offers the ${NAME[p.t]}`);
  if (!idea) {
    const later = ctx.motifs.find((x) => x.ply > 0 && sans[x.ply] && x.theme !== 'sacrifice');
    if (later) out.push(`prepares ${sans[later.ply]}, which ${motifPhrase(later, their, null)}`);
  }
  if (ctx.mateIn && direct.length) return out.slice(0, 2);

  const won = capturedBy(b0, m);
  if (won && !direct.some((x) => x.theme === 'hangingPiece')) {
    if (recapture) out.unshift(`recaptures on ${sqName(m.to)}`);
    else if (gain >= 1) out.push(`wins ${materialWords(gain)}`);
    else out.push(`trades on ${sqName(m.to)}`);
  } else if (gain >= 1 && out.length && !recapture && !direct.some((x) => x.theme === 'hangingPiece')) out.push(`wins ${materialWords(gain)}`);

  const h0 = hanging(b0, me);
  const h1 = hanging(b1, me);
  const wasHit = h0.find((x) => x.sq === m.from);
  if (wasHit && !h1.some((x) => x.sq === m.to)) out.push(`moves ${my} attacked ${NAME[p.t]} to safety`);
  const saved = h0.find((x) => x.sq !== m.from && b1.sq[x.sq] && !h1.some((y) => y.sq === x.sq));
  if (saved && !inCheck(b1, them)) out.push(`protects ${my} ${piece(b0.sq[saved.sq]!.t, saved.sq)}`);
  if (inCheck(b0, me) && !won) out.push('gets out of check');

  const t0 = new Set(hanging(b0, them).map((x) => x.sq));
  // Only credit the move with a threat it created: some attacker must be new, not merely unpinned or out of check.
  const threat = hanging(b1, them).find((x) => !t0.has(x.sq) && attackers(b1, x.sq, me).some((a) => a === m.to || !attackers(b0, x.sq, me).includes(a)));
  if (threat && !direct.length) out.push(`threatens ${their} ${piece(b1.sq[threat.sq]!.t, threat.sq)}`);
  const pinned = pinsBy(b0, me).find((r) => b1.sq[r.front] && attackers(b1, r.front, me).length > attackers(b0, r.front, me).length);
  if (pinned) out.push(`adds pressure to the pinned ${piece(b0.sq[pinned.front]!.t, pinned.front)}`);
  if (inCheck(b1, them) && !direct.length) out.push('gives check and limits the replies');

  if (out.length < 2) {
    const fenAfter = fenOf(ctx.fen, ctx.uci);
    if (fenAfter) out.push(...describeChanges(ctx.fen, fenAfter, me, my, their).filter((c) => c.good).map((c) => c.text));
  }
  return [...new Set(out)].slice(0, 2);
}

function fenOf(fen: string, uci: string): string | null {
  // describeChanges only needs placement and side to move, so rebuild those from the mailbox board.
  const b = play(parseFen(fen), parseUci(uci));
  const rows: string[] = [];
  for (let r = 7; r >= 0; r--) {
    let row = '';
    let gap = 0;
    for (let f = 0; f < 8; f++) {
      const p = b.sq[r * 8 + f];
      if (!p) { gap++; continue; }
      if (gap) row += gap;
      gap = 0;
      row += p.c === 'w' ? p.t.toUpperCase() : p.t;
    }
    rows.push(row + (gap || ''));
  }
  return `${rows.join('/')} ${b.turn} - - 0 1`;
}

export interface ExplainInput {
  fenBefore: string;
  fenAfter: string;
  uci: string;
  san: string;
  viewer: Color | null;
  cls: string;
  loss: number;
  winAfter: number;
  scoreBeforeText: string;
  scoreAfterText: string;
  bestUci: string | null;
  bestPv: string[];
  bestMotifs: Motif[];
  bestMateIn: number | null; // mover mates
  replyPv: string[];
  replyMotifs: Motif[];
  replyMateIn: number | null; // opponent mates
  playedMotifs: Motif[];
  playedPv: string[];
  previousTo?: number;
  alternatives: { san: string; scoreText: string; line: string }[];
  isBook: boolean;
}

const BAD = new Set(['inaccuracy', 'mistake', 'blunder', 'missedWin', 'missedTactic']);

function whatHappened(b0: Board, m: Mv, san: string, me: Voice): string {
  const p = b0.sq[m.from]!;
  if (san.startsWith('O-O')) return `${me.Subj} castled ${san.startsWith('O-O-O') ? 'queenside' : 'kingside'}.`;
  const won = capturedBy(b0, m);
  const promo = m.promo ? ` and promoted to a ${NAME[m.promo]}` : '';
  if (won) return `${me.Subj} captured the ${piece(won.t, m.to)} with the ${NAME[p.t]}${promo}.`;
  return `${me.Subj} moved the ${NAME[p.t]} from ${sqName(m.from)} to ${sqName(m.to)}${promo}.`;
}

interface Problem { text: string; exploit?: string; theme?: Theme; label?: string; conceptText?: string }

function findProblem(x: ExplainInput, me: Voice, opp: Voice): Problem | null {
  const b0 = parseFen(x.fenBefore);
  const m = parseUci(x.uci);
  const b1 = play(b0, m);
  const mover = b0.turn;
  const them = other(mover);
  const mine = b0.sq[m.from]!;
  const sans = lineToSan(x.fenAfter, x.replyPv, 8);
  const reply = x.replyPv[0] ? parseUci(x.replyPv[0]) : null;
  if (!reply || !sans.length) return null;
  const lineText = numberedLine(x.fenAfter, sans.slice(0, 5));
  const line = walk(x.fenAfter, x.replyPv);
  const captured = capturedBy(b0, m);
  const net = lineGain(line, them) - (captured ? VALUE[captured.t] : 0);
  const taken = capturedBy(b1, reply);
  const direct = taken ? exchangeValue(b1, reply) : 0;
  const winsIt = taken && direct >= VALUE[taken.t] - 0.5 ? 'it' : materialWords(direct);

  if (x.replyMateIn != null) {
    const back = x.replyMotifs.find((k) => k.theme === 'backRank');
    const how = x.replyMateIn === 1 ? `This allows ${sans[0]}, which is checkmate.` : `This lets ${mid(opp)} force mate in ${x.replyMateIn}, starting with ${sans[0]}.`;
    return { text: back ? `${how} ${cap(me.poss)} king has no escape from the back rank.` : how, exploit: lineText, theme: back ? 'backRank' : 'matingAttack' };
  }

  const victim = capturedBy(b1, reply);
  const tactic = x.replyMotifs.find((k) => k.ply === 0 && !['hangingPiece', 'sacrifice', 'pin', 'doubleAttack'].includes(k.theme));

  if (victim && victim.t !== 'p' && net >= 1 && exchangeValue(b1, reply) >= 1) {
    const v = NAME[victim.t];
    const where = sqName(reply.to);
    if (reply.to === m.to) {
      const guarded = attackers(b1, m.to, mover).length > 0;
      const by = b1.sq[reply.from]!;
      const why = !guarded ? `Nothing protects the ${v} on ${where}` : VALUE[by.t] < VALUE[victim.t] ? `A ${NAME[by.t]} attacks the ${v} on ${where}` : `The ${v} on ${where} is attacked more often than it is defended`;
      return { text: `${why}, so ${sans[0]} wins ${winsIt}.`, exploit: lineText, theme: 'hangingPiece' };
    }
    const guardedBefore = attackers(b0, reply.to, mover).includes(m.from);
    const guardedNow = attackers(b1, reply.to, mover).includes(m.to);
    if (guardedBefore && !guardedNow) {
      return { text: `The ${NAME[mine.t]} was protecting ${me.poss} ${v} on ${where}. Once it left, ${sans[0]} wins ${winsIt}.`, exploit: lineText, theme: 'removeDefender', label: 'Abandoned defender', conceptText: 'Before moving a piece, check what it is currently protecting.' };
    }
    if (hanging(b0, mover).some((h) => h.sq === reply.to)) {
      return { text: `${cap(me.poss)} ${v} on ${where} was already under attack, and this move did not deal with it. ${sans[0]} wins ${winsIt}.`, exploit: lineText, theme: 'hangingPiece', label: 'Ignored threat', conceptText: 'After every opponent move, ask what it threatens before choosing your own plan.' };
    }
    if (!attackers(b0, reply.to, them).includes(reply.from) && attackers(b1, reply.to, them).includes(reply.from)) {
      return { text: `Moving the ${NAME[mine.t]} opened a line to ${me.poss} ${v} on ${where}, and ${sans[0]} wins ${winsIt}.`, exploit: lineText, theme: 'hangingPiece', label: 'Opened line' };
    }
    if (!tactic) return { text: `${cap(me.poss)} ${v} on ${where} can now be taken: ${sans[0]} wins ${winsIt}.`, exploit: lineText, theme: 'hangingPiece' };
  }

  if (tactic && net >= 1) {
    return { text: `This allows ${sans[0]}, which ${motifPhrase(tactic, me.poss)}. It wins ${materialWords(net)}.`, exploit: lineText, theme: tactic.theme };
  }
  if (x.replyMotifs.some((k) => k.theme === 'sacrifice') && x.loss >= 8) {
    return { text: `This invites ${sans[0]}, a sacrifice that works because of the forcing play that follows.`, exploit: lineText, theme: 'sacrifice' };
  }
  const later = x.replyMotifs.find((k) => k.ply > 0 && sans[k.ply] && k.theme !== 'sacrifice');
  if (later && net >= 1.5) {
    return { text: `After ${sans[0]}, ${mid(opp)} threatens ${sans[later.ply]}, which ${motifPhrase(later, me.poss)}.`, exploit: lineText, theme: later.theme };
  }
  if (net >= 1) return { text: `${opp.Subj} can win ${materialWords(net)} by force, beginning with ${sans[0]}.`, exploit: lineText, theme: net >= 3 ? 'combination' : undefined };
  return null;
}

const TOPIC: Record<string, [string, string]> = {
  king: ['King safety', 'Pawns in front of a castled king rarely grow back. Move them only with a concrete reason.'],
  pawns: ['Pawn structure', 'Pawn weaknesses are permanent, so weigh them against what you get in return.'],
  center: ['Central control', 'Pieces reach both wings through the centre. Giving it up hands over the initiative.'],
  activity: ['Piece activity', 'When nothing is forcing, improve your least active piece.'],
  development: ['Development', 'In the opening, bring out a new piece on every move you can.'],
  files: ['Open files', 'Rooks belong on open files, where they can enter the opposing position.'],
  outpost: ['Outposts', 'A knight on a square no pawn can attack is often worth more than a rook on a closed file.'],
  passed: ['Passed pawns', 'A passed pawn has to be stopped. Create them for yourself and blockade the others.'],
};

export function explainMove(x: ExplainInput): Explanation {
  const b0 = parseFen(x.fenBefore);
  const m = parseUci(x.uci);
  const mover = b0.turn;
  const { me, opp } = voices(mover, x.viewer);
  const did = whatHappened(b0, m, x.san, me);
  const advanced: string[] = [];
  const bestSans = lineToSan(x.fenBefore, x.bestPv, 8);
  const bestSan = bestSans[0];
  const bad = BAD.has(x.cls);

  if (!bad) {
    const why = purposes({ fen: x.fenBefore, uci: x.uci, pv: x.playedPv, motifs: x.playedMotifs, mateIn: x.playedMotifs.length && x.bestMateIn && x.uci === x.bestUci ? x.bestMateIn : null, previousTo: x.previousTo }, me.poss, opp.poss);
    const lead: Record<string, string> = {
      brilliant: 'A sound sacrifice.', great: x.winAfter >= 60 ? 'The only move that keeps the advantage.' : 'The only move that holds the position.', best: '', excellent: '', good: '',
    };
    const reason = why.length ? `${x.san} ${why.join(' and ')}.` : x.isBook ? `${x.san} is an established opening move.` : `${x.san} keeps the balance of the position.`;
    if (x.uci !== x.bestUci && bestSan) {
      const alt = purposes({ fen: x.fenBefore, uci: x.bestUci!, pv: x.bestPv, motifs: x.bestMotifs, mateIn: x.bestMateIn }, me.poss, opp.poss);
      advanced.push(`${bestSan} was marginally stronger${alt.length ? `: it ${alt.join(' and ')}` : ''}.`);
    }
    const line = lineToSan(x.fenBefore, x.playedPv, 6);
    if (line.length > 1) advanced.push(`Expected continuation: ${numberedLine(x.fenBefore, line)}`);
    if (x.cls === 'great' && x.alternatives[1]) advanced.push(`The next best option, ${x.alternatives[1].san}, evaluates to only ${x.alternatives[1].scoreText}.`);
    const motif = x.playedMotifs[0];
    return {
      short: [lead[x.cls], reason].filter(Boolean).join(' '), did, bestWhy: reason,
      concept: motif ? { label: themeLabel(motif.theme), text: CONCEPTS[motif.theme] } : undefined, advanced,
    };
  }

  const bestWhy = x.bestUci ? purposes({ fen: x.fenBefore, uci: x.bestUci, pv: x.bestPv, motifs: x.bestMotifs, mateIn: x.bestMateIn, previousTo: x.previousTo }, me.poss, opp.poss) : [];
  const bestText = bestSan ? `${bestSan}${bestWhy.length ? ` ${bestWhy.join(' and ')}` : ''}` : '';
  const missed = x.cls === 'missedWin' || x.cls === 'missedTactic';
  let problem = findProblem(x, me, opp);
  let concept: Explanation['concept'];
  const missMotif = x.bestMotifs.find((k) => k.theme !== 'sacrifice' && k.theme !== 'pin') ?? x.bestMotifs[0];

  let short: string;
  if (missed && bestSan) {
    const verb = x.viewer === mover ? 'You had' : `${me.Subj} had`;
    short = `${verb} ${bestSan} here${bestWhy.length ? `, which ${bestWhy.join(' and ')}` : ''}.`;
    if (missMotif) concept = { label: themeLabel(missMotif.theme), text: CONCEPTS[missMotif.theme] };
    problem ??= { text: `The chance disappears after ${x.san}: the evaluation goes from ${x.scoreBeforeText} to ${x.scoreAfterText}.` };
  } else {
    if (!problem && missMotif && bestSan && bestWhy.length) {
      problem = { text: `It passes up ${bestSan}, which ${bestWhy.join(' and ')}.`, theme: missMotif.theme };
    }
    if (!problem) {
      const changes = describeChanges(x.fenBefore, x.fenAfter, mover, me.poss, opp.poss).filter((c) => !c.good);
      if (changes.length) {
        problem = { text: `It ${changes.slice(0, 2).map((c) => c.text).join(' and ')}.`, label: TOPIC[changes[0].topic][0], conceptText: TOPIC[changes[0].topic][1] };
      } else {
        const reply = lineToSan(x.fenAfter, x.replyPv, 1)[0];
        problem = { text: `Nothing is lost at once, but the evaluation slips from ${x.scoreBeforeText} to ${x.scoreAfterText}${reply ? ` once ${mid(opp)} answers with ${reply}` : ''}.` };
      }
    }
    short = problem.text;
    if (problem.theme || problem.label) {
      concept = { label: problem.label ?? themeLabel(problem.theme!), text: problem.conceptText ?? CONCEPTS[problem.theme!] };
    } else if (missMotif) concept = { label: themeLabel(missMotif.theme), text: CONCEPTS[missMotif.theme] };
  }

  const cost = x.loss >= 1 ? `The move lowered ${me.poss} winning chances by ${Math.round(x.loss)} percentage points (${x.scoreBeforeText} to ${x.scoreAfterText}).` : '';
  if (cost) advanced.push(cost);
  if (bestSans.length > 1) advanced.push(`Best line: ${numberedLine(x.fenBefore, bestSans)}`);
  if (problem.exploit) advanced.push(`Punishment: ${problem.exploit}`);
  for (const a of x.alternatives.slice(1, 3)) advanced.push(`Also playable: ${a.line} (${a.scoreText})`);
  if (x.bestUci && bestSan) {
    const fa = fenOf(x.fenBefore, x.bestUci)!;
    const plus = describeChanges(x.fenBefore, fa, mover, me.poss, opp.poss).filter((c) => c.good).map((c) => c.text).filter((t) => !bestWhy.includes(t));
    if (plus.length) advanced.push(`${bestSan} also ${plus.slice(0, 2).join(' and ')}.`);
  }
  return {
    short, did, problem: problem.text, exploit: problem.exploit,
    best: bestSan, bestWhy: bestText ? `${bestText}.` : undefined, concept, advanced,
  };
}

const themeLabel = (t: Theme) =>
  ({ fork: 'Fork', pin: 'Pin', skewer: 'Skewer', discoveredAttack: 'Discovered attack', doubleCheck: 'Double check', doubleAttack: 'Double attack', deflection: 'Deflection', attraction: 'Attraction', removeDefender: 'Removing the defender', overload: 'Overloaded defender', zwischenzug: 'Zwischenzug', sacrifice: 'Sacrifice', hangingPiece: 'Loose pieces', trappedPiece: 'Trapped piece', backRank: 'Back-rank weakness', mate: 'Checkmate', matingAttack: 'Mating attack', promotion: 'Promotion', defense: 'Defence', endgame: 'Endgame', combination: 'Combination' } as Record<Theme, string>)[t];

/** Used by the threat overlay: "The knight on c6 can be won" style notes. */
export function looseNote(b: Board, sq: number): string {
  const p = b.sq[sq]!;
  const foe = other(p.c);
  const g = captureGain(b, sq, foe);
  const by = legalAttackers(b, sq, foe);
  const side = p.c === 'w' ? "White's" : "Black's";
  return `${side} ${piece(p.t, sq)} is loose (${by.length} attacker${by.length === 1 ? '' : 's'}, costs ${materialWords(g)})`;
}
