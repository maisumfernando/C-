// Speech to text: Parakeet (fast, 25 European languages) or Whisper (99 languages).
#pragma once

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

struct ggml_threadpool;
struct parakeet_context;
struct whisper_context;

namespace teclado {

struct AsrOptions {
    std::string language = "pt"; // Whisper only; Parakeet detects the language by itself
    std::string prompt;          // Whisper only
    int   beam      = 1;
    int   audio_ctx = 0;         // Whisper only: encoder frames (0 = the full 30 s window)
    bool  urgent    = true;
};

struct AsrResult {
    bool        ok      = false;
    bool        aborted = false;
    std::string text;
    std::string language;
};

class AsrModel {
public:
    enum Kind { WHISPER = 0, PARAKEET = 1 };

    static AsrModel * load(const std::string & path, Kind kind, int threads);
    ~AsrModel();

    /**
     * [ticket] identifies the request: abort(ticket) stops it (and every older one) even when it
     * arrives before the request has started.
     */
    AsrResult run(const float * pcm, int n, const AsrOptions & opt, int64_t ticket);
    void abort(int64_t ticket);

    Kind kind() const { return kind_; }

private:
    AsrModel() = default;
    static bool abort_cb(void * self);

    Kind                 kind_     = WHISPER;
    int                  threads_  = 1;
    whisper_context *    whisper_  = nullptr;
    parakeet_context *   parakeet_ = nullptr;
    ggml_threadpool *    pool_     = nullptr;
    ggml_threadpool *    pool1_    = nullptr;
    std::vector<float>   padded_;
    std::mutex           mutex_;
    std::atomic<int64_t> aborted_{0};
    std::atomic<int64_t> running_{0};
};

} // namespace teclado
