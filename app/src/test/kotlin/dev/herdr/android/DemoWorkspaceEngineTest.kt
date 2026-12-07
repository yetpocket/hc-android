package dev.herdr.android

import dev.herdr.android.state.DemoWorkspaceEngine
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.DiffParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoWorkspaceEngineTest {

    @Test
    fun demoSeedPopulatesMultiMachineSpacesAgentsAndDiffs() {
        val seed = DemoWorkspaceEngine.createSeed(nowMs = 1_000_000L)
        assertEquals(3, seed.workspace.spaces.size)
        assertTrue(seed.workspace.spaces.any { it.isWorktree })
        assertTrue(seed.workspace.spaces.any { it.machine == "prod-gpu" })

        val inbox = seed.workspace.inboxAgents()
        assertEquals(2, inbox.size)
        assertEquals(AgentStatus.BLOCKED, inbox.first().effectiveStatus())

        val diffs = DiffParser.parseUnifiedDiff(seed.sampleDiff)
        assertEquals(2, diffs.size)
        assertNotNull(seed.emulators["t1"])
        assertNotNull(seed.chatSessions["t1"]?.pendingApproval)

        // Simulating approval updates terminal output and returns "done"
        val nextStatus = DemoWorkspaceEngine.handleDemoInput("t1", "y\r", seed.emulators["t1"]!!)
        assertEquals("done", nextStatus)
        assertTrue(seed.emulators["t1"]!!.extractAllText().contains("BUILD SUCCESSFUL"))
    }
}
