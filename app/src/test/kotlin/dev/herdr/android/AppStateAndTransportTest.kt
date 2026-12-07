package dev.herdr.android

import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.SessionConnectionState
import dev.herdr.core.transport.HostUriParser
import dev.herdr.core.transport.SshConnection
import dev.herdr.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStateAndTransportTest {

    @Test
    fun defaultUiStateHasNoMockData() {
        val ui = HcUiState()
        assertTrue("Hosts must start empty until user adds or restores from vault", ui.hosts.isEmpty())
        assertTrue("Active sessions must start empty", ui.activeSessions.isEmpty())
        assertTrue("Inbox entries must start empty", ui.inboxEntries.isEmpty())
        assertTrue("Workspace spaces must start empty", ui.workspace.spaces.isEmpty())
        assertTrue("Diff files must start empty", ui.gateway.diffFiles.isEmpty())
        assertTrue("Files list must start empty", ui.gateway.files.isEmpty())
        assertTrue("Agent usages must start empty", ui.agentUsages.isEmpty())
        assertEquals(ConnectionStatus.Disconnected, ui.connectionStatus)
        assertEquals(SessionConnectionState.Idle, ui.activeSessionState)
    }

    @Test
    fun hostUriParserMarksPairedSchemesAndSupportsAutoTransport() {
        val paired = HostUriParser.parse("herdr://pair?host=10.0.0.5&user=dev&name=workstation&transport=auto")
        assertNotNull(paired)
        assertTrue(paired!!.isPaired)
        assertEquals(TransportMode.AUTO, paired.transport)
        assertEquals("workstation", paired.displayName)

        val ssh = HostUriParser.parse("ssh://ops@192.168.1.20:2222")
        assertNotNull(ssh)
        assertFalse(ssh!!.isPaired)
        assertEquals(TransportMode.SSH_SHELL, ssh.transport)
    }

    @Test
    fun listeningPortParserExtractsDevServersAndSkipsSshd() {
        val ssOutput = """
            State  Recv-Q Send-Q Local Address:Port Peer Address:Port Process
            LISTEN 0      128    0.0.0.0:22         0.0.0.0:*         users:(("sshd",pid=900,fd=3))
            LISTEN 0      511    127.0.0.1:3000     0.0.0.0:*         users:(("next-server",pid=1402,fd=21))
            LISTEN 0      511    [::1]:5173         [::]:*            users:(("vite",pid=1811,fd=19))
            LISTEN 0      128    127.0.0.1:8080     0.0.0.0:*         users:(("uvicorn",pid=2100,fd=11))
        """.trimIndent()
        val servers = SshConnection.parseListeningPorts(ssOutput, "h1", "prod-gpu")
        assertEquals(3, servers.size)
        assertEquals(listOf(3000, 5173, 8080), servers.map { it.port })
        assertEquals("next-server", servers[0].processName)
        assertEquals("vite", servers[1].processName)
        assertEquals("uvicorn", servers[2].processName)
    }
}
