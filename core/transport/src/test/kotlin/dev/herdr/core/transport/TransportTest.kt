package dev.herdr.core.transport

import com.jcraft.jsch.HostKeyRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {

    @Test
    fun strictTofuRejectsChangedMitmHostKeyBeforeAuth() {
        val goodKey = "ssh-ed25519-good-host-key-bytes".toByteArray()
        val mitmKey = "ssh-ed25519-evil-mitm-key-bytes".toByteArray()
        val goodFp = EncryptedKeyStore.computeOpenSshSha256(goodKey)

        // 1. Unknown host: TOFU pins on first connect
        var pinned: KnownHostPin? = null
        val firstRepo = SshConnector.StrictTofuHostKeyRepository(
            logicalHostPort = "10.0.0.7:22",
            knownPins = emptyMap(),
            onHostKeyVerify = { _, _, _, existing -> SshConnector.HostKeyPromptResult(accepted = existing == null, pin = existing == null) },
            onHostKeyPinned = { pinned = it },
        )
        assertEquals(HostKeyRepository.OK, firstRepo.check("10.0.0.7", goodKey))
        assertNotNull(pinned)
        assertEquals(goodFp, pinned!!.fingerprintSha256)

        // 2. Pinned host with matching key: OK
        val pinnedRepo = SshConnector.StrictTofuHostKeyRepository(
            logicalHostPort = "10.0.0.7:22",
            knownPins = mapOf("10.0.0.7:22" to pinned!!),
            onHostKeyVerify = { _, _, _, existing -> SshConnector.HostKeyPromptResult(accepted = existing == null, pin = false) },
            onHostKeyPinned = {},
        )
        assertEquals(HostKeyRepository.OK, pinnedRepo.check("10.0.0.7", goodKey))

        // 3. Pinned host presenting a DIFFERENT key (MITM): must fail closed with CHANGED
        assertEquals(HostKeyRepository.CHANGED, pinnedRepo.check("10.0.0.7", mitmKey))
    }

    @Test
    fun moshConnectParserStrictlyValidatesPortAnd22CharAesKey() {
        val valid = SshConnection.parseMoshConnectLine(
            "MOSH CONNECT 60001 4NeCCgvZFe2RnPgrcU1PQw\n",
            "10.0.0.7",
        )
        assertNotNull(valid)
        assertEquals(60001, valid!!.port)
        assertEquals("4NeCCgvZFe2RnPgrcU1PQw", valid.key)

        // Invalid port (>65535) or truncated key must be rejected
        assertNull(SshConnection.parseMoshConnectLine("MOSH CONNECT 99999 4NeCCgvZFe2RnPgrcU1PQw", "10.0.0.7"))
        assertNull(SshConnection.parseMoshConnectLine("MOSH CONNECT 60001 shortkey", "10.0.0.7"))
    }

    @Test
    fun shellEscapeNeutralizesInjectionPayloads() {
        val malicious = "main'; rm -rf / #"
        val escaped = SshConnection.shellEscape(malicious)
        assertEquals("'main'\"'\"'; rm -rf / #'", escaped)
        val cmd = SshConnection.buildHerdrConnectCommand(sessionName = malicious)
        assertTrue(cmd.contains("--session 'main'\"'\"'; rm -rf / #'"))
    }

    @Test
    fun hostUriParserRejectsInjectionAndParsesValidTargets() {
        assertNull(HostUriParser.parse("root@10.0.0.7\nrm -rf /"))
        assertNull(HostUriParser.parse("ssh://evil;id@10.0.0.7:22"))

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
    }

    @Test
    fun pivSmartCardBuildsValidIso7816ApdusAndExtractsCertTlv() {
        val select = PivSmartCardManager.buildSelectPivApdu()
        assertEquals(0x00, select[0].toInt() and 0xFF)
        assertEquals(0xA4, select[1].toInt() and 0xFF)
        assertEquals(11, select[4].toInt() and 0xFF)

        val verify = PivSmartCardManager.buildVerifyPinApdu("123456")
        assertEquals(0x20, verify[1].toInt() and 0xFF)
        assertEquals(0x80, verify[3].toInt() and 0xFF)
        assertEquals(0xFF, verify[verify.size - 1].toInt() and 0xFF)

        val mockPivData = byteArrayOf(0x53, 0x05, 0x70, 0x03, 0x30, 0x82.toByte(), 0x01)
        assertArrayEquals(
            byteArrayOf(0x30, 0x82.toByte(), 0x01),
            PivSmartCardManager.extractCertFromPivData(mockPivData),
        )
    }

    @Test
    fun parsesTmuxSessionsAndGeneratesEd25519Keypair() {
        val tmux = SshConnection.parseTmuxSessionList(
            "main|3|1|Mon Dec 7 13:00:00 2026\nagents|5|0|Mon Dec 7 13:10:00 2026\n"
        )
        assertEquals(2, tmux.size)
        assertEquals("main", tmux[0].name)

        val key = EncryptedKeyStore.generateKeyPair("phone-key", "ED25519")
        assertEquals("ED25519", key.algorithm)
        assertTrue(key.publicKeyOpenSsh.startsWith("ssh-ed25519 "))
        assertTrue(key.fingerprintSha256.startsWith("SHA256:"))
        assertTrue(key.privateKeyPem.contains("PRIVATE KEY"))
    }
}
