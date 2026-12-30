// Chess position: rules, legal move generation, repetition and draw detection.
#pragma once
#include <string>
#include <vector>

#include "bitboard.h"

namespace nova {

// from (6 bits) | to (6 bits) | promotion piece type (3 bits, 0 = none).
// Castling is encoded as the king's two-square move (e1g1).
struct Move {
  uint16_t v = 0;
  Move() = default;
  Move(int from, int to, int promo = 0) : v(uint16_t(from | (to << 6) | (promo << 12))) {}
  int from() const { return v & 63; }
  int to() const { return (v >> 6) & 63; }
  int promo() const { return v >> 12; }
  bool operator==(const Move& o) const { return v == o.v; }
  explicit operator bool() const { return v != 0; }
  std::string uci() const;
};

struct MoveList {
  Move m[256];
  int n = 0;
  void add(Move x) { m[n++] = x; }
  const Move* begin() const { return m; }
  const Move* end() const { return m + n; }
  bool contains(Move x) const {
    for (auto y : *this) if (y == x) return true;
    return false;
  }
};

enum Castling : int { WK = 1, WQ = 2, BK = 4, BQ = 8 };

struct Position {
  Bitboard type[6] = {};
  Bitboard color[2] = {};
  uint8_t stm = WHITE;
  uint8_t castling = 0;
  int8_t ep = -1;  // target square, set only when an en passant capture is legal
  uint8_t rule50 = 0;
  uint64_t key = 0;

  Bitboard occ() const { return color[0] | color[1]; }
  Bitboard pieces(int c, int pt) const { return color[c] & type[pt]; }
  int pieceOn(int s) const;
  int king(int c) const { return lsb(pieces(c, KING)); }
  Bitboard attackersTo(int s, Bitboard occ) const;
  bool attacked(int s, int by, Bitboard occ) const;
  bool inCheck() const { return attacked(king(stm), stm ^ 1, occ()); }

  bool setFen(const std::string& fen);
  std::string fen() const;
  void generate(MoveList& out) const;
  void make(Move m);
  bool insufficientMaterial() const;
  uint64_t computeKey() const;
  void normalizeEp();  // drops ep unless a legal capture exists
  Move parseUci(const std::string& s) const;

 private:
  void put(int c, int pt, int s);
  void remove(int c, int pt, int s);
};

extern const char* kStartFen;

enum class Result { NONE, DRAW, LOSS };  // from the side to move's point of view

// A position together with the game that led to it.
struct Game {
  std::vector<Position> hist;
  Game() { reset(kStartFen); }
  explicit Game(const std::string& fen) { reset(fen); }
  bool reset(const std::string& fen);
  const Position& pos() const { return hist.back(); }
  void push(Move m) { hist.push_back(hist.back()); hist.back().make(m); }
  void pop() { hist.pop_back(); }
  int repetitions() const { return repetitionsAt(int(hist.size()) - 1); }
  int repetitionsAt(int idx) const;  // earlier occurrences of position idx
  Result result(const MoveList& legal, bool twofold = false) const;
};

uint64_t perft(const Position& p, int depth);

}  // namespace nova
