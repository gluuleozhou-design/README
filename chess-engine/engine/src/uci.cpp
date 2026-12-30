// UCI front end: lets the GUI, or any chess program, talk to the engine.
#include <cmath>
#include <cstdio>
#include <iostream>
#include <mutex>
#include <sstream>
#include <thread>

#include "mcts.h"
using namespace nova;

namespace {
std::mutex outMutex;
void say(const std::string& s) {
  std::lock_guard<std::mutex> l(outMutex);
  fputs((s + "\n").c_str(), stdout);
  fflush(stdout);
}

int centipawns(double q) { return int(std::lround(90 * std::tan(1.5637541897 * std::max(-1.0, std::min(1.0, q))))); }

struct Engine {
  BackendOptions opt;
  std::shared_ptr<Backend> backend;
  std::unique_ptr<Searcher> searcher;
  Game game;
  std::thread worker;
  std::atomic<bool> stop{false};
  SearchParams params;
  int64_t overhead = 30;

  ~Engine() { halt(); }
  void halt() { stop = true; if (worker.joinable()) worker.join(); }
  bool ready() {
    if (searcher) return true;
    std::vector<std::string> log;
    try {
      if (opt.weights.empty()) opt.weights = exeDir() + "/nova.onnx";
      opt.warn = [](const std::string& s) { say("info string " + s); };
      backend = makeBackend(opt, &log);
      searcher.reset(new Searcher(backend));
    } catch (const std::exception& e) {
      for (auto& l : log) say("info string " + l);
      say(std::string("info string error: ") + e.what());
      return false;
    }
    for (auto& l : log) say("info string " + l);
    return true;
  }
  void go(const Limits& lim) {
    halt();
    if (!ready()) { say("bestmove 0000"); return; }
    stop = false;
    searcher->tree().params = params;
    searcher->overheadMs = overhead;
    worker = std::thread([this, lim] {
      try {
        Move m = searcher->search(game, lim, stop, [](const SearchInfo& i) {
          std::ostringstream s;
          s << "info depth " << i.depth << " nodes " << i.nodes << " time " << int(i.seconds * 1000) << " nps "
            << int(double(i.nodes) / std::max(i.seconds, 1e-3)) << " score ";
          if (i.mate) s << "mate " << i.mate; else s << "cp " << centipawns(i.q);
          s << " wdl " << int(500 * (1 - i.d + i.q)) << ' ' << int(1000 * i.d) << ' ' << int(500 * (1 - i.d - i.q)) << " pv";
          for (auto m : i.pv) s << ' ' << m.uci();
          say(s.str());
        });
        // An infinite search must not answer before it is told to stop.
        while (lim.infinite && !stop) std::this_thread::sleep_for(std::chrono::milliseconds(2));
        say("bestmove " + m.uci());
      } catch (const std::exception& e) {
        say(std::string("info string error: ") + e.what());
        say("bestmove 0000");
      }
    });
  }
};
}  // namespace

int main() {
  initBitboards();
  Engine e;
  std::string line;
  while (std::getline(std::cin, line)) {
    if (!line.empty() && line.back() == '\r') line.pop_back();
    std::istringstream ss(line);
    std::string cmd;
    ss >> cmd;
    if (cmd == "uci") {
      const SearchParams d;
      say("id name Nova\nid author Nova developers\n"
          "option name WeightsFile type string default <next to the engine>\n"
          "option name Device type combo default auto var auto var cpu var gpu var openvino\n"
          "option name Threads type spin default 0 min 0 max 256\n"
          "option name BatchSize type spin default 0 min 0 max 1024\n"
          "option name MoveOverhead type spin default 30 min 0 max 5000\n"
          "option name CPuct type string default " + std::to_string(d.cpuct) + "\n"
          "option name FpuReduction type string default " + std::to_string(d.fpuReduction) + "\n"
          "option name PolicyTemperature type string default " + std::to_string(d.policyTemp) + "\nuciok");
    } else if (cmd == "isready") {
      e.ready();
      say("readyok");
    } else if (cmd == "setoption") {
      std::string w, name, value;
      ss >> w;
      while (ss >> w && w != "value") name += (name.empty() ? "" : " ") + w;
      std::getline(ss >> std::ws, value);
      e.halt();
      bool reload = true;
      try {
        if (name == "WeightsFile") e.opt.weights = value;
        else if (name == "Device") e.opt.device = value;
        else if (name == "Threads") e.opt.threads = std::stoi(value);
        else if (name == "BatchSize") e.opt.batch = std::stoi(value);
        else {
          reload = false;
          if (name == "MoveOverhead") e.overhead = std::stoi(value);
          else if (name == "CPuct") e.params.cpuct = std::stof(value);
          else if (name == "FpuReduction") e.params.fpuReduction = std::stof(value);
          else if (name == "PolicyTemperature") e.params.policyTemp = std::max(0.1f, std::stof(value));
          else say("info string unknown option " + name);
        }
      } catch (const std::exception&) { say("info string bad value for " + name); }
      if (reload) e.searcher.reset(), e.backend.reset();
    } else if (cmd == "ucinewgame") {
      e.halt();
      if (e.searcher) e.searcher->newGame();
    } else if (cmd == "position") {
      e.halt();
      std::string w, fen;
      ss >> w;
      if (w == "startpos") { fen = kStartFen; ss >> w; }
      else while (ss >> w && w != "moves") fen += w + " ";
      Game g;
      if (!g.reset(fen)) { say("info string illegal position ignored"); continue; }
      while (ss >> w) {
        if (w == "moves") continue;
        Move m = g.pos().parseUci(w);
        if (!m) { say("info string illegal move " + w); break; }
        g.push(m);
      }
      e.game = g;
    } else if (cmd == "go") {
      Limits l;
      std::string w;
      int64_t t[2] = {-1, -1}, inc[2] = {0, 0};
      while (ss >> w) {
        if (w == "infinite") l.infinite = true;
        else if (w == "movetime") ss >> l.movetimeMs;
        else if (w == "nodes") ss >> l.nodes;
        else if (w == "wtime") ss >> t[0];
        else if (w == "btime") ss >> t[1];
        else if (w == "winc") ss >> inc[0];
        else if (w == "binc") ss >> inc[1];
        else if (w == "movestogo") ss >> l.movesToGo;
      }
      l.timeMs = t[e.game.pos().stm], l.incMs = inc[e.game.pos().stm];
      if (!l.movetimeMs && !l.nodes && l.timeMs < 0) l.infinite = true;
      e.go(l);
    } else if (cmd == "stop") {
      e.halt();
    } else if (cmd == "quit") {
      break;
    }
  }
}
