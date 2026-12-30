// Converts Leela Chess Zero V6 training archives (.tar of .gz games) into shuffled Records.
//   convert <in.tar> <out.bin> <keep-fraction> <seed>
#include <zlib.h>

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <random>
#include <vector>

#include "record.h"
using namespace nova;

#pragma pack(push, 1)
struct V6 {
  uint32_t version, input_format;
  float prob[1858];
  uint64_t planes[104];
  uint8_t us_ooo, us_oo, them_ooo, them_oo, stm_or_ep, rule50, invariance, dep_result;
  float root_q, best_q, root_d, best_d, root_m, best_m, plies_left, result_q, result_d;
  float played_q, played_d, played_m, orig_q, orig_d, orig_m;
  uint32_t visits;
  uint16_t played_idx, best_idx;
  float policy_kld;
  uint32_t reserved;
};
#pragma pack(pop)
static_assert(sizeof(V6) == 8356, "V6 layout");

static std::vector<Move> leelaMoves() {  // Leela's 1858-move ordering
  std::vector<Move> v;
  for (int f = 0; f < 64; f++) {
    Bitboard b = queenAttacks(f, 0) | KnightAttacks[f];
    while (b) v.push_back(Move(f, popLsb(b)));
  }
  for (int f = 0; f < 8; f++)
    for (int t = std::max(0, f - 1); t <= std::min(7, f + 1); t++)
      for (int p : {QUEEN, ROOK, BISHOP}) v.push_back(Move(48 + f, 56 + t, p));
  return v;
}

static Bitboard mirrorFiles(Bitboard b) {  // Leela stores each rank with h1 as the lowest bit
  b = ((b >> 1) & 0x5555555555555555ULL) | ((b & 0x5555555555555555ULL) << 1);
  b = ((b >> 2) & 0x3333333333333333ULL) | ((b & 0x3333333333333333ULL) << 2);
  return ((b >> 4) & 0x0F0F0F0F0F0F0F0FULL) | ((b & 0x0F0F0F0F0F0F0F0FULL) << 4);
}

static bool convert(const V6& v, const std::vector<Move>& table, Record& r) {
  if (v.version != 6 || v.input_format != 1) return false;
  InputState in;
  memset(in.frame, 0, sizeof in.frame);
  for (int i = 0; i < kHistory; i++) {
    Bitboard any = 0;
    for (int k = 0; k < 12; k++) any |= in.frame[i].bb[k / 6][k % 6] = mirrorFiles(v.planes[i * 13 + k]);
    if (!any) break;
    if (v.planes[i * 13 + 12]) in.reps |= uint8_t(1 << i);
    in.frames++;
  }
  if (!in.frames) return false;
  in.castling = uint8_t((v.us_oo ? 1 : 0) | (v.us_ooo ? 2 : 0) | (v.them_oo ? 4 : 0) | (v.them_ooo ? 8 : 0));
  in.rule50 = std::min<uint8_t>(v.rule50, 100);
  if (in.frames > 1) {  // en passant shows up only as a double push between frames
    Bitboard now = in.frame[0].bb[1][PAWN], before = in.frame[1].bb[1][PAWN];
    Bitboard pushed = now & ~before & rankBB(4), left = before & ~now & rankBB(6);
    if (popcount(pushed) == 1 && left == pushed << 16) in.ep = int8_t(lsb(pushed) + 8);
  }
  Position p = positionOf(in);
  if (popcount(p.pieces(0, KING)) != 1 || popcount(p.pieces(1, KING)) != 1) return false;
  // Chess960 set-ups: castling there follows different rules, so leave them out.
  if ((in.castling & 3) && !(p.pieces(0, KING) & bit(4))) return false;
  if ((in.castling & 12) && !(p.pieces(1, KING) & bit(60))) return false;
  p.normalizeEp();
  in.ep = p.ep;
  MoveList legal;
  p.generate(legal);

  std::vector<std::pair<float, uint16_t>> mv;
  float sum = 0;
  int listed = 0;
  for (int i = 0; i < 1858; i++) {
    if (!(v.prob[i] >= 0)) continue;
    listed++;
    Move m = table[i];
    if (p.type[KING] & p.color[0] & bit(m.from()) && m.from() == 4 && (p.pieces(0, ROOK) & bit(m.to())))
      m = Move(4, m.to() == 7 ? 6 : 2);
    if (!m.promo() && rankOf(m.to()) == 7 && (p.pieces(0, PAWN) & bit(m.from()))) m = Move(m.from(), m.to(), KNIGHT);
    if (!legal.contains(m)) return false;
    if (v.prob[i] > 0) mv.push_back({v.prob[i], uint16_t(policyIndex(m, WHITE))}), sum += v.prob[i];
  }
  if (listed != legal.n || mv.empty()) return false;  // rules must agree exactly
  std::sort(mv.rbegin(), mv.rend());
  if (mv.size() > size_t(kRecordMoves)) mv.resize(kRecordMoves);

  memset(&r, 0, sizeof r);
  packInput(in, r);
  r.nMoves = uint8_t(mv.size());
  for (size_t i = 0; i < mv.size(); i++) r.moves[i] = {mv[i].second, uint16_t(std::lround(mv[i].first / sum * 65535))};
  if (!std::isfinite(v.best_q) || !std::isfinite(v.best_d) || !std::isfinite(v.plies_left)) return false;
  r.q = v.best_q, r.d = v.best_d;
  r.result = int8_t(std::lround(v.result_q));
  r.pliesLeft = uint16_t(std::min(std::max(v.plies_left, 0.0f), 1000.0f));
  return true;
}

int main(int argc, char** argv) {
  if (argc != 5) return fprintf(stderr, "usage: convert in.tar out.bin keep seed\n"), 2;
  initBitboards();
  const auto table = leelaMoves();
  if (table.size() != 1858) return fprintf(stderr, "move table is %zu\n", table.size()), 1;
  FILE* f = fopen(argv[1], "rb");
  if (!f) return perror(argv[1]), 1;
  const double keep = atof(argv[3]);
  std::mt19937_64 rng(strtoull(argv[4], nullptr, 10));
  std::uniform_real_distribution<double> uni(0, 1);
  std::vector<Record> out;
  std::vector<uint8_t> gz, raw;
  size_t games = 0, seen = 0, bad = 0, broken = 0;
  char h[512];
  while (fread(h, 1, 512, f) == 512 && h[0]) {
    size_t size = strtoull(std::string(h + 124, 12).c_str(), nullptr, 8);
    gz.resize((size + 511) / 512 * 512);
    if (fread(gz.data(), 1, gz.size(), f) != gz.size()) break;
    if ((h[156] != '0' && h[156] != 0) || size < 20) continue;
    uint32_t len;
    memcpy(&len, gz.data() + size - 4, 4);
    if (len % sizeof(V6) || len > (64u << 20)) { broken++; continue; }
    raw.resize(len);
    z_stream z{};
    inflateInit2(&z, 31);
    z.next_in = gz.data(), z.avail_in = uInt(size), z.next_out = raw.data(), z.avail_out = len;
    int rc = inflate(&z, Z_FINISH);
    inflateEnd(&z);
    if (rc != Z_STREAM_END) { broken++; continue; }
    games++;
    const V6* v = reinterpret_cast<const V6*>(raw.data());
    for (size_t i = 0, n = len / sizeof(V6); i < n; i++) {
      if (uni(rng) >= keep) continue;
      Record r;
      seen++;
      if (convert(v[i], table, r)) out.push_back(r); else bad++;
    }
  }
  fclose(f);
  std::shuffle(out.begin(), out.end(), rng);
  std::string tmp = std::string(argv[2]) + ".tmp";
  FILE* o = fopen(tmp.c_str(), "wb");
  if (!o || fwrite(out.data(), sizeof(Record), out.size(), o) != out.size() || fclose(o)) return perror(argv[2]), 1;
  remove(argv[2]);  // Windows will not rename over an existing file
  if (rename(tmp.c_str(), argv[2])) return perror(argv[2]), 1;
  printf("%s: games %zu, sampled %zu, written %zu, rejected %zu, unreadable %zu\n", argv[1], games, seen, out.size(), bad, broken);
}
