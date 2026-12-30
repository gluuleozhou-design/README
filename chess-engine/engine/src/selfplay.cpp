// Plays many games at once against itself, or one network against another.
//   selfplay train <weights> <out.bin> <games> <nodes> <seed> [parallel]
//   selfplay match <weightsA> <weightsB> <games> <nodes> <seed> [parallel] [key=value ...]
// match: every opening is played twice with colours swapped. key=value pairs change
// search settings for side A only (cpuct, fpu, temp, mlh).
#include <cmath>
#include <cstdio>
#include <cstring>
#include <map>
#include <numeric>
#include <stdexcept>

#include "mcts.h"
#include "record.h"
using namespace nova;

#ifdef NOVA_OPENVINO
namespace nova { std::unique_ptr<Backend> makeOpenVino(const std::string& weights, int threads, int chunk); }
#endif

namespace {

struct Player {
  std::shared_ptr<Backend> net;
  std::shared_ptr<EvalCache> cache;
  SearchParams params;
};

struct Slot {
  Game game;
  std::unique_ptr<Tree> tree[2];
  std::vector<Record> recs;
  std::vector<int> movers;
  int id = -1, plies = 0, opening = 0;
  uint32_t target = 0, startVisits = 0;
  bool full = true, noised = false, resignable = true;
  int lowCount = 0;
  std::mt19937_64 rng;
};

struct Pending { Slot* slot; Tree* tree; };

std::shared_ptr<Backend> load(const std::string& w) {
  BackendOptions o;
  o.weights = w;
  o.batch = 256;  // many games run at once, so graphics cards can be fed large batches
  if (const char* t = getenv("NOVA_THREADS")) o.threads = atoi(t);
  o.warn = [](const std::string& s) { fprintf(stderr, "%s\n", s.c_str()); };
#ifdef NOVA_OPENVINO
  return makeOpenVino(w, o.threads, 16);
#else
  return makeBackend(o);
#endif
}

class Runner {
 public:
  Runner(Player a, Player b, bool train, uint32_t nodes, int games, uint64_t seed, FILE* out)
      : p_{std::move(a), std::move(b)}, train_(train), nodes_(nodes), games_(games), seed_(seed), out_(out) {}

  void run(int parallel) {
    parallel = std::min(parallel, games_);
    slots_.resize(size_t(parallel));
    for (auto& s : slots_) begin(s);
    std::vector<float> in, p, v, m;
    while (finished_ < games_) {
      for (int side = 0; side < (train_ ? 1 : 2); side++) {
        size_t n = 0;
        std::vector<Pending> waiting;
        if (leaves_.size() < slots_.size() * kPerGame) leaves_.resize(slots_.size() * kPerGame);
        in.resize(slots_.size() * kPerGame * kPlanes * 64);
        for (auto& s : slots_) {
          if (s.id < 0 || (!train_ && playerOf(s) != side)) continue;
          Tree* t = treeOf(s);
          advanceWhileReady(s, t, side);
          if (s.id < 0 || (!train_ && playerOf(s) != side)) continue;
          t = treeOf(s);
          for (int k = 0, tries = 0; k < kPerGame && tries < 32; tries++) {
            if (t->root()->n + uint32_t(k) >= s.target && t->root()->expanded) break;
            Leaf& l = leaves_[n];
            auto st = t->select(l);
            if (st == Tree::NEEDS_EVAL) encode(l.input, &in[n * kPlanes * 64]), waiting.push_back({&s, t}), n++, k++;
            else if (st == Tree::COLLISION || t->rootSolved()) break;
          }
        }
        if (!n) continue;
        p.resize(n * kPolicySize), v.resize(n * 3), m.resize(n);
        p_[side].net->run(in.data(), int(n), p.data(), v.data(), m.data());
        for (size_t i = 0; i < n; i++) waiting[i].tree->apply(leaves_[i], &p[i * kPolicySize], &v[i * 3], m[i]);
        evals_ += n;
      }
    }
  }

  int wins = 0, draws = 0, losses = 0;  // for player A
  int whiteWins = 0, blackWins = 0;
  std::map<int, int> pairs;             // points scored by A per opening pair, times two
  uint64_t evals_ = 0, positions_ = 0, plies_ = 0;

 private:
  static constexpr int kPerGame = 2;
  int playerOf(const Slot& s) const { return (s.game.pos().stm == WHITE) == (s.id % 2 == 0) ? 0 : 1; }
  Tree* treeOf(Slot& s) { return s.tree[train_ ? 0 : playerOf(s)].get(); }

  void begin(Slot& s) {
    s.id = started_ < games_ ? started_++ : -1;
    if (s.id < 0) return;
    s.game = Game();
    s.recs.clear(), s.movers.clear();
    s.plies = 0, s.lowCount = 0;
    s.rng.seed(seed_ * 1000003 + uint64_t(train_ ? s.id : s.id / 2));  // match pairs share an opening
    s.opening = train_ ? int(s.rng() % 5) : 6 + int(s.rng() % 4);
    s.resignable = s.rng() % 10 != 0;
    for (int i = 0; i < (train_ ? 1 : 2); i++) {
      s.tree[i].reset(new Tree(p_[i].params, p_[i].cache));
      s.tree[i]->clear();
      s.tree[i]->setGame(s.game);
    }
    prepare(s);
  }

  void prepare(Slot& s) {  // set the visit budget for the next move
    Tree* t = treeOf(s);
    s.startVisits = t->root()->n;
    if (s.plies < s.opening) s.target = 1;
    else if (!train_) s.target = nodes_;
    else {
      // Playout-cap randomisation: a quarter of the moves get a full search and are
      // recorded; the rest are played quickly so that more games finish.
      s.full = s.rng() % 4 == 0;
      s.target = s.full ? nodes_ : std::max(16u, nodes_ / 5);
    }
    s.noised = false;
  }

  void advanceWhileReady(Slot& s, Tree* t, int side) {
    while (s.id >= 0 && t->root()->expanded) {
      if (train_ && s.full && !s.noised && s.plies >= s.opening) t->addRootNoise(0.3f, 0.25f, s.rng), s.noised = true;
      const bool done = t->root()->n >= s.target || t->rootSolved();
      if (!done) return;
      play(s, t);
      if (s.id < 0 || (!train_ && playerOf(s) != side)) return;
      t = treeOf(s);
    }
  }

  int sampleByVisits(Tree* t, double temp, std::mt19937_64& rng) {
    const Node* r = t->root();
    std::vector<double> w(r->nEdges, 0.0);
    double sum = 0;
    for (int i = 0; i < r->nEdges; i++) {
      const Node* k = i < r->nKids ? r->kids[i] : nullptr;
      if (k && k->n && k->proven != LOST) sum += w[size_t(i)] = std::pow(double(k->n), 1 / temp);
    }
    if (sum <= 0) return t->bestEdge();
    double x = std::uniform_real_distribution<double>(0, sum)(rng);
    for (size_t i = 0; i < w.size(); i++) if ((x -= w[i]) < 0) return int(i);
    return t->bestEdge();
  }

  void play(Slot& s, Tree* t) {
    const Node* r = t->root();
    int e;
    if (s.plies < s.opening) {  // varied openings, drawn from the network's own move preferences
      double sum = 0;
      std::vector<double> w(r->nEdges);
      for (size_t i = 0; i < w.size(); i++) sum += w[i] = std::pow(r->edges[i].p(), train_ ? 0.7 : 0.8);
      double x = std::uniform_real_distribution<double>(0, sum)(s.rng);
      e = 0;
      for (size_t i = 0; i < w.size(); i++) if ((x -= w[i]) < 0) { e = int(i); break; }
    } else {
      if (train_ && s.full) record(s, t);
      e = train_ && s.plies < 30 ? sampleByVisits(t, 0.8, s.rng) : t->bestEdge();
      if (train_ && s.resignable) {  // give up clearly lost games, except in a tenth of them
        const Node* k = e < r->nKids ? r->kids[e] : nullptr;
        s.lowCount = k && k->n && k->q() < -0.96 ? s.lowCount + 1 : 0;
        if (s.lowCount >= 4) return finish(s, s.game.pos().stm == WHITE ? -1 : 1);
      }
    }
    s.game.push(r->edges[e].mv());
    s.plies++, plies_++;
    MoveList l;
    s.game.pos().generate(l);
    Result res = s.game.result(l);
    if (res == Result::LOSS) return finish(s, s.game.pos().stm == WHITE ? -1 : 1);
    if (res == Result::DRAW || s.plies >= 500) return finish(s, 0);
    for (auto& tr : s.tree) if (tr) tr->setGame(s.game);
    prepare(s);
  }

  void record(Slot& s, Tree* t) {
    const Node* r = t->root();
    Record rec;
    memset(&rec, 0, sizeof rec);
    packInput(inputOf(s.game), rec);
    std::vector<std::pair<double, uint16_t>> mv;
    double sum = 0;
    const int us = s.game.pos().stm, best = t->bestEdge();
    for (int i = 0; i < r->nKids; i++) {
      const Node* k = r->kids[i];
      if (!k || !k->n) continue;
      double w = k->n;
      if (t->root()->proven == LOST) w = i == best ? k->n : 0;  // proven win: only the winning move
      if (w > 0) mv.push_back({w, uint16_t(policyIndex(r->edges[i].mv(), us))}), sum += w;
    }
    if (mv.empty()) return;
    std::sort(mv.rbegin(), mv.rend());
    if (mv.size() > size_t(kRecordMoves)) mv.resize(kRecordMoves);
    rec.nMoves = uint8_t(mv.size());
    for (size_t i = 0; i < mv.size(); i++) rec.moves[i] = {mv[i].second, uint16_t(std::lround(mv[i].first / sum * 65535))};
    const Node* k = r->kids[best];
    rec.q = float(k->q()), rec.d = k->n ? k->dSum / float(k->n) : 0;
    rec.pliesLeft = uint16_t(s.plies);  // completed when the game ends
    s.recs.push_back(rec), s.movers.push_back(us);
  }

  void finish(Slot& s, int whiteScore) {
    (whiteScore > 0 ? whiteWins : whiteScore < 0 ? blackWins : dummy_)++;
    if (train_) {
      for (size_t i = 0; i < s.recs.size(); i++) {
        s.recs[i].result = int8_t(s.movers[i] == WHITE ? whiteScore : -whiteScore);
        s.recs[i].pliesLeft = uint16_t(s.plies - s.recs[i].pliesLeft);
      }
      if (fwrite(s.recs.data(), sizeof(Record), s.recs.size(), out_) != s.recs.size()) throw std::runtime_error("cannot write records");
      positions_ += s.recs.size();
      if (!whiteScore) draws++;
    } else {
      const int a = s.id % 2 == 0 ? whiteScore : -whiteScore;
      (a > 0 ? wins : a < 0 ? losses : draws)++;
      pairs[s.id / 2] += a + 1;
    }
    finished_++;
    begin(s);
  }

  Player p_[2];
  bool train_;
  uint32_t nodes_;
  int games_, started_ = 0, finished_ = 0, dummy_ = 0;
  uint64_t seed_;
  FILE* out_;
  std::vector<Slot> slots_;
  std::vector<Leaf> leaves_;
};

}  // namespace

int main(int argc, char** argv) try {
  if (argc < 7) return fprintf(stderr, "usage: selfplay train|match <weights> <out.bin|weightsB> <games> <nodes> <seed> [parallel] [key=value ...]\n"), 2;
  initBitboards();
  const bool train = !strcmp(argv[1], "train");
  const int games = atoi(argv[4]), nodes = atoi(argv[5]);
  const uint64_t seed = strtoull(argv[6], nullptr, 10);
  const int parallel = argc > 7 ? atoi(argv[7]) : 64;
  auto cache = [] { return std::make_shared<EvalCache>(size_t(17)); };
  Player a{load(argv[2]), cache(), {}}, b;
  FILE* out = nullptr;
  if (train) {
    out = fopen(argv[3], "wb");
    if (!out) return perror(argv[3]), 1;
  } else {
    b = Player{!strcmp(argv[2], argv[3]) ? a.net : load(argv[3]), cache(), {}};
  }
  for (int i = 8; i < argc; i++) {
    std::string s = argv[i];
    size_t eq = s.find('=');
    std::string k = s.substr(0, eq);
    float v = std::stof(s.substr(eq + 1));
    if (k == "cpuct") a.params.cpuct = v;
    else if (k == "fpu") a.params.fpuReduction = v;
    else if (k == "temp") a.params.policyTemp = v;
    else if (k == "mlh") a.params.movesLeftMax = v;
    else return fprintf(stderr, "unknown setting %s\n", k.c_str()), 2;
  }
  Runner r(a, b, train, uint32_t(nodes), games, seed, out);
  r.run(parallel);
  if (train) {
    fclose(out);
    printf("{\"games\": %d, \"positions\": %llu, \"white\": %d, \"black\": %d, \"draws\": %d, \"plies\": %llu, \"evals\": %llu}\n", games,
           (unsigned long long)r.positions_, r.whiteWins, r.blackWins, r.draws, (unsigned long long)r.plies_, (unsigned long long)r.evals_);
  } else {
    // Elo with a 95% interval from the spread of opening-pair scores.
    double mean = 0, var = 0;
    for (auto& p : r.pairs) mean += p.second / 4.0;
    mean /= double(r.pairs.size());
    for (auto& p : r.pairs) var += std::pow(p.second / 4.0 - mean, 2);
    const double se = std::sqrt(var / std::max<double>(1, double(r.pairs.size()) - 1) / double(r.pairs.size()));
    auto elo = [](double s) { s = std::min(0.999, std::max(0.001, s)); return -400 * std::log10(1 / s - 1); };
    printf("{\"wins\": %d, \"draws\": %d, \"losses\": %d, \"score\": %.4f, \"elo\": %.1f, \"low\": %.1f, \"high\": %.1f}\n", r.wins, r.draws, r.losses,
           mean, elo(mean), elo(mean - 1.96 * se), elo(mean + 1.96 * se));
  }
} catch (const std::exception& e) {
  fprintf(stderr, "error: %s\n", e.what());
  return 1;
}
