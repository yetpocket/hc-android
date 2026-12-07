package dev.herdr.core.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleSshTest {

    @Test
    fun authMethodOnlyAllowsSshKeyAndPassword() {
        assertEquals(listOf(AuthMethod.SSH_KEY, AuthMethod.PASSWORD), AuthMethod.entries)
    }

    @Test
    fun classifiesTailscaleAddressesAndMagicDnsHosts() {
        assertTrue(TailscaleSsh.isTailscaleIpv4Address("100.64.0.1"))
        assertTrue(TailscaleSsh.isTailscaleIpv4Address("100.127.255.254"))
        assertFalse(TailscaleSsh.isTailscaleIpv4Address("100.63.255.255"))
        assertFalse(TailscaleSsh.isTailscaleIpv4Address("100.128.0.1"))
        assertFalse(TailscaleSsh.isTailscaleIpv4Address("192.168.1.10"))
        assertFalse(TailscaleSsh.isTailscaleIpv4Address("100.064.0.1"))

        assertTrue(TailscaleSsh.isTailscaleIpv6Address("fd7a:115c:a1e0::1"))
        assertTrue(TailscaleSsh.isTailscaleIpv6Address("[FD7A:115C:A1E0:ab12::34]"))
        assertFalse(TailscaleSsh.isTailscaleIpv6Address("fe80::1"))
        assertFalse(TailscaleSsh.isTailscaleIpv6Address("2001:db8::1"))

        assertTrue(TailscaleSsh.isTailnetHost("devbox.tail1234.ts.net."))
        assertTrue(TailscaleSsh.isTailnetHost("fd7a:115c:a1e0::42"))
        assertFalse(TailscaleSsh.isTailnetHost("100.64.0.1"))
        assertTrue(TailscaleSsh.isTailscaleAddressOrHost("100.64.0.1"))
        assertTrue(TailscaleSsh.isTailscaleAddressOrHost("mac-studio.tailnet.ts.net"))
        assertFalse(TailscaleSsh.isTailscaleAddressOrHost("example.com"))
    }

    @Test
    fun parsesTailscaleStatusJsonAndFiltersConnectablePeers() {
        val raw = """
            {
              "Version": "1.82.0",
              "BackendState": "Running",
              "TUN": true,
              "CurrentTailnet": { "Name": "dev@example.com", "MagicDNSEnabled": true },
              "Self": {
                "ID": "self-node-1",
                "HostName": "my-mac",
                "DNSName": "my-mac.tail1234.ts.net.",
                "UserID": 1001,
                "TailscaleIPs": ["100.64.0.10", "fd7a:115c:a1e0::10"],
                "CapMap": { "https": [] }
              },
              "Peer": {
                "nodekey:aaa": {
                  "ID": "peer-linux",
                  "HostName": "prod-gpu",
                  "DNSName": "prod-gpu.tail1234.ts.net.",
                  "OS": "linux",
                  "UserID": 1001,
                  "TailscaleIPs": ["100.64.0.22"],
                  "Online": true,
                  "Active": true
                },
                "nodekey:bbb": {
                  "ID": "peer-shared",
                  "HostName": "ext-node",
                  "DNSName": "ext.other.ts.net.",
                  "OS": "linux",
                  "TailscaleIPs": ["100.64.0.99"],
                  "ShareeNode": true,
                  "Online": true
                },
                "nodekey:broken": "not-an-object"
              }
            }
        """.trimIndent()

        val status = TailscaleSsh.parseTailscaleStatus(raw)
        assertNotNull(status)
        assertEquals(true, status!!.running)
        assertEquals("my-mac.tail1234.ts.net", status.magicDnsName)
        assertEquals(listOf("100.64.0.10"), status.tailnetIpv4Addresses)
        assertEquals(true, status.httpsServeEnabled)
        assertEquals(false, status.userspaceNetworking)
        assertEquals(2, status.peers.size)

        val connectable = TailscaleSsh.connectablePeers(status)
        assertEquals(1, connectable.size)
        assertEquals("prod-gpu", connectable[0].displayName)
        assertEquals("prod-gpu.tail1234.ts.net", connectable[0].sshTargetHost)
    }

    @Test
    fun parsesTailscaleSshPrefsRespectingWantRunning() {
        assertTrue(TailscaleSsh.parseTailscaleSshEnabled("""{"RunSSH":true,"WantRunning":true}"""))
        assertFalse(TailscaleSsh.parseTailscaleSshEnabled("""{"RunSSH":true,"WantRunning":false}"""))
        assertFalse(TailscaleSsh.parseTailscaleSshEnabled("""{"RunSSH":false,"WantRunning":true}"""))
        assertFalse(TailscaleSsh.parseTailscaleSshEnabled("not json"))
    }

    @Test
    fun extractsTailscaleSshCheckModeUrlFromBanner() {
        val banner = """
            # Tailscale SSH requires an additional check.
            # To authenticate, visit: https://login.tailscale.com/a/0123456789abcdef
        """.trimIndent()
        assertTrue(TailscaleSsh.isTailscaleCheckBanner(banner))
        assertEquals(
            "https://login.tailscale.com/a/0123456789abcdef",
            TailscaleSsh.extractTailscaleCheckUrl(banner),
        )
        assertNull(TailscaleSsh.extractTailscaleCheckUrl("Welcome to Ubuntu 24.04 LTS"))
    }

    @Test
    fun classifiesTailscaleStderrDiagnostics() {
        assertEquals(
            TailscaleSsh.StderrDiagnostic.NOT_LOGGED_IN,
            TailscaleSsh.classifyStderrDiagnostic("Tailscale is not logged in. Run tailscale up."),
        )
        assertEquals(
            TailscaleSsh.StderrDiagnostic.NOT_RUNNING,
            TailscaleSsh.classifyStderrDiagnostic("tailscaled.service not running"),
        )
        assertEquals(
            TailscaleSsh.StderrDiagnostic.PERMISSION_DENIED,
            TailscaleSsh.classifyStderrDiagnostic("Access denied: operator required"),
        )
        assertNull(TailscaleSsh.classifyStderrDiagnostic("   "))
    }

    @Test
    fun hostUriParserSupportsTailscaleSchemeAndTransport() {
        val tsUri = HostUriParser.parse("tailscale://alice@devbox.tail1234.ts.net")
        assertNotNull(tsUri)
        assertEquals("alice", tsUri!!.username)
        assertEquals("devbox.tail1234.ts.net", tsUri.host)
        assertEquals(TransportMode.TAILSCALE_SSH, tsUri.transport)

        val tsJson = HostUriParser.parse("""{"host":"100.64.0.5","user":"root","transport":"tailscale"}""")
        assertNotNull(tsJson)
        assertEquals(TransportMode.TAILSCALE_SSH, tsJson!!.transport)
    }
}
