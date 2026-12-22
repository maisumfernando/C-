#pragma once

#include "cpu.h"
#include "ggml.h"

#include <string>

struct parakeet_context;
struct whisper_context;

namespace teclado {
void parakeet_hook(parakeet_context * ctx, ggml_threadpool * pool, ggml_abort_callback abort_cb, void * abort_data);
bool parakeet_run(parakeet_context * ctx, const float * pcm, int n, int threads, int decode_threads,
                  ggml_threadpool * pool, ggml_threadpool * decode_pool, std::string & text);
void whisper_hook(whisper_context * ctx, ggml_threadpool * pool);
} // namespace teclado
