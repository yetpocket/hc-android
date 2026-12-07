package dev.herdr.core.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportSecurityTest {

    @Test
    fun shellEscapeHandlesQuotesBackticksAndSubshells() {
        val payloads = listOf(
            "simple",
            "with spaces",
            "a'b'c",
            "\$(touch /tmp/pwned)",
            "`id`",
            "foo; rm -rf /",
        )
        for (p in payloads) {
            val escaped = SshConnection.shellEscape(p)
            assertTrue(escaped.startsWith("'"))
            assertTrue(escaped.endsWith("'"))
        }
    }

    @Test
    fun moshConnectLineBoundaryValidation() {
        assertNull(SshConnection.parseMoshConnectLine("MOSH CONNECT 0 4NeCCgvZFe2RnPgrcU1PQw", "1.2.3.4"))
        assertNull(SshConnection.parseMoshConnectLine("MOSH CONNECT 65536 4NeCCgvZFe2RnPgrcU1PQw", "1.2.3.4"))
        assertNotNull(SshConnection.parseMoshConnectLine("banner\nMOSH CONNECT 60001 4NeCCgvZFe2RnPgrcU1PQw\n", "1.2.3.4"))
        assertNotNull(SshConnection.parseMoshConnectLine("MOSH CONNECT 65535 4NeCCgvZFe2RnPgrcU1PQw==", "1.2.3.4"))
    }

    @Test
    fun hostUriParserHandlesAllValidTransportsAndBlocksBadInput() {
        assertNull(HostUriParser.parse(""))
        assertNull(HostUriParser.parse("   "))
        assertNull(HostUriParser.parse("host\u0000evil"))
        assertNull(HostUriParser.parse("herdr://pair?host=10.0.0.1&user=bad user"))

        val moshJson = HostUriParser.parse("""{"host":"10.1.2.3","port":2222,"user":"ops","transport":"mosh","name":"edge"}""")
        assertNotNull(moshJson)
        assertEquals(TransportMode.MOSH, moshJson!!.transport)
        assertEquals(2222, moshJson.port)

        val etUri = HostUriParser.parse("herdr://pair?host=10.1.2.4&user=dev&transport=et")
        assertNotNull(etUri)
        assertEquals(TransportMode.ETERNAL_TERMINAL, etUri!!.transport)
    }

    @Test
    fun keygenSupportsEd25519EcdsaAndRsaWithSha256Fingerprints() {
        for (alg in listOf("ED25519", "ECDSA", "RSA")) {
            val k = EncryptedKeyStore.generateKeyPair("test-$alg", alg)
            assertEquals(alg, k.algorithm)
            assertTrue(k.fingerprintSha256.startsWith("SHA256:"))
            assertTrue(k.privateKeyPem.contains("PRIVATE KEY"))
            assertTrue(k.publicKeyOpenSsh.isNotBlank())
        }
    }

    @Test
    fun pivBuildsApdusForAllFourStandardSlots() {
        for (slot in PivSmartCardManager.PivSlot.entries) {
            val getCert = PivSmartCardManager.buildGetCertificateApdu(slot)
            assertEquals(0xCB, getCert[1].toInt() and 0xFF)
            val auth = PivSmartCardManager.buildGeneralAuthenticateApdu(0x11, slot, ByteArray(32) { 1 })
            assertEquals(0x87, auth[1].toInt() and 0xFF)
            assertEquals(slot.slotId, auth[3])
        }
    }
}
