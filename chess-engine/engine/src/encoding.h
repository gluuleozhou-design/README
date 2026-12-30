// Network input encoding and policy indexing. The trainer and the engine share
// this code, so what the network sees in play is exactly what it saw in training.
#pragma once
#include "position.h"

namespace nova {

constexpr int kHistory = 3;     // current position plus two before it
constexpr int kPlanes = 60;
constexpr int kPolicySize = 64 * 64 + 72;  // from-to, plus under-promotions

// A board seen by the side to move: bb[0] = ours, bb[1] = theirs, our pawns move up.
struct Frame {
  Bitboard bb[2][6];
};

struct InputState {
  Frame frame[kHistory];
  int frames = 0;       // how many are valid; missing history is encoded as empty
  uint8_t castling = 0; // 1 our O-O, 2 our O-O-O, 4 theirs O-O, 8 theirs O-O-O
  int8_t ep = -1;
  uint8_t rule50 = 0;
  uint8_t reps = 0;     // bit i: frame i had occurred before
};

Frame frameOf(const Position& p, int us);
InputState inputOf(const Game& g);
void encode(const InputState& in, float* planes);  // writes kPlanes * 64 floats
int policyIndex(Move m, int us);
uint64_t inputKey(const Game& g);  // identifies an input for the evaluation cache

}  // namespace nova
