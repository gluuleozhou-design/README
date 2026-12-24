import type { Color } from '@tactic/shared/types';

export type Style = 'attacking' | 'solid' | 'positional';
export type Experience = 'new' | 'club' | 'advanced';
export interface Suggestion { name: string; color: Color; san: string; styles: Style[]; levels: Experience[]; why: string; against?: string }
/**
 * Editorial suggestions. They say what an opening is like, never how it scores:
 * results always come from the game database.
 */
export const SUGGESTIONS: Suggestion[] = [
  { name: 'Italian Game', color: 'w', san: 'e4 e5 Nf3 Nc6 Bc4', styles: ['attacking', 'solid'], levels: ['new', 'club', 'advanced'], why: 'Natural development and early pressure on f7. The plans are easy to understand.' },
  { name: 'Scotch Game', color: 'w', san: 'e4 e5 Nf3 Nc6 d4', styles: ['attacking'], levels: ['new', 'club'], why: 'Opens the centre at once, so active pieces matter more than memorised moves.' },
  { name: 'Vienna Game', color: 'w', san: 'e4 e5 Nc3', styles: ['attacking'], levels: ['new', 'club'], why: 'Prepares an early f4. Many opponents know little about it.' },
  { name: 'Ruy Lopez', color: 'w', san: 'e4 e5 Nf3 Nc6 Bb5', styles: ['positional', 'solid'], levels: ['club', 'advanced'], why: 'Long-term pressure on the centre. Rewards patience and planning.' },
  { name: 'London System', color: 'w', san: 'd4 d5 Bf4', styles: ['solid'], levels: ['new', 'club'], why: 'The same setup works against almost everything, so there is little to memorise.' },
  { name: "Queen's Gambit", color: 'w', san: 'd4 d5 c4', styles: ['positional'], levels: ['new', 'club', 'advanced'], why: 'Challenges the centre with a side pawn. A good way to learn pawn structures.' },
  { name: 'Catalan Opening', color: 'w', san: 'd4 Nf6 c4 e6 g3', styles: ['positional'], levels: ['advanced'], why: 'The long-diagonal bishop gives slow but lasting pressure.' },
  { name: 'English Opening', color: 'w', san: 'c4', styles: ['positional'], levels: ['club', 'advanced'], why: 'Flexible. Controls the centre from the side and avoids heavy theory.' },
  { name: 'Caro-Kann Defense', color: 'b', san: 'e4 c6', styles: ['solid', 'positional'], levels: ['new', 'club', 'advanced'], why: 'A sound structure without a bad bishop. Hard to attack quickly.', against: '1. e4' },
  { name: 'French Defense', color: 'b', san: 'e4 e6', styles: ['solid', 'positional'], levels: ['club', 'advanced'], why: 'A tough centre and clear counterplay with c5.', against: '1. e4' },
  { name: 'Sicilian Defense', color: 'b', san: 'e4 c5', styles: ['attacking'], levels: ['club', 'advanced'], why: 'Unbalanced from move one, with winning chances for both sides.', against: '1. e4' },
  { name: 'Open Game', color: 'b', san: 'e4 e5', styles: ['solid', 'attacking'], levels: ['new', 'club'], why: 'The classical reply. Teaches development and open play.', against: '1. e4' },
  { name: 'Scandinavian Defense', color: 'b', san: 'e4 d5', styles: ['attacking'], levels: ['new'], why: 'Forces the play at once, so you reach your own positions every game.', against: '1. e4' },
  { name: "Queen's Gambit Declined", color: 'b', san: 'd4 d5 c4 e6', styles: ['solid', 'positional'], levels: ['new', 'club', 'advanced'], why: 'Holds the centre and develops calmly.', against: '1. d4' },
  { name: 'Slav Defense', color: 'b', san: 'd4 d5 c4 c6', styles: ['solid'], levels: ['club', 'advanced'], why: 'Supports d5 without shutting in the light-squared bishop.', against: '1. d4' },
  { name: "King's Indian Defense", color: 'b', san: 'd4 Nf6 c4 g6', styles: ['attacking'], levels: ['club', 'advanced'], why: 'Lets White build a centre, then storms the king side.', against: '1. d4' },
  { name: 'Nimzo-Indian Defense', color: 'b', san: 'd4 Nf6 c4 e6 Nc3 Bb4', styles: ['positional'], levels: ['advanced'], why: 'Fights for control of e4 and gives White structural problems.', against: '1. d4' },
];
