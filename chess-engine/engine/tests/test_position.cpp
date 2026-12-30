// Move generator checks against published perft counts, plus draw rules.
#include <cstdio>
#include <cstdlib>
#include "../src/position.h"
using namespace nova;
static int fails = 0;
#define CHECK(c) do { if (!(c)) { printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); fails++; } } while (0)

static void checkKeys(const Position& p, int d) {
  CHECK(p.key == p.computeKey());
  if (!d) return;
  MoveList l; p.generate(l);
  for (auto m : l) { Position q = p; q.make(m); checkKeys(q, d - 1); }
}

int main() {
  initBitboards();
  struct { const char* fen; int depth; uint64_t n; } t[] = {
    {kStartFen, 5, 4865609},
    {"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 4, 4085603},
    {"8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 6, 11030083},
    {"r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 5, 15833292},
    {"r2q1rk1/pP1p2pp/Q4n2/bbp1p3/Np6/1B3NBn/pPPP1PPP/R3K2R b KQ - 0 1", 5, 15833292},
    {"rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 4, 2103487},
    {"r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 4, 3894594},
  };
  for (auto& x : t) {
    Position p; CHECK(p.setFen(x.fen));
    uint64_t n = perft(p, x.depth);
    printf("%s depth %d: %llu %s\n", x.fen, x.depth, (unsigned long long)n, n == x.n ? "ok" : "WRONG");
    CHECK(n == x.n);
    checkKeys(p, 3);
    Position q; CHECK(q.setFen(p.fen())); CHECK(q.key == p.key);
  }
  Game g;
  for (int i = 0; i < 2; i++)
    for (auto m : {"g1f3", "g8f6", "f3g1", "f6g8"}) { Move x = g.pos().parseUci(m); CHECK(bool(x)); g.push(x); }
  CHECK(g.repetitions() == 2);
  MoveList l; g.pos().generate(l);
  CHECK(g.result(l) == Result::DRAW);
  auto res = [](const char* f) { Game h(f); MoveList m; h.pos().generate(m); return h.result(m); };
  CHECK(res("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3") == Result::LOSS);
  CHECK(res("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1") == Result::DRAW);
  CHECK(res("8/8/4k3/8/8/3NK3/8/8 w - - 0 1") == Result::DRAW);
  CHECK(res("8/8/4k3/8/8/3RK3/8/8 w - - 100 1") == Result::DRAW);
  CHECK(res("8/8/4k3/8/8/3RK3/8/8 w - - 99 1") == Result::NONE);
  Position bad; CHECK(!bad.setFen("8/8/8/8/8/8/8/8 w - - 0 1")); CHECK(!bad.setFen("garbage"));
  puts(fails ? "TESTS FAILED" : "all position tests passed");
  return fails != 0;
}
