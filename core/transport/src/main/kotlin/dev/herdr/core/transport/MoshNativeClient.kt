package dev.herdr.core.transport

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin JNI client backed by official `mobile-shell/mosh` C++ (SSP + local echo prediction +
 * anti-replay + port hopping) linked with official OpenSSL (`EVP_aes_128_ocb` via `ocb_openssl.cc`),
 * official Protobuf v21.12, and system zlib (`libhc_mosh.so`).
 */
class MoshNativeClient(
    private val host: String,
    private val port: Int,
    private val key22: String,
    private val initialCols: Int = 80,
    private val initialRows: Int = 24,
    private val onHostBytes: (ByteArray) -> Unit,
) : Closeable {

    enum class LinkState { CONNECTING, CONNECTED, ROAMING, OFFLINE }

    data class Telemetry(
        val state: LinkState = LinkState.CONNECTING,
        val srttMs: Int = 0,
        val lastHeardAgeMs: Long = 0L,
        val roamCount: Int = 0,
        val pendingInputStates: Int = 0,
    )

    private val running = AtomicBoolean(false)
    @Volatile
    private var handle: Long = 0L
    private var pollThread: Thread? = null

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    fun start(): Boolean {
        if (!isAvailable) return false
        if (!running.compareAndSet(false, true)) return false
        require(port in 1..65535) { "Invalid Mosh UDP port: $port" }
        require(MOSH_KEY_REGEX.matches(key22)) { "Invalid Mosh AES-128 base64 key format" }

        val h = nativeStart(host, port, key22, initialCols, initialRows)
        if (h == 0L) {
            running.set(false)
            return false
        }
        handle = h
        pollThread = Thread(::pollLoop, "hc-mosh-poll").apply {
            isDaemon = true
            start()
        }
        return true
    }

    fun sendKeystrokes(bytes: ByteArray) {
        val h = handle
        if (h != 0L && bytes.isNotEmpty()) {
            nativeSendInput(h, bytes)
        }
    }

    fun sendResize(cols: Int, rows: Int) {
        val h = handle
        if (h != 0L) {
            nativeResize(h, cols.coerceIn(10, 500), rows.coerceIn(4, 250))
        }
    }

    fun notifyNetworkChanged() {
        val h = handle
        if (h != 0L) {
            nativeNetworkChanged(h)
            _telemetry.value = _telemetry.value.copy(
                state = LinkState.ROAMING,
                roamCount = _telemetry.value.roamCount + 1,
            )
        }
    }

    fun lastError(): String {
        val h = handle
        return if (h != 0L) nativeGetLastError(h) else ""
    }

    private fun pollLoop() {
        val rawTelemetry = LongArray(5)
        while (running.get()) {
            val h = handle
            if (h == 0L) break
            val out = nativePollOutput(h)
            if (out != null && out.isNotEmpty()) {
                onHostBytes(out)
            }
            nativeGetTelemetry(h, rawTelemetry)
            val srtt = rawTelemetry[0].toInt()
            val heardAge = rawTelemetry[1]
            val remoteState = rawTelemetry[2]
            val roams = rawTelemetry[3].toInt()
            val pending = rawTelemetry[4].toInt()
            val st = when {
                remoteState == 0L -> LinkState.CONNECTING
                heardAge > 6000L -> LinkState.OFFLINE
                else -> LinkState.CONNECTED
            }
            _telemetry.value = Telemetry(
                state = st,
                srttMs = srtt,
                lastHeardAgeMs = heardAge,
                roamCount = roams,
                pendingInputStates = pending,
            )
            try {
                Thread.sleep(16L)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    override fun close() {
        if (!running.compareAndSet(true, false)) return
        val h = handle
        handle = 0L
        runCatching { pollThread?.interrupt() }
        runCatching { pollThread?.join(1000) }
        pollThread = null
        if (h != 0L) {
            nativeStop(h)
        }
    }

    companion object {
        val MOSH_KEY_REGEX = Regex("^[A-Za-z0-9+/]{22}={0,2}$")

        val isAvailable: Boolean = runCatching {
            System.loadLibrary("hc_mosh")
            true
        }.getOrDefault(false)

        @JvmStatic external fun nativeStart(host: String, port: Int, key: String, cols: Int, rows: Int): Long
        @JvmStatic external fun nativeSendInput(handle: Long, data: ByteArray)
        @JvmStatic external fun nativeResize(handle: Long, cols: Int, rows: Int)
        @JvmStatic external fun nativeNetworkChanged(handle: Long)
        @JvmStatic external fun nativePollOutput(handle: Long): ByteArray?
        @JvmStatic external fun nativeGetTelemetry(handle: Long, out: LongArray)
        @JvmStatic external fun nativeGetLastError(handle: Long): String
        @JvmStatic external fun nativeStop(handle: Long)
    }
}
