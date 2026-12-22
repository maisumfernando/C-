// whisper.cpp compiled together with a hook to attach our thread pool (see unit_parakeet.cpp).
#include "whisper.cpp"

#include "units.h"

namespace teclado {

void whisper_hook(whisper_context * ctx, ggml_threadpool * pool) {
    if (ctx == nullptr || ctx->state == nullptr) return;
    for (auto & backend : ctx->state->backends) pool_attach(backend, pool);
}

} // namespace teclado
