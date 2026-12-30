// Search checks that hold for any network: legality, forced mates, draws, tree reuse, time limits.
//   test_search <weights.onnx>
#include <chrono>
#include <cstdio>
#include <stdexcept>
#include <thread>
#include "../src/mcts.h"
using namespace nova;
static int fails = 0;
#define CHECK(c) do { if (!(c)) { printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

// A stand-in network with flat opinions, so results depend on the search alone.
struct Flat : Backend {
  Flat() { batch = 8; }
  void run(const float*, int n, float* p, float* v, float* m) override {
    std::fill_n(p, size_t(n) * kPolicySize, 0.0f), std::fill_n(v, n * 3, 0.0f), std::fill_n(m, n, 0.5f);
  }
};

// Behaves like DirectML: fails if two threads use it at once, and can be told to break down.
struct Card : Flat {
  std::atomic<int> inside{0}, overlaps{0}, runs{0};
  int failAt = -1;
  Card() { batch = 16, gpu = true, name = "card"; }
  void run(const float* in, int n, float* p, float* v, float* m) override {
    if (inside++) overlaps++;
    std::this_thread::sleep_for(std::chrono::microseconds(300));
    Flat::run(in, n, p, v, m);
    inside--;
    if (failAt >= 0 && runs++ >= failAt) throw std::runtime_error("graphics card gone");
  }
};

static Move think(Searcher& s, const Game& g, int64_t nodes, SearchInfo* out = nullptr) {
  std::atomic<bool> stop{false};
  Limits l; l.nodes = nodes;
  return s.search(g, l, stop, [&](const SearchInfo& i) { if (out) *out = i; });
}

static void checkCounts(const Node* n) {  // visits must add up everywhere and nothing stay in flight
  uint32_t sum = 0;
  CHECK(n->inflight == 0);
  for (int i = 0; i < n->nKids; i++) if (n->kids[i]) sum += n->kids[i]->n, checkCounts(n->kids[i]);
  if (n->proven == UNKNOWN && n->expanded) CHECK(sum <= n->n && n->n <= sum + 1);
}

int main(int argc, char** argv) {
  auto flat = std::make_shared<Flat>();
  struct { const char *fen, *best; int mate; } mates[] = {
    {"6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "d1d8", 1},
    {"r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4", "h5f7", 1},
    {"kbK5/pp6/1P6/8/8/8/8/R7 w - - 0 1", "a1a6", 2},
    {"8/8/8/8/8/4k3/4q3/7K b - - 0 1", "", 0},
  };
  for (auto& t : mates) {
    Searcher s(flat, 12);
    SearchInfo i;
    Move m = think(s, Game(t.fen), 20000, &i);
    if (*t.best) { CHECK(m.uci() == t.best); CHECK(i.mate == t.mate); }
    else CHECK(bool(m));
    checkCounts(s.tree().root());
  }
  {  // being mated is reported as such, and stalemate is not a win
    Searcher s(flat, 12);
    SearchInfo i;
    CHECK(!think(s, Game("7k/8/5KQ1/8/8/8/8/8 b - - 0 1"), 100));  // stalemated: nothing to play
    Move m = think(s, Game("7k/8/5K2/6Q1/8/8/8/8 w - - 0 1"), 5000);
    const Node* r = s.tree().root();
    for (int k = 0; k < r->nKids; k++) if (r->edges[k].mv().uci() == "g5g6") CHECK(r->kids[k]->proven == DRAWN);
    CHECK(m.uci() != "g5g6");
    Searcher s2(flat, 12);
    think(s2, Game("7k/8/6KR/8/8/8/8/8 b - - 0 1"), 100, &i);
    CHECK(i.mate <= 0);
  }
  {  // the tree survives when the game continues, and is dropped when it does not
    Searcher s(flat, 12);
    Game g;
    Move m = think(s, g, 2000);
    g.push(m);
    CHECK(s.tree().setGame(g) > 0);
    checkCounts(s.tree().root());
    Game other("8/8/4k3/8/8/3RK3/8/8 w - - 0 1");
    CHECK(s.tree().setGame(other) == 0);
    think(s, other, 500);
    checkCounts(s.tree().root());
  }
  {  // a graphics card is never asked to do two things at once
    auto card = std::make_unique<Card>();
    Card* c = card.get();
    std::shared_ptr<Backend> b = guardGpu(std::move(card), nullptr, nullptr);
    CHECK(b->gpu && b->batch == 16 && b->name == "card");
    Searcher s(b, 12);
    CHECK(bool(think(s, Game(), 6000)));
    CHECK(c->overlaps == 0);
    checkCounts(s.tree().root());
  }
  {  // if it breaks down in the middle of a search, the processor takes over and the move still comes
    auto card = std::make_unique<Card>();
    card->failAt = 20;
    int spares = 0, notes = 0;
    std::shared_ptr<Backend> b = guardGpu(std::move(card), [&] { spares++; return std::unique_ptr<Backend>(new Flat); }, [&](const std::string&) { notes++; });
    Searcher s(b, 12);
    CHECK(bool(think(s, Game(), 6000)));
    CHECK(spares == 1 && notes == 1 && !b->gpu && b->batch == 8);
    checkCounts(s.tree().root());
    CHECK(bool(think(s, Game("8/8/4k3/8/8/3RK3/8/8 w - - 0 1"), 500)));
  }
  if (argc > 1) {
    BackendOptions o; o.weights = argv[1]; o.device = "cpu";
    std::shared_ptr<Backend> b = makeBackend(o);
    // the batch a position is evaluated in must not change its result
    std::vector<float> in(3 * kPlanes * 64), p(3 * kPolicySize), v(9), mm(3), p1(kPolicySize), v1(3), m1(1);
    const char* fens[] = {kStartFen, mates[1].fen, "8/8/4k3/8/8/3RK3/8/8 b - - 9 1"};
    for (int i = 0; i < 3; i++) encode(inputOf(Game(fens[i])), &in[size_t(i) * kPlanes * 64]);
    b->run(in.data(), 3, p.data(), v.data(), mm.data());
    for (int i = 0; i < 3; i++) {
      b->run(&in[size_t(i) * kPlanes * 64], 1, p1.data(), v1.data(), m1.data());
      for (int k = 0; k < kPolicySize; k++) if (std::abs(p1[size_t(k)] - p[size_t(i) * kPolicySize + size_t(k)]) > 0.01f) { CHECK(!"batch dependent"); break; }
    }
    Searcher s(b);
    Game g;
    for (int ply = 0; ply < 12; ply++) {  // timed moves are legal and on time
      std::atomic<bool> stop{false};
      Limits l; l.movetimeMs = 200;
      auto t0 = std::chrono::steady_clock::now();
      Move m = s.search(g, l, stop, nullptr);
      double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
      MoveList legal; g.pos().generate(legal);
      CHECK(legal.contains(m));
      if (ms > 260) printf("note: 200 ms move took %.0f ms\n", ms);
      CHECK(ms < 400);
      checkCounts(s.tree().root());
      g.push(m);
    }
    printf("game: %s\n", g.pos().fen().c_str());
  }
  puts(fails ? "TESTS FAILED" : "all search tests passed");
  return fails != 0;
}
