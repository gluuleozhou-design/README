#include "position.h"

#include <cctype>
#include <cstring>
#include <sstream>

namespace nova {

const char* kStartFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

namespace {
struct Zobrist {
  uint64_t piece[2][6][64], castle[16], epFile[8], side;
  Zobrist() {
    uint64_t s = 0xA3EC647659359ACDULL;
    auto next = [&] {
      uint64_t z = (s += 0x9E3779B97F4A7C15ULL);
      z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
      z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
      return z ^ (z >> 31);
    };
    for (auto& c : piece) for (auto& p : c) for (auto& q : p) q = next();
    for (auto& c : castle) c = next();
    for (auto& e : epFile) e = next();
    side = next();
  }
};
const Zobrist Z;

// Rights kept after a piece moves from or to a square.
int castleMask(int s) {
  switch (s) {
    case 0: return ~WQ;
    case 4: return ~(WK | WQ);
    case 7: return ~WK;
    case 56: return ~BQ;
    case 60: return ~(BK | BQ);
    case 63: return ~BK;
  }
  return ~0;
}
}  // namespace

std::string Move::uci() const {
  if (!v) return "0000";
  std::string s;
  s += char('a' + fileOf(from())), s += char('1' + rankOf(from()));
  s += char('a' + fileOf(to())), s += char('1' + rankOf(to()));
  if (promo()) s += "pnbrqk"[promo()];
  return s;
}

void Position::put(int c, int pt, int s) {
  type[pt] |= bit(s), color[c] |= bit(s), key ^= Z.piece[c][pt][s];
}
void Position::remove(int c, int pt, int s) {
  type[pt] &= ~bit(s), color[c] &= ~bit(s), key ^= Z.piece[c][pt][s];
}

int Position::pieceOn(int s) const {
  for (int pt = 0; pt < 6; pt++) if (type[pt] & bit(s)) return pt;
  return NO_PIECE;
}

Bitboard Position::attackersTo(int s, Bitboard o) const {
  return (PawnAttacks[BLACK][s] & pieces(WHITE, PAWN)) | (PawnAttacks[WHITE][s] & pieces(BLACK, PAWN)) |
         (KnightAttacks[s] & type[KNIGHT]) | (KingAttacks[s] & type[KING]) |
         (bishopAttacks(s, o) & (type[BISHOP] | type[QUEEN])) |
         (rookAttacks(s, o) & (type[ROOK] | type[QUEEN]));
}
bool Position::attacked(int s, int by, Bitboard o) const { return attackersTo(s, o) & color[by] & o; }

uint64_t Position::computeKey() const {
  uint64_t k = 0;
  for (int c = 0; c < 2; c++)
    for (int pt = 0; pt < 6; pt++)
      for (Bitboard b = pieces(c, pt); b;) k ^= Z.piece[c][pt][popLsb(b)];
  k ^= Z.castle[castling];
  if (ep >= 0) k ^= Z.epFile[fileOf(ep)];
  if (stm == BLACK) k ^= Z.side;
  return k;
}

void Position::normalizeEp() {
  if (ep < 0) return;
  int us = stm, them = us ^ 1, cap = us == WHITE ? ep - 8 : ep + 8;
  for (Bitboard b = PawnAttacks[them][ep] & pieces(us, PAWN); b;) {
    int from = popLsb(b);
    Bitboard o = (occ() ^ bit(from) ^ bit(cap)) | bit(ep);
    if (!attacked(king(us), them, o)) return;
  }
  ep = -1;
}

bool Position::setFen(const std::string& fen) {
  *this = Position();
  std::istringstream ss(fen);
  std::string board, side, castle = "-", epStr = "-";
  int r50 = 0;
  if (!(ss >> board >> side)) return false;
  ss >> castle >> epStr >> r50;
  int f = 0, r = 7;
  for (char ch : board) {
    if (ch == '/') { f = 0, r--; continue; }
    if (isdigit((unsigned char)ch)) { f += ch - '0'; continue; }
    static const char kNames[] = "pnbrqk";
    const char* p = strchr(kNames, tolower(ch));
    if (!p || !*p || f > 7 || r < 0) return false;
    put(isupper((unsigned char)ch) ? WHITE : BLACK, int(p - kNames), r * 8 + f);
    f++;
  }
  if (popcount(pieces(WHITE, KING)) != 1 || popcount(pieces(BLACK, KING)) != 1) return false;
  if (type[PAWN] & (rankBB(0) | rankBB(7))) return false;
  stm = side == "b" ? BLACK : WHITE;
  if (attacked(king(stm ^ 1), stm, occ())) return false;
  auto right = [&](char c, int flag, int col, int ks, int rs) {
    if (castle.find(c) != std::string::npos && (pieces(col, KING) & bit(ks)) && (pieces(col, ROOK) & bit(rs))) castling |= flag;
  };
  right('K', WK, WHITE, 4, 7), right('Q', WQ, WHITE, 4, 0);
  right('k', BK, BLACK, 60, 63), right('q', BQ, BLACK, 60, 56);
  if (epStr.size() == 2 && epStr[0] >= 'a' && epStr[0] <= 'h' && epStr[1] == (stm == WHITE ? '6' : '3')) {
    ep = int8_t((epStr[1] - '1') * 8 + epStr[0] - 'a');
    int cap = stm == WHITE ? ep - 8 : ep + 8;
    if (!(pieces(stm ^ 1, PAWN) & bit(cap)) || (occ() & bit(ep))) ep = -1;
  }
  normalizeEp();
  rule50 = uint8_t(r50 < 0 ? 0 : r50 > 100 ? 100 : r50);
  key = computeKey();
  return true;
}

std::string Position::fen() const {
  std::string s;
  for (int r = 7; r >= 0; r--) {
    int empty = 0;
    for (int f = 0; f < 8; f++) {
      int sq = r * 8 + f, pt = pieceOn(sq);
      if (pt == NO_PIECE) { empty++; continue; }
      if (empty) s += char('0' + empty), empty = 0;
      s += (color[WHITE] & bit(sq)) ? "PNBRQK"[pt] : "pnbrqk"[pt];
    }
    if (empty) s += char('0' + empty);
    if (r) s += '/';
  }
  s += stm == WHITE ? " w " : " b ";
  if (!castling) s += '-';
  for (int i = 0; i < 4; i++) if (castling & (1 << i)) s += "KQkq"[i];
  s += ' ';
  if (ep >= 0) s += char('a' + fileOf(ep)), s += char('1' + rankOf(ep));
  else s += '-';
  return s + " " + std::to_string(rule50) + " 1";
}

void Position::generate(MoveList& out) const {
  const int us = stm, them = us ^ 1, ksq = king(us);
  const Bitboard own = color[us], opp = color[them], all = own | opp;

  // The king is lifted off so sliders see through it; a captured piece cannot defend itself.
  for (Bitboard b = KingAttacks[ksq] & ~own; b;) {
    int to = popLsb(b);
    if (!(attackersTo(to, all ^ bit(ksq)) & opp & ~bit(to))) out.add(Move(ksq, to));
  }

  const Bitboard checkers = attackersTo(ksq, all) & opp;
  if (popcount(checkers) > 1) return;
  const Bitboard target = checkers ? (Between[ksq][lsb(checkers)] | checkers) : ~0ULL;

  Bitboard pinned = 0;
  Bitboard snipers = ((bishopAttacks(ksq, 0) & (type[BISHOP] | type[QUEEN])) |
                      (rookAttacks(ksq, 0) & (type[ROOK] | type[QUEEN]))) & opp;
  while (snipers) {
    Bitboard blockers = Between[ksq][popLsb(snipers)] & all;
    if (popcount(blockers) == 1) pinned |= blockers & own;
  }

  auto emit = [&](int from, Bitboard tos) {
    if (pinned & bit(from)) tos &= Line[ksq][from];
    while (tos) out.add(Move(from, popLsb(tos)));
  };
  const Bitboard dest = ~own & target;
  for (Bitboard b = pieces(us, KNIGHT) & ~pinned; b;) { int s = popLsb(b); emit(s, KnightAttacks[s] & dest); }
  for (Bitboard b = own & (type[BISHOP] | type[QUEEN]); b;) { int s = popLsb(b); emit(s, bishopAttacks(s, all) & dest); }
  for (Bitboard b = own & (type[ROOK] | type[QUEEN]); b;) { int s = popLsb(b); emit(s, rookAttacks(s, all) & dest); }

  const int up = us == WHITE ? 8 : -8, startRank = us == WHITE ? 1 : 6, lastRank = us == WHITE ? 7 : 0;
  for (Bitboard b = pieces(us, PAWN); b;) {
    int s = popLsb(b);
    Bitboard tos = PawnAttacks[us][s] & opp;
    if (!(all & bit(s + up))) {
      tos |= bit(s + up);
      if (rankOf(s) == startRank && !(all & bit(s + 2 * up))) tos |= bit(s + 2 * up);
    }
    tos &= target;
    if (pinned & bit(s)) tos &= Line[ksq][s];
    while (tos) {
      int to = popLsb(tos);
      if (rankOf(to) == lastRank) {
        for (int p : {QUEEN, ROOK, BISHOP, KNIGHT}) out.add(Move(s, to, p));
      } else {
        out.add(Move(s, to));
      }
    }
    if (ep >= 0 && (PawnAttacks[us][s] & bit(ep))) {
      Bitboard o = (all ^ bit(s) ^ bit(ep - up)) | bit(ep);
      if (!(attackersTo(ksq, o) & opp & o)) out.add(Move(s, ep));
    }
  }

  if (!checkers) {
    int base = us == WHITE ? 0 : 56, kf = us == WHITE ? WK : BK, qf = us == WHITE ? WQ : BQ;
    if ((castling & kf) && !(all & (bit(base + 5) | bit(base + 6))) && !attacked(base + 5, them, all | bit(base + 5)) &&
        !attacked(base + 6, them, all | bit(base + 6)))
      out.add(Move(base + 4, base + 6));
    if ((castling & qf) && !(all & (bit(base + 1) | bit(base + 2) | bit(base + 3))) &&
        !attacked(base + 3, them, all | bit(base + 3)) && !attacked(base + 2, them, all | bit(base + 2)))
      out.add(Move(base + 4, base + 2));
  }
}

void Position::make(Move m) {
  const int us = stm, them = us ^ 1, from = m.from(), to = m.to(), pt = pieceOn(from), cap = pieceOn(to);
  if (ep >= 0) key ^= Z.epFile[fileOf(ep)];
  const int oldEp = ep;
  ep = -1;
  rule50 = (pt == PAWN || cap != NO_PIECE) ? 0 : uint8_t(rule50 < 255 ? rule50 + 1 : 255);
  if (cap != NO_PIECE) remove(them, cap, to);
  remove(us, pt, from);
  put(us, m.promo() ? m.promo() : pt, to);
  if (pt == PAWN) {
    if (to == oldEp) remove(them, PAWN, us == WHITE ? to - 8 : to + 8);
    else if ((from ^ to) == 16) ep = int8_t((from + to) / 2);
  } else if (pt == KING && (to - from == 2 || from - to == 2)) {
    int rf = to > from ? from + 3 : from - 4, rt = (from + to) / 2;
    remove(us, ROOK, rf), put(us, ROOK, rt);
  }
  key ^= Z.castle[castling];
  castling &= castleMask(from) & castleMask(to);
  key ^= Z.castle[castling];
  stm = uint8_t(them), key ^= Z.side;
  normalizeEp();
  if (ep >= 0) key ^= Z.epFile[fileOf(ep)];
}

bool Position::insufficientMaterial() const {
  if (type[PAWN] | type[ROOK] | type[QUEEN]) return false;
  if (popcount(type[KNIGHT] | type[BISHOP]) <= 1) return true;
  const Bitboard dark = 0xAA55AA55AA55AA55ULL;
  return !type[KNIGHT] && (!(type[BISHOP] & dark) || !(type[BISHOP] & ~dark));
}

Move Position::parseUci(const std::string& s) const {
  MoveList l;
  generate(l);
  for (auto m : l) if (m.uci() == s) return m;
  // Accept king-takes-rook castling notation too.
  if (s == "e1h1" || s == "e1a1" || s == "e8h8" || s == "e8a8") {
    Move c(s[1] == '1' ? 4 : 60, (s[1] == '1' ? 0 : 56) + (s[2] == 'h' ? 6 : 2));
    if ((type[KING] & bit(c.from())) && l.contains(c)) return c;
  }
  return Move();
}

bool Game::reset(const std::string& fen) {
  initBitboards();
  Position p;
  if (!p.setFen(fen)) return false;
  hist.assign(1, p);
  return true;
}

int Game::repetitionsAt(int idx) const {
  const Position& p = hist[idx];
  int count = 0;
  for (int i = idx - 2, lim = idx - p.rule50; i >= 0 && i >= lim; i -= 2)
    if (hist[i].key == p.key) count++;
  return count;
}

Result Game::result(const MoveList& legal, bool twofold) const {
  if (legal.n == 0) return pos().inCheck() ? Result::LOSS : Result::DRAW;
  if (pos().rule50 >= 100 || pos().insufficientMaterial() || repetitions() >= (twofold ? 1 : 2)) return Result::DRAW;
  return Result::NONE;
}

uint64_t perft(const Position& p, int depth) {
  MoveList l;
  p.generate(l);
  if (depth <= 1) return depth == 1 ? l.n : 1;
  uint64_t n = 0;
  for (auto m : l) { Position q = p; q.make(m); n += perft(q, depth - 1); }
  return n;
}

}  // namespace nova
