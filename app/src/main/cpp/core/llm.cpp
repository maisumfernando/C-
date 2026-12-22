#include "llm.h"

#include "copy_drafter.h"
#include "cpu.h"
#include "log.h"

#include "chat.h"
#include "common.h"
#include "llama.h"
#include "llama-ext.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <sys/stat.h>

namespace teclado {

using Tokens = std::vector<llama_token>;

namespace {
constexpr int kBatch      = 256; // largest prompt batch
constexpr int kWarmBatch  = 64;  // smaller while warming up, so speech can cut in
constexpr int kMaxDraft   = 11;  // 1 + 11 tokens: three rows of four for the matrix kernels
constexpr int kMtpDraft   = 3;
constexpr float kMtpMin   = 0.55f; // a doubtful guess costs more than it saves
constexpr int kSnapshotVersion = 4;

uint64_t fnv(uint64_t h, const void * data, size_t n) {
    const auto * p = static_cast<const uint8_t *>(data);
    for (size_t i = 0; i < n; ++i) h = (h ^ p[i]) * 1099511628211ull;
    return h;
}

double ms_since(int64_t t0) { return (ggml_time_us() - t0) / 1000.0; }
} // namespace

struct TextModel::Impl {
    // Declaration order matters: contexts are destroyed before the models they use.
    llama_model_ptr   model;
    llama_model_ptr   draft_model;
    llama_context_ptr ctx;
    llama_context_ptr draft_ctx;
    bool               mtp = false;  // the drafter is ready
    std::vector<float> mtp_state;    // hidden state of the last token accepted by the main model
    common_chat_templates_ptr tmpls;
    ggml_threadpool * pool = nullptr;
    int  n_ctx    = 0;
    bool rollback = true; // the memory can drop its last tokens (needed to verify drafts)
    std::string cache_dir;
    uint64_t    model_key = 0;

    Tokens               cached;          // tokens held in sequence 0
    Tokens               snapshot_tokens; // tokens covered by `snapshot`
    std::vector<uint8_t> snapshot;

    ~Impl() {
        if (ctx) llama_detach_threadpool(ctx.get());
        if (draft_ctx) llama_detach_threadpool(draft_ctx.get());
        draft_ctx.reset();
        ctx.reset();
        pool_free(pool);
    }

    llama_memory_t mem() const { return llama_get_memory(ctx.get()); }

    void clear() {
        llama_memory_clear(mem(), true);
        cached.clear();
    }

    bool render(const std::vector<Message> & msgs, bool generation, Tokens & out, std::vector<std::string> & stops) {
        common_chat_templates_inputs in;
        for (const auto & m : msgs) {
            common_chat_msg cm;
            cm.role    = m.role;
            cm.content = m.content;
            in.messages.push_back(std::move(cm));
        }
        in.add_generation_prompt = generation;
        in.enable_thinking       = false;
        in.add_bos               = true; // added by the tokenizer, not by the template text
        in.add_eos               = false;

        common_chat_params params;
        bool ok = false;
        for (int attempt = 0; attempt < 2 && !ok; ++attempt) {
            in.use_jinja = attempt == 0;
            try {
                params = common_chat_templates_apply(tmpls.get(), in);
                ok     = true;
            } catch (const std::exception & e) {
                LOGW("chat template failed: %s", e.what());
            }
        }
        if (!ok) return false;
        stops = params.additional_stops;
        const llama_vocab * vocab = llama_model_get_vocab(model.get());
        out.clear();
        bool first = true;
        for (const auto & part : params.prompt.parts) {
            if (part.text.empty()) continue;
            // Template text may hold special tokens; what the user wrote never does.
            const auto toks = common_tokenize(vocab, part.text, first, !part.is_input);
            out.insert(out.end(), toks.begin(), toks.end());
            first = false;
        }
        return !out.empty();
    }

    std::string snapshot_path(const Tokens & tokens) const {
        if (cache_dir.empty()) return "";
        const uint64_t h = fnv(model_key, tokens.data(), tokens.size() * sizeof(llama_token));
        char name[64];
        snprintf(name, sizeof name, "/instrucoes-%016llx.kv", (unsigned long long) h);
        return cache_dir + name;
    }

    bool restore_snapshot(const Tokens & tokens) {
        if (snapshot.empty() || snapshot_tokens.size() > tokens.size() ||
            !std::equal(snapshot_tokens.begin(), snapshot_tokens.end(), tokens.begin())) {
            return false;
        }
        clear();
        if (llama_state_seq_set_data(ctx.get(), snapshot.data(), snapshot.size(), 0) == 0) {
            clear();
            return false;
        }
        cached = snapshot_tokens;
        return true;
    }

    void keep_snapshot(const Tokens & tokens) {
        const size_t size = llama_state_seq_get_size(ctx.get(), 0);
        std::vector<uint8_t> state(size);
        if (size > 0 && llama_state_seq_get_data(ctx.get(), state.data(), size, 0) == size) {
            snapshot        = std::move(state);
            snapshot_tokens = tokens;
        }
    }

    bool load_from_disk(const Tokens & tokens) {
        const std::string path = snapshot_path(tokens);
        struct stat st {};
        if (path.empty() || stat(path.c_str(), &st) != 0) return false;
        clear();
        Tokens stored(tokens.size() + 8);
        size_t n = 0;
        const size_t read = llama_state_seq_load_file(ctx.get(), path.c_str(), 0, stored.data(), stored.size(), &n);
        stored.resize(std::min(n, stored.size()));
        if (read == 0 || stored != tokens) {
            clear();
            remove(path.c_str());
            return false;
        }
        cached = tokens;
        return true;
    }

    void save_to_disk(const Tokens & tokens) {
        const std::string path = snapshot_path(tokens);
        if (path.empty()) return;
        const std::string tmp = path + ".tmp";
        if (llama_state_seq_save_file(ctx.get(), tmp.c_str(), 0, tokens.data(), tokens.size()) == 0 ||
            rename(tmp.c_str(), path.c_str()) != 0) {
            remove(tmp.c_str());
        }
    }

    /** Makes the memory hold a prefix of [tokens]; returns how many are already evaluated. */
    size_t reuse(const Tokens & tokens) {
        size_t lcp = 0;
        while (lcp < cached.size() && lcp < tokens.size() && cached[lcp] == tokens[lcp]) ++lcp;
        if (lcp >= tokens.size()) lcp = tokens.size() - 1; // the last one is always evaluated for its logits
        if (snapshot_tokens.size() > lcp + 32 && snapshot_tokens.size() < tokens.size() && restore_snapshot(tokens)) {
            return cached.size();
        }
        if (lcp == cached.size()) return lcp;
        if (lcp > 0 && llama_memory_seq_rm(mem(), 0, (llama_pos) lcp, -1)) {
            cached.resize(lcp);
            return lcp;
        }
        if (snapshot_tokens.size() < tokens.size() && restore_snapshot(tokens)) return cached.size();
        clear();
        return 0;
    }

    bool decode(common_batch & batch) {
        return llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, batch.get()) == 0;
    }

    /** Remembers the main model's hidden state for row [i] of the batch just evaluated. */
    void keep_state(int i) {
        if (!mtp) return;
        const float * h = llama_get_embeddings_nextn_ith(ctx.get(), i);
        if (h != nullptr) mtp_state.assign(h, h + llama_model_n_embd_out(model.get()));
    }

    /**
     * Asks the companion model for the tokens after [last], which will sit at position [pos]. It
     * shares the main model's memory, so it costs a small fraction of a real step.
     */
    void draft_mtp(llama_token last, llama_pos pos, int limit, Tokens & out) {
        if (!mtp || mtp_state.empty()) return;
        llama_context * dc = draft_ctx.get();
        const int n_vocab = llama_vocab_n_tokens(llama_model_get_vocab(draft_model.get()));
        std::vector<float> state = mtp_state;
        llama_token tok = last;
        common_batch batch(dc);
        for (int i = 0; i < limit; ++i) {
            batch.clear();
            const int32_t idx = batch.add(tok, pos, 0, true); // every guess uses the same position
            batch.set_embd_state(idx, {state.data(), 1, state.size()});
            if (llama_process(dc, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) break;
            const float * logits = llama_get_logits_ith(dc, idx);
            const float * h      = llama_get_embeddings_nextn_ith(dc, idx);
            if (logits == nullptr || h == nullptr) break;
            const float * best = std::max_element(logits, logits + n_vocab);
            float sum = 0;
            for (int j = 0; j < n_vocab; ++j) {
                const float d = logits[j] - *best;
                if (d > -12.0f) sum += std::exp(d);
            }
            if (1.0f / sum < kMtpMin) break;
            tok = (llama_token) (best - logits);
            out.push_back(tok);
            state.assign(h, h + state.size());
        }
    }

    /** Evaluates tokens[from, to) without asking for logits. */
    bool feed(const Tokens & tokens, size_t from, size_t to, int step, bool urgent, const std::function<bool()> & stop) {
        common_batch batch(ctx.get());
        for (size_t i = from; i < to; i += step) {
            if (stop()) return false;
            const size_t end = std::min(to, i + (size_t) step);
            batch.clear();
            for (size_t j = i; j < end; ++j) batch.add(tokens[j], (llama_pos) j, 0, false);
            GateLock gate(urgent);
            if (!decode(batch)) return false;
            cached.insert(cached.end(), tokens.begin() + (long) i, tokens.begin() + (long) end);
        }
        return true;
    }
};

TextModel::TextModel() : p_(new Impl()) {}

TextModel::~TextModel() {
    abort(INT64_MAX);
    std::lock_guard<std::mutex> lock(mutex_);
    p_.reset();
}

bool TextModel::abort_cb(void * self) {
    auto * m = static_cast<TextModel *>(self);
    return m->aborted_.load(std::memory_order_relaxed) >= m->running_.load(std::memory_order_relaxed);
}

void TextModel::abort(int64_t ticket) {
    int64_t cur = aborted_.load();
    while (cur < ticket && !aborted_.compare_exchange_weak(cur, ticket)) {}
}

TextModel * TextModel::load(const std::string & model, const std::string & drafter, const std::string & cache_dir,
                            int n_ctx, int threads) {
    std::unique_ptr<TextModel> self(new TextModel());
    Impl & p = *self->p_;
    self->running_ = 1; // nothing to abort while loading

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    p.model.reset(llama_model_load_from_file(model.c_str(), mp));
    if (!p.model) {
        LOGE("llm: failed to load the model");
        return nullptr;
    }

    llama_context_params cp = llama_context_default_params();
    const int trained = llama_model_n_ctx_train(p.model.get());
    cp.n_ctx           = (uint32_t) (trained > 0 ? std::min(n_ctx, trained) : n_ctx);
    cp.n_batch         = kBatch;
    cp.n_ubatch        = kBatch;
    cp.n_seq_max       = 1;
    cp.n_rs_seq        = kMaxDraft + 1; // lets recurrent models undo rejected drafts
    // Logits for a few tokens only. The default reserves them for the whole batch, which costs
    // hundreds of megabytes with a 262 k vocabulary.
    cp.n_outputs_max   = kMaxDraft + 1;
    cp.n_threads       = threads;
    cp.n_threads_batch = threads;
    cp.no_perf         = true;
    // On the CPU flash attention halves the reading speed once the context is long (67 → 35 tok/s
    // with 1000 tokens in our measurements) and gains almost nothing while writing.
    cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
    cp.abort_callback      = abort_cb;
    cp.abort_callback_data = self.get();
    p.ctx.reset(llama_init_from_model(p.model.get(), cp));
    if (!p.ctx) {
        LOGE("llm: failed to create the context");
        return nullptr;
    }
    p.n_ctx     = (int) llama_n_ctx(p.ctx.get());
    p.cache_dir = cache_dir;
    p.pool      = pool_new(threads);
    if (p.pool) llama_attach_threadpool(p.ctx.get(), p.pool, p.pool);
    try {
        p.tmpls = common_chat_templates_init(p.model.get(), "");
    } catch (const std::exception & e) {
        LOGE("llm: chat template init failed: %s", e.what());
        return nullptr;
    }
    p.rollback = common_context_can_seq_rm(p.ctx.get()) != COMMON_CONTEXT_SEQ_RM_TYPE_FULL &&
                 common_context_can_seq_rm(p.ctx.get()) != COMMON_CONTEXT_SEQ_RM_TYPE_NO;
    p.clear();

    // The saved instructions are only valid for this exact file and engine layout.
    struct stat st {};
    if (stat(model.c_str(), &st) == 0) {
        const int64_t parts[] = {(int64_t) st.st_size, (int64_t) st.st_mtime, p.n_ctx, kSnapshotVersion, LLAMA_STATE_SEQ_VERSION};
        p.model_key = fnv(14695981039346656037ull, parts, sizeof parts);
        p.model_key = fnv(p.model_key, model.data(), model.size());
    }

    if (!drafter.empty() && p.rollback) {
        p.draft_model.reset(llama_model_load_from_file(drafter.c_str(), mp));
        if (p.draft_model) {
            llama_context_params dp = cp;
            dp.ctx_type      = LLAMA_CONTEXT_TYPE_MTP;
            dp.ctx_other     = p.ctx.get();
            dp.n_ctx         = (uint32_t) p.n_ctx;
            dp.n_rs_seq      = 0;
            dp.n_batch       = 32;
            dp.n_ubatch      = 32;
            dp.n_outputs_max = 1;
            dp.n_outputs_max_per_seq = 1;
            p.draft_ctx.reset(llama_init_from_model(p.draft_model.get(), dp));
        }
        // Only companions that read the main model's memory are supported (Gemma 4).
        if (p.draft_ctx && llama_get_ctx_other(p.draft_ctx.get()) == p.ctx.get() &&
            llama_model_n_embd_out(p.draft_model.get()) == llama_model_n_embd_out(p.model.get())) {
            if (p.pool) llama_attach_threadpool(p.draft_ctx.get(), p.pool, p.pool);
            llama_set_embeddings_nextn(p.ctx.get(), true, /*masked*/ true);
            llama_set_embeddings_nextn(p.draft_ctx.get(), true, /*masked*/ true);
            p.mtp = true;
        } else {
            LOGW("llm: drafter ignored");
            p.draft_ctx.reset();
            p.draft_model.reset();
        }
    }
    LOGI("llm: ready (n_ctx=%d, threads=%d, rollback=%d, drafter=%d)", p.n_ctx, threads, p.rollback, (int) p.mtp);
    return self.release();
}

int TextModel::count_tokens(const std::string & text) {
    return (int) common_tokenize(llama_model_get_vocab(p_->model.get()), text, false, false).size();
}

int TextModel::warmup(const std::vector<Message> & messages, int64_t ticket) {
    std::lock_guard<std::mutex> lock(mutex_);
    running_ = ticket;
    if (abort_cb(this)) return 0;
    Impl & p = *p_;

    Tokens tokens;
    std::vector<std::string> stops;
    if (!p.render(messages, false, tokens, stops)) return 0;
    if ((int) tokens.size() >= p.n_ctx / 2) return 0;
    if (p.snapshot_tokens == tokens && !p.snapshot.empty()) return 2;
    {
        GateLock gate(false);
        if (p.load_from_disk(tokens)) {
            p.keep_snapshot(tokens);
            return 3;
        }
    }
    const size_t from = tokens.size() > 1 ? std::min(p.reuse(tokens), tokens.size()) : 0;
    if (!p.feed(tokens, from, tokens.size(), kWarmBatch, false, [&] { return abort_cb(this); })) {
        p.clear();
        return 0;
    }
    p.keep_snapshot(tokens);
    p.save_to_disk(tokens);
    return 1;
}

bool TextModel::generate(const std::vector<Message> & messages, const std::string & source, int max_tokens, int64_t ticket,
                         const std::function<bool(const std::string &)> & on_text, std::string & out, bool & aborted) {
    std::lock_guard<std::mutex> lock(mutex_);
    out.clear();
    stats_   = LlmStats();
    running_ = ticket;
    aborted  = abort_cb(this);
    if (aborted) return true;
    Impl & p = *p_;
    llama_context *     ctx   = p.ctx.get();
    const llama_vocab * vocab = llama_model_get_vocab(p.model.get());
    const int           n_vocab = llama_vocab_n_tokens(vocab);

    Tokens tokens;
    std::vector<std::string> stops;
    if (!p.render(messages, true, tokens, stops)) return false;
    const int room = p.n_ctx - (int) tokens.size() - kMaxDraft - 4;
    if (room < 16) {
        LOGW("llm: prompt too long (%zu tokens)", tokens.size());
        return false;
    }
    const int budget = std::min(max_tokens, room);

    auto fail = [&] {
        // An interrupted evaluation leaves the memory in an unknown state.
        p.clear();
        aborted = abort_cb(this);
        return aborted;
    };

    // Everything but the last token, which is evaluated together with the first draft.
    const int64_t t_prompt = ggml_time_us();
    const size_t  from     = p.reuse(tokens);
    stats_.prompt_tokens   = (int) tokens.size();
    stats_.prompt_eval     = (int) (tokens.size() - from);
    if (!p.feed(tokens, from, tokens.size() - 1, kBatch, false, [&] { return abort_cb(this); })) return fail();
    stats_.prompt_ms = ms_since(t_prompt);

    auto piece_of = [&](llama_token t) { return common_token_to_piece(ctx, t, false); };
    const bool mtp = use_drafter && p.mtp;
    p.mtp_state.clear();
    // The companion model guesses better than copying (73% against 46% accepted when mixed), so
    // copying from the source is only for models that have no companion.
    CopyDrafter copy;
    if (use_copy && !mtp && p.rollback && !source.empty()) {
        // Tokenized as it appears in the prompt: right after a line break.
        copy.set_source(common_tokenize(vocab, source, false, false), piece_of);
    }

    const int64_t t_out = ggml_time_us();
    llama_token   last  = tokens.back();
    std::string   pending; // bytes not delivered yet (incomplete character or possible stop text)
    common_batch  batch(ctx);
    Tokens        draft;
    bool          done = false;

    while (!done && stats_.output_tokens < budget) {
        if (abort_cb(this)) return fail();
        const int left = budget - stats_.output_tokens - 1;

        draft.clear();
        bool from_copy = false;
        if (left > 0 && p.rollback) {
            draft     = copy.propose(std::min(left, kMaxDraft));
            from_copy = !draft.empty();
        }

        GateLock gate(false);
        if (draft.empty() && mtp && left > 0) {
            p.draft_mtp(last, (llama_pos) p.cached.size(), std::min(left, kMtpDraft), draft);
        }

        const llama_pos pos = (llama_pos) p.cached.size();
        batch.clear();
        batch.add(last, pos, 0, true);
        for (size_t i = 0; i < draft.size(); ++i) batch.add(draft[i], pos + 1 + (llama_pos) i, 0, true);
        if (!p.decode(batch)) return fail();
        stats_.steps++;
        stats_.drafted += (int) draft.size();
        p.cached.push_back(last);

        size_t accepted = 0;
        for (size_t i = 0; i <= draft.size(); ++i) {
            const float * logits = llama_get_logits_ith(ctx, (int32_t) i);
            if (logits == nullptr) return fail();
            const llama_token tok = (llama_token) (std::max_element(logits, logits + n_vocab) - logits);

            if (llama_vocab_is_eog(vocab, tok)) {
                done = true;
                break;
            }
            const std::string piece = piece_of(tok);
            out += piece;
            pending += piece;
            stats_.output_tokens++;
            last = tok;
            copy.accept(tok, piece);

            for (const auto & s : stops) {
                if (!s.empty() && out.size() >= s.size() && out.compare(out.size() - s.size(), s.size(), s) == 0) {
                    out.resize(out.size() - s.size());
                    pending.clear();
                    done = true;
                    break;
                }
            }
            if (done || stats_.output_tokens >= budget) break;
            if (i < draft.size() && tok == draft[i]) {
                p.cached.push_back(tok);
                accepted++;
                continue;
            }
            break;
        }
        stats_.accepted += (int) accepted;
        if (from_copy) copy.feedback((int) draft.size(), (int) accepted);
        if (mtp) p.keep_state((int) accepted);
        // Drop the proposals the model did not agree with.
        if (accepted < draft.size() && !llama_memory_seq_rm(p.mem(), 0, (llama_pos) p.cached.size(), -1)) return fail();

        const size_t tail = incomplete_utf8_tail(pending);
        if (on_text && pending.size() > tail) {
            const std::string ready = pending.substr(0, pending.size() - tail);
            pending.erase(0, pending.size() - tail);
            if (!on_text(ready)) break;
        }
    }
    stats_.output_ms = ms_since(t_out);
    return true;
}

size_t incomplete_utf8_tail(const std::string & s) {
    const size_t n = s.size();
    for (size_t back = 1; back <= 3 && back <= n; ++back) {
        const auto c = static_cast<unsigned char>(s[n - back]);
        if ((c & 0xC0) == 0x80) continue; // continuation byte: keep looking for the first one
        size_t need = 0;
        if ((c & 0xE0) == 0xC0) need = 2;
        else if ((c & 0xF0) == 0xE0) need = 3;
        else if ((c & 0xF8) == 0xF0) need = 4;
        else return 0;
        return back < need ? back : 0;
    }
    return 0;
}

} // namespace teclado
