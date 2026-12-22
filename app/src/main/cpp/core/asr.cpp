#include "asr.h"

#include "cpu.h"
#include "log.h"
#include "parakeet.h"
#include "units.h"
#include "whisper.h"

#include <algorithm>
#include <cstring>

namespace teclado {

static constexpr int kRate = 16000;

bool AsrModel::abort_cb(void * self) {
    auto * m = static_cast<AsrModel *>(self);
    return m->aborted_.load(std::memory_order_relaxed) >= m->running_.load(std::memory_order_relaxed);
}

AsrModel * AsrModel::load(const std::string & path, Kind kind, int threads) {
    auto * m = new AsrModel();
    m->kind_    = kind;
    m->threads_ = std::max(1, threads);
    m->pool_    = pool_new(m->threads_);
    if (kind == PARAKEET) {
        m->pool1_ = pool_new(1);
        parakeet_context_params p = parakeet_context_default_params();
        p.use_gpu = false;
        m->parakeet_ = parakeet_init_from_file_with_params(path.c_str(), p);
        if (m->parakeet_) parakeet_hook(m->parakeet_, m->pool_, abort_cb, m);
    } else {
        whisper_context_params p = whisper_context_default_params();
        p.use_gpu    = false;
        p.flash_attn = true;
        m->whisper_ = whisper_init_from_file_with_params(path.c_str(), p);
        if (m->whisper_) whisper_hook(m->whisper_, m->pool_);
    }
    if (m->parakeet_ == nullptr && m->whisper_ == nullptr) {
        LOGE("asr: failed to load the model");
        delete m;
        return nullptr;
    }
    return m;
}

AsrModel::~AsrModel() {
    abort(INT64_MAX);
    std::lock_guard<std::mutex> lock(mutex_);
    if (parakeet_) parakeet_free(parakeet_);
    if (whisper_) whisper_free(whisper_);
    pool_free(pool_);
    pool_free(pool1_);
}

void AsrModel::abort(int64_t ticket) {
    int64_t cur = aborted_.load();
    while (cur < ticket && !aborted_.compare_exchange_weak(cur, ticket)) {}
}

AsrResult AsrModel::run(const float * pcm, int n, const AsrOptions & opt, int64_t ticket) {
    AsrResult r;
    std::lock_guard<std::mutex> lock(mutex_);
    running_ = ticket;
    if (abort_cb(this)) {
        r.aborted = true;
        return r;
    }
    GateLock gate(opt.urgent);

    if (kind_ == PARAKEET) {
        // A little silence after the last word (the model needs to hear that it ended), rounded up to
        // whole seconds so the encoder graph is reused while a phrase grows.
        const int total = ((n + kRate * 4 / 10 + kRate - 1) / kRate) * kRate;
        padded_.assign(total, 0.0f);
        std::memcpy(padded_.data(), pcm, (size_t) n * sizeof(float));
        r.ok = parakeet_run(parakeet_, padded_.data(), total, threads_, 1, pool_, pool1_, r.text);
        std::fill(padded_.begin(), padded_.end(), 0.0f); // nothing said lingers in memory
        r.aborted = abort_cb(this);
        if (r.aborted) r.text.clear();
        return r;
    }

    const bool beam = opt.beam > 1;
    whisper_full_params p = whisper_full_default_params(beam ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    p.n_threads        = threads_;
    p.no_context       = true; // context is provided explicitly through the prompt
    p.no_timestamps    = true;
    p.print_special    = false;
    p.print_progress   = false;
    p.print_realtime   = false;
    p.print_timestamps = false;
    p.suppress_blank   = true;
    p.suppress_nst     = true;
    p.temperature      = 0.0f;
    p.temperature_inc  = 0.4f;
    p.no_speech_thold  = 0.6f;
    p.audio_ctx        = opt.audio_ctx;
    p.language         = opt.language.empty() ? "auto" : opt.language.c_str();
    p.initial_prompt   = opt.prompt.empty() ? nullptr : opt.prompt.c_str();
    p.carry_initial_prompt      = true;
    p.greedy.best_of            = 1;
    p.beam_search.beam_size     = beam ? opt.beam : 1;
    p.abort_callback            = abort_cb;
    p.abort_callback_user_data  = this;

    const int rc = whisper_full(whisper_, p, pcm, n);
    r.aborted = abort_cb(this);
    r.ok      = rc == 0;
    if (!r.ok || r.aborted) return r;

    const int segments = whisper_full_n_segments(whisper_);
    for (int i = 0; i < segments; ++i) {
        const char * seg = whisper_full_get_segment_text(whisper_, i);
        if (seg == nullptr) continue;
        // Almost certainly invented over silence.
        if (whisper_full_get_segment_no_speech_prob(whisper_, i) > 0.85f && std::strlen(seg) < 40) continue;
        r.text += seg;
    }
    const int lang = whisper_full_lang_id(whisper_);
    if (lang >= 0) r.language = whisper_lang_str(lang);
    return r;
}

} // namespace teclado
