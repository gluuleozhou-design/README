// Bitboard primitives and attack tables. Square 0 = a1, 7 = h1, 63 = h8.
#pragma once
#include <cstdint>

namespace nova {

using Bitboard = uint64_t;
enum Color : int { WHITE, BLACK };
enum PieceType : int { PAWN, KNIGHT, BISHOP, ROOK, QUEEN, KING, NO_PIECE };

constexpr Bitboard FILE_A = 0x0101010101010101ULL;
constexpr Bitboard FILE_H = FILE_A << 7;
constexpr Bitboard RANK_1 = 0xFFULL;
constexpr Bitboard rankBB(int r) { return RANK_1 << (8 * r); }
constexpr Bitboard bit(int s) { return 1ULL << s; }
inline int lsb(Bitboard b) { return __builtin_ctzll(b); }
inline int popcount(Bitboard b) { return __builtin_popcountll(b); }
inline int popLsb(Bitboard& b) { int s = lsb(b); b &= b - 1; return s; }
constexpr int fileOf(int s) { return s & 7; }
constexpr int rankOf(int s) { return s >> 3; }

extern Bitboard KnightAttacks[64], KingAttacks[64], PawnAttacks[2][64];
extern Bitboard Between[64][64];  // squares strictly between, 0 if not aligned
extern Bitboard Line[64][64];     // full line through both squares, 0 if not aligned

struct Magic {
  Bitboard mask, magic;
  Bitboard* attacks;
  int shift;
  Bitboard operator()(Bitboard occ) const { return attacks[((occ & mask) * magic) >> shift]; }
};
extern Magic BishopMagics[64], RookMagics[64];

inline Bitboard bishopAttacks(int s, Bitboard occ) { return BishopMagics[s](occ); }
inline Bitboard rookAttacks(int s, Bitboard occ) { return RookMagics[s](occ); }
inline Bitboard queenAttacks(int s, Bitboard occ) { return bishopAttacks(s, occ) | rookAttacks(s, occ); }

// Must be called once before anything else; safe to call repeatedly.
void initBitboards();

}  // namespace nova
