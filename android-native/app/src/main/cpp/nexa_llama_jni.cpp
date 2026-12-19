#include <jni.h>
#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <thread>
#include <vector>
#include "llama.h"

namespace {
std::mutex g_mutex;
std::atomic<bool> g_cancel{false};
llama_model *g_model = nullptr;
llama_context *g_ctx = nullptr;
llama_sampler *g_sampler = nullptr;
int g_context_size = 2048;

std::string jstring_utf8(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void release_locked() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_ai_nexa_personal_ai_NexaLlamaCppRuntime_nativeLoad(JNIEnv *env, jobject, jstring path, jint contextSize) {
    std::lock_guard<std::mutex> guard(g_mutex);
    release_locked();
    g_cancel.store(false);
    llama_backend_init();

    llama_model_params mp = llama_model_default_params();
    // Current pinned llama.cpp configures mmap through its default model params.
    g_model = llama_model_load_from_file(jstring_utf8(env, path).c_str(), mp);
    if (!g_model) return JNI_FALSE;

    const int trained = std::max(512, llama_model_n_ctx_train(g_model));
    g_context_size = std::max(512, std::min((int)contextSize, trained));
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t)g_context_size;
    cp.n_batch = 256;
    cp.n_ubatch = 128;
    const int cores = (int)std::thread::hardware_concurrency();
    cp.n_threads = std::max(2, std::min(4, cores > 2 ? cores - 2 : 2));
    cp.n_threads_batch = cp.n_threads;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) { release_locked(); return JNI_FALSE; }

    auto sp = llama_sampler_chain_default_params();
    g_sampler = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    return g_sampler ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_ai_nexa_personal_ai_NexaLlamaCppRuntime_nativeGenerate(
    JNIEnv *env, jobject, jstring systemPrompt, jstring userPrompt, jobject callback, jint maxTokens) {
    std::lock_guard<std::mutex> guard(g_mutex);
    if (!g_model || !g_ctx || !g_sampler) return nullptr;
    g_cancel.store(false);
    llama_memory_clear(llama_get_memory(g_ctx), true);

    const std::string system = jstring_utf8(env, systemPrompt);
    const std::string user = jstring_utf8(env, userPrompt);
    llama_chat_message messages[] = {{"system", system.c_str()}, {"user", user.c_str()}};
    const char *tmpl = llama_model_chat_template(g_model, nullptr);
    int32_t needed = llama_chat_apply_template(tmpl, messages, 2, true, nullptr, 0);
    if (needed <= 0 || needed > 1024 * 1024) return nullptr;
    std::vector<char> formatted((size_t)needed + 1);
    const int32_t formattedSize = llama_chat_apply_template(tmpl, messages, 2, true, formatted.data(), (int32_t)formatted.size());
    if (formattedSize <= 0) return nullptr;

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens((size_t)formattedSize + 16);
    int32_t tokenCount = llama_tokenize(vocab, formatted.data(), formattedSize, tokens.data(), (int32_t)tokens.size(), true, true);
    if (tokenCount < 0) {
        tokens.resize((size_t)(-tokenCount));
        tokenCount = llama_tokenize(vocab, formatted.data(), formattedSize, tokens.data(), (int32_t)tokens.size(), true, true);
    }
    if (tokenCount <= 0 || tokenCount >= g_context_size - 8) return nullptr;
    tokens.resize((size_t)tokenCount);
    auto batch = llama_batch_get_one(tokens.data(), tokenCount);
    if (llama_decode(g_ctx, batch) != 0) return nullptr;

    jclass callbackClass = callback ? env->GetObjectClass(callback) : nullptr;
    jmethodID onToken = callbackClass ? env->GetMethodID(callbackClass, "onToken", "(Ljava/lang/String;)V") : nullptr;
    std::string output;
    const int limit = std::max(1, std::min((int)maxTokens, g_context_size - tokenCount - 1));
    for (int i = 0; i < limit && !g_cancel.load(); ++i) {
        const llama_token token = llama_sampler_sample(g_sampler, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[1024];
        const int32_t count = llama_token_to_piece(vocab, token, piece, (int32_t)sizeof(piece), 0, true);
        if (count > 0) {
            std::string chunk(piece, (size_t)count);
            output += chunk;
            // llama token pieces may split a UTF-8 codepoint; Java receives valid output
            // in aggregate, while the stream callback is best-effort per piece.
            if (onToken && !env->ExceptionCheck()) {
                jstring part = env->NewStringUTF(chunk.c_str());
                if (part) { env->CallVoidMethod(callback, onToken, part); env->DeleteLocalRef(part); }
                if (env->ExceptionCheck()) env->ExceptionClear();
            }
        }
        auto next = token;
        auto nextBatch = llama_batch_get_one(&next, 1);
        if (llama_decode(g_ctx, nextBatch) != 0) break;
    }
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_ai_nexa_personal_ai_NexaLlamaCppRuntime_nativeCancel(JNIEnv *, jobject) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_ai_nexa_personal_ai_NexaLlamaCppRuntime_nativeUnload(JNIEnv *, jobject) {
    g_cancel.store(true);
    std::lock_guard<std::mutex> guard(g_mutex);
    release_locked();
}
