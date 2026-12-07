package dev.herdr.core.transport

import java.io.ByteArrayOutputStream

/**
 * Wire-compatible Protobuf encoder/decoder for Mosh Protocol v2:
 * - TransportBuffers.Instruction (transportinstruction.proto)
 * - ClientBuffers.UserMessage / Keystroke / ResizeMessage (userinput.proto)
 * - HostBuffers.HostMessage / HostBytes / ResizeMessage / EchoAck (hostinput.proto)
 */
object MoshProtobuf {
    const val PROTOCOL_VERSION: Long = 2L

    data class TransportInstruction(
        val protocolVersion: Long = PROTOCOL_VERSION,
        val oldNum: Long = 0L,
        val newNum: Long = 0L,
        val ackNum: Long = 0L,
        val throwawayNum: Long = 0L,
        val diff: ByteArray = ByteArray(0),
        val chaff: ByteArray = ByteArray(0),
    )

    sealed class ClientInstruction {
        data class Keystroke(val keys: ByteArray) : ClientInstruction()
        data class Resize(val width: Int, val height: Int) : ClientInstruction()
    }

    sealed class HostInstruction {
        data class HostBytes(val bytes: ByteArray) : HostInstruction()
        data class Resize(val width: Int, val height: Int) : HostInstruction()
        data class EchoAck(val echoAckNum: Long) : HostInstruction()
    }

    // ---- TransportInstruction ----------------------------------------------

    fun encodeTransportInstruction(inst: TransportInstruction): ByteArray {
        val out = ByteArrayOutputStream(64 + inst.diff.size)
        if (inst.protocolVersion != 0L) writeVarintField(out, 1, inst.protocolVersion)
        if (inst.oldNum != 0L) writeVarintField(out, 2, inst.oldNum)
        if (inst.newNum != 0L) writeVarintField(out, 3, inst.newNum)
        if (inst.ackNum != 0L) writeVarintField(out, 4, inst.ackNum)
        if (inst.throwawayNum != 0L) writeVarintField(out, 5, inst.throwawayNum)
        if (inst.diff.isNotEmpty()) writeBytesField(out, 6, inst.diff)
        if (inst.chaff.isNotEmpty()) writeBytesField(out, 7, inst.chaff)
        return out.toByteArray()
    }

    fun decodeTransportInstruction(data: ByteArray): TransportInstruction {
        var protocolVersion = 0L
        var oldNum = 0L
        var newNum = 0L
        var ackNum = 0L
        var throwawayNum = 0L
        var diff = ByteArray(0)
        var chaff = ByteArray(0)

        var pos = 0
        while (pos < data.size) {
            val (tag, nextPos) = readVarint(data, pos)
            pos = nextPos
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (v, p2) = readVarint(data, pos)
                    pos = p2
                    when (field) {
                        1 -> protocolVersion = v
                        2 -> oldNum = v
                        3 -> newNum = v
                        4 -> ackNum = v
                        5 -> throwawayNum = v
                    }
                }
                2 -> {
                    val (bytes, p2) = readBytes(data, pos)
                    pos = p2
                    when (field) {
                        6 -> diff = bytes
                        7 -> chaff = bytes
                    }
                }
                else -> pos = skipField(data, pos, wireType)
            }
        }
        return TransportInstruction(protocolVersion, oldNum, newNum, ackNum, throwawayNum, diff, chaff)
    }

    // ---- Client UserMessage ------------------------------------------------

    fun encodeUserMessage(instructions: List<ClientInstruction>): ByteArray {
        val out = ByteArrayOutputStream()
        for (inst in instructions) {
            val inner = ByteArrayOutputStream()
            when (inst) {
                is ClientInstruction.Keystroke -> {
                    // Extension 2: Keystroke { optional bytes keys = 4; }
                    val ks = ByteArrayOutputStream()
                    writeBytesField(ks, 4, inst.keys)
                    writeBytesField(inner, 2, ks.toByteArray())
                }
                is ClientInstruction.Resize -> {
                    // Extension 3: ResizeMessage { optional int32 width = 5; optional int32 height = 6; }
                    val rs = ByteArrayOutputStream()
                    writeVarintField(rs, 5, inst.width.toLong())
                    writeVarintField(rs, 6, inst.height.toLong())
                    writeBytesField(inner, 3, rs.toByteArray())
                }
            }
            // UserMessage { repeated Instruction instruction = 1; }
            writeBytesField(out, 1, inner.toByteArray())
        }
        return out.toByteArray()
    }

    // ---- Host HostMessage --------------------------------------------------

    fun decodeHostMessage(data: ByteArray): List<HostInstruction> {
        val results = mutableListOf<HostInstruction>()
        var pos = 0
        while (pos < data.size) {
            val (tag, nextPos) = readVarint(data, pos)
            pos = nextPos
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (field == 1 && wireType == 2) {
                val (instBytes, p2) = readBytes(data, pos)
                pos = p2
                decodeHostInstruction(instBytes)?.let { results += it }
            } else {
                pos = skipField(data, pos, wireType)
            }
        }
        return results
    }

    fun encodeHostMessage(instructions: List<HostInstruction>): ByteArray {
        val out = ByteArrayOutputStream()
        for (inst in instructions) {
            val inner = ByteArrayOutputStream()
            when (inst) {
                is HostInstruction.HostBytes -> {
                    val hb = ByteArrayOutputStream()
                    writeBytesField(hb, 4, inst.bytes)
                    writeBytesField(inner, 2, hb.toByteArray())
                }
                is HostInstruction.Resize -> {
                    val rs = ByteArrayOutputStream()
                    writeVarintField(rs, 5, inst.width.toLong())
                    writeVarintField(rs, 6, inst.height.toLong())
                    writeBytesField(inner, 3, rs.toByteArray())
                }
                is HostInstruction.EchoAck -> {
                    val ea = ByteArrayOutputStream()
                    writeVarintField(ea, 8, inst.echoAckNum)
                    writeBytesField(inner, 7, ea.toByteArray())
                }
            }
            writeBytesField(out, 1, inner.toByteArray())
        }
        return out.toByteArray()
    }

    private fun decodeHostInstruction(data: ByteArray): HostInstruction? {
        var pos = 0
        while (pos < data.size) {
            val (tag, nextPos) = readVarint(data, pos)
            pos = nextPos
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (wireType == 2) {
                val (sub, p2) = readBytes(data, pos)
                pos = p2
                when (field) {
                    2 -> { // HostBytes { optional bytes hoststring = 4; }
                        extractBytesSubfield(sub, 4)?.let { return HostInstruction.HostBytes(it) }
                    }
                    3 -> { // ResizeMessage { optional int32 width = 5; optional int32 height = 6; }
                        val w = extractVarintSubfield(sub, 5)?.toInt()
                        val h = extractVarintSubfield(sub, 6)?.toInt()
                        if (w != null && h != null) return HostInstruction.Resize(w, h)
                    }
                    7 -> { // EchoAck { optional uint64 echo_ack_num = 8; }
                        extractVarintSubfield(sub, 8)?.let { return HostInstruction.EchoAck(it) }
                    }
                }
            } else {
                pos = skipField(data, pos, wireType)
            }
        }
        return null
    }

    private fun extractBytesSubfield(data: ByteArray, targetField: Int): ByteArray? {
        var pos = 0
        while (pos < data.size) {
            val (tag, p1) = readVarint(data, pos)
            pos = p1
            val field = (tag ushr 3).toInt()
            val wt = (tag and 0x07L).toInt()
            if (field == targetField && wt == 2) return readBytes(data, pos).first
            pos = skipField(data, pos, wt)
        }
        return null
    }

    private fun extractVarintSubfield(data: ByteArray, targetField: Int): Long? {
        var pos = 0
        while (pos < data.size) {
            val (tag, p1) = readVarint(data, pos)
            pos = p1
            val field = (tag ushr 3).toInt()
            val wt = (tag and 0x07L).toInt()
            if (field == targetField && wt == 0) return readVarint(data, pos).first
            pos = skipField(data, pos, wt)
        }
        return null
    }

    private fun writeVarintField(out: ByteArrayOutputStream, field: Int, value: Long) {
        writeVarint(out, ((field.toLong() shl 3) or 0L))
        writeVarint(out, value)
    }

    private fun writeBytesField(out: ByteArrayOutputStream, field: Int, bytes: ByteArray) {
        writeVarint(out, ((field.toLong() shl 3) or 2L))
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, raw: Long) {
        var v = raw
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
        var shift = 0
        var result = 0L
        var pos = start
        while (pos < data.size && shift < 64) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        return result to pos
    }

    private fun readBytes(data: ByteArray, start: Int): Pair<ByteArray, Int> {
        val (len, p1) = readVarint(data, start)
        val n = len.toInt().coerceIn(0, (data.size - p1).coerceAtLeast(0))
        return data.copyOfRange(p1, p1 + n) to (p1 + n)
    }

    private fun skipField(data: ByteArray, pos: Int, wireType: Int): Int = when (wireType) {
        0 -> readVarint(data, pos).second
        1 -> (pos + 8).coerceAtMost(data.size)
        2 -> readBytes(data, pos).second
        5 -> (pos + 4).coerceAtMost(data.size)
        else -> data.size
    }
}
