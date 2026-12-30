// ONNX Runtime backend: DirectML on Windows GPUs, optimised CPU kernels everywhere.
// The runtime library is loaded by full path so that Windows' own, older
// onnxruntime.dll is never picked up by accident.
#include <algorithm>
#include <chrono>
#include <mutex>
#include <stdexcept>
#include <thread>

#include "backend.h"
#include "onnxruntime_c_api.h"

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <dlfcn.h>
#include <unistd.h>
#endif

namespace nova {

std::string exeDir() {
#ifdef _WIN32
  wchar_t w[2048];
  DWORD n = GetModuleFileNameW(nullptr, w, 2048);
  char buf[8192];
  int m = WideCharToMultiByte(CP_UTF8, 0, w, int(n), buf, sizeof buf, nullptr, nullptr);
  std::string s(buf, size_t(m));
#else
  char buf[4096];
  ssize_t n = readlink("/proc/self/exe", buf, sizeof buf);
  std::string s(buf, n > 0 ? size_t(n) : 0);
#endif
  size_t i = s.find_last_of("/\\");
  return i == std::string::npos ? "." : s.substr(0, i);
}

namespace {

#ifdef _WIN32
std::wstring widen(const std::string& s) {
  int n = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, nullptr, 0);
  std::wstring w(size_t(n), 0);
  MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, &w[0], n);
  w.resize(size_t(n) - 1);
  return w;
}
#endif

bool fileExists(const std::string& p) {
#ifdef _WIN32
  return GetFileAttributesW(widen(p).c_str()) != INVALID_FILE_ATTRIBUTES;
#else
  return access(p.c_str(), R_OK) == 0;
#endif
}

struct Runtime {
  const OrtApi* api = nullptr;
  OrtEnv* env = nullptr;
  void* lib = nullptr;
  void* symbol(const char* n) const {
#ifdef _WIN32
    return reinterpret_cast<void*>(GetProcAddress(HMODULE(lib), n));
#else
    return dlsym(lib, n);
#endif
  }
};

void check(const OrtApi* api, OrtStatus* st) {
  if (!st) return;
  std::string m = api->GetErrorMessage(st);
  api->ReleaseStatus(st);
  throw std::runtime_error(m);
}

const Runtime& runtime() {
  static const Runtime rt = [] {
    Runtime r;
#ifdef _WIN32
    std::string path = exeDir() + "\\onnxruntime.dll";
    r.lib = LoadLibraryExW(widen(path).c_str(), nullptr, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!r.lib) throw std::runtime_error("cannot load " + path + " (error " + std::to_string(GetLastError()) + ")");
#else
    std::string path = exeDir() + "/libonnxruntime.so";
    r.lib = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!r.lib) throw std::runtime_error(dlerror());
#endif
    auto base = reinterpret_cast<const OrtApiBase*(ORT_API_CALL*)()>(r.symbol("OrtGetApiBase"));
    if (!base) throw std::runtime_error("OrtGetApiBase missing from " + path);
    r.api = base()->GetApi(ORT_API_VERSION);
    if (!r.api) throw std::runtime_error(std::string("ONNX Runtime ") + base()->GetVersionString() + " is too old");
    check(r.api, r.api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "nova", &r.env));
    return r;
  }();
  return rt;
}

class OrtBackend : public Backend {
 public:
  // dml < 0 selects the CPU; otherwise it is the DirectX adapter index.
  OrtBackend(const std::string& file, int dml, int threads, int fixedBatch) : api_(runtime().api), fixed_(dml >= 0 ? fixedBatch : 0) {
    OrtSessionOptions* so = nullptr;
    check(api_, api_->CreateSessionOptions(&so));
    std::unique_ptr<OrtSessionOptions, void (*)(OrtSessionOptions*)> guard(so, api_->ReleaseSessionOptions);
    check(api_, api_->SetSessionGraphOptimizationLevel(so, ORT_ENABLE_ALL));
    if (dml >= 0) {
      using AppendDml = OrtStatus*(ORT_API_CALL*)(OrtSessionOptions*, int);
      auto append = reinterpret_cast<AppendDml>(runtime().symbol("OrtSessionOptionsAppendExecutionProvider_DML"));
      if (!append) throw std::runtime_error("this build has no DirectML support");
      check(api_, api_->DisableMemPattern(so));
      check(api_, api_->SetSessionExecutionMode(so, ORT_SEQUENTIAL));
      check(api_, api_->AddFreeDimensionOverrideByName(so, "batch", fixed_));
      check(api_, append(so, dml));
      gpu = true;
      name = "DirectML adapter " + std::to_string(dml);
      batch = fixed_;
    } else {
      check(api_, api_->SetIntraOpNumThreads(so, threads));
      name = "CPU";
      batch = 16;
    }
#ifdef _WIN32
    check(api_, api_->CreateSession(runtime().env, widen(file).c_str(), so, &session_));
#else
    check(api_, api_->CreateSession(runtime().env, file.c_str(), so, &session_));
#endif
    check(api_, api_->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mem_));
    if (fixed_) padIn_.resize(size_t(fixed_) * kPlanes * 64), padP_.resize(size_t(fixed_) * kPolicySize), padV_.resize(size_t(fixed_) * 4);
  }
  ~OrtBackend() override {
    if (mem_) api_->ReleaseMemoryInfo(mem_);
    if (session_) api_->ReleaseSession(session_);
  }

  void run(const float* planes, int n, float* policy, float* wdl, float* moves) override {
    if (!fixed_) return call(planes, n, policy, wdl, moves);
    for (int i = 0; i < n; i += fixed_) {  // the GPU graph has one compiled batch size
      const int k = std::min(fixed_, n - i);
      std::copy_n(planes + size_t(i) * kPlanes * 64, size_t(k) * kPlanes * 64, padIn_.data());
      call(padIn_.data(), fixed_, padP_.data(), padV_.data(), padV_.data() + size_t(fixed_) * 3);
      std::copy_n(padP_.data(), size_t(k) * kPolicySize, policy + size_t(i) * kPolicySize);
      std::copy_n(padV_.data(), k * 3, wdl + i * 3);
      std::copy_n(padV_.data() + size_t(fixed_) * 3, k, moves + i);
    }
  }

 private:
  void call(const float* planes, int n, float* policy, float* wdl, float* moves) {
    const int64_t in[] = {n, kPlanes, 8, 8}, p[] = {n, kPolicySize}, v[] = {n, 3}, m[] = {n, 1};
    OrtValue *input = nullptr, *out[3] = {};
    auto tensor = [&](const float* d, const int64_t* shape, size_t dims, OrtValue** o) {
      size_t count = 1;
      for (size_t i = 0; i < dims; i++) count *= size_t(shape[i]);
      check(api_, api_->CreateTensorWithDataAsOrtValue(mem_, const_cast<float*>(d), count * sizeof(float), shape, dims,
                                                       ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, o));
    };
    tensor(planes, in, 4, &input), tensor(policy, p, 2, &out[0]), tensor(wdl, v, 2, &out[1]), tensor(moves, m, 2, &out[2]);
    static const char* const inNames[] = {"planes"};
    static const char* const outNames[] = {"policy", "wdl", "moves"};
    OrtStatus* st = api_->Run(session_, nullptr, inNames, &input, 1, outNames, 3, out);
    api_->ReleaseValue(input);
    for (auto* o : out) api_->ReleaseValue(o);
    check(api_, st);
  }

  const OrtApi* api_;
  OrtSession* session_ = nullptr;
  OrtMemoryInfo* mem_ = nullptr;
  int fixed_;
  std::vector<float> padIn_, padP_, padV_;
};

class GuardedGpu : public Backend {
 public:
  GuardedGpu(std::unique_ptr<Backend> card, std::function<std::unique_ptr<Backend>()> spare, std::function<void(const std::string&)> warn)
      : now_(std::move(card)), spare_(std::move(spare)), warn_(std::move(warn)) { describe(); }

  void run(const float* planes, int n, float* policy, float* wdl, float* moves) override {
    std::lock_guard<std::mutex> one(mutex_);
    try {
      return now_->run(planes, n, policy, wdl, moves);
    } catch (const std::exception& e) {
      if (!spare_) throw;
      if (warn_) warn_("the graphics card failed, continuing on the processor (" + std::string(e.what()) + ")");
    }
    now_.release();  // cleaning up after a failed driver can hang or crash, so its memory is left alone
    now_ = spare_();
    spare_ = nullptr;
    describe();
    now_->run(planes, n, policy, wdl, moves);
  }

 private:
  void describe() { name = now_->name, batch = now_->batch, gpu = now_->gpu; }
  std::mutex mutex_;
  std::unique_ptr<Backend> now_;
  std::function<std::unique_ptr<Backend>()> spare_;
  std::function<void(const std::string&)> warn_;
};

double positionsPerSecond(Backend& b) {
  const int n = b.batch;
  std::vector<float> in(size_t(n) * kPlanes * 64, 0.5f), p(size_t(n) * kPolicySize), v(size_t(n) * 3), m(n);
  using clock = std::chrono::steady_clock;
  b.run(in.data(), n, p.data(), v.data(), m.data());  // warm-up compiles kernels
  auto t0 = clock::now();
  int k = 0;
  double dt = 0;
  do {
    b.run(in.data(), n, p.data(), v.data(), m.data()), k++;
    dt = std::chrono::duration<double>(clock::now() - t0).count();
  } while (dt < 0.12);
  return n * k / dt;
}

}  // namespace

std::unique_ptr<Backend> guardGpu(std::unique_ptr<Backend> card, std::function<std::unique_ptr<Backend>()> spare,
                                  std::function<void(const std::string&)> warn) {
  return std::unique_ptr<Backend>(new GuardedGpu(std::move(card), std::move(spare), std::move(warn)));
}

#ifdef NOVA_OPENVINO
std::unique_ptr<Backend> makeOpenVino(const std::string& weights, int threads, int chunk);
#endif

std::unique_ptr<Backend> makeBackend(const BackendOptions& o, std::vector<std::string>* log) {
#ifdef NOVA_OPENVINO
  if (o.device == "openvino") return makeOpenVino(o.weights, o.threads, 8);
#endif
  auto say = [&](const std::string& s) { if (log) log->push_back(s); };
  std::unique_ptr<Backend> best;
  double bestSpeed = 0;
  std::string lastError = "no usable device";
  auto consider = [&](int dml, const std::string& file, const char* note = "") {
    try {
      std::unique_ptr<Backend> b(new OrtBackend(file, dml, o.threads, o.batch ? o.batch : 64));
      b->name += note;
      if (dml < 0 && o.batch) b->batch = o.batch;
      double s = positionsPerSecond(*b);
      say(b->name + ": " + std::to_string(int(s)) + " positions/s");
      if (s > bestSpeed) bestSpeed = s, best = std::move(b);
    } catch (const std::exception& e) {
      lastError = e.what();
      say((dml < 0 ? std::string("CPU") : "DirectML adapter " + std::to_string(dml)) + " unavailable: " + lastError.substr(0, 160));
    }
  };
#ifdef _WIN32
  if (o.device != "cpu") for (int i = 0; i < 2; i++) consider(i, o.weights);
#endif
  if (o.device != "gpu" || !best) {
    consider(-1, o.weights);
    // name.onnx may come with name-int8.onnx: nearly identical play, usually much faster on processors.
    const size_t dot = o.weights.rfind(".onnx");
    const std::string small = dot == std::string::npos ? "" : o.weights.substr(0, dot) + "-int8.onnx";
    if (!small.empty() && fileExists(small)) consider(-1, small, " (int8)");
  }
  if (!best) throw std::runtime_error(lastError);
  say("using " + best->name);
  if (best->gpu) {
    BackendOptions cpu = o;
    cpu.device = "cpu";
    best = guardGpu(std::move(best), [cpu] { return makeBackend(cpu); }, o.warn);
  }
  return best;
}

}  // namespace nova
