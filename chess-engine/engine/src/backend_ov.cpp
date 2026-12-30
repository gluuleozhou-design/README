// OpenVINO backend for self-play on Intel servers, where AMX makes it several times
// faster than ONNX Runtime. Only built with -DOPENVINO_DIR=...; the app does not need it.
#include <algorithm>
#include <memory>
#include <stdexcept>
#include <thread>

#include "backend.h"
#include "openvino/c/openvino.h"

namespace nova {
namespace {

void ok(ov_status_e s, const char* what) {
  if (s != ov_status_e::OK) throw std::runtime_error(std::string("OpenVINO: ") + what + ": " + ov_get_error_info(s));
}

// The network compiled for one fixed number of positions per call, one request per core.
class Block {
 public:
  Block(ov_core_t* core, const std::string& file, int threads, int positions) : size(positions) {
    const std::string n = std::to_string(threads);
    ok(ov_core_read_model(core, file.c_str(), nullptr, &model_), "read model");
    const int64_t dims[] = {size, kPlanes, 8, 8};
    ov_partial_shape_t shape;
    ok(ov_partial_shape_create_static(4, dims, &shape), "shape");
    ok(ov_model_reshape_single_input(model_, shape), "reshape");
    ov_partial_shape_free(&shape);
    // One stream per core, each working on its own block, scales best for large batches.
    ok(ov_core_compile_model(core, model_, "CPU", 4, &compiled_, "NUM_STREAMS", n.c_str(), "INFERENCE_NUM_THREADS", n.c_str()), "compile");
    for (int i = 0; i < threads; i++) {
      ov_infer_request_t* r = nullptr;
      ok(ov_compiled_model_create_infer_request(compiled_, &r), "request");
      Req q{r, nullptr, {}, 0, 0};
      q.in = data(true, r, 0);
      for (int k = 0; k < 3; k++) q.out[k] = data(false, r, size_t(k));
      reqs_.push_back(q);
    }
  }
  ~Block() {
    for (auto* t : tensors_) ov_tensor_free(t);
    for (auto& r : reqs_) ov_infer_request_free(r.r);
    if (compiled_) ov_compiled_model_free(compiled_);
    if (model_) ov_model_free(model_);
  }
  void start(const float* planes, int first, int count, float* policy, float* wdl, float* moves) {
    Req& q = reqs_[next_];
    next_ = (next_ + 1) % reqs_.size();
    collect(q, policy, wdl, moves);
    q.first = first, q.count = count;
    std::copy_n(planes + size_t(first) * kPlanes * 64, size_t(count) * kPlanes * 64, q.in);
    ok(ov_infer_request_start_async(q.r), "start");
  }
  void finish(float* policy, float* wdl, float* moves) {
    for (auto& q : reqs_) collect(q, policy, wdl, moves);
  }
  const int size;

 private:
  struct Req { ov_infer_request_t* r; float* in; float* out[3]; int first, count; };
  static void collect(Req& q, float* policy, float* wdl, float* moves) {
    if (!q.count) return;
    ok(ov_infer_request_wait(q.r), "infer");
    std::copy_n(q.out[0], size_t(q.count) * kPolicySize, policy + size_t(q.first) * kPolicySize);
    std::copy_n(q.out[1], q.count * 3, wdl + q.first * 3);
    std::copy_n(q.out[2], q.count, moves + q.first);
    q.count = 0;
  }
  float* data(bool input, ov_infer_request_t* r, size_t i) {
    ov_tensor_t* t = nullptr;
    ok(input ? ov_infer_request_get_input_tensor_by_index(r, i, &t) : ov_infer_request_get_output_tensor_by_index(r, i, &t), "tensor");
    tensors_.push_back(t);
    void* p = nullptr;
    ok(ov_tensor_data(t, &p), "tensor data");
    return static_cast<float*>(p);
  }
  ov_model_t* model_ = nullptr;
  ov_compiled_model_t* compiled_ = nullptr;
  std::vector<Req> reqs_;
  std::vector<ov_tensor_t*> tensors_;
  size_t next_ = 0;
};

// Full blocks for the bulk of a batch and small ones for the rest, so that small batches
// (the last few games of a match) do not pay for empty places.
class OvBackend : public Backend {
 public:
  OvBackend(const std::string& file, int threads, int chunk) {
    if (threads <= 0) threads = int(std::thread::hardware_concurrency());
    ok(ov_core_create(&core_), "start");
    full_ = std::make_unique<Block>(core_, file, threads, chunk);
    small_ = std::make_unique<Block>(core_, file, threads, 4);
    name = "OpenVINO CPU", batch = chunk * threads;
  }
  ~OvBackend() override {
    full_.reset(), small_.reset();
    if (core_) ov_core_free(core_);
  }
  void run(const float* planes, int n, float* policy, float* wdl, float* moves) override {
    for (int i = 0; i < n;) {
      Block& b = n - i > full_->size * 3 / 4 ? *full_ : *small_;
      const int count = std::min(b.size, n - i);
      b.start(planes, i, count, policy, wdl, moves);
      i += count;
    }
    full_->finish(policy, wdl, moves), small_->finish(policy, wdl, moves);
  }

 private:
  ov_core_t* core_ = nullptr;
  std::unique_ptr<Block> full_, small_;
};

}  // namespace

std::unique_ptr<Backend> makeOpenVino(const std::string& weights, int threads, int chunk) {
  return std::unique_ptr<Backend>(new OvBackend(weights, threads, chunk));
}

}  // namespace nova
