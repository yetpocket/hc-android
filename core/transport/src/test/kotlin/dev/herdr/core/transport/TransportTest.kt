package dev.herdr.core.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {

    @Test
    fun hostUriParserHandlesHerdrSshJsonAndShorthand() {
        val hc = HostUriParser.parse("hc://pair?host=10.0.0.7&port=2222&user=dev&name=buildbox&session=work")
        assertNotNull(hc)
        assertEquals("10.0.0.7", hc!!.host)
        assertEquals(2222, hc.port)
        assertEquals("dev", hc.username)
        assertEquals("work", hc.herdrSession)
        assertEquals(TransportMode.HERDR_CORE, hc.transport)

        val ssh = HostUriParser.parse("ssh://alice@my-vps.local:2200")
        assertNotNull(ssh)
        assertEquals("alice", ssh!!.username)
        assertEquals("my-vps.local", ssh.host)
        assertEquals(2200, ssh.port)
        assertEquals(TransportMode.SSH_SHELL, ssh.transport)

        val json = HostUriParser.parse("""{"host":"192.168.1.10","user":"ubuntu","transport":"mosh","name":"lab"}""")
        assertNotNull(json)
        assertEquals(TransportMode.MOSH, json!!.transport)
        assertEquals("lab", json.name)

        val short = HostUriParser.parse("root@10.0.0.5:2222")
        assertNotNull(short)
        assertEquals("10.0.0.5", short!!.host)
        assertEquals(2222, short.port)
    }

    @Test
    fun buildsRemoteHerdrConnectCommandAndParsesTmuxSessions() {
        val cmd = SshConnection.buildHerdrConnectCommand(sessionName = "dev")
        assertTrue(cmd.contains("exec hc connect --session 'dev'"))
        assertTrue(cmd.contains(".cargo/bin"))

        val tmux = SshConnection.parseTmuxSessionList(
            "main|3|1|Mon Dec 7 13:00:00 2026\nagents|5|0|Mon Dec 7 13:10:00 2026\n"
        )
        assertEquals(2, tmux.size)
        assertEquals("main", tmux[0].name)
        assertEquals(3, tmux[0].windowsOrTabs)
        assertEquals(1, tmux[0].attachedCount)
    }

    @Test
    fun generatesEd25519KeypairWithSha256Fingerprint() {
        val key = EncryptedKeyStore.generateKeyPair("phone-key", "ED25519")
        assertEquals("ED25519", key.algorithm)
        assertTrue(key.publicKeyOpenSsh.startsWith("ssh-ed25519 "))
        assertTrue(key.fingerprintSha256.startsWith("SHA256:"))
        assertTrue(key.privateKeyPem.contains("PRIVATE KEY"))
    }
}
