package dev.herdr.core.herdr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Full framed JSON-RPC 2.0 + multiplexed stream connection to `herdr-core` (`hc connect`).
 *
 * Lifecycle:
 * 1. Plain mode: sends `hello` with `{"framed": true, "generation": 1, "features": [...]}`.
 * 2. Reads single-line JSON-RPC `hello` reply.
 * 3. Switches to binary framed mode (`HerdrFrame`) with a dedicated reader thread.
 * 4. Channel 0 multiplexes concurrent JSON-RPC calls; non-zero channels stream terminal/event data.
 */
class HerdrProtocol(
    private val rawInput: InputStream,
    private val rawOutput: OutputStream,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : Closeable {

    companion object {
        const val GENERATION: Long = 1L
        val REQUIRED_METHODS: Set<String> = setOf(
            "terminal.run",
            "terminal.list",
            "terminal.kill",
            "terminal.label",
            "terminal.attach",
            "terminal.keep",
            "doc.get",
            "doc.set",
            "events.subscribe",
        )
    }

    data class RpcException(
        val code: Int,
        override val message: String,
        val kind: String? = null,
        val hint: String? = null,
    ) : Exception(buildString {
        append(message)
        if (!hint.isNullOrBlank()) append(" (").append(hint).append(")")
    })

    data class HelloInfo(
        val generation: Long,
        val version: String,
        val coreId: String?,
        val coreName: String?,
        val methods: Set<String>,
        val features: Set<String>,
        val keepsRunningAfterLogout: Boolean?,
        val raw: JsonObject,
    ) {
        val supportsAutomaticInput: Boolean get() = "automatic_input" in features
        val supportsResizeNotifications: Boolean get() = "resize_notifications" in features
    }

    sealed class StreamEvent {
        data class Data(val bytes: ByteArray) : StreamEvent()
        data class Resize(val cols: Int, val rows: Int) : StreamEvent()
        data class SizeControl(val cols: Int, val rows: Int, val leads: Boolean) : StreamEvent()
        data class Closed(val reasonJson: String) : StreamEvent()
        data object Lost : StreamEvent()
    }

    private val writeLock = Any()
    private val nextId = AtomicLong(1L)
    private val closed = AtomicBoolean(false)
    private val pendingReplies = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val streams = ConcurrentHashMap<Long, Channel<StreamEvent>>()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    @Volatile
    var helloInfo: HelloInfo? = null
        private set

    private var readerThread: Thread? = null

    /**
     * Performs the plain-mode `hello` handshake and upgrades the link into framed mode.
     */
    @Throws(IOException::class)
    fun connectAndHandshake(): HelloInfo {
        val buffered = BufferedInputStream(rawInput, 32 * 1024)
        val reqId = nextId.getAndIncrement()
        val helloReq = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", reqId)
            put("method", "hello")
            put("params", buildJsonObject {
                put("framed", true)
                put("generation", GENERATION)
                put("features", buildJsonArray {
                    add(JsonPrimitive("automatic_input"))
                    add(JsonPrimitive("resize_notifications"))
                })
            })
        }
        val lineBytes = (json.encodeToString(JsonObject.serializer(), helloReq) + "\n").toByteArray(Charsets.UTF_8)
        synchronized(writeLock) {
            rawOutput.write(lineBytes)
            rawOutput.flush()
        }

        val replyLine = readLineUtf8(buffered)
            ?: throw IOException("herdr-core closed connection before hello reply")
        val replyObj = json.parseToJsonElement(replyLine).jsonObject
        replyObj["error"]?.let { err -> throw parseRpcError(err.jsonObject) }
        val result = replyObj["result"]?.jsonObject
            ?: throw IOException("Invalid hello reply: missing result")

        val generation = result["generation"]?.jsonPrimitive?.longOrNull ?: 0L
        if (generation != GENERATION) {
            throw IOException("Unsupported herdr-core generation $generation (expected $GENERATION)")
        }
        val version = result["version"]?.jsonPrimitive?.contentOrNull ?: "0.0.0"
        val coreObj = result["core"] as? JsonObject
        val methods = result["methods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
        val features = result["features"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
        val keepsRunning = result["keeps_running_after_logout"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()

        val info = HelloInfo(
            generation = generation,
            version = version,
            coreId = coreObj?.get("id")?.jsonPrimitive?.contentOrNull,
            coreName = coreObj?.get("name")?.jsonPrimitive?.contentOrNull,
            methods = methods,
            features = features,
            keepsRunningAfterLogout = keepsRunning,
            raw = result,
        )
        helloInfo = info
        _connected.value = true

        val thread = Thread({ readLoop(buffered) }, "herdr-frame-reader").apply {
            isDaemon = true
            start()
        }
        readerThread = thread
        return info
    }

    /**
     * Executes a JSON-RPC 2.0 method on channel 0 and suspends until the response arrives.
     */
    suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap())): JsonElement {
        if (closed.get() || !_connected.value) {
            throw IOException("Not connected to herdr-core")
        }
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<JsonElement>()
        pendingReplies[id] = deferred

        val req = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        val payload = json.encodeToString(JsonObject.serializer(), req).toByteArray(Charsets.UTF_8)
        try {
            sendFrame(0L, HerdrFrame.KIND_DATA, payload)
        } catch (t: Throwable) {
            pendingReplies.remove(id)
            deferred.completeExceptionally(t)
        }
        return deferred.await()
    }

    fun registerStream(channel: Long): Channel<StreamEvent> =
        streams.computeIfAbsent(channel) { Channel(capacity = Channel.UNLIMITED) }

    fun unregisterStream(channel: Long) {
        streams.remove(channel)?.close()
    }

    fun sendStreamData(channel: Long, bytes: ByteArray) {
        sendFrame(channel, HerdrFrame.KIND_DATA, bytes)
    }

    fun sendAutomaticInput(channel: Long, bytes: ByteArray, supportedOnStream: Boolean) {
        val kind = if (supportedOnStream && helloInfo?.supportsAutomaticInput == true) {
            HerdrFrame.KIND_AUTOMATIC_INPUT
        } else {
            HerdrFrame.KIND_DATA
        }
        sendFrame(channel, kind, bytes)
    }

    fun sendCredit(channel: Long, bytesConsumed: Int) {
        if (bytesConsumed <= 0) return
        sendFrame(channel, HerdrFrame.KIND_CREDIT, HerdrFrame.encodeCredit(bytesConsumed))
    }

    fun sendResize(channel: Long, cols: Int, rows: Int) {
        sendFrame(channel, HerdrFrame.KIND_RESIZE, HerdrFrame.encodeResize(cols, rows))
    }

    fun sendFocus(channel: Long, focused: Boolean) {
        sendFrame(channel, HerdrFrame.KIND_FOCUS, HerdrFrame.encodeFocus(focused))
    }

    fun sendFacts(channel: Long, displayFacts: JsonObject) {
        val payload = json.encodeToString(JsonObject.serializer(), displayFacts).toByteArray(Charsets.UTF_8)
        sendFrame(channel, HerdrFrame.KIND_FACTS, payload)
    }

    fun closeStream(channel: Long) {
        runCatching { sendFrame(channel, HerdrFrame.KIND_CLOSE, ByteArray(0)) }
        unregisterStream(channel)
    }

    private fun sendFrame(channel: Long, kind: Byte, payload: ByteArray) {
        val bytes = HerdrFrame.encode(channel, kind, payload)
        synchronized(writeLock) {
            if (closed.get()) throw IOException("herdr-core connection is closed")
            rawOutput.write(bytes)
            rawOutput.flush()
        }
    }

    private fun readLoop(input: InputStream) {
        try {
            while (!closed.get()) {
                val frame = HerdrFrame.readFrame(input) ?: break
                if (frame.channel == 0L) {
                    handleControlFrame(frame)
                } else {
                    handleStreamFrame(frame)
                }
            }
        } catch (_: Throwable) {
            // Connection dropped or closed
        } finally {
            markLost()
        }
    }

    private fun handleControlFrame(frame: HerdrFrame.Frame) {
        if (frame.kind != HerdrFrame.KIND_DATA) return
        val text = frame.payload.toString(Charsets.UTF_8)
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return
        val deferred = pendingReplies.remove(id) ?: return
        val error = obj["error"] as? JsonObject
        if (error != null) {
            deferred.completeExceptionally(parseRpcError(error))
        } else {
            deferred.complete(obj["result"] ?: JsonObject(emptyMap()))
        }
    }

    private fun handleStreamFrame(frame: HerdrFrame.Frame) {
        val ch = streams.computeIfAbsent(frame.channel) { Channel(capacity = Channel.UNLIMITED) }
        when (frame.kind) {
            HerdrFrame.KIND_DATA -> {
                ch.trySend(StreamEvent.Data(frame.payload))
                if (frame.payload.isNotEmpty()) {
                    runCatching { sendCredit(frame.channel, frame.payload.size) }
                }
            }
            HerdrFrame.KIND_RESIZE -> {
                HerdrFrame.decodeResize(frame.payload)?.let { (cols, rows) ->
                    ch.trySend(StreamEvent.Resize(cols, rows))
                }
            }
            HerdrFrame.KIND_SIZE_CONTROL -> {
                HerdrFrame.decodeSizeControl(frame.payload)?.let { (cols, rows, leads) ->
                    ch.trySend(StreamEvent.SizeControl(cols, rows, leads))
                }
            }
            HerdrFrame.KIND_CLOSE -> {
                ch.trySend(StreamEvent.Closed(frame.payload.toString(Charsets.UTF_8)))
                streams.remove(frame.channel)
                ch.close()
            }
        }
    }

    private fun markLost() {
        _connected.value = false
        val err = IOException("Lost connection to herdr-core")
        pendingReplies.keys.toList().forEach { id ->
            pendingReplies.remove(id)?.completeExceptionally(err)
        }
        streams.keys.toList().forEach { chId ->
            streams.remove(chId)?.let { ch ->
                ch.trySend(StreamEvent.Lost)
                ch.close()
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { rawInput.close() }
        runCatching { rawOutput.close() }
        markLost()
    }

    private fun parseRpcError(err: JsonObject): RpcException {
        val code = err["code"]?.jsonPrimitive?.intOrNull ?: -32000
        val msg = err["message"]?.jsonPrimitive?.contentOrNull ?: "Unknown RPC error"
        val data = err["data"] as? JsonObject
        return RpcException(
            code = code,
            message = msg,
            kind = data?.get("kind")?.jsonPrimitive?.contentOrNull,
            hint = data?.get("hint")?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun readLineUtf8(input: InputStream): String? {
        val baos = ByteArrayOutputStream(512)
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString(Charsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                return baos.toString(Charsets.UTF_8.name()).trimEnd('\r')
            }
            baos.write(b)
        }
    }
}
