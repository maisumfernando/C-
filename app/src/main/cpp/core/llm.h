// Local language model (llama.cpp) that turns raw dictation into clean written text.
#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

struct ggml_threadpool;

namespace teclado {

struct Message {
    std::string role;
    std::string content;
};

struct LlmStats {
    int    prompt_tokens = 0; // whole prompt
    int    prompt_eval   = 0; // how many of them had to be computed (the rest came from the cache)
    double prompt_ms     = 0;
    int    output_tokens = 0;
    double output_ms     = 0;
    int    steps         = 0; // model evaluations; without drafting it equals output_tokens
    int    drafted       = 0;
    int    accepted      = 0;
};

class TextModel {
public:
    /**
     * [drafter] (optional) is the model's companion that guesses the next tokens.
     * [cache_dir] (optional) keeps the evaluated instructions between runs. They are the app's own
     * fixed prompts: nothing written or spoken by the user is ever saved there.
     */
    static TextModel * load(const std::string & model, const std::string & drafter, const std::string & cache_dir,
                            int n_ctx, int threads);
    ~TextModel();

    /** Leaves the fixed part of a conversation evaluated. 0 = failed, 1 = computed, 2 = from memory, 3 = from disk. */
    int warmup(const std::vector<Message> & messages, int64_t ticket);

    /**
     * Generates the answer. [source] is the text being rewritten: most of it reappears in the
     * answer, so stretches of it are proposed in advance and checked in a single evaluation. The
     * result is exactly the one the model would write token by token, only faster.
     * [on_text] receives complete UTF-8 pieces; returning false stops.
     * Returns false on failure. An aborted run returns true with [aborted] set.
     */
    bool generate(const std::vector<Message> & messages, const std::string & source, int max_tokens, int64_t ticket,
                  const std::function<bool(const std::string &)> & on_text, std::string & out, bool & aborted);

    int count_tokens(const std::string & text);
    void abort(int64_t ticket);
    const LlmStats & stats() const { return stats_; }

    /** For the bench: turn each source of drafts on or off. */
    bool use_copy   = true;
    bool use_drafter = true;

private:
    TextModel();
    struct Impl;
    std::unique_ptr<Impl> p_;
    LlmStats              stats_;
    std::mutex            mutex_;
    std::atomic<int64_t>  aborted_{0};
    std::atomic<int64_t>  running_{0};
    static bool abort_cb(void * self);
};

/** Bytes at the end of [s] that form an incomplete UTF-8 sequence. */
size_t incomplete_utf8_tail(const std::string & s);

} // namespace teclado
