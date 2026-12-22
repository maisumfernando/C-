// CPU layout and thread pools shared by the speech and text engines.
#pragma once

#include <condition_variable>
#include <mutex>
#include <vector>

struct ggml_threadpool;
struct ggml_backend;

namespace teclado {

/**
 * One logical CPU per *physical* core, fastest first. Phones such as the Kirin 9020 run two
 * threads per big core: counting logical CPUs makes two inference threads fight over one core
 * while the others wait for them.
 */
struct CpuPlan {
    std::vector<int> cores;      // logical CPU ids, one per physical core, fastest first
    std::vector<long> max_khz;   // same order
    int fast = 1;                // how many of them are "big" (performance) cores
};

const CpuPlan & cpu_plan();

/** A persistent pool pinned to the fastest cores. Null when the CPU backend does not offer it. */
ggml_threadpool * pool_new(int n_threads);
void pool_free(ggml_threadpool * pool);
void pool_attach(ggml_backend * cpu_backend, ggml_threadpool * pool);

/**
 * Only one model computes at a time, and speech goes first: the reviser gives way between two
 * tokens as soon as there is audio waiting, so revising in the background never delays listening.
 */
class ComputeGate {
public:
    void enter(bool urgent);
    void leave();

private:
    std::mutex              m_;
    std::condition_variable cv_;
    bool                    busy_   = false;
    int                     urgent_ = 0;
};

ComputeGate & compute_gate();

struct GateLock {
    explicit GateLock(bool urgent) { compute_gate().enter(urgent); }
    ~GateLock() { compute_gate().leave(); }
    GateLock(const GateLock &) = delete;
    GateLock & operator=(const GateLock &) = delete;
};

} // namespace teclado
