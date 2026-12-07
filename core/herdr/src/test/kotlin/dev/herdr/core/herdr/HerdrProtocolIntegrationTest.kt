package dev.herdr.core.herdr

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream

class HerdrProtocolIntegrationTest {

    @Test
    fun concurrentRpcChunkedPutAndEventsSubscribeOverFramedWire() = runBlocking {
        val c2sIn = PipedInputStream(256 * 1024)
        val c2sOut = PipedOutputStream(c2sIn)
        val s2cIn = PipedInputStream(256 * 1024)
        val s2cOut = PipedOutputStream(s2cIn)

        val uploadedChunks = mutableListOf<ByteArray>()

        val mockCore = Thread {
            // 1. Plain hello (read byte-by-byte without read-ahead so framed bytes aren't buffered away)
            val helloBytes = java.io.ByteArrayOutputStream()
            while (true) {
                val b = c2sIn.read()
                if (b == -1 || b == '\n'.code) break
                helloBytes.write(b)
            }
            val helloLine = helloBytes.toString(Charsets.UTF_8.name())
            assertTrue(helloLine.contains("hello"))
            val helloReply = """{"jsonrpc":"2.0","id":1,"result":{"generation":1,"version":"0.2.1","core":{"id":"c0","name":"devbox"},"methods":["terminal.list","terminal.put_begin","terminal.put_chunk","terminal.put_finish","doc.get","doc.set","events.subscribe"],"features":["automatic_input","resize_notifications"]}}""" + "\n"
            s2cOut.write(helloReply.toByteArray())
            s2cOut.flush()

            // 2. Handle framed RPCs until EOF
            while (true) {
                val frame = HerdrFrame.readFrame(c2sIn) ?: break
                if (frame.channel != 0L || frame.kind != HerdrFrame.KIND_DATA) continue
                val req = Json.parseToJsonElement(frame.payload.decodeToString()).jsonObject
                val id = req["id"]!!.jsonPrimitive.content.toLong()
                val method = req["method"]!!.jsonPrimitive.content
                val params = req["params"]!!.jsonObject

                val resultJson = when (method) {
                    "doc.get" -> """{"version":3,"value":{"spaces":[]}}"""
                    "doc.set" -> """{"version":4}"""
                    "terminal.put_begin" -> """{"id":"put-99"}"""
                    "terminal.put_chunk" -> {
                        val b64 = params["data"]!!.jsonPrimitive.content
                        uploadedChunks += java.util.Base64.getDecoder().decode(b64)
                        """{"ok":true}"""
                    }
                    "terminal.put_finish" -> """{"path":"/tmp/herdr-uploads/photo.png"}"""
                    "events.subscribe" -> """{"channel":77,"seq":5,"terminals":[{"address":"t1","state":"live","cwd":"/repo"}]}"""
                    else -> """{}"""
                }
                val reply = """{"jsonrpc":"2.0","id":$id,"result":$resultJson}"""
                HerdrFrame.writeFrame(s2cOut, 0L, HerdrFrame.KIND_DATA, reply.toByteArray())

                if (method == "events.subscribe") {
                    val ev = """{"method":"terminal.status","params":{"seq":6,"address":"t1","status":{"state":"blocked","app":"claude-code"}}}""" + "\n"
                    HerdrFrame.writeFrame(s2cOut, 77L, HerdrFrame.KIND_DATA, ev.toByteArray())
                    HerdrFrame.writeFrame(s2cOut, 77L, HerdrFrame.KIND_CLOSE, """{}""".toByteArray())
                }
            }
        }.apply { isDaemon = true; start() }

        val proto = HerdrProtocol(s2cIn, c2sOut)
        val hello = proto.connectAndHandshake()
        assertEquals("0.2.1", hello.version)
        val client = HerdrClient(proto)

        // Concurrent doc.get + chunked terminal.put (> 64 KiB triggers begin/chunk/finish)
        val payload = ByteArray(140 * 1024) { (it % 251).toByte() }
        val docDeferred = async { client.docGet() }
        val putDeferred = async { client.terminalPut("t1", "photo.png", payload) }

        assertEquals(3L, docDeferred.await().version)
        assertEquals("/tmp/herdr-uploads/photo.png", putDeferred.await())
        assertEquals(payload.size, uploadedChunks.sumOf { it.size })

        // Verify events.subscribe incremental update
        val (lines, ch) = client.eventsSubscribe()
        val dataEv = ch.receive() as HerdrProtocol.StreamEvent.Data
        val delta = lines.pushBytes(dataEv.bytes)
        assertTrue(delta.terminalsChanged)
        assertEquals(AgentStatus.BLOCKED, lines.currentTerminals()["t1"]?.effectiveStatus())

        proto.close()
        mockCore.join(1000)
    }

    @Test
    fun workspaceFullLifecycleSplitZoomSettleCloseAndReopen() {
        val p1 = HerdrDocument.Pane("p1", "t1", name = "agent")
        val tab1 = TabState("tb1", "main", HerdrDocument.LayoutNode.Leaf(p1), focusedPaneId = "p1")
        val space1 = SpaceState("sp1", "hc-android", "/repo/hc-android", tabs = listOf(tab1), activeTabId = "tb1")
        var ws = HerdrWorkspace(
            spaces = listOf(space1),
            activeSpaceId = "sp1",
            terminals = mapOf(
                "t1" to TerminalRecord("t1", "live", statusWord = "working", agentApp = "claude-code"),
                "t2" to TerminalRecord("t2", "live", statusWord = "idle"),
                "t9" to TerminalRecord("t9", "live", parent = "t1", statusWord = "done", agentApp = "claude-code", turn = 2),
            ),
        )

        // Split focused pane horizontally -> 2 panes in Row
        ws = ws.splitFocusedPane(HerdrDocument.Axis.ROW, "t2", "p2", "split-1")
        assertEquals(listOf("t1", "t2"), ws.activeTab()!!.addresses())
        assertEquals("p2", ws.focusedPane()!!.id)

        // Toggle zoom on focused pane
        ws = ws.toggleZoom()
        assertEquals("p2", ws.activeTab()!!.zoomedPaneId)
        ws = ws.toggleZoom()
        assertNull(ws.activeTab()!!.zoomedPaneId)

        // Focus a worker terminal not in any pane -> opens in Peek
        ws = ws.focusTerminal("t9")
        assertEquals("t9", ws.peekTerminalAddress)
        assertEquals("t9", ws.focusedTerminalAddress())

        // Close p2 -> collapses split back to leaf p1
        ws = ws.closePane("p2")
        assertEquals(listOf("t1"), ws.activeTab()!!.addresses())

        // Settle & unsettle tab
        ws = ws.settleTab("tb1", nowMs = 999L)
        assertEquals(999L, ws.activeTab()!!.settledAtMs)
        ws = ws.unsettleTab("tb1")
        assertNull(ws.activeTab()!!.settledAtMs)

        // Close last pane -> closes tab & space, records in recentClosedSpaces
        ws = ws.closePane("p1")
        assertTrue(ws.spaces.isEmpty())
        assertEquals(1, ws.recentClosedSpaces.size)
        assertEquals("hc-android", ws.recentClosedSpaces.first().name)
        assertFalse(ws.recentClosedSpaces.first().folder.isEmpty())
        assertNotNull(ws.recentClosedSpaces.first())
    }
}
