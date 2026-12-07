#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include "whisper.h"

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_herdr_android_voice_WhisperNativeBridge_nativeInitModel(
    JNIEnv* env, jclass clazz, jstring modelPath
) {
    (void)clazz;
    if (!modelPath) return 0;
    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    if (!path) return 0;
    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    struct whisper_context* ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_dev_herdr_android_voice_WhisperNativeBridge_nativeFreeModel(
    JNIEnv* env, jclass clazz, jlong ctxPtr
) {
    (void)env;
    (void)clazz;
    auto* ctx = reinterpret_cast<struct whisper_context*>(ctxPtr);
    if (ctx) {
        whisper_free(ctx);
    }
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_android_voice_WhisperNativeBridge_nativeTranscribePcm(
    JNIEnv* env,
    jclass clazz,
    jlong ctxPtr,
    jfloatArray pcm16k,
    jstring language,
    jint threads
) {
    (void)clazz;
    auto* ctx = reinterpret_cast<struct whisper_context*>(ctxPtr);
    if (!ctx || !pcm16k) return env->NewStringUTF("");

    jsize n_samples = env->GetArrayLength(pcm16k);
    if (n_samples <= 0) return env->NewStringUTF("");

    std::vector<float> samples((size_t)n_samples);
    env->GetFloatArrayRegion(pcm16k, 0, n_samples, samples.data());

    const char* lang_cstr = language ? env->GetStringUTFChars(language, nullptr) : nullptr;

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads > 0 ? threads : 4;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.translate = false;
    params.no_context = true;
    params.single_segment = false;
    if (lang_cstr && std::strlen(lang_cstr) > 0 && std::strcmp(lang_cstr, "auto") != 0) {
        params.language = lang_cstr;
    } else {
        params.language = nullptr;
    }

    int rc = whisper_full(ctx, params, samples.data(), (int)samples.size());

    if (lang_cstr) {
        env->ReleaseStringUTFChars(language, lang_cstr);
    }

    if (rc != 0) {
        return env->NewStringUTF("");
    }

    std::string out;
    int n_segments = whisper_full_n_segments(ctx);
    for (int i = 0; i < n_segments; ++i) {
        const char* seg = whisper_full_get_segment_text(ctx, i);
        if (seg) out += seg;
    }
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_dev_herdr_android_voice_WhisperNativeBridge_nativeSystemInfo(
    JNIEnv* env, jclass clazz
) {
    (void)clazz;
    const char* info = whisper_print_system_info();
    return env->NewStringUTF(info ? info : "whisper.cpp");
}

} // extern "C"
