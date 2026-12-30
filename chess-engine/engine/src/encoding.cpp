#include "encoding.h"

#include <algorithm>
#include <cstring>

namespace nova {

Frame frameOf(const Position& p, int us) {
  Frame f;
  for (int side = 0; side < 2; side++)
    for (int pt = 0; pt < 6; pt++) {
      Bitboard b = p.pieces(side ? us ^ 1 : us, pt);
      f.bb[side][pt] = us == WHITE ? b : __builtin_bswap64(b);
    }
  return f;
}

InputState inputOf(const Game& g) {
  InputState in;
  const Position& p = g.pos();
  const int us = p.stm, last = int(g.hist.size()) - 1;
  for (int i = 0; i < kHistory && last - i >= 0; i++) {
    in.frame[i] = frameOf(g.hist[last - i], us);
    if (g.repetitionsAt(last - i) > 0) in.reps |= uint8_t(1 << i);
    in.frames++;
  }
  in.castling = us == WHITE ? p.castling : uint8_t((p.castling >> 2) | ((p.castling & 3) << 2));
  in.ep = p.ep < 0 ? int8_t(-1) : int8_t(us == WHITE ? p.ep : p.ep ^ 56);
  in.rule50 = p.rule50;
  return in;
}

void encode(const InputState& in, float* out) {
  memset(out, 0, sizeof(float) * kPlanes * 64);
  auto set = [&](int plane, Bitboard b) {
    float* q = out + plane * 64;
    while (b) q[popLsb(b)] = 1.0f;
  };
  auto fill = [&](int plane, float v) { std::fill_n(out + plane * 64, 64, v); };

  // 0-35: pieces for the current position and the two before it.
  for (int i = 0; i < in.frames; i++)
    for (int side = 0; side < 2; side++)
      for (int pt = 0; pt < 6; pt++) set(i * 12 + side * 6 + pt, in.frame[i].bb[side][pt]);
  // 36-44: repetition, castling, en passant, fifty-move clock, constant.
  if (in.reps & 1) fill(36, 1.0f);
  if (in.reps & 2) fill(37, 1.0f);
  for (int i = 0; i < 4; i++) if (in.castling & (1 << i)) fill(38 + i, 1.0f);
  if (in.ep >= 0) out[42 * 64 + in.ep] = 1.0f;
  fill(43, in.rule50 / 100.0f);
  fill(44, 1.0f);
  // 45-56: squares attacked by each piece type; 57-58: pinned pieces; 59: checkers.
  // These follow from the rules alone and spare a small network long-range vision.
  const Frame& f = in.frame[0];
  Bitboard side[2] = {0, 0};
  for (int s = 0; s < 2; s++) for (Bitboard b : f.bb[s]) side[s] |= b;
  const Bitboard occ = side[0] | side[1];
  for (int s = 0; s < 2; s++) {
    for (int pt = 0; pt < 6; pt++) {
      Bitboard a = 0;
      for (Bitboard b = f.bb[s][pt]; b;) {
        int q = popLsb(b);
        switch (pt) {
          case PAWN: a |= PawnAttacks[s][q]; break;
          case KNIGHT: a |= KnightAttacks[q]; break;
          case BISHOP: a |= bishopAttacks(q, occ); break;
          case ROOK: a |= rookAttacks(q, occ); break;
          case QUEEN: a |= queenAttacks(q, occ); break;
          default: a |= KingAttacks[q];
        }
      }
      set(45 + s * 6 + pt, a);
    }
    if (!f.bb[s][KING]) continue;
    const int k = lsb(f.bb[s][KING]);
    const Frame& g = f;
    const auto& en = g.bb[s ^ 1];
    Bitboard pinned = 0;
    for (Bitboard b = (bishopAttacks(k, 0) & (en[BISHOP] | en[QUEEN])) | (rookAttacks(k, 0) & (en[ROOK] | en[QUEEN])); b;) {
      Bitboard mid = Between[k][popLsb(b)] & occ;
      if (popcount(mid) == 1) pinned |= mid & side[s];
    }
    set(57 + s, pinned);
    if (s == 0)
      set(59, (PawnAttacks[WHITE][k] & en[PAWN]) | (KnightAttacks[k] & en[KNIGHT]) |
                  (bishopAttacks(k, occ) & (en[BISHOP] | en[QUEEN])) | (rookAttacks(k, occ) & (en[ROOK] | en[QUEEN])));
  }
}

int policyIndex(Move m, int us) {
  int from = m.from(), to = m.to();
  if (us == BLACK) from ^= 56, to ^= 56;
  if (m.promo() && m.promo() != QUEEN)
    return 4096 + (m.promo() - KNIGHT) * 24 + fileOf(from) * 3 + (fileOf(to) - fileOf(from) + 1);
  return from * 64 + to;
}

uint64_t inputKey(const Game& g) {
  const int last = int(g.hist.size()) - 1;
  uint64_t k = g.pos().key;
  if (last > 0) k ^= g.hist[last - 1].key * 0x9E3779B97F4A7C15ULL;
  if (last > 1) k ^= g.hist[last - 2].key * 0xC2B2AE3D27D4EB4FULL;
  k ^= uint64_t(g.pos().rule50 / 4 + 1) * 0x165667B19E3779F9ULL;
  if (g.repetitions()) k ^= 0xD6E8FEB86659FD93ULL;
  return k;
}

}  // namespace nova
