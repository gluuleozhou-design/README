// C interface used by the Python trainer to turn Records into tensors.
#include <algorithm>
#include <random>

#include "record.h"
using namespace nova;

extern "C" {
int nova_planes() { return kPlanes; }
int nova_policy_size() { return kPolicySize; }
int nova_record_size() { return int(sizeof(Record)); }

// planes [n,kPlanes,64], legal index / target share [n,maxMoves] (index -1 = padding),
// q and d from search, result, plies left. augment: random left-right mirror when no
// castling rights remain, and occasional loss of history.
void nova_batch(const Record* recs, int n, int maxMoves, int augment, uint64_t seed, float* planes, int64_t* idx,
                float* target, float* q, float* d, float* result, float* plies) {
  initBitboards();
  std::mt19937_64 rng(seed);
  for (int i = 0; i < n; i++) {
    Record r;
    memcpy(&r, reinterpret_cast<const char*>(recs) + size_t(i) * sizeof(Record), sizeof r);
    InputState in = unpackInput(r);
    MoveList legal;
    positionOf(in).generate(legal);
    float share[kPolicySize];
    int li[256];
    for (int k = 0; k < legal.n; k++) share[li[k] = policyIndex(legal.m[k], WHITE)] = 0;
    float sum = 0;
    for (int k = 0; k < r.nMoves; k++) sum += r.moves[k].prob;
    for (int k = 0; k < r.nMoves; k++) share[r.moves[k].idx] = r.moves[k].prob / std::max(sum, 1.0f);
    const uint64_t rnd = augment ? rng() : 1;
    const bool mirror = augment && !in.castling && (rnd & 1);
    if (augment && (rnd >> 1) % 16 == 0) in.frames = 1, in.reps &= 1;
    if (mirror) {
      auto flip = [](Bitboard b) {
        b = ((b >> 1) & 0x5555555555555555ULL) | ((b & 0x5555555555555555ULL) << 1);
        b = ((b >> 2) & 0x3333333333333333ULL) | ((b & 0x3333333333333333ULL) << 2);
        return ((b >> 4) & 0x0F0F0F0F0F0F0F0FULL) | ((b & 0x0F0F0F0F0F0F0F0FULL) << 4);
      };
      for (auto& f : in.frame) for (auto& s : f.bb) for (auto& b : s) b = flip(b);
      if (in.ep >= 0) in.ep ^= 7;
    }
    encode(in, planes + size_t(i) * kPlanes * 64);
    int count = 0;
    for (int k = 0; k < legal.n && count < maxMoves; k++) {
      Move m = legal.m[k];
      if (mirror) m = Move(m.from() ^ 7, m.to() ^ 7, m.promo());
      idx[size_t(i) * maxMoves + count] = policyIndex(m, WHITE);
      target[size_t(i) * maxMoves + count++] = share[li[k]];
    }
    for (; count < maxMoves; count++) idx[size_t(i) * maxMoves + count] = -1, target[size_t(i) * maxMoves + count] = 0;
    q[i] = r.q, d[i] = r.d, result[i] = r.result, plies[i] = r.pliesLeft;
  }
}
}
