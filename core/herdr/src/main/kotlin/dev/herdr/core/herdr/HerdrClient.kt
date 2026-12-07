package dev.herdr.core.herdr

import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * High-level typed client for all herdr-core OpenRPC methods (generation 1).
 */
class HerdrClient(private val protocol: HerdrProtocol) {

    data class AttachedStream(
        val channel: Long,
        val stream: Channel<HerdrProtocol.StreamEvent>,
        val sizeControl: Boolean,
        val automaticInputSupported: Boolean,
        val resizeNotificationsSupported: Boolean,
        val terminal: JsonObject,
    )

    data class DocResult(
        val document: HerdrDocument.Document,
        val version: Long,
    )

    data class ExecResult(
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
    )

    val helloInfo: HerdrProtocol.HelloInfo? get() = protocol.helloInfo

    suspend fun serverStatus(): JsonObject =
        protocol.call("server.status").jsonObject

    suspend fun terminalList(all: Boolean = false): List<TerminalRecord> {
        val params = buildJsonObject { if (all) put("all", true) }
        val res = protocol.call("terminal.list", params).jsonObject
        val arr = res["terminals"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { EventLines.parseTerminalRecord(it) }
    }

    suspend fun terminalRun(
        argv: List<String>? = null,
        line: String? = null,
        cwd: String? = null,
        name: String? = null,
        onMachine: String? = null,
        keep: Boolean = true,
        labels: Map<String, String> = emptyMap(),
    ): TerminalRecord {
        val params = buildJsonObject {
            if (!argv.isNullOrEmpty()) {
                put("argv", buildJsonArray { argv.forEach { add(JsonPrimitive(it)) } })
            }
            if (!line.isNullOrBlank()) put("line", line)
            if (!cwd.isNullOrBlank()) put("cwd", cwd)
            if (!name.isNullOrBlank()) put("name", name)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
            put("keep", keep)
            if (labels.isNotEmpty()) {
                put("labels", buildJsonObject { labels.forEach { (k, v) -> put(k, v) } })
            }
        }
        val res = protocol.call("terminal.run", params).jsonObject
        val termObj = (res["terminal"] as? JsonObject) ?: res
        return EventLines.parseTerminalRecord(termObj)
            ?: TerminalRecord(address = res["address"]?.jsonPrimitive?.contentOrNull ?: "t0", state = "live")
    }

    suspend fun terminalAttach(
        address: String,
        cols: Int,
        rows: Int,
        observe: Boolean = false,
        history: Boolean = true,
    ): AttachedStream {
        val params = buildJsonObject {
            put("terminal", address)
            put("cols", cols.coerceAtLeast(10))
            put("rows", rows.coerceAtLeast(4))
            put("observe", observe)
            put("history", history)
            if (observe && protocol.helloInfo?.supportsResizeNotifications == true) {
                put("resize_notifications", true)
            }
        }
        val res = protocol.call("terminal.attach", params).jsonObject
        val channelId = res["channel"]?.jsonPrimitive?.longOrNull
            ?: error("terminal.attach missing channel id")
        val ch = protocol.registerStream(channelId)
        return AttachedStream(
            channel = channelId,
            stream = ch,
            sizeControl = res["size_control"]?.jsonPrimitive?.booleanOrNull ?: !observe,
            automaticInputSupported = res["automatic_input"]?.jsonPrimitive?.booleanOrNull ?: false,
            resizeNotificationsSupported = res["resize_notifications"]?.jsonPrimitive?.booleanOrNull ?: false,
            terminal = (res["terminal"] as? JsonObject) ?: res,
        )
    }

    suspend fun terminalSend(address: String, text: String) {
        protocol.call("terminal.send", buildJsonObject {
            put("terminal", address)
            put("text", text)
        })
    }

    suspend fun terminalKeys(address: String, keys: List<String>) {
        protocol.call("terminal.keys", buildJsonObject {
            put("terminal", address)
            put("keys", buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } })
        })
    }

    suspend fun terminalRead(address: String): String {
        val res = protocol.call("terminal.read", buildJsonObject { put("terminal", address) }).jsonObject
        return res["text"]?.jsonPrimitive?.contentOrNull
            ?: res["screen"]?.jsonPrimitive?.contentOrNull
            ?: ""
    }

    suspend fun terminalKill(address: String) {
        protocol.call("terminal.kill", buildJsonObject { put("terminal", address) })
    }

    suspend fun terminalInterrupt(address: String) {
        protocol.call("terminal.interrupt", buildJsonObject { put("terminal", address) })
    }

    suspend fun terminalKeep(address: String, keep: Boolean = true) {
        protocol.call("terminal.keep", buildJsonObject {
            put("terminal", address)
            put("keep", keep)
        })
    }

    suspend fun terminalLabel(address: String, labels: Map<String, String?>) {
        protocol.call("terminal.label", buildJsonObject {
            put("terminal", address)
            put("labels", buildJsonObject {
                labels.forEach { (k, v) ->
                    if (v == null) put(k, kotlinx.serialization.json.JsonNull) else put(k, v)
                }
            })
        })
    }

    /**
     * Uploads a file or image into a terminal's machine via herdr-core chunked `terminal.put_*`
     * and returns the remote path that can be pasted into the agent/terminal.
     */
    suspend fun terminalPut(address: String, fileName: String, bytes: ByteArray): String {
        val chunkSize = 64 * 1024
        if (bytes.size <= chunkSize) {
            val res = protocol.call("terminal.put", buildJsonObject {
                put("terminal", address)
                put("name", fileName)
                put("data", Base64.getEncoder().encodeToString(bytes))
            }).jsonObject
            return res["path"]?.jsonPrimitive?.contentOrNull ?: ""
        }
        val begin = protocol.call("terminal.put_begin", buildJsonObject {
            put("terminal", address)
            put("name", fileName)
            put("size", bytes.size)
        }).jsonObject
        val putId = begin["id"]?.jsonPrimitive?.contentOrNull ?: error("terminal.put_begin missing id")
        try {
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + chunkSize, bytes.size)
                val slice = bytes.copyOfRange(offset, end)
                protocol.call("terminal.put_chunk", buildJsonObject {
                    put("id", putId)
                    put("data", Base64.getEncoder().encodeToString(slice))
                })
                offset = end
            }
            val done = protocol.call("terminal.put_finish", buildJsonObject { put("id", putId) }).jsonObject
            return done["path"]?.jsonPrimitive?.contentOrNull ?: ""
        } catch (t: Throwable) {
            runCatching { protocol.call("terminal.put_abort", buildJsonObject { put("id", putId) }) }
            throw t
        }
    }

    suspend fun docGet(name: String = HerdrDocument.DOC_NAME, onMachine: String? = null): DocResult {
        val params = buildJsonObject {
            put("name", name)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
        }
        val res = protocol.call("doc.get", params).jsonObject
        val doc = HerdrDocument.parseDocument(res["value"])
        val version = res["version"]?.jsonPrimitive?.longOrNull ?: 0L
        return DocResult(doc, version)
    }

    suspend fun docSet(
        doc: HerdrDocument.Document,
        version: Long,
        name: String = HerdrDocument.DOC_NAME,
        onMachine: String? = null,
    ): Long {
        val safeDoc = HerdrDocument.fitWithinLimit(doc)
        val params = buildJsonObject {
            put("name", name)
            put("value", HerdrDocument.serializeDocument(safeDoc))
            put("version", version)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
        }
        val res = protocol.call("doc.set", params).jsonObject
        return res["version"]?.jsonPrimitive?.longOrNull ?: (version + 1L)
    }

    suspend fun eventsSubscribe(): Pair<EventLines, Channel<HerdrProtocol.StreamEvent>> {
        val res = protocol.call("events.subscribe", buildJsonObject {
            put("docs", buildJsonArray { add(JsonPrimitive(HerdrDocument.DOC_NAME)) })
        }).jsonObject
        val channelId = res["channel"]?.jsonPrimitive?.longOrNull
            ?: error("events.subscribe missing channel")
        val ch = protocol.registerStream(channelId)
        return EventLines(res) to ch
    }

    suspend fun machineList(): List<MachineInfo> {
        val res = protocol.call("machine.list").jsonObject
        val arr = res["machines"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            MachineInfo(
                name = name,
                id = obj["id"]?.jsonPrimitive?.contentOrNull ?: name,
                host = obj["host"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "connected",
                keepsRunningAfterLogout = obj["keeps_running_after_logout"]?.jsonPrimitive?.booleanOrNull,
                logoutLingerUser = obj["logout_linger_user"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    suspend fun machineAdd(target: String, name: String? = null, session: String? = null, via: String? = null): JsonObject {
        return protocol.call("machine.add", buildJsonObject {
            if (target.isNotBlank()) put("target", target)
            if (!name.isNullOrBlank()) put("name", name)
            if (!session.isNullOrBlank()) put("session", session)
            if (!via.isNullOrBlank()) put("via", via)
        }).jsonObject
    }

    suspend fun machineExec(line: String, cwd: String? = null, onMachine: String? = null, timeoutSec: Int = 15): ExecResult {
        val res = protocol.call("machine.exec", buildJsonObject {
            put("line", line)
            if (!cwd.isNullOrBlank()) put("cwd", cwd)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
            put("timeout", timeoutSec)
        }).jsonObject
        return ExecResult(
            stdout = res["stdout"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            stderr = res["stderr"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            exitCode = res["exit_code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: res["status"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: 0,
        )
    }

    suspend fun fileRead(path: String, cwd: String? = null, onMachine: String? = null): String {
        val res = protocol.call("file.read", buildJsonObject {
            put("path", path)
            if (!cwd.isNullOrBlank()) put("cwd", cwd)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
        }).jsonObject
        return res["data"]?.jsonPrimitive?.contentOrNull
            ?: res["content"]?.jsonPrimitive?.contentOrNull
            ?: ""
    }

    suspend fun fileWrite(path: String, data: String, cwd: String? = null, onMachine: String? = null) {
        protocol.call("file.write", buildJsonObject {
            put("path", path)
            put("data", data)
            if (!cwd.isNullOrBlank()) put("cwd", cwd)
            if (!onMachine.isNullOrBlank()) put("on", onMachine)
        })
    }

    fun sendInput(channel: Long, bytes: ByteArray) = protocol.sendStreamData(channel, bytes)
    fun sendResize(channel: Long, cols: Int, rows: Int) = protocol.sendResize(channel, cols, rows)
    fun sendFocus(channel: Long, focused: Boolean) = protocol.sendFocus(channel, focused)
    fun closeStream(channel: Long) = protocol.closeStream(channel)
}
