// Neural network inference behind a small interface.
#pragma once
#include <functional>
#include <memory>
#include <string>
#include <vector>

#include "encoding.h"

namespace nova {

class Backend {
 public:
  virtual ~Backend() = default;
  // planes: n * kPlanes * 64 floats. Outputs: policy logits n * kPolicySize, WDL logits n * 3,
  // moves left n (in hundreds of plies).
  virtual void run(const float* planes, int n, float* policy, float* wdl, float* moves) = 0;
  std::string name;
  int batch = 16;    // most efficient batch size
  bool gpu = false;
};

struct BackendOptions {
  std::string weights;          // .onnx file
  std::string device = "auto";  // auto, cpu, gpu
  int threads = 0;              // CPU threads, 0 = one per physical core
  int batch = 0;                // 0 = automatic
  std::function<void(const std::string&)> warn;  // told if the graphics card fails later on
};

// Throws std::runtime_error with a readable message on failure. log receives progress lines.
std::unique_ptr<Backend> makeBackend(const BackendOptions& o, std::vector<std::string>* log = nullptr);
// Makes a graphics card safe to use from the search: one evaluation at a time (DirectML breaks when
// two threads run the same session), and if the card fails, spare() takes over for good.
std::unique_ptr<Backend> guardGpu(std::unique_ptr<Backend> card, std::function<std::unique_ptr<Backend>()> spare,
                                  std::function<void(const std::string&)> warn);
std::string exeDir();

}  // namespace nova
