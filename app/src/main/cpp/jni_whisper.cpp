// Speech recognition (core/asr) and streaming voice-activity detection (Silero VAD).

#include "jni_common.h"

#include "asr.h"
#include "whisper.h"

#include <mutex>
#include <string>
#include <vector>

using namespace teclado;

namespace {

struct VadHandle {
    whisper_vad_context * ctx = nullptr;
    std::mutex            mutex;
};

// 16 kHz mono: at most 11 minutes per call, 30 s per VAD call.
constexpr jint kMaxSamples    = 16000 * 60 * 11;
constexpr jint kMaxVadSamples = 16000 * 30;

} // namespace

#define NATIVE(name) Java_com_fernandogodinho_teclado_engine_NativeBridge_##name

extern "C" JNIEXPORT jlong JNICALL NATIVE(asrLoad)(JNIEnv * env, jobject, jstring jpath, jint kind, jint threads) {
    const auto k = kind == AsrModel::PARAKEET ? AsrModel::PARAKEET : AsrModel::WHISPER;
    return reinterpret_cast<jlong>(AsrModel::load(to_utf8(env, jpath), k, threads));
}

extern "C" JNIEXPORT void JNICALL NATIVE(asrFree)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<AsrModel *>(handle);
}

extern "C" JNIEXPORT void JNICALL NATIVE(asrAbort)(JNIEnv *, jobject, jlong handle, jlong ticket) {
    if (auto * m = reinterpret_cast<AsrModel *>(handle)) m->abort(ticket);
}

/** Transcribes 16 kHz mono float PCM. Returns {text, language}, or null when it failed or was stopped. */
extern "C" JNIEXPORT jobjectArray JNICALL NATIVE(asrRun)(
        JNIEnv * env, jobject, jlong handle, jfloatArray jsamples, jint offset, jint length,
        jstring jlanguage, jstring jprompt, jint beam, jint audio_ctx, jboolean urgent, jlong ticket) {
    auto * m = reinterpret_cast<AsrModel *>(handle);
    if (m == nullptr || jsamples == nullptr) return nullptr;
    // Validate the requested window before touching memory.
    const jsize available = env->GetArrayLength(jsamples);
    if (offset < 0 || length <= 0 || length > kMaxSamples || offset > available - length) {
        LOGE("asr: invalid audio window");
        return nullptr;
    }
    std::vector<float> pcm(static_cast<size_t>(length));
    env->GetFloatArrayRegion(jsamples, offset, length, pcm.data());
    if (env->ExceptionCheck()) return nullptr;

    AsrOptions opt;
    opt.language  = to_utf8(env, jlanguage);
    opt.prompt    = to_utf8(env, jprompt);
    opt.beam      = beam;
    opt.audio_ctx = audio_ctx;
    opt.urgent    = urgent;
    const AsrResult r = m->run(pcm.data(), length, opt, ticket);
    std::fill(pcm.begin(), pcm.end(), 0.0f);
    if (!r.ok || r.aborted) return nullptr;

    jobjectArray out = env->NewObjectArray(2, env->FindClass("java/lang/String"), nullptr);
    env->SetObjectArrayElement(out, 0, to_jstring(env, r.text));
    env->SetObjectArrayElement(out, 1, to_jstring(env, r.language));
    return out;
}

// ---------------------------------------------------------------------------
// Streaming Silero VAD
// ---------------------------------------------------------------------------

extern "C" JNIEXPORT jlong JNICALL NATIVE(vadLoad)(JNIEnv * env, jobject, jstring jpath) {
    const std::string path = to_utf8(env, jpath);
    whisper_vad_context_params vp = whisper_vad_default_context_params();
    vp.n_threads = 1;
    vp.use_gpu   = false;
    whisper_vad_context * ctx = whisper_vad_init_from_file_with_params(path.c_str(), vp);
    if (ctx == nullptr) {
        LOGE("vad: failed to load");
        return 0;
    }
    auto * h = new VadHandle();
    h->ctx = ctx;
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT void JNICALL NATIVE(vadReset)(JNIEnv *, jobject, jlong handle) {
    auto * h = reinterpret_cast<VadHandle *>(handle);
    if (h == nullptr) return;
    std::lock_guard<std::mutex> lock(h->mutex);
    whisper_vad_reset_state(h->ctx);
}

/** Returns one speech probability per 512-sample (32 ms) window. */
extern "C" JNIEXPORT jfloatArray JNICALL NATIVE(vadProcess)(JNIEnv * env, jobject, jlong handle, jfloatArray jsamples, jint length) {
    auto * h = reinterpret_cast<VadHandle *>(handle);
    if (h == nullptr || jsamples == nullptr || length <= 0 || length > env->GetArrayLength(jsamples) || length > kMaxVadSamples) {
        return env->NewFloatArray(0);
    }
    std::vector<float> pcm(static_cast<size_t>(length));
    env->GetFloatArrayRegion(jsamples, 0, length, pcm.data());
    if (env->ExceptionCheck()) return nullptr;

    std::lock_guard<std::mutex> lock(h->mutex);
    if (!whisper_vad_detect_speech_no_reset(h->ctx, pcm.data(), length)) return env->NewFloatArray(0);
    const int n = whisper_vad_n_probs(h->ctx);
    jfloatArray out = env->NewFloatArray(n);
    env->SetFloatArrayRegion(out, 0, n, whisper_vad_probs(h->ctx));
    return out;
}
