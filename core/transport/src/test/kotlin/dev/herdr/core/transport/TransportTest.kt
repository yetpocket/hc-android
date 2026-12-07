package dev.herdr.core.transport

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class TransportTest {

    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "").replace("\n", "")
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    @Test
    fun aes128Ocb3MatchesOfficialRfc7253AppendixATestVectors() {
        val key = hex("000102030405060708090A0B0C0D0E0F")
        val ocb = Aes128Ocb3(key)

        // Vector 1: Empty plaintext, empty AAD
        val n1 = hex("BBAA99887766554433221100")
        val ct1 = ocb.encrypt(n1, ByteArray(0), ByteArray(0))
        assertArrayEquals(hex("785407BFFFC8AD9EDCC5520AC9111EE6"), ct1)
        assertArrayEquals(ByteArray(0), ocb.decrypt(n1, ct1, ByteArray(0)))

        // Vector 2: 8-byte plaintext, 8-byte AAD
        val n2 = hex("BBAA99887766554433221101")
        val p2 = hex("0001020304050607")
        val a2 = hex("0001020304050607")
        val ct2 = ocb.encrypt(n2, p2, a2)
        assertArrayEquals(hex("6820B3657B6F615A5725BDA0D3B4EB3A257C9AF1F8F03009"), ct2)
        assertArrayEquals(p2, ocb.decrypt(n2, ct2, a2))

        // Vector 3: 40-byte plaintext (multi-block + partial tail), 40-byte AAD (verified against RFC 7253 & OpenSSL 3 aes-128-ocb)
        val n3 = hex("BBAA9988776655443322110D")
        val p3 = hex("000102030405060708090A0B0C0D0E0F101112131415161718191A1B1C1D1E1F2021222324252627")
        val a3 = hex("000102030405060708090A0B0C0D0E0F101112131415161718191A1B1C1D1E1F2021222324252627")
        val ct3 = ocb.encrypt(n3, p3, a3)
        assertArrayEquals(
            hex("D5CA91748410C1751FF8A2F618255B68A0A12E093FF454606E59F9C1D0DDC54B65E8628E568BAD7AED07BA06A4A69483A7035490C5769E60"),
            ct3,
        )
        assertArrayEquals(p3, ocb.decrypt(n3, ct3, a3))

        // Vector 4: nonce ending 0F (bottom = 15, non-byte-aligned stretch shift!)
        val n4 = hex("BBAA9988776655443322110F")
        val ct4 = ocb.encrypt(n4, p3, a3)
        assertArrayEquals(
            hex("4412923493C57D5DE0D700F753CCE0D1D2D95060122E9F15A5DDBFC5787E50B5CC55EE507BCB084E240A353649432AC6C1BDA9ACBA93F56D"),
            ct4,
        )
        assertArrayEquals(p3, ocb.decrypt(n4, ct4, a3))

        // Tampered ciphertext must be rejected
        val tampered = ct3.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        assertNull(ocb.decrypt(n3, tampered, a3))
    }

    @Test
    fun moshSspProtobufAndDatagramExchangeHandlesHostBytesAndEchoAck() {
        val rawKey = hex("00112233445566778899AABBCCDDEEFF")
        val keyB64 = Base64.getEncoder().encodeToString(rawKey).trimEnd('=')

        val receivedOutput = StringBuilder()
        var ackedEcho = -1L
        var resizedTo: Pair<Int, Int>? = null

        val client = MoshUdpClient(
            host = "127.0.0.1",
            port = 60001,
            base64Key22 = keyB64,
            onHostBytes = { receivedOutput.append(it.decodeToString()) },
            onHostResize = { w, h -> resizedTo = w to h },
            onEchoAck = { ackedEcho = it },
        )

        // Simulate server -> client SSP packet carrying HostBytes + Resize + EchoAck
        val hostMsg = MoshProtobuf.encodeHostMessage(
            listOf(
                MoshProtobuf.HostInstruction.HostBytes("Welcome to Mosh SSP!".toByteArray()),
                MoshProtobuf.HostInstruction.Resize(100, 32),
                MoshProtobuf.HostInstruction.EchoAck(7L),
            )
        )
        val tInst = MoshProtobuf.TransportInstruction(
            protocolVersion = 2L,
            oldNum = 0L,
            newNum = 1L,
            ackNum = 2L,
            diff = hostMsg,
        )
        val compressed = MoshUdpClient.compressZlib(MoshProtobuf.encodeTransportInstruction(tInst))
        val fragment = ByteBuffer.allocate(10 + compressed.size).order(ByteOrder.BIG_ENDIAN)
            .putLong(99L)
            .putShort(0x8000.toShort()) // final=1, frag=0
            .put(compressed)
            .array()

        val serverDatagram = client.sealDatagram(
            nowMs = 12345L,
            fragment = fragment,
            directionBit = MoshUdpClient.DIRECTION_TO_CLIENT,
        )
        client.handleIncomingDatagram(serverDatagram, nowMs = 12380L)

        assertEquals("Welcome to Mosh SSP!", receivedOutput.toString())
        assertEquals(100 to 32, resizedTo)
        assertEquals(7L, ackedEcho)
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

        // Nested TLV 53 -> 70 -> cert bytes [0x30, 0x82, 0x01]
        val mockPivData = byteArrayOf(0x53, 0x05, 0x70, 0x03, 0x30, 0x82.toByte(), 0x01)
        assertArrayEquals(
            byteArrayOf(0x30, 0x82.toByte(), 0x01),
            PivSmartCardManager.extractCertFromPivData(mockPivData),
        )
    }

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
