// Neural network inference behind a small interface.
#pragma once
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
};

// Throws std::runtime_error with a readable message on failure. log receives progress lines.
std::unique_ptr<Backend> makeBackend(const BackendOptions& o, std::vector<std::string>* log = nullptr);
std::string exeDir();

}  // namespace nova
