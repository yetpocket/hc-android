package dev.herdr.android.voice

/**
 * JNI bridge to native `libhc_whisper.so` (open-source `whisper.cpp` compiled with Android NDK).
 */
object WhisperNativeBridge {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("hc_whisper")
        true
    }.getOrDefault(false)

    @JvmStatic external fun nativeInitModel(modelPath: String): Long
    @JvmStatic external fun nativeFreeModel(ctxPtr: Long)
    @JvmStatic external fun nativeTranscribePcm(
        ctxPtr: Long,
        pcm16k: FloatArray,
        language: String,
        threads: Int,
    ): String
    @JvmStatic external fun nativeSystemInfo(): String
}
