package dev.herdr.core.transport

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * True native UDP Mosh SSP (State Synchronization Protocol) client for Android.
 *
 * Features:
 * - Wire-compatible with real `mosh-server`: AES-128-OCB3 (RFC 7253), 64-bit seq+direction header,
 *   16-bit timestamps, zlib compression, MTU-safe fragmentation & reassembly, Protocol v2 Protobufs.
 * - True seamless roaming: survives Wi-Fi <-> 5G switches, IP changes, and extended offline periods
 *   without dropping the remote session. Calling [notifyNetworkChanged] or detecting socket failure
 *   immediately rebinds a fresh UDP [DatagramSocket] and retransmits unacknowledged state diffs.
 * - Jacobson/Karels EWMA SRTT estimation & adaptive retransmit backoff.
 * - Local echo prediction tracking via `EchoAck` state numbers.
 */
class MoshUdpClient(
    private val host: String,
    private val port: Int,
    base64Key22: String,
    private val onHostBytes: (ByteArray) -> Unit,
    private val onHostResize: ((cols: Int, rows: Int) -> Unit)? = null,
    private val onEchoAck: ((Long) -> Unit)? = null,
) : Closeable {

    enum class LinkState { CONNECTING, CONNECTED, ROAMING, OFFLINE }

    data class Telemetry(
        val state: LinkState = LinkState.CONNECTING,
        val srttMs: Int = 0,
        val lastHeardAgeMs: Long = 0L,
        val roamCount: Int = 0,
        val pendingInputStates: Int = 0,
    )

    companion object {
        const val DIRECTION_TO_SERVER: Long = 0L
        const val DIRECTION_TO_CLIENT: Long = 1L shl 63
        const val MAX_FRAGMENT_PAYLOAD: Int = 1280
        const val TIMESTAMP_MASK: Int = 0xFFFF
        const val TIMESTAMP_NONE: Int = 0xFFFF

        fun decodeMoshKey(base64Key22: String): ByteArray {
            val padded = when (base64Key22.length % 4) {
                2 -> "$base64Key22=="
                3 -> "$base64Key22="
                else -> base64Key22
            }
            val key = Base64.getDecoder().decode(padded)
            require(key.size == 16) { "Mosh key must decode to 16 bytes, got ${key.size}" }
            return key
        }

        fun compressZlib(raw: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream(raw.size)
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            deflater.end()
            return out.toByteArray()
        }

        fun decompressZlib(compressed: ByteArray): ByteArray {
            val inflater = Inflater()
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(compressed.size * 2)
            val buf = ByteArray(2048)
            try {
                while (!inflater.finished()) {
                    val n = inflater.inflate(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            } finally {
                inflater.end()
            }
            return out.toByteArray()
        }
    }

    private val ocb = Aes128Ocb3(decodeMoshKey(base64Key22))
    private val running = AtomicBoolean(false)
    private val rebindRequested = AtomicBoolean(false)

    private val nextPacketSeq = AtomicLong(1L)
    private val nextInstructionId = AtomicLong(1L)

    // Client -> Server SSP state log: maps stateNum -> list of instructions added in that state
    private val stateLock = Any()
    private var localStateNum: Long = 0L
    private var remoteAckedLocalState: Long = 0L
    private val pendingInstructions = TreeMap<Long, List<MoshProtobuf.ClientInstruction>>()

    // Server -> Client SSP state
    private var remoteStateNum: Long = 0L
    private var lastRemoteTimestamp: Int = TIMESTAMP_NONE
    private var lastRemoteTimestampReceivedAtMs: Long = 0L
    private var lastHeardMs: Long = 0L
    private var lastSentMs: Long = 0L
    private var srttMs: Double = 80.0
    private var rttVarMs: Double = 40.0
    private var roamCount: Int = 0

    // Fragment reassembly keyed by instructionId
    private data class FragmentAssembly(
        val parts: ConcurrentHashMap<Int, ByteArray> = ConcurrentHashMap(),
        @Volatile var finalIndex: Int = -1,
    )
    private val assemblies = ConcurrentHashMap<Long, FragmentAssembly>()
    private val wakeQueue = LinkedBlockingQueue<Unit>(4)

    @Volatile
    private var socket: DatagramSocket? = null
    @Volatile
    private var resolvedAddr: InetAddress? = null

    private var ioThread: Thread? = null
    private var txThread: Thread? = null

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        resolvedAddr = runCatching { InetAddress.getByName(host) }.getOrNull()
        rebindSocket()

        ioThread = Thread(::receiveLoop, "mosh-udp-rx").apply { isDaemon = true; start() }
        txThread = Thread(::transmitLoop, "mosh-udp-tx").apply { isDaemon = true; start() }
        wakeTx()
    }

    fun sendKeystrokes(bytes: ByteArray): Long {
        if (bytes.isEmpty()) return localStateNum
        val state = synchronized(stateLock) {
            localStateNum++
            pendingInstructions[localStateNum] = listOf(MoshProtobuf.ClientInstruction.Keystroke(bytes.copyOf()))
            localStateNum
        }
        wakeTx()
        return state
    }

    fun sendResize(cols: Int, rows: Int): Long {
        val state = synchronized(stateLock) {
            localStateNum++
            pendingInstructions[localStateNum] = listOf(MoshProtobuf.ClientInstruction.Resize(cols, rows))
            localStateNum
        }
        wakeTx()
        return state
    }

    /**
     * Called automatically when Android switches Wi-Fi <-> 5G or changes IP address.
     * Rebinds the UDP socket and triggers immediate retransmission so `mosh-server`
     * seamlessly migrates to our new IP:port with zero disconnect.
     */
    fun notifyNetworkChanged() {
        if (!running.get()) return
        roamCount++
        rebindRequested.set(true)
        _telemetry.value = _telemetry.value.copy(state = LinkState.ROAMING, roamCount = roamCount)
        wakeTx()
    }

    private fun wakeTx() {
        wakeQueue.offer(Unit)
    }

    private fun rebindSocket() {
        runCatching { socket?.close() }
        runCatching {
            resolvedAddr = InetAddress.getByName(host)
            socket = DatagramSocket().apply {
                soTimeout = 250
            }
        }
        rebindRequested.set(false)
    }

    private fun transmitLoop() {
        while (running.get()) {
            try {
                if (rebindRequested.get() || socket == null || socket?.isClosed == true) {
                    rebindSocket()
                }
                val now = System.currentTimeMillis()
                val rtoMs = (srttMs + 4.0 * rttVarMs).toLong().coerceIn(250L, 3000L)
                val hasUnacked = synchronized(stateLock) { localStateNum > remoteAckedLocalState }
                val needsHeartbeat = (now - lastSentMs) >= 2500L
                val needsRetransmit = hasUnacked && (now - lastSentMs) >= rtoMs

                if (needsRetransmit || needsHeartbeat || (hasUnacked && lastSentMs == 0L)) {
                    sendCurrentDiff(now)
                }

                updateTelemetry(now)
                wakeQueue.poll(120L, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
                rebindRequested.set(true)
                Thread.sleep(200)
            }
        }
    }

    private fun sendCurrentDiff(nowMs: Long) {
        val (oldNum, newNum, ackNum, diffBytes) = synchronized(stateLock) {
            val base = remoteAckedLocalState
            val head = localStateNum
            val instList = pendingInstructions.tailMap(base, false).values.flatten()
            val encodedDiff = if (instList.isNotEmpty()) MoshProtobuf.encodeUserMessage(instList) else ByteArray(0)
            Quad(base, head, remoteStateNum, encodedDiff)
        }
        val transportInst = MoshProtobuf.TransportInstruction(
            protocolVersion = MoshProtobuf.PROTOCOL_VERSION,
            oldNum = oldNum,
            newNum = newNum,
            ackNum = ackNum,
            throwawayNum = remoteStateNum,
            diff = diffBytes,
        )
        val compressed = compressZlib(MoshProtobuf.encodeTransportInstruction(transportInst))
        val instId = nextInstructionId.getAndIncrement()
        val totalFrags = ((compressed.size + MAX_FRAGMENT_PAYLOAD - 1) / MAX_FRAGMENT_PAYLOAD).coerceAtLeast(1)

        val sock = socket ?: return
        val addr = resolvedAddr ?: runCatching { InetAddress.getByName(host) }.getOrNull()?.also { resolvedAddr = it } ?: return

        for (fragIdx in 0 until totalFrags) {
            val start = fragIdx * MAX_FRAGMENT_PAYLOAD
            val end = minOf(start + MAX_FRAGMENT_PAYLOAD, compressed.size)
            val slice = if (compressed.isEmpty()) ByteArray(0) else compressed.copyOfRange(start, end)
            val isFinal = (fragIdx == totalFrags - 1)
            val fragment = encodeFragment(instId, fragIdx, isFinal, slice)
            val datagram = sealDatagram(nowMs, fragment)
            runCatching {
                sock.send(DatagramPacket(datagram, datagram.size, addr, port))
            }.onFailure {
                rebindRequested.set(true)
            }
        }
        lastSentMs = nowMs
    }

    private fun receiveLoop() {
        val buf = ByteArray(4096)
        while (running.get()) {
            val sock = socket
            if (sock == null || sock.isClosed) {
                Thread.sleep(100)
                continue
            }
            try {
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                handleIncomingDatagram(pkt.data.copyOf(pkt.length), System.currentTimeMillis())
            } catch (_: SocketTimeoutException) {
                // Normal poll timeout
            } catch (_: Throwable) {
                if (running.get()) {
                    rebindRequested.set(true)
                    Thread.sleep(120)
                }
            }
        }
    }

    internal fun handleIncomingDatagram(raw: ByteArray, nowMs: Long) {
        if (raw.size < 8 + Aes128Ocb3.TAG_LEN + 4) return
        val hdrBuf = ByteBuffer.wrap(raw, 0, 8).order(ByteOrder.BIG_ENDIAN)
        val dirSeq = hdrBuf.long
        // Server -> Client packets have bit 63 set
        if ((dirSeq and DIRECTION_TO_CLIENT) == 0L) return

        val nonce = buildNonce(dirSeq)
        val ciphertext = raw.copyOfRange(8, raw.size)
        val plain = ocb.decrypt(nonce, ciphertext) ?: return
        if (plain.size < 4 + 10) return

        val pBuf = ByteBuffer.wrap(plain).order(ByteOrder.BIG_ENDIAN)
        val remoteTs = pBuf.short.toInt() and 0xFFFF
        val tsReply = pBuf.short.toInt() and 0xFFFF
        val fragBytes = plain.copyOfRange(4, plain.size)

        lastHeardMs = nowMs
        lastRemoteTimestamp = remoteTs
        lastRemoteTimestampReceivedAtMs = nowMs
        updateSrtt(nowMs, tsReply)

        val assembled = acceptFragment(fragBytes) ?: return
        val rawInst = runCatching { decompressZlib(assembled) }.getOrNull() ?: return
        val inst = MoshProtobuf.decodeTransportInstruction(rawInst)

        var shouldAckNow = false
        synchronized(stateLock) {
            if (inst.ackNum > remoteAckedLocalState) {
                remoteAckedLocalState = inst.ackNum
                pendingInstructions.headMap(remoteAckedLocalState, true).clear()
            }
            if (inst.newNum > remoteStateNum) {
                remoteStateNum = inst.newNum
                shouldAckNow = true
            }
        }

        if (inst.diff.isNotEmpty()) {
            val hostInsts = MoshProtobuf.decodeHostMessage(inst.diff)
            for (h in hostInsts) {
                when (h) {
                    is MoshProtobuf.HostInstruction.HostBytes -> onHostBytes(h.bytes)
                    is MoshProtobuf.HostInstruction.Resize -> onHostResize?.invoke(h.width, h.height)
                    is MoshProtobuf.HostInstruction.EchoAck -> onEchoAck?.invoke(h.echoAckNum)
                }
            }
        }
        if (shouldAckNow) wakeTx()
        updateTelemetry(nowMs)
    }

    internal fun sealDatagram(nowMs: Long, fragment: ByteArray, directionBit: Long = DIRECTION_TO_SERVER): ByteArray {
        val seq = nextPacketSeq.getAndIncrement()
        val dirSeq = directionBit or (seq and 0x7FFFFFFFFFFFFFFFL)
        val nonce = buildNonce(dirSeq)

        val ts = (nowMs and TIMESTAMP_MASK.toLong()).toInt()
        val tsReply = if (lastRemoteTimestamp == TIMESTAMP_NONE) {
            TIMESTAMP_NONE
        } else {
            val age = (nowMs - lastRemoteTimestampReceivedAtMs).coerceIn(0L, 60_000L).toInt()
            (lastRemoteTimestamp + age) and TIMESTAMP_MASK
        }

        val plain = ByteBuffer.allocate(4 + fragment.size).order(ByteOrder.BIG_ENDIAN)
            .putShort(ts.toShort())
            .putShort(tsReply.toShort())
            .put(fragment)
            .array()

        val sealed = ocb.encrypt(nonce, plain)
        return ByteBuffer.allocate(8 + sealed.size).order(ByteOrder.BIG_ENDIAN)
            .putLong(dirSeq)
            .put(sealed)
            .array()
    }

    private fun buildNonce(dirSeq: Long): ByteArray =
        ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
            .putInt(0)
            .putLong(dirSeq)
            .array()

    private fun encodeFragment(id: Long, fragNum: Int, isFinal: Boolean, payload: ByteArray): ByteArray {
        val flagsAndNum = (if (isFinal) 0x8000 else 0) or (fragNum and 0x7FFF)
        return ByteBuffer.allocate(10 + payload.size).order(ByteOrder.BIG_ENDIAN)
            .putLong(id)
            .putShort(flagsAndNum.toShort())
            .put(payload)
            .array()
    }

    private fun acceptFragment(frag: ByteArray): ByteArray? {
        if (frag.size < 10) return null
        val buf = ByteBuffer.wrap(frag).order(ByteOrder.BIG_ENDIAN)
        val id = buf.long
        val flagsAndNum = buf.short.toInt() and 0xFFFF
        val isFinal = (flagsAndNum and 0x8000) != 0
        val fragNum = flagsAndNum and 0x7FFF
        val payload = frag.copyOfRange(10, frag.size)

        if (fragNum == 0 && isFinal) return payload

        val asm = assemblies.computeIfAbsent(id) { FragmentAssembly() }
        asm.parts[fragNum] = payload
        if (isFinal) asm.finalIndex = fragNum
        if (asm.finalIndex >= 0 && asm.parts.size == asm.finalIndex + 1) {
            assemblies.remove(id)
            val out = ByteArrayOutputStream()
            for (i in 0..asm.finalIndex) {
                val p = asm.parts[i] ?: return null
                out.write(p)
            }
            return out.toByteArray()
        }
        if (assemblies.size > 32) {
            val oldest = assemblies.keys.minOrNull()
            if (oldest != null && oldest != id) assemblies.remove(oldest)
        }
        return null
    }

    private fun updateSrtt(nowMs: Long, tsReply: Int) {
        if (tsReply == TIMESTAMP_NONE) return
        val now16 = (nowMs and TIMESTAMP_MASK.toLong()).toInt()
        val sample = (now16 - tsReply) and TIMESTAMP_MASK
        if (sample in 1..30_000) {
            val r = sample.toDouble()
            rttVarMs = 0.75 * rttVarMs + 0.25 * kotlin.math.abs(srttMs - r)
            srttMs = 0.875 * srttMs + 0.125 * r
        }
    }

    private fun updateTelemetry(nowMs: Long) {
        val age = if (lastHeardMs == 0L) 0L else (nowMs - lastHeardMs)
        val linkState = when {
            lastHeardMs == 0L -> LinkState.CONNECTING
            rebindRequested.get() -> LinkState.ROAMING
            age > 6000L -> LinkState.OFFLINE
            else -> LinkState.CONNECTED
        }
        val pendingCount = synchronized(stateLock) { pendingInstructions.size }
        _telemetry.value = Telemetry(
            state = linkState,
            srttMs = srttMs.toInt(),
            lastHeardAgeMs = age,
            roamCount = roamCount,
            pendingInputStates = pendingCount,
        )
    }

    override fun close() {
        if (!running.compareAndSet(false, true)) return
        runCatching { socket?.close() }
        wakeTx()
    }

    private data class Quad(val oldNum: Long, val newNum: Long, val ackNum: Long, val diff: ByteArray)
}
