// One training position, 256 bytes on disk. Boards are from the mover's side.
#pragma once
#include <cmath>
#include <cstring>

#include "encoding.h"

namespace nova {

constexpr int kRecordMoves = 40;

#pragma pack(push, 1)
struct Record {
  uint64_t occ[kHistory];
  uint8_t pcs[kHistory][16];  // nibbles in square order: piece type | 8 if theirs
  uint8_t castling;
  int8_t ep;
  uint8_t rule50;
  uint8_t reps;
  uint8_t frames;
  uint8_t nMoves;
  uint16_t pliesLeft;
  float q, d;       // search value and draw probability, mover's view
  int8_t result;    // game result for the mover: 1, 0, -1
  uint8_t pad[7];
  struct { uint16_t idx, prob; } moves[kRecordMoves];  // policyIndex, visit share * 65535
};
#pragma pack(pop)
static_assert(sizeof(Record) == 256, "record layout");

inline void packInput(const InputState& in, Record& r) {
  for (int i = 0; i < in.frames; i++) {
    Bitboard occ = 0;
    for (auto& s : in.frame[i].bb) for (Bitboard b : s) occ |= b;
    r.occ[i] = occ;
    int n = 0;
    for (Bitboard b = occ; b; n++) {
      Bitboard sq = b & -b;
      b ^= sq;
      int code = 0;
      for (int s = 0; s < 2; s++) for (int pt = 0; pt < 6; pt++) if (in.frame[i].bb[s][pt] & sq) code = pt | (s << 3);
      r.pcs[i][n / 2] |= uint8_t(code << (4 * (n & 1)));
    }
  }
  r.castling = in.castling, r.ep = in.ep, r.rule50 = in.rule50, r.reps = in.reps, r.frames = uint8_t(in.frames);
}

inline InputState unpackInput(const Record& r) {
  InputState in;
  memset(in.frame, 0, sizeof in.frame);
  in.frames = r.frames;
  for (int i = 0; i < r.frames; i++) {
    int n = 0;
    for (Bitboard b = r.occ[i]; b; n++) {
      Bitboard sq = b & -b;
      b ^= sq;
      int code = (r.pcs[i][n / 2] >> (4 * (n & 1))) & 15;
      in.frame[i].bb[code >> 3][code & 7] |= sq;
    }
  }
  in.castling = r.castling, in.ep = r.ep, in.rule50 = r.rule50, in.reps = r.reps;
  return in;
}

// The stored position as a board with the mover playing White, for move generation.
inline Position positionOf(const InputState& in) {
  Position p;
  for (int s = 0; s < 2; s++) for (int pt = 0; pt < 6; pt++) {
    p.type[pt] |= in.frame[0].bb[s][pt];
    p.color[s] |= in.frame[0].bb[s][pt];
  }
  p.castling = in.castling, p.ep = in.ep, p.rule50 = in.rule50;
  p.key = p.computeKey();
  return p;
}

}  // namespace nova
