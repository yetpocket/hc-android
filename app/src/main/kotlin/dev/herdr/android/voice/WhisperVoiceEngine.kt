package dev.herdr.android.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device offline `whisper.cpp` voice transcription engine.
 *
 * - Captures 16 kHz mono 16-bit PCM audio via Android [AudioRecord]
 * - Runs offline inference through `libhc_whisper.so` (`WhisperNativeBridge`)
 * - Supports importing local `ggml-*.bin` model files or downloading standard open-source
 *   Hugging Face GGML weights (`ggml-tiny.bin`, `ggml-base.bin`)
 */
class WhisperVoiceEngine(private val context: Context) : Closeable {

    data class ModelPreset(
        val id: String,
        val fileName: String,
        val label: String,
        val sizeHint: String,
        val url: String,
    )

    companion object {
        const val SAMPLE_RATE = 16_000

        val MODEL_PRESETS: List<ModelPreset> = listOf(
            ModelPreset(
                id = "tiny-q5",
                fileName = "ggml-tiny-q5_1.bin",
                label = "Whisper Tiny (Q5_1)",
                sizeHint = "~31 MB",
                url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
            ),
            ModelPreset(
                id = "base-q5",
                fileName = "ggml-base-q5_1.bin",
                label = "Whisper Base (Q5_1)",
                sizeHint = "~57 MB",
                url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
            ),
        )
    }

    private val modelsDir: File get() = File(context.filesDir, "whisper-models").apply { mkdirs() }
    private val recording = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private val pcmBuffer = ByteArrayOutputStream()

    @Volatile
    private var ctxPtr: Long = 0L
    @Volatile
    var loadedModelPath: String? = null
        private set

    val isNativeAvailable: Boolean get() = WhisperNativeBridge.isAvailable
    val isModelLoaded: Boolean get() = ctxPtr != 0L
    val isRecording: Boolean get() = recording.get()

    fun listLocalModels(): List<File> =
        modelsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".bin") }?.sortedBy { it.name }.orEmpty()

    fun nativeSystemInfo(): String =
        if (WhisperNativeBridge.isAvailable) runCatching { WhisperNativeBridge.nativeSystemInfo() }.getOrDefault("whisper.cpp ready")
        else "whisper.cpp native lib unavailable on this ABI"

    suspend fun loadModel(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!WhisperNativeBridge.isAvailable || !file.exists()) return@withContext false
        unloadModel()
        val ptr = runCatching { WhisperNativeBridge.nativeInitModel(file.absolutePath) }.getOrDefault(0L)
        if (ptr != 0L) {
            ctxPtr = ptr
            loadedModelPath = file.absolutePath
            true
        } else false
    }

    fun unloadModel() {
        val ptr = ctxPtr
        ctxPtr = 0L
        loadedModelPath = null
        if (ptr != 0L) runCatching { WhisperNativeBridge.nativeFreeModel(ptr) }
    }

    suspend fun importModelBytes(fileName: String, bytes: ByteArray): File = withContext(Dispatchers.IO) {
        val safeName = fileName.substringAfterLast('/').ifBlank { "custom-model.bin" }
        val dst = File(modelsDir, safeName)
        dst.writeBytes(bytes)
        dst
    }

    suspend fun downloadPreset(
        preset: ModelPreset,
        onProgress: (percent: Int) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient()
            val req = Request.Builder().url(preset.url).build()
            val tmp = File(modelsDir, "${preset.fileName}.part")
            val dst = File(modelsDir, preset.fileName)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Empty response body")
                val total = body.contentLength()
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            if (total > 0) {
                                onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
            }
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
            dst
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (!recording.compareAndSet(false, true)) return false
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recording.set(false)
            runCatching { recorder?.release() }
            return false
        }

        DictationForegroundService.start(context)
        recorder.startRecording()
        recordThread = Thread({
            val chunk = ByteArray(2048)
            try {
                while (recording.get()) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        synchronized(pcmBuffer) {
                            if (pcmBuffer.size() < SAMPLE_RATE * 2 * 60) { // up to 60s
                                pcmBuffer.write(chunk, 0, read)
                            }
                        }
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                DictationForegroundService.stop(context)
            }
        }, "hc-whisper-audio").apply { isDaemon = true; start() }
        return true
    }

    suspend fun stopAndTranscribe(language: String = "auto"): String = withContext(Dispatchers.Default) {
        recording.set(false)
        runCatching { recordThread?.join(1500) }
        recordThread = null

        val rawBytes = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (rawBytes.size < 320 || ctxPtr == 0L) return@withContext ""

        val sampleCount = rawBytes.size / 2
        val floats = FloatArray(sampleCount) { i ->
            val lo = rawBytes[i * 2].toInt() and 0xFF
            val hi = rawBytes[i * 2 + 1].toInt()
            val s16 = (hi shl 8) or lo
            s16 / 32768.0f
        }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        runCatching {
            WhisperNativeBridge.nativeTranscribePcm(ctxPtr, floats, language, threads).trim()
        }.getOrDefault("")
    }

    override fun close() {
        recording.set(false)
        unloadModel()
    }
}
