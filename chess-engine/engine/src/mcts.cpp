#include "mcts.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <future>
#include <thread>

namespace nova {

namespace {

bool givesMate(const Position& p, Move m) {
  Position q = p;
  q.make(m);
  if (!q.inCheck()) return false;
  MoveList l;
  q.generate(l);
  return l.n == 0;
}

void softmaxPriors(const float* logits, const MoveList& legal, int us, float temp, uint16_t* out) {
  float v[256], mx = -1e30f, sum = 0;
  for (int i = 0; i < legal.n; i++) v[i] = logits[policyIndex(legal.m[i], us)] / temp, mx = std::max(mx, v[i]);
  for (int i = 0; i < legal.n; i++) sum += v[i] = std::exp(v[i] - mx);
  for (int i = 0; i < legal.n; i++) out[i] = uint16_t(std::lround(v[i] / sum * 65535));
}

}  // namespace

Tree::Tree(const SearchParams& p, std::shared_ptr<EvalCache> cache) : params(p), root_(new Node), cache_(std::move(cache)) {}
Tree::~Tree() { destroy(root_); }

void Tree::destroy(Node* n) {
  std::vector<Node*> stack{n};
  while (!stack.empty()) {
    Node* x = stack.back();
    stack.pop_back();
    for (int i = 0; i < x->nKids; i++) if (x->kids[i]) stack.push_back(x->kids[i]);
    free(x->edges), free(x->kids);
    delete x;
    nodes_--;
  }
}

void Tree::clear() {
  destroy(root_);
  root_ = new Node;
  nodes_ = 1;
}

uint32_t Tree::setGame(const Game& g) {
  // Find the current root position inside the new game, then follow the moves played since.
  const size_t old = game_.hist.size();
  bool extends = g.hist.size() >= old;
  for (size_t i = 0; extends && i < old; i++) extends = g.hist[i].key == game_.hist[i].key && g.hist[i].rule50 == game_.hist[i].rule50;
  if (extends) {
    for (size_t i = old; i < g.hist.size() && extends; i++) {
      int found = -1;
      for (int k = 0; k < root_->nKids && found < 0; k++) {
        if (!root_->kids[k]) continue;
        Position p = g.hist[i - 1];
        p.make(root_->edges[k].mv());
        if (p.key == g.hist[i].key) found = k;
      }
      if (found < 0) { extends = false; break; }
      Node* next = root_->kids[found];
      root_->kids[found] = nullptr;
      destroy(root_);
      root_ = next;
    }
  }
  game_ = g;
  if (!extends) clear();
  // A repetition or fifty-move draw inside the old tree may be playable as the new root.
  if (!root_->expanded && root_->n) clear();
  return root_->n;
}

int Tree::pick(const Node* node, bool isRoot) const {
  const double parentQ = -node->q();
  const uint32_t total = node->n + node->inflight;
  const float c = params.cpuct + params.cpuctFactor * std::log((total + params.cpuctBase) / params.cpuctBase);
  const float u = c * std::sqrt(float(std::max<uint32_t>(total ? total - 1 : 0, 1)));
  const float parentM = node->m();
  float visited = 0;
  double best = -1e9;
  int bestIdx = -1, firstNew = node->nEdges;
  float newPrior = -1;
  for (int i = 0; i < node->nKids; i++) {
    const Node* k = node->kids[i];
    const float p = node->edges[i].p();
    if (!k || k->n + k->inflight == 0) {
      if (p > newPrior) newPrior = p, firstNew = i;
      continue;
    }
    visited += p;
    if (k->proven == LOST && bestIdx >= 0) continue;  // never revisit a losing move while others exist
    double q = k->n ? k->q() : parentQ;
    if (k->proven == LOST) q = -2;
    else if (k->n && params.movesLeftMax > 0) {  // when winning prefer shorter games, when losing longer
      float diff = std::clamp(params.movesLeftSlope * (k->m() - parentM), -params.movesLeftMax, params.movesLeftMax);
      q -= diff * q * std::fabs(q);
    }
    const double s = q + u * p / (1 + k->n + k->inflight);
    if (s > best) best = s, bestIdx = i;
  }
  // Unvisited moves share one estimate, so only the most likely of them can be best.
  if (firstNew == node->nEdges && node->nKids < node->nEdges) firstNew = node->nKids;
  else if (node->nKids < node->nEdges && node->edges[node->nKids].p() > newPrior) firstNew = node->nKids;
  if (firstNew < node->nEdges) {
    const double fpu = parentQ - params.fpuReduction * std::sqrt(visited) * (isRoot ? 0.5 : 1.0);
    const double s = fpu + u * node->edges[firstNew].p();
    if (s > best || bestIdx < 0) bestIdx = firstNew;
  }
  return bestIdx;
}

void Tree::expand(Node* node, const MoveList& legal, const uint16_t* priors) {
  Edge tmp[256];
  for (int i = 0; i < legal.n; i++) tmp[i] = {legal.m[i].v, priors[i]};
  std::stable_sort(tmp, tmp + legal.n, [](const Edge& a, const Edge& b) { return a.prior > b.prior; });
  const int n = std::min(legal.n, 255);
  node->edges = static_cast<Edge*>(malloc(sizeof(Edge) * size_t(n)));
  std::copy_n(tmp, n, node->edges);
  node->nEdges = uint8_t(n);
  node->expanded = true;
}

// Proof rules, from the point of view of the player who moved into `node`:
// the opponent having any winning reply loses; all replies losing for them wins.
void Tree::updateProof(Node* node) {
  bool all = node->expanded && node->nKids == node->nEdges, anyDraw = false;
  int shortest = 1 << 14, longest = 0;
  bool oppWins = false;
  for (int i = 0; i < node->nKids; i++) {
    const Node* k = node->kids[i];
    if (!k || k->proven == UNKNOWN) { all = false; continue; }
    if (k->proven == WIN) oppWins = true, shortest = std::min<int>(shortest, k->mate);
    else if (k->proven == DRAWN) anyDraw = true;
    else longest = std::max<int>(longest, k->mate);
  }
  if (oppWins) node->proven = LOST, node->mate = uint16_t(shortest + 1);
  else if (all && anyDraw) node->proven = DRAWN;
  else if (all) node->proven = WIN, node->mate = uint16_t(longest + 1);
}

void Tree::backup(const std::vector<Node*>& path, double value, float d, float m) {
  // value belongs to the player who moved into the last node of the path.
  for (size_t i = path.size(); i-- > 0;) {
    Node* x = path[i];
    if (i + 1 < path.size() && path[i + 1]->proven != UNKNOWN && x->proven == UNKNOWN) updateProof(x);
    if (x->proven != UNKNOWN) {
      const double exact = x->proven == WIN ? 1 : x->proven == LOST ? -1 : 0;
      value = exact, d = x->proven == DRAWN ? 1.0f : 0.0f;
      x->w = exact * x->n;
      if (x->proven != DRAWN) m = x->mate;
    }
    x->w += value, x->dSum += d, x->mSum += m;
    x->n++;
    if (x->inflight) x->inflight--;
    value = -value, m += 1;
  }
}

Tree::Status Tree::select(Leaf& leaf) {
  leaf.path.clear();
  Node* node = root_;
  const size_t base = game_.hist.size();
  leaf.path.push_back(node);
  auto unwind = [&] { while (game_.hist.size() > base) game_.pop(); };
  while (node->expanded && (node->proven == UNKNOWN || node == root_)) {
    int i = pick(node, node == root_);
    if (i < 0) break;
    if (i >= node->nKids) {
      if (i >= node->capKids) {
        int cap = std::min<int>(node->nEdges, std::max(4, node->capKids * 2));
        cap = std::max(cap, i + 1);
        node->kids = static_cast<Node**>(realloc(node->kids, sizeof(Node*) * size_t(cap)));
        node->capKids = uint8_t(cap);
      }
      while (node->nKids <= i) node->kids[node->nKids++] = nullptr;
    }
    if (!node->kids[i]) node->kids[i] = new Node, nodes_++;
    game_.push(node->edges[i].mv());
    node = node->kids[i];
    leaf.path.push_back(node);
  }
  if (node->proven != UNKNOWN && node != root_) {
    for (auto* x : leaf.path) x->inflight++;
    backup(leaf.path, 0, 0, 0);
    unwind();
    return RESOLVED;
  }
  if (node->inflight) { unwind(); return COLLISION; }  // already waiting for the network
  for (auto* x : leaf.path) x->inflight++;

  const Position& p = game_.pos();
  leaf.legal.n = 0;
  p.generate(leaf.legal);
  leaf.us = p.stm;
  if (node != root_) {
    // Inside the search a single repetition is scored as a draw.
    Result r = game_.result(leaf.legal, true);
    if (r == Result::NONE)
      for (Move m : leaf.legal) if (givesMate(p, m)) { node->proven = LOST, node->mate = 1; break; }
    if (r == Result::LOSS) node->proven = WIN, node->mate = 0;
    if (r == Result::DRAW) node->proven = DRAWN;
    if (node->proven != UNKNOWN) {
      backup(leaf.path, 0, 0, 0);
      unwind();
      return RESOLVED;
    }
  }
  leaf.key = inputKey(game_);
  if (cache_) {
    auto& s = cache_->at(leaf.key);
    if (s.key == leaf.key && leaf.legal.n <= EvalCache::kMoves) {
      expand(node, leaf.legal, s.p);
      backup(leaf.path, -s.q, s.d, s.m);
      unwind();
      return RESOLVED;
    }
  }
  leaf.input = inputOf(game_);
  unwind();
  return NEEDS_EVAL;
}

void Tree::apply(Leaf& leaf, const float* policy, const float* wdl, float moves) {
  uint16_t pri[256];
  softmaxPriors(policy, leaf.legal, leaf.us, params.policyTemp, pri);
  const float mx = std::max({wdl[0], wdl[1], wdl[2]});
  const float a = std::exp(wdl[0] - mx), b = std::exp(wdl[1] - mx), c = std::exp(wdl[2] - mx), s = a + b + c;
  const float q = (a - c) / s, d = b / s, m = moves * 100;
  Node* node = leaf.path.back();
  if (!node->expanded) expand(node, leaf.legal, pri);
  if (cache_ && leaf.legal.n <= EvalCache::kMoves) {
    auto& e = cache_->at(leaf.key);
    e.key = leaf.key, e.q = q, e.d = d, e.m = m;
    std::copy_n(pri, leaf.legal.n, e.p);
  }
  backup(leaf.path, -q, d, m);
}

void Tree::addRootNoise(float alpha, float weight, std::mt19937_64& rng) {
  const int n = root_->nEdges;
  if (!n) return;
  std::gamma_distribution<float> gamma(alpha, 1.0f);
  std::vector<float> g(size_t(n), 0.0f);
  float sum = 1e-9f;
  for (auto& x : g) sum += x = gamma(rng);
  for (int i = 0; i < n; i++)
    root_->edges[i].prior = uint16_t(std::lround(65535 * ((1 - weight) * root_->edges[i].p() + weight * g[size_t(i)] / sum)));
  // Priors are no longer sorted; give every move a slot so pick() considers them all.
  root_->kids = static_cast<Node**>(realloc(root_->kids, sizeof(Node*) * size_t(n)));
  while (root_->nKids < n) root_->kids[root_->nKids++] = nullptr;
  root_->capKids = uint8_t(n);
}

int Tree::bestEdge() const {
  int best = -1;
  auto rank = [](const Node* k) {  // proven wins first (fastest), proven losses last (slowest)
    if (k->proven == WIN) return 1e12 - k->mate;
    if (k->proven == LOST) return -1e12 + k->mate;
    return double(k->n) + 0.5 * (k->q() + 1) * 0.99;
  };
  for (int i = 0; i < root_->nKids; i++) {
    const Node* k = root_->kids[i];
    if (!k || !k->n) continue;
    if (best < 0 || rank(k) > rank(root_->kids[best])) best = i;
  }
  if (best < 0 && root_->nEdges) best = 0;
  return best;
}

std::vector<Move> Tree::pv(int first) const {
  std::vector<Move> v;
  const Node* n = root_;
  int i = first >= 0 ? first : bestEdge();
  while (i >= 0 && v.size() < 40) {
    v.push_back(n->edges[i].mv());
    n = i < n->nKids ? n->kids[i] : nullptr;
    if (!n || !n->expanded) break;
    i = -1;
    for (int k = 0; k < n->nKids; k++)
      if (n->kids[k] && n->kids[k]->n && (i < 0 || n->kids[k]->proven == WIN || (n->kids[i]->proven != WIN && n->kids[k]->n > n->kids[i]->n))) i = k;
  }
  return v;
}

Searcher::Searcher(std::shared_ptr<Backend> b, size_t cacheLog)
    : backend_(std::move(b)), tree_(SearchParams(), std::make_shared<EvalCache>(cacheLog)) {
  tree_.clear();
}

SearchInfo Searcher::snapshot(double seconds) const {
  SearchInfo i;
  const Node* r = tree_.root();
  i.nodes = r->n, i.seconds = seconds;
  int b = tree_.bestEdge();
  if (b >= 0 && b < r->nKids && r->kids[b] && r->kids[b]->n) {
    const Node* k = r->kids[b];
    i.q = k->q(), i.d = k->dSum / k->n;
    if (k->proven == WIN) i.mate = k->mate / 2 + 1;
    if (k->proven == LOST) i.mate = -(k->mate + 1) / 2;
  }
  i.pv = tree_.pv();
  i.depth = std::max<int>(1, int(i.pv.size()));
  return i;
}

Move Searcher::search(const Game& g, const Limits& lim, std::atomic<bool>& stop, const std::function<void(const SearchInfo&)>& info) {
  using clock = std::chrono::steady_clock;
  const auto t0 = clock::now();
  auto elapsed = [&] { return std::chrono::duration<double>(clock::now() - t0).count(); };
  MoveList legal;
  g.pos().generate(legal);
  if (!legal.n) return Move();

  double soft = 1e18, hard = 1e18;
  if (lim.movetimeMs > 0) soft = hard = std::max<double>(5, double(lim.movetimeMs - overheadMs)) / 1000;
  else if (lim.timeMs >= 0) {
    const double left = std::max<double>(1, double(lim.timeMs - overheadMs)), mtg = lim.movesToGo ? std::min(lim.movesToGo, 30) + 1 : 26;
    soft = std::min(left / mtg + 0.8 * double(lim.incMs), left * 0.4) / 1000;
    hard = std::min(soft * 2.0, left * 0.5 / 1000);
  }
  const bool timed = !lim.infinite && (soft < 1e17);

  const uint32_t reused = tree_.setGame(g);
  struct Batch {
    std::vector<Leaf> leaves;
    std::vector<float> in, p, v, m;
    int n = 0;
    std::future<void> done;
  };
  // With a graphics card, the next batch is gathered while the last one is evaluated.
  const int cap = backend_->batch, lanes = backend_->gpu ? 2 : 1;
  std::vector<Batch> pool(static_cast<size_t>(lanes));
  for (auto& b : pool)
    b.leaves.resize(size_t(cap)), b.in.resize(size_t(cap) * kPlanes * 64), b.p.resize(size_t(cap) * kPolicySize), b.v.resize(size_t(cap) * 3), b.m.resize(size_t(cap));

  auto finish = [&](Batch& b) {
    if (!b.n) return;
    if (b.done.valid()) b.done.get();
    for (int i = 0; i < b.n; i++) tree_.apply(b.leaves[size_t(i)], &b.p[size_t(i) * kPolicySize], &b.v[size_t(i) * 3], b.m[size_t(i)]);
    b.n = 0;
  };
  double lastInfo = 0;
  Leaf scratch;
  for (size_t turn = 0;; turn++) {
    const Node* r = tree_.root();
    const double t = elapsed();
    const uint32_t fresh = r->n > reused ? r->n - reused : 0;
    if (r->n > 0 && r->expanded) {
      if (stop) break;
      if (!lim.infinite) {
        if (tree_.rootSolved() || (timed && legal.n == 1)) break;
        if (lim.nodes && r->n >= uint64_t(lim.nodes)) break;
        if (t >= hard) break;
        int b = tree_.bestEdge();
        if (timed && fresh > 32 && b >= 0 && b < r->nKids && r->kids[b]) {
          uint32_t first = r->kids[b]->n, second = 0;
          for (int i = 0; i < r->nKids; i++) if (i != b && r->kids[i]) second = std::max(second, r->kids[i]->n);
          // Stop early once no other move can catch up in the time that is left.
          const double rate = fresh / std::max(t, 1e-3), left = rate * std::max(0.0, soft - t);
          if (first > second + left * (lim.movetimeMs ? 1.0 : 0.8)) break;
          bool unsure = first < second * 1.5 || r->kids[b]->q() < -r->q() - 0.05;
          if (t >= soft && !unsure) break;
        } else if (t >= soft) break;
      } else if (tree_.nodes() > 6000000) {
        while (!stop) std::this_thread::sleep_for(std::chrono::milliseconds(5));
        break;
      }
    }
    Batch& b = pool[turn % pool.size()];
    finish(b);
    // Small trees get small batches: early choices matter more than throughput.
    int want = lanes > 1 ? cap : std::min<int>(cap, 1 + int(tree_.root()->n / 12));
    if (lim.nodes) want = int(std::min<int64_t>(want, std::max<int64_t>(1, lim.nodes - tree_.root()->n)));
    int collisions = 0, resolved = 0;
    while (b.n < want && collisions < want && resolved < 8 * cap) {
      Leaf& l = b.leaves[size_t(b.n)];
      auto s = tree_.select(l);
      if (s == Tree::NEEDS_EVAL) encode(l.input, &b.in[size_t(b.n) * kPlanes * 64]), b.n++;
      else if (s == Tree::COLLISION) collisions++;
      else if (resolved++, tree_.rootSolved()) break;
    }
    if (b.n) {
      auto job = [this, &b] { backend_->run(b.in.data(), b.n, b.p.data(), b.v.data(), b.m.data()); };
      if (lanes > 1) b.done = std::async(std::launch::async, job);
      else job(), finish(b);
    }
    if (info && t - lastInfo > 0.25 && tree_.root()->n) info(snapshot(t)), lastInfo = t;
  }
  for (auto& b : pool) finish(b);
  if (info) info(snapshot(elapsed()));
  int b = tree_.bestEdge();
  return b >= 0 ? tree_.root()->edges[b].mv() : legal.m[0];
}

}  // namespace nova
