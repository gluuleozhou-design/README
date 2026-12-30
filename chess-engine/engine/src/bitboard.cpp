#include "bitboard.h"

#include <mutex>
#include <vector>

namespace nova {

Bitboard KnightAttacks[64], KingAttacks[64], PawnAttacks[2][64];
Bitboard Between[64][64], Line[64][64];
Magic BishopMagics[64], RookMagics[64];

namespace {

Bitboard bishopTable[0x1480], rookTable[0x19000];

Bitboard slide(int s, Bitboard occ, const int (*dirs)[2]) {
  Bitboard a = 0;
  for (int d = 0; d < 4; d++) {
    int f = fileOf(s) + dirs[d][0], r = rankOf(s) + dirs[d][1];
    while (f >= 0 && f < 8 && r >= 0 && r < 8) {
      a |= bit(r * 8 + f);
      if (occ & bit(r * 8 + f)) break;
      f += dirs[d][0], r += dirs[d][1];
    }
  }
  return a;
}
const int kBishopDirs[4][2] = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
const int kRookDirs[4][2] = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

uint64_t rngState = 0x9E3779B97F4A7C15ULL;
uint64_t rng() {
  rngState ^= rngState >> 12, rngState ^= rngState << 25, rngState ^= rngState >> 27;
  return rngState * 2685821657736338717ULL;
}

void initMagics(Magic* magics, Bitboard* table, const int (*dirs)[2]) {
  std::vector<Bitboard> occs(4096), refs(4096);
  std::vector<int> epoch(4096, 0);
  int attempt = 0;
  for (int s = 0; s < 64; s++) {
    Bitboard edges = ((RANK_1 | rankBB(7)) & ~rankBB(rankOf(s))) |
                     ((FILE_A | FILE_H) & ~(FILE_A << fileOf(s)));
    Magic& m = magics[s];
    m.mask = slide(s, 0, dirs) & ~edges;
    int bits = popcount(m.mask);
    m.shift = 64 - bits;
    m.attacks = table;
    int n = 0;
    Bitboard occ = 0;
    do {
      occs[n] = occ, refs[n] = slide(s, occ, dirs), n++;
      occ = (occ - m.mask) & m.mask;
    } while (occ);
    for (int i = 0; i < n;) {
      do m.magic = rng() & rng() & rng();
      while (popcount((m.magic * m.mask) >> 56) < 6);
      attempt++;
      for (i = 0; i < n; i++) {
        unsigned idx = ((occs[i] & m.mask) * m.magic) >> m.shift;
        if (epoch[idx] < attempt) {
          epoch[idx] = attempt, m.attacks[idx] = refs[i];
        } else if (m.attacks[idx] != refs[i]) {
          break;
        }
      }
    }
    table += n;
  }
}

void initAll() {
  auto step = [](int s, int df, int dr) -> Bitboard {
    int f = fileOf(s) + df, r = rankOf(s) + dr;
    return (f >= 0 && f < 8 && r >= 0 && r < 8) ? bit(r * 8 + f) : 0;
  };
  for (int s = 0; s < 64; s++) {
    for (int a = -2; a <= 2; a++)
      for (int b = -2; b <= 2; b++) {
        if (a * a + b * b == 5) KnightAttacks[s] |= step(s, a, b);
        if ((a || b) && a * a <= 1 && b * b <= 1) KingAttacks[s] |= step(s, a, b);
      }
    PawnAttacks[WHITE][s] = step(s, -1, 1) | step(s, 1, 1);
    PawnAttacks[BLACK][s] = step(s, -1, -1) | step(s, 1, -1);
  }
  initMagics(BishopMagics, bishopTable, kBishopDirs);
  initMagics(RookMagics, rookTable, kRookDirs);
  for (int a = 0; a < 64; a++)
    for (int b = 0; b < 64; b++) {
      if (a == b) continue;
      if (rookAttacks(a, 0) & bit(b)) {
        Line[a][b] = (rookAttacks(a, 0) & rookAttacks(b, 0)) | bit(a) | bit(b);
        Between[a][b] = rookAttacks(a, bit(b)) & rookAttacks(b, bit(a));
      } else if (bishopAttacks(a, 0) & bit(b)) {
        Line[a][b] = (bishopAttacks(a, 0) & bishopAttacks(b, 0)) | bit(a) | bit(b);
        Between[a][b] = bishopAttacks(a, bit(b)) & bishopAttacks(b, bit(a));
      }
    }
}

}  // namespace

void initBitboards() {
  static std::once_flag once;
  std::call_once(once, initAll);
}

}  // namespace nova
