// Monte Carlo tree search guided by the network (PUCT, as in AlphaZero and Leela).
#pragma once
#include <atomic>
#include <cstdint>
#include <functional>
#include <memory>
#include <random>
#include <vector>

#include "backend.h"

namespace nova {

struct SearchParams {
  float cpuct = 1.75f, cpuctBase = 19652.0f, cpuctFactor = 2.0f;
  float fpuReduction = 0.33f;
  float policyTemp = 1.3f;
  float movesLeftMax = 0.03f, movesLeftSlope = 0.0027f;
};

enum Proven : int8_t { UNKNOWN = 0, WIN = 1, DRAWN = 2, LOST = 3 };  // for the player who moved into the node

struct Edge {
  uint16_t move, prior;
  Move mv() const { Move m; m.v = move; return m; }
  float p() const { return prior * (1.0f / 65535); }
};

struct Node {
  double w = 0;              // summed value for the player who moved into this node
  Edge* edges = nullptr;     // legal moves, most promising first
  Node** kids = nullptr;     // children, parallel to edges; only a prefix is allocated
  float dSum = 0, mSum = 0;  // summed draw probability and plies left
  uint32_t n = 0, inflight = 0;
  uint8_t nEdges = 0, nKids = 0, capKids = 0;
  Proven proven = UNKNOWN;
  uint16_t mate = 0;         // plies to the end when proven won or lost
  bool expanded = false;
  double q() const { return n ? w / n : 0; }
  float m() const { return n ? mSum / n : 0; }
};

struct EvalCache {
  static constexpr int kMoves = 64;
  struct Slot { uint64_t key = 0; float q, d, m; uint16_t p[kMoves]; };
  std::vector<Slot> slots;
  explicit EvalCache(size_t logSize) : slots(size_t(1) << logSize) {}
  Slot& at(uint64_t k) { return slots[k & (slots.size() - 1)]; }
};

struct Leaf {
  std::vector<Node*> path;  // root first
  MoveList legal;
  InputState input;
  uint64_t key = 0;
  int us = WHITE;
};

class Tree {
 public:
  enum Status { NEEDS_EVAL, RESOLVED, COLLISION };
  Tree(const SearchParams& p, std::shared_ptr<EvalCache> cache);
  ~Tree();
  Tree(const Tree&) = delete;

  // Moves to a new game state, keeping the matching part of the tree. Returns visits kept.
  uint32_t setGame(const Game& g);
  void clear();
  // One descent. NEEDS_EVAL fills `leaf` for the network; RESOLVED was scored without it.
  Status select(Leaf& leaf);
  void apply(Leaf& leaf, const float* policy, const float* wdl, float moves);
  void addRootNoise(float alpha, float weight, std::mt19937_64& rng);

  const Node* root() const { return root_; }
  const Game& game() const { return game_; }
  int bestEdge() const;       // -1 when nothing has been searched
  bool rootSolved() const { return root_->proven != UNKNOWN; }
  uint64_t nodes() const { return nodes_; }
  std::vector<Move> pv(int first = -1) const;
  SearchParams params;

 private:
  int pick(const Node* node, bool isRoot) const;
  void expand(Node* node, const MoveList& legal, const uint16_t* priors);
  void backup(const std::vector<Node*>& path, double value, float d, float m);
  void updateProof(Node* node);
  void destroy(Node* n);
  Node* root_;
  Game game_;
  std::shared_ptr<EvalCache> cache_;
  uint64_t nodes_ = 0;
};

struct Limits {
  int64_t movetimeMs = 0, timeMs = -1, incMs = 0, nodes = 0;
  int movesToGo = 0;
  bool infinite = false;
};

struct SearchInfo {
  uint64_t nodes = 0;
  double seconds = 0, q = 0, d = 0;
  int depth = 0;
  int mate = 0;  // moves to mate, negative when being mated
  std::vector<Move> pv;
};

class Searcher {
 public:
  Searcher(std::shared_ptr<Backend> b, size_t cacheLog = 18);
  void newGame() { tree_.clear(); }
  Move search(const Game& g, const Limits& lim, std::atomic<bool>& stop, const std::function<void(const SearchInfo&)>& info);
  Tree& tree() { return tree_; }
  int64_t overheadMs = 30;

 private:
  SearchInfo snapshot(double seconds) const;
  std::shared_ptr<Backend> backend_;
  Tree tree_;
};

}  // namespace nova
