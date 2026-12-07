package dev.herdr.core.herdr

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream

class HerdrCoreTest {

    @Test
    fun frameEncodeDecodeRoundTrip() {
        val resizePayload = HerdrFrame.encodeResize(120, 40)
        val encoded = HerdrFrame.encode(7L, HerdrFrame.KIND_RESIZE, resizePayload)
        val decoded = HerdrFrame.readFrame(ByteArrayInputStream(encoded))
        assertNotNull(decoded)
        assertEquals(7L, decoded!!.channel)
        assertEquals(HerdrFrame.KIND_RESIZE, decoded.kind)
        assertEquals(120 to 40, HerdrFrame.decodeResize(decoded.payload))
        assertNull(HerdrFrame.readFrame(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun protocolHandshakeRpcAndAttachStream() = runBlocking {
        val c2sIn = PipedInputStream(64 * 1024)
        val c2sOut = PipedOutputStream(c2sIn)
        val s2cIn = PipedInputStream(64 * 1024)
        val s2cOut = PipedOutputStream(s2cIn)

        val serverThread = Thread {
            // 1. Read plain-mode hello line
            val line = c2sIn.bufferedReader().readLine()
            assertTrue(line.contains("\"method\":\"hello\""))
            val reply = """{"jsonrpc":"2.0","id":1,"result":{"generation":1,"version":"0.2.0","core":{"id":"c1","name":"box"},"methods":["terminal.list","terminal.attach","doc.get","doc.set","events.subscribe"],"features":["automatic_input","resize_notifications"]}}""" + "\n"
            s2cOut.write(reply.toByteArray())
            s2cOut.flush()

            // 2. Read framed terminal.attach RPC on channel 0
            val reqFrame = HerdrFrame.readFrame(c2sIn)!!
            assertEquals(0L, reqFrame.channel)
            val reqObj = Json.parseToJsonElement(reqFrame.payload.decodeToString()).jsonObject
            val reqId = reqObj["id"]!!.jsonPrimitive.content.toLong()
            assertEquals("terminal.attach", reqObj["method"]!!.jsonPrimitive.content)

            val attachReply = """{"jsonrpc":"2.0","id":$reqId,"result":{"channel":42,"size_control":true,"automatic_input":true,"terminal":{"address":"t1"}}}"""
            HerdrFrame.writeFrame(s2cOut, 0L, HerdrFrame.KIND_DATA, attachReply.toByteArray())

            // 3. Push stream output on channel 42, then close
            Thread.sleep(25)
            HerdrFrame.writeFrame(s2cOut, 42L, HerdrFrame.KIND_DATA, "hello herdr\r\n".toByteArray())
            HerdrFrame.writeFrame(s2cOut, 42L, HerdrFrame.KIND_CLOSE, """{"reason":"exited"}""".toByteArray())
        }.apply { isDaemon = true; start() }

        val proto = HerdrProtocol(s2cIn, c2sOut)
        val hello = proto.connectAndHandshake()
        assertEquals(1L, hello.generation)
        assertEquals("0.2.0", hello.version)
        assertTrue(hello.supportsAutomaticInput)

        val client = HerdrClient(proto)
        val attached = client.terminalAttach("t1", cols = 80, rows = 24)
        assertEquals(42L, attached.channel)
        assertTrue(attached.sizeControl)

        val first = attached.stream.receive() as HerdrProtocol.StreamEvent.Data
        assertEquals("hello herdr\r\n", first.bytes.decodeToString())
        val closed = attached.stream.receive() as HerdrProtocol.StreamEvent.Closed
        assertTrue(closed.reasonJson.contains("exited"))

        proto.close()
        serverThread.join(1000)
    }

    @Test
    fun documentRoundTripPreservesLayoutAndUnknownFields() {
        val raw = Json.parseToJsonElement(
            """
            {
              "spaces": [
                {
                  "id": "sp1",
                  "name": "hc-android",
                  "folder": "/data00/codes/hc-android",
                  "custom_desktop_flag": true,
                  "tabs": [
                    {
                      "id": "tb1",
                      "name": "build",
                      "root": {
                        "id": "r1",
                        "type": "row",
                        "children": [
                          {"id": "p1", "type": "block", "content": {"terminal": "t1"}, "name": "agent"},
                          {"id": "p2", "type": "block", "content": {"terminal": "t2"}, "size": {"weight": 2.0}}
                        ]
                      }
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val doc = HerdrDocument.parseDocument(raw)
        assertEquals(1, doc.spaces.size)
        assertEquals(JsonPrimitive(true), doc.spaces.first().rest["custom_desktop_flag"])

        val spaces = HerdrWorkspace.fromDocument(doc, machine = "vps")
        assertEquals("vps/sp1", spaces.first().id)
        val tab = spaces.first().tabs.first()
        assertEquals(listOf("vps/t1", "vps/t2"), tab.addresses())

        val ws = HerdrWorkspace(spaces = spaces, activeSpaceId = spaces.first().id)
        val exported = ws.toDocumentForMachine("vps")
        assertEquals("sp1", exported.spaces.first().id)
        val reParsed = HerdrDocument.nodeFromJson(exported.spaces.first().tabs.first().root, machine = null)
        assertEquals(listOf("t1", "t2"), reParsed.allPanes().map { it.terminal })
    }

    @Test
    fun workspaceAgentRollupAndSeenTurn() {
        val tBlocked = TerminalRecord("t1", "live", statusWord = "blocked", agentApp = "claude-code", turn = 3, statusMs = 200)
        val tDoneUnseen = TerminalRecord("t2", "live", statusWord = "done", agentApp = "codex", turn = 5, statusMs = 300)
        val tDoneSeen = TerminalRecord(
            "t3", "live", statusWord = "done", agentApp = "claude-code", turn = 4, statusMs = 100,
            labels = mapOf("herdr.seen" to "4"),
        )
        assertEquals(AgentStatus.BLOCKED, tBlocked.effectiveStatus())
        assertEquals(AgentStatus.DONE, tDoneUnseen.effectiveStatus())
        assertEquals(AgentStatus.IDLE, tDoneSeen.effectiveStatus())

        val ws = HerdrWorkspace(
            terminals = mapOf("t1" to tBlocked, "t2" to tDoneUnseen, "t3" to tDoneSeen),
        )
        assertEquals(AgentStatus.BLOCKED, ws.rollupStatus(listOf("t1", "t2", "t3")))
        assertEquals(listOf("t1", "t2"), ws.inboxAgents().map { it.address })
    }

    @Test
    fun eventLinesParsesSplitNdjsonChunks() {
        val snap = buildJsonObject {
            put("seq", 10)
            put("terminals", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("address", "t1")
                    put("state", "live")
                    put("cwd", "/repo")
                })
            })
        }
        val lines = EventLines(snap)
        assertEquals(1, lines.currentTerminals().size)

        val chunk1 = """{"method":"terminal.status","params":{"seq":11,"address":"t1","status":{"state":"working","app":"claude-code"}"""
        val chunk2 = """}}""" + "\n" + """{"method":"doc.changed","params":{"seq":12}}""" + "\n"
        val d1 = lines.pushBytes(chunk1.toByteArray())
        assertTrue(!d1.terminalsChanged && !d1.docsChanged)
        val d2 = lines.pushBytes(chunk2.toByteArray())
        assertTrue(d2.terminalsChanged && d2.docsChanged)
        assertEquals("working", lines.currentTerminals()["t1"]?.statusWord)
        assertEquals("claude-code", lines.currentTerminals()["t1"]?.agentApp)
    }

    @Test
    fun chatAndDiffParsersExtractStructuredItems() {
        val chat = ChatSessionParser.parseFromTerminalSnapshot(
            address = "t1",
            lines = listOf(
                "> Fix the build script",
                "⏺ Read(scripts/build.sh)",
                "⏺ Edit(scripts/build.sh)",
                "I updated scripts/build.sh to export JAVA_HOME.",
                "Do you want to run this command? [y/n]",
            ),
        )
        assertEquals(2, chat.messages.size)
        assertEquals(ChatRole.USER, chat.messages[0].role)
        assertEquals(2, chat.messages[1].toolSteps.size)
        assertNotNull(chat.pendingApproval)

        val diff = DiffParser.parseUnifiedDiff(
            """
            diff --git a/app/Main.kt b/app/Main.kt
            index 1111111..2222222 100644
            --- a/app/Main.kt
            +++ b/app/Main.kt
            @@ -10,3 +10,4 @@ fun main() {
                 println("hello")
            -    val old = 1
            +    val fresh = 2
            +    println(fresh)
            """.trimIndent()
        )
        assertEquals(1, diff.size)
        assertEquals("app/Main.kt", diff[0].path)
        assertEquals(2, diff[0].additions)
        assertEquals(1, diff[0].deletions)
    }

    @Test
    fun jsonlSessionReaderParsesClaudeThinkingToolsUsageAndSubagents() {
        val jsonl = """
            {"uuid":"u1","type":"user","message":{"role":"user","content":"Implement Mosh SSP"}}
            {"uuid":"u2","type":"assistant","message":{"role":"assistant","model":"claude-opus-4-6","usage":{"input_tokens":42000},"content":[{"type":"thinking","thinking":"Checking RFC 7253 OCB3 vectors"},{"type":"tool_use","id":"tu1","name":"Agent","input":{"description":"verify OCB3"}},{"type":"text","text":"Implemented AES-128-OCB3 and Mosh SSP."}]}}
        """.trimIndent()
        val parsed = JsonlSessionReader.parseJsonlTranscript("t1", jsonl)
        assertNotNull(parsed)
        assertEquals("claude-opus-4-6", parsed!!.modelName)
        assertEquals(2, parsed.messages.size)
        assertEquals("Checking RFC 7253 OCB3 vectors", parsed.messages[1].thinking)
        assertEquals(1, parsed.subagents.size)
        assertEquals(21, parsed.contextUsagePercent)
    }
}
