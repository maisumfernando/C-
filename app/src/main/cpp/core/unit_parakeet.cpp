// parakeet.cpp compiled together with two hooks that its public API does not offer:
// attaching our thread pool (its decoder runs hundreds of tiny graphs per phrase, and without a
// pool every one of them would create and destroy threads) and stopping in the middle of a graph.
#include "parakeet.cpp"

#include "units.h"

namespace teclado {

void parakeet_hook(parakeet_context * ctx, ggml_threadpool * pool, ggml_abort_callback abort_cb, void * abort_data) {
    for (auto & backend : ctx->state->backends) {
        if (ggml_backend_dev_type(ggml_backend_get_device(backend)) != GGML_BACKEND_DEVICE_TYPE_CPU) continue;
        pool_attach(backend, pool);
        auto * reg = ggml_backend_dev_backend_reg(ggml_backend_get_device(backend));
        if (auto * fn = (ggml_backend_set_abort_callback_t) ggml_backend_reg_get_proc_address(reg, "ggml_backend_set_abort_callback")) {
            fn(backend, abort_cb, abort_data);
        }
    }
}

/** Same as parakeet_chunk(), but the decoder uses [decode_threads]: its graphs are too small to split. */
bool parakeet_run(parakeet_context * ctx, const float * pcm, int n, int threads, int decode_threads,
                  ggml_threadpool * pool, ggml_threadpool * decode_pool, std::string & text) {
    auto * st = ctx->state;
    parakeet_reset_state(st);
    st->result_all.clear();
    if (parakeet_pcm_to_mel_with_state(ctx, st, pcm, n, threads) != 0) return false;
    const int max_ctx = parakeet_n_audio_ctx(ctx);
    const int len     = parakeet_n_len_from_state(st);
    st->n_audio_ctx   = max_ctx > 0 ? std::min(len, max_ctx) : len;
    if (!parakeet_ensure_encode_sched(*ctx, *st, st->n_audio_ctx)) return false;

    for (auto & b : st->backends) pool_attach(b, pool);
    if (!parakeet_encode_internal(*ctx, *st, 0, threads, nullptr, nullptr)) return false;

    for (auto & b : st->backends) pool_attach(b, decode_pool);
    if (!parakeet_decode(*ctx, *st, st->batch, decode_threads, nullptr)) return false;

    text.clear();
    for (const auto id : st->decoded_tokens) {
        if (const char * piece = parakeet_token_to_str(ctx, id)) text += sentencepiece_piece_to_text(piece, text.empty());
    }
    return true;
}

} // namespace teclado
