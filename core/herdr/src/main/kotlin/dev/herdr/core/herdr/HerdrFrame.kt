package dev.herdr.core.herdr

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Framed wire protocol for herdr-core:
 *   [channel: u32 LE][kind: u8][len: u32 LE][payload: len bytes]
 *
 * Channel 0 carries JSON-RPC 2.0 requests/responses.
 * Non-zero channels carry terminal attach streams and event streams.
 */
object HerdrFrame {
    const val HEADER_SIZE: Int = 9
    const val MAX_PAYLOAD: Int = 16 shl 20 // 16 MiB
    const val INITIAL_WINDOW: Int = 256 * 1024 // 256 KiB

    const val KIND_DATA: Byte = 0
    const val KIND_CREDIT: Byte = 1
    const val KIND_CLOSE: Byte = 2
    const val KIND_RESIZE: Byte = 3
    const val KIND_FOCUS: Byte = 4
    const val KIND_FACTS: Byte = 5
    const val KIND_AUTOMATIC_INPUT: Byte = 6
    const val KIND_SIZE_CONTROL: Byte = 7

    data class Frame(
        val channel: Long,
        val kind: Byte,
        val payload: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Frame) return false
            return channel == other.channel && kind == other.kind && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = channel.hashCode()
            result = 31 * result + kind.hashCode()
            result = 31 * result + payload.contentHashCode()
            return result
        }
    }

    fun encode(channel: Long, kind: Byte, payload: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size <= MAX_PAYLOAD) {
            "Frame payload ${payload.size} exceeds max $MAX_PAYLOAD"
        }
        val buf = ByteBuffer.allocate(HEADER_SIZE + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(channel.toInt())
        buf.put(kind)
        buf.putInt(payload.size)
        buf.put(payload)
        return buf.array()
    }

    fun writeFrame(out: OutputStream, channel: Long, kind: Byte, payload: ByteArray = ByteArray(0)) {
        out.write(encode(channel, kind, payload))
        out.flush()
    }

    /**
     * Reads one frame from [input]. Returns null on clean EOF between frames.
     */
    @Throws(IOException::class)
    fun readFrame(input: InputStream): Frame? {
        val header = ByteArray(HEADER_SIZE)
        val first = input.read()
        if (first == -1) return null
        header[0] = first.toByte()
        readExact(input, header, 1, HEADER_SIZE - 1)

        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val channel = buf.int.toLong() and 0xFFFFFFFFL
        val kind = buf.get()
        val length = buf.int
        if (length < 0 || length > MAX_PAYLOAD) {
            throw IOException("Invalid herdr frame length: $length (max $MAX_PAYLOAD)")
        }
        val payload = ByteArray(length)
        if (length > 0) {
            readExact(input, payload, 0, length)
        }
        return Frame(channel = channel, kind = kind, payload = payload)
    }

    fun encodeCredit(bytesConsumed: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytesConsumed).array()

    fun encodeResize(cols: Int, rows: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(cols.coerceIn(1, 65535).toShort())
            .putShort(rows.coerceIn(1, 65535).toShort())
            .array()

    fun decodeResize(payload: ByteArray): Pair<Int, Int>? {
        if (payload.size < 4) return null
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val cols = buf.short.toInt() and 0xFFFF
        val rows = buf.short.toInt() and 0xFFFF
        return cols to rows
    }

    fun encodeFocus(focused: Boolean): ByteArray = byteArrayOf(if (focused) 1 else 0)

    fun decodeSizeControl(payload: ByteArray): Triple<Int, Int, Boolean>? {
        if (payload.size < 5) return null
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val cols = buf.short.toInt() and 0xFFFF
        val rows = buf.short.toInt() and 0xFFFF
        val leads = buf.get().toInt() != 0
        return Triple(cols, rows, leads)
    }

    private fun readExact(input: InputStream, dest: ByteArray, offset: Int, count: Int) {
        var pos = offset
        var remaining = count
        while (remaining > 0) {
            val read = input.read(dest, pos, remaining)
            if (read == -1) throw EOFException("Unexpected EOF while reading herdr frame ($remaining bytes left)")
            pos += read
            remaining -= read
        }
    }
}
