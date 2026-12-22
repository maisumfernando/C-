// Text revision (core/llm).

#include "jni_common.h"

#include "llm.h"

#include <algorithm>
#include <string>
#include <vector>

using namespace teclado;

#define NATIVE(name) Java_com_fernandogodinho_teclado_engine_NativeBridge_##name

static std::vector<Message> read_messages(JNIEnv * env, jobjectArray jroles, jobjectArray jcontents) {
    std::vector<Message> msgs;
    if (jroles == nullptr || jcontents == nullptr) return msgs;
    const jsize n = std::min<jsize>(std::min(env->GetArrayLength(jroles), env->GetArrayLength(jcontents)), 64);
    for (jsize i = 0; i < n; ++i) {
        auto jr = static_cast<jstring>(env->GetObjectArrayElement(jroles, i));
        auto jc = static_cast<jstring>(env->GetObjectArrayElement(jcontents, i));
        std::string role = to_utf8(env, jr);
        if (role != "system" && role != "user" && role != "assistant") role = "user";
        msgs.push_back({role, to_utf8(env, jc)});
        env->DeleteLocalRef(jr);
        env->DeleteLocalRef(jc);
    }
    return msgs;
}

extern "C" JNIEXPORT jlong JNICALL NATIVE(llmLoad)(JNIEnv * env, jobject, jstring jpath, jstring jdrafter, jstring jcache, jint n_ctx, jint threads) {
    return reinterpret_cast<jlong>(TextModel::load(to_utf8(env, jpath), to_utf8(env, jdrafter), to_utf8(env, jcache), n_ctx, threads));
}

extern "C" JNIEXPORT void JNICALL NATIVE(llmFree)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<TextModel *>(handle);
}

extern "C" JNIEXPORT void JNICALL NATIVE(llmAbort)(JNIEnv *, jobject, jlong handle, jlong ticket) {
    if (auto * m = reinterpret_cast<TextModel *>(handle)) m->abort(ticket);
}

extern "C" JNIEXPORT jint JNICALL NATIVE(llmCountTokens)(JNIEnv * env, jobject, jlong handle, jstring jtext) {
    auto * m = reinterpret_cast<TextModel *>(handle);
    return m == nullptr ? -1 : m->count_tokens(to_utf8(env, jtext));
}

/** Evaluates the fixed part of the prompt ahead of time. 0 = failed, 1 = computed, 2 = in memory, 3 = from disk. */
extern "C" JNIEXPORT jint JNICALL NATIVE(llmWarmup)(JNIEnv * env, jobject, jlong handle, jobjectArray jroles, jobjectArray jcontents, jlong ticket) {
    auto * m = reinterpret_cast<TextModel *>(handle);
    return m == nullptr ? 0 : m->warmup(read_messages(env, jroles, jcontents), ticket);
}

/** Numbers of the last generation: {prompt tokens, evaluated, prompt ms, output tokens, output ms, steps, drafted, accepted}. */
extern "C" JNIEXPORT jdoubleArray JNICALL NATIVE(llmStats)(JNIEnv * env, jobject, jlong handle) {
    auto * m = reinterpret_cast<TextModel *>(handle);
    jdoubleArray out = env->NewDoubleArray(8);
    if (m == nullptr) return out;
    const LlmStats & s = m->stats();
    const jdouble v[8] = {(double) s.prompt_tokens, (double) s.prompt_eval, s.prompt_ms, (double) s.output_tokens,
                          s.output_ms, (double) s.steps, (double) s.drafted, (double) s.accepted};
    env->SetDoubleArrayRegion(out, 0, 8, v);
    return out;
}

/**
 * Runs the conversation and streams the answer through `callback.onToken(String): Boolean`
 * (returning false stops generation). Returns the answer, or null when it failed or was stopped.
 */
extern "C" JNIEXPORT jstring JNICALL NATIVE(llmGenerate)(JNIEnv * env, jobject, jlong handle, jobjectArray jroles, jobjectArray jcontents,
                                                         jstring jsource, jint max_tokens, jlong ticket, jobject callback) {
    auto * m = reinterpret_cast<TextModel *>(handle);
    const auto msgs = read_messages(env, jroles, jcontents);
    if (m == nullptr || msgs.empty() || max_tokens <= 0) return nullptr;

    jmethodID on_token = nullptr;
    if (callback != nullptr) {
        jclass cls = env->GetObjectClass(callback);
        on_token = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)Z");
        env->DeleteLocalRef(cls);
        if (on_token == nullptr) env->ExceptionClear();
    }
    auto deliver = [&](const std::string & piece) -> bool {
        if (on_token == nullptr) return true;
        jstring js = to_jstring(env, piece);
        const jboolean go = env->CallBooleanMethod(callback, on_token, js);
        env->DeleteLocalRef(js);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return go;
    };

    std::string out;
    bool aborted = false;
    if (!m->generate(msgs, to_utf8(env, jsource), max_tokens, ticket, deliver, out, aborted) || aborted) return nullptr;
    return to_jstring(env, out);
}
