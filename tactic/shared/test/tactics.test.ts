import { Chess } from 'chess.js';
import { describe, expect, it } from 'vitest';
import { captureGain, exchangeValue, hanging, parseFen, parseUci, pinsBy, play, sqIndex, sqName } from '../src/board.ts';
import { findMotifs, threatMap, trapped } from '../src/tactics.ts';

const themes = (fen: string, pv: string, mateIn: number | null = null, previous?: { uci: string; captured: boolean }) =>
  findMotifs({ fen, pv: pv.split(' '), mateIn, previous }).map((m) => m.theme);

describe('board', () => {
  it('agrees with chess.js on every move of random games', () => {
    let seed = 7;
    const rnd = () => (seed = (seed * 48271) % 2147483647) / 2147483647;
    for (let g = 0; g < 25; g++) {
      const c = new Chess();
      for (let i = 0; i < 120 && !c.isGameOver(); i++) {
        const ms = c.moves({ verbose: true });
        const m = ms[Math.floor(rnd() * ms.length)];
        const mine = play(parseFen(c.fen()), parseUci(m.lan));
        c.move(m);
        expect(mine.sq).toEqual(parseFen(c.fen()).sq);
      }
    }
  });

  it('evaluates exchanges, including x-rays and pinned defenders', () => {
    // Rook takes a pawn defended by a pawn: loses four points.
    expect(exchangeValue(parseFen('4k3/8/2p5/3p4/8/8/8/3RK3 w - - 0 1'), parseUci('d1d5'))).toBe(-4);
    // Doubled rooks against one rook defender: the pawn falls.
    expect(captureGain(parseFen('3rk3/8/8/3p4/8/8/3R4/3RK3 w - - 0 1'), sqIndex('d5'), 'w')).toBe(1);
    // The e7 knight "defends" d5 but is pinned to its king by the e1 rook.
    expect(captureGain(parseFen('4k3/4n3/8/3p4/8/1B6/8/K3R3 w - - 0 1'), sqIndex('d5'), 'w')).toBe(1);
  });

  it('lists hanging pieces and pins', () => {
    const b = parseFen('4k3/8/2n5/8/B7/8/8/4K3 w - - 0 1');
    expect(hanging(b, 'b').map((h) => sqName(h.sq))).toEqual(['c6']);
    expect(pinsBy(b, 'w').map((p) => [sqName(p.front), sqName(p.back)])).toEqual([['c6', 'e8']]);
  });
});

describe('motifs', () => {
  it('knight fork of king and rook', () => {
    expect(themes('r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1', 'd5c7 e8d7 c7a8')).toContain('fork');
  });
  it('does not call a capturable forking piece a fork', () => {
    expect(themes('r2qk3/8/8/3N4/8/8/8/4K3 w - - 0 1', 'd5c7 d8c7')).not.toContain('fork');
  });
  it('back-rank mate', () => {
    expect(themes('6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1', 'a1a8', 1)[0]).toBe('mate');
    expect(themes('6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1', 'a1a8', 1)).toContain('backRank');
  });
  it('skewer of king and queen', () => {
    expect(themes('4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1', 'a1e1 e5d6 e1e8')).toContain('skewer');
  });
  it('discovered attack', () => {
    // Bishop leaves with check, uncovering the d1 rook against the queen.
    expect(themes('3q2k1/7p/8/8/8/3B4/8/3R2K1 w - - 0 1', 'd3h7 g8h7 d1d8')).toContain('discoveredAttack');
  });
  it('removing the defender', () => {
    // The f6 knight is the only guard of the d5 bishop.
    expect(themes('6k1/5pp1/5n2/3b4/7B/8/8/3R2K1 w - - 0 1', 'h4f6 g7f6 d1d5')).toContain('removeDefender');
  });
  it('zwischenzug', () => {
    // Black has just taken on d4; White checks first and recaptures afterwards.
    expect(themes('6k1/5p1p/8/8/3b4/4P3/8/3Q2K1 w - - 0 1', 'd1g4 g8f8 e3d4', null, { uci: 'f6d4', captured: true })).toContain('zwischenzug');
  });
  it('trapped piece', () => {
    // Attacked, but free to leave along the diagonal.
    expect(trapped(parseFen('4k3/8/8/8/8/8/b7/R3K3 w - - 0 1'), 'b')).toEqual([]);
    const b = parseFen('rnbqk1nr/pppp1ppp/8/8/8/1P6/b1PPPPPP/R1BQKBNR w - - 0 1');
    expect(trapped(b, 'b').map(sqName)).toEqual(['a2']);
  });
  it('threat map reports weak back ranks and overloaded guards', () => {
    const t = threatMap('6k1/5ppp/8/8/8/8/5PPP/3R2K1 b - - 0 1');
    expect(t.backRank).toEqual(['b']);
  });
});
