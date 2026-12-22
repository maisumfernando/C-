#include "cpu.h"

#include "log.h"

#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "ggml.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <set>
#include <string>
#include <unistd.h>

namespace teclado {

static bool read_line(const char * path, char * buf, size_t n) {
    FILE * f = fopen(path, "r");
    if (f == nullptr) return false;
    const bool ok = fgets(buf, (int) n, f) != nullptr;
    fclose(f);
    return ok;
}

static CpuPlan detect() {
    CpuPlan plan;
    const int n = std::max(1, (int) sysconf(_SC_NPROCESSORS_CONF));

    struct Core { int cpu; long khz; std::string siblings; };
    std::vector<Core> all;
    char path[128], buf[128];
    for (int i = 0; i < n; ++i) {
        Core c{i, 0, ""};
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i);
        if (read_line(path, buf, sizeof buf)) c.khz = atol(buf);
        if (c.khz == 0) {
            snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", i);
            if (read_line(path, buf, sizeof buf)) c.khz = atol(buf);
        }
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/topology/thread_siblings_list", i);
        if (read_line(path, buf, sizeof buf)) c.siblings = buf;
        if (c.siblings.empty()) c.siblings = "cpu" + std::to_string(i);
        all.push_back(c);
    }

    std::stable_sort(all.begin(), all.end(), [](const Core & a, const Core & b) { return a.khz > b.khz; });
    std::set<std::string> seen;
    for (const auto & c : all) {
        if (!seen.insert(c.siblings).second) continue; // second thread of a core already counted
        plan.cores.push_back(c.cpu);
        plan.max_khz.push_back(c.khz);
    }

    const long top = plan.max_khz.front();
    plan.fast = 0;
    for (long k : plan.max_khz) {
        // Little cores run at roughly half the speed of the big ones and hold everyone back.
        if (top <= 0 || k * 100 >= top * 70) plan.fast++;
    }
    if (top <= 0) plan.fast = (int) std::max<size_t>(1, plan.cores.size() / 2);
    plan.fast = std::clamp(plan.fast, 1, (int) plan.cores.size());
    // Every core equally fast and none to spare: one stays free for the screen and the microphone.
    // The threads of a model wait for each other, so a single one without a core stops them all.
    if (plan.fast == n && n > 2) plan.fast--;
    LOGI("cpu: %zu physical cores, %d fast (top %ld kHz)", plan.cores.size(), plan.fast, top);
    return plan;
}

const CpuPlan & cpu_plan() {
    static const CpuPlan plan = detect();
    return plan;
}

static void * cpu_proc(const char * name) {
    ggml_backend_dev_t dev = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    if (dev == nullptr) return nullptr;
    return ggml_backend_reg_get_proc_address(ggml_backend_dev_backend_reg(dev), name);
}

ggml_threadpool * pool_new(int n_threads) {
    auto * fn = (decltype(ggml_threadpool_new) *) cpu_proc("ggml_threadpool_new");
    if (fn == nullptr || n_threads < 1) return nullptr;
    ggml_threadpool_params p;
    ggml_threadpool_params_init(&p, n_threads);
    const auto & plan = cpu_plan();
    // Pinning only makes sense when the phone has different kinds of cores and we use the fast ones.
    const bool mixed = plan.max_khz.front() != plan.max_khz.back();
    if (mixed && n_threads <= (int) plan.cores.size()) {
        for (int i = 0; i < n_threads; ++i) {
            if (plan.cores[i] < GGML_MAX_N_THREADS) p.cpumask[plan.cores[i]] = true;
        }
    }
    p.strict_cpu = false; // the mask is enough; let the scheduler move threads inside it
    p.prio       = GGML_SCHED_PRIO_NORMAL;
    p.poll       = 50;
    return fn(&p);
}

void pool_free(ggml_threadpool * pool) {
    if (pool == nullptr) return;
    if (auto * fn = (decltype(ggml_threadpool_free) *) cpu_proc("ggml_threadpool_free")) fn(pool);
}

void pool_attach(ggml_backend * cpu_backend, ggml_threadpool * pool) {
    if (auto * fn = (decltype(ggml_backend_cpu_set_threadpool) *) cpu_proc("ggml_backend_cpu_set_threadpool")) {
        fn(cpu_backend, pool);
    }
}

void ComputeGate::enter(bool urgent) {
    std::unique_lock<std::mutex> lock(m_);
    if (urgent) {
        urgent_++;
        cv_.wait(lock, [&] { return !busy_; });
        urgent_--;
    } else {
        cv_.wait(lock, [&] { return !busy_ && urgent_ == 0; });
    }
    busy_ = true;
}

void ComputeGate::leave() {
    {
        std::lock_guard<std::mutex> lock(m_);
        busy_ = false;
    }
    cv_.notify_all();
}

ComputeGate & compute_gate() {
    static ComputeGate gate;
    return gate;
}

} // namespace teclado
