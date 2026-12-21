#include <jni.h>
#include <whisper.h>

#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace {
std::mutex g_whisper_mutex;

whisper_context * from_handle(jlong handle) {
    return reinterpret_cast<whisper_context *>(static_cast<intptr_t>(handle));
}

jlong to_handle(whisper_context * context) {
    return static_cast<jlong>(reinterpret_cast<intptr_t>(context));
}

void throw_java(JNIEnv * env, const char * class_name, const std::string & message) {
    jclass cls = env->FindClass(class_name);
    if (cls != nullptr) {
        env->ThrowNew(cls, message.c_str());
        env->DeleteLocalRef(cls);
    }
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_ai_nexa_personal_audio_NexaWhisperRuntime_nativeCreate(
        JNIEnv * env, jobject /* thiz */, jstring model_path) {
    if (model_path == nullptr) {
        throw_java(env, "java/lang/IllegalArgumentException", "Model path is required");
        return 0;
    }

    const char * path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) return 0;

    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    params.flash_attn = false;

    // Serialize context creation with inference/destruction. The native runtime uses
    // one process-wide guard because upstream ggml/whisper initialization and teardown
    // may touch shared native state; Java-side synchronization only protects one owner.
    whisper_context * context = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_whisper_mutex);
        context = whisper_init_from_file_with_params(path, params);
    }
    env->ReleaseStringUTFChars(model_path, path);

    if (context == nullptr) {
        throw_java(env, "java/lang/IllegalStateException", "Whisper could not load the model");
        return 0;
    }
    return to_handle(context);
}

extern "C" JNIEXPORT jstring JNICALL
Java_ai_nexa_personal_audio_NexaWhisperRuntime_nativeTranscribe(
        JNIEnv * env, jobject /* thiz */, jlong handle, jshortArray pcm, jstring language) {
    whisper_context * context = from_handle(handle);
    if (context == nullptr || pcm == nullptr) {
        throw_java(env, "java/lang/IllegalStateException", "Whisper runtime is not initialized");
        return nullptr;
    }

    const jsize count = env->GetArrayLength(pcm);
    if (count <= 0 || count > 30 * 16000) {
        throw_java(env, "java/lang/IllegalArgumentException", "PCM must contain 1..30 seconds at 16 kHz");
        return nullptr;
    }

    std::vector<jshort> input(static_cast<size_t>(count));
    env->GetShortArrayRegion(pcm, 0, count, input.data());
    if (env->ExceptionCheck()) return nullptr;

    std::string lang = "auto";
    if (language != nullptr) {
        const char * value = env->GetStringUTFChars(language, nullptr);
        if (value != nullptr) {
            if (*value != '\0') lang = value;
            env->ReleaseStringUTFChars(language, value);
        }
    }
    if (lang != "auto" && lang != "en" && lang != "hi" && lang != "as") {
        throw_java(env, "java/lang/IllegalArgumentException", "Language must be auto, en, hi, or as");
        return nullptr;
    }

    std::vector<float> samples(static_cast<size_t>(count));
    std::transform(input.begin(), input.end(), samples.begin(),
                   [](jshort value) { return static_cast<float>(value) / 32768.0f; });

    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, std::min(4, static_cast<int>(std::thread::hardware_concurrency())));
    params.language = lang == "auto" ? nullptr : lang.c_str();
    params.detect_language = lang == "auto";
    params.translate = false;
    params.no_context = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.token_timestamps = false;
    params.suppress_blank = true;

    const int result = whisper_full(context, params, samples.data(), static_cast<int>(samples.size()));
    if (result != 0) {
        throw_java(env, "java/lang/IllegalStateException", "Whisper transcription failed");
        return nullptr;
    }

    std::string transcript;
    const int segments = whisper_full_n_segments(context);
    for (int i = 0; i < segments; ++i) {
        const char * part = whisper_full_get_segment_text(context, i);
        if (part != nullptr) transcript += part;
    }
    return env->NewStringUTF(transcript.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_ai_nexa_personal_audio_NexaWhisperRuntime_nativeDestroy(
        JNIEnv * /* env */, jobject /* thiz */, jlong handle) {
    whisper_context * context = from_handle(handle);
    if (context == nullptr) return;
    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    whisper_free(context);
}
