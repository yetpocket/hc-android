package dev.herdr.core.transport

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Tailscale SSH classification, status/prefs parsing, remote peer discovery,
 * local Android VPN detection, and Check Mode banner URL extraction.
 *
 * Ported from t3code's `@t3tools/tailscale` and host classification utilities.
 */
object TailscaleSsh {

    const val TAILSCALE_ANDROID_PACKAGE = "com.tailscale.ipn"
    const val TAILNET_RESOLVER_ADDRESS = "100.100.100.100"
    const val MACOS_TAILSCALED_SOCKET = "/var/run/tailscaled.socket"
    const val DEFAULT_TAILSCALE_SERVE_PORT = 443

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    enum class StderrDiagnostic(val wireName: String) {
        NO_EXISTING_HANDLER("no-existing-handler"),
        NOT_LOGGED_IN("not-logged-in"),
        NOT_RUNNING("not-running"),
        PERMISSION_DENIED("permission-denied"),
        UNSUPPORTED_TARGET("unsupported-target"),
        UNKNOWN("unknown"),
    }

    private val stderrDiagnosticPatterns: List<Pair<Regex, StderrDiagnostic>> = listOf(
        Regex("handler does not exist", RegexOption.IGNORE_CASE) to StderrDiagnostic.NO_EXISTING_HANDLER,
        Regex("not logged in|logged out|needs? login", RegexOption.IGNORE_CASE) to StderrDiagnostic.NOT_LOGGED_IN,
        Regex(
            "doesn't appear to be running|tailscaled\\.service not running|tailscale is stopped|" +
                "tailscaled: the system cannot find the file specified|" +
                "failed to connect to local tailscale[\\s\\S]*(connection refused|no such file or directory|cannot find the file)",
            RegexOption.IGNORE_CASE,
        ) to StderrDiagnostic.NOT_RUNNING,
        Regex("permission denied|access denied|must be root|operation not permitted", RegexOption.IGNORE_CASE) to
            StderrDiagnostic.PERMISSION_DENIED,
        Regex("doesn't support connecting to remote destinations", RegexOption.IGNORE_CASE) to
            StderrDiagnostic.UNSUPPORTED_TARGET,
    )

    /**
     * Classifies CLI stderr without quoting raw output (which may contain auth keys or node names).
     */
    fun classifyStderrDiagnostic(stderr: String): StderrDiagnostic? {
        if (stderr.isBlank()) return null
        return stderrDiagnosticPatterns.firstOrNull { (pattern, _) -> pattern.containsMatchIn(stderr) }?.second
            ?: StderrDiagnostic.UNKNOWN
    }

    data class TailscalePeer(
        val stableNodeId: String,
        val hostName: String?,
        val magicDnsName: String?,
        val os: String?,
        val tailnetIpv4Addresses: List<String>,
        val tailnetIpv6Addresses: List<String>,
        val userId: String?,
        val tags: List<String>,
        val sharedIn: Boolean,
        val online: Boolean,
        val lastSeen: String?,
        val keyExpired: Boolean,
        val active: Boolean,
        val curAddr: String?,
        val relay: String?,
        val peerRelay: String?,
    ) {
        val displayName: String
            get() = magicDnsName?.substringBefore('.')?.takeIf { it.isNotBlank() }
                ?: hostName?.takeIf { it.isNotBlank() }
                ?: tailnetIpv4Addresses.firstOrNull()
                ?: tailnetIpv6Addresses.firstOrNull()
                ?: stableNodeId

        val sshTargetHost: String
            get() = magicDnsName?.takeIf { it.isNotBlank() }
                ?: tailnetIpv4Addresses.firstOrNull()
                ?: tailnetIpv6Addresses.firstOrNull()
                ?: hostName.orEmpty()
    }

    data class TailscaleUser(
        val userId: String,
        val loginName: String?,
    )

    data class TailscaleStatus(
        val running: Boolean?,
        val backendState: String?,
        val version: String?,
        val magicDnsName: String?,
        val tailnetIpv4Addresses: List<String>,
        val tailnetIpv6Addresses: List<String>,
        val httpsServeEnabled: Boolean?,
        val selfNodeId: String?,
        val selfUserId: String?,
        val selfTags: List<String>,
        val keyExpiry: String?,
        val keyExpired: Boolean,
        val health: List<String>,
        val magicDnsEnabled: Boolean?,
        val tailnetName: String?,
        val userspaceNetworking: Boolean?,
        val peers: List<TailscalePeer>,
        val users: List<TailscaleUser>,
    )

    data class TailscaleExitNode(
        val name: String?,
        val online: Boolean,
    )

    data class LocalStatus(
        val isVpnActive: Boolean = false,
        val isTailscaleDetected: Boolean = false,
        val ipv4Addresses: List<String> = emptyList(),
        val ipv6Addresses: List<String> = emptyList(),
        val isTailscaleAppInstalled: Boolean = false,
    ) {
        val primaryIp: String?
            get() = ipv4Addresses.firstOrNull() ?: ipv6Addresses.firstOrNull()
    }

    // ---- Host & Address Classification (from t3code hostClassification.ts & tailscale.ts) ----

    fun normalizeHostname(host: String): String =
        host.trim()
            .lowercase()
            .removePrefix("[")
            .removeSuffix("]")
            .trimEnd('.')

    private fun parseIpv4Octets(host: String): IntArray? {
        val normalized = normalizeHostname(host)
        val parts = normalized.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || !part.all(Char::isDigit)) return null
            if (part.length > 1 && part[0] == '0') return null
            val v = part.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v
        }
        return out
    }

    private fun parseIpv6Hextets(host: String): IntArray? {
        val normalized = normalizeHostname(host).substringBefore('%')
        if (!normalized.contains(':')) return null
        val halves = normalized.split("::")
        if (halves.size > 2) return null
        val head = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val tail = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()
        val hextetRegex = Regex("^[0-9a-f]{1,4}$")
        if (head.any { !hextetRegex.matches(it) } || tail.any { !hextetRegex.matches(it) }) return null
        val missing = 8 - head.size - tail.size
        if ((halves.size == 1 && missing != 0) || (halves.size == 2 && missing < 1)) return null
        val out = IntArray(8)
        var idx = 0
        for (h in head) out[idx++] = h.toInt(16)
        idx += missing
        for (t in tail) out[idx++] = t.toInt(16)
        return out
    }

    private fun ipv6PrefixMatches(address: IntArray, prefix: IntArray, prefixLength: Int): Boolean {
        val fullHextets = prefixLength / 16
        for (i in 0 until fullHextets) {
            if (address[i] != prefix[i]) return false
        }
        val remainingBits = prefixLength % 16
        if (remainingBits == 0) return true
        val mask = (0xffff shl (16 - remainingBits)) and 0xffff
        return (address[fullHextets] and mask) == (prefix[fullHextets] and mask)
    }

    /**
     * Strict dotted-quad IPv4 address in 100.64.0.0/10 (RFC 6598 CGNAT, used by Tailscale).
     */
    fun isTailscaleIpv4Address(address: String): Boolean {
        val parts = parseIpv4Octets(address) ?: return false
        return parts[0] == 100 && parts[1] in 64..127
    }

    /**
     * Tailscale ULA IPv6 address in `fd7a:115c:a1e0::/48`.
     */
    fun isTailscaleIpv6Address(address: String): Boolean {
        val hextets = parseIpv6Hextets(address) ?: return false
        return ipv6PrefixMatches(hextets, intArrayOf(0xfd7a, 0x115c, 0xa1e0, 0, 0, 0, 0, 0), 48)
    }

    /**
     * MagicDNS (`*.ts.net`) or `fd7a:115c:a1e0::/48` uniquely identifies Tailscale.
     */
    fun isTailnetHost(host: String): Boolean {
        val normalized = normalizeHostname(host)
        if (normalized.endsWith(".ts.net")) return true
        return isTailscaleIpv6Address(normalized)
    }

    /**
     * True when [host] is either a Tailscale MagicDNS name, Tailscale IPv6, or 100.64.0.0/10 IPv4.
     */
    fun isTailscaleAddressOrHost(host: String): Boolean =
        isTailnetHost(host) || isTailscaleIpv4Address(host)

    /**
     * Detects whether a network interface belongs to Tailscale (from t3code tailscaleEndpointProvider.ts).
     */
    fun isTailscaleInterface(interfaceName: String, addresses: List<InetAddress>): Boolean {
        val isNamedTailscale = Regex("^tailscale(?:\\d+|ipv[46])?$", RegexOption.IGNORE_CASE).matches(interfaceName)
        val isTunLike = Regex("^(?:tailscale|tun|utun)\\d*$", RegexOption.IGNORE_CASE).matches(interfaceName)
        return addresses.any { addr ->
            if (addr.isLoopbackAddress || addr.isLinkLocalAddress) return@any false
            val hostAddr = addr.hostAddress?.substringBefore('%') ?: return@any false
            when (addr) {
                is Inet6Address -> isTailscaleIpv6Address(hostAddr)
                is Inet4Address -> (isNamedTailscale || isTunLike) && isTailscaleIpv4Address(hostAddr)
                else -> false
            }
        }
    }

    /**
     * Inspects this Android device's local network interfaces, VPN transport, and Tailscale app presence.
     */
    fun detectLocalStatus(context: Context): LocalStatus {
        val vpnActive = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.allNetworks?.any { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            } == true
        }.getOrDefault(false)

        val appInstalled = runCatching {
            context.packageManager.getPackageInfo(TAILSCALE_ANDROID_PACKAGE, 0)
            true
        }.getOrDefault(false)

        val v4 = linkedSetOf<String>()
        val v6 = linkedSetOf<String>()
        var matchedTailscaleIf = false

        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses?.toList().orEmpty()
                if (isTailscaleInterface(iface.name, addrs)) {
                    matchedTailscaleIf = true
                    for (addr in addrs) {
                        val raw = addr.hostAddress?.substringBefore('%') ?: continue
                        if (addr is Inet4Address && isTailscaleIpv4Address(raw)) v4 += raw
                        if (addr is Inet6Address && isTailscaleIpv6Address(raw)) v6 += raw
                    }
                }
            }
        }

        return LocalStatus(
            isVpnActive = vpnActive,
            isTailscaleDetected = matchedTailscaleIf || (vpnActive && (v4.isNotEmpty() || v6.isNotEmpty())),
            ipv4Addresses = v4.toList(),
            ipv6Addresses = v6.toList(),
            isTailscaleAppInstalled = appInstalled,
        )
    }

    // ---- Tailscale JSON Status / Prefs / Exit Node Parsers (from t3code packages/tailscale) ----

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.rawIdStr(key: String): String? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.content.trim().takeIf { it.isNotEmpty() && it != "null" }
    }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.strList(key: String): List<String> =
        (this[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

    private fun normalizeMagicDnsName(raw: String?): String? =
        raw?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }

    private fun timeOrNull(raw: String?): String? =
        raw?.takeIf { it.isNotEmpty() && !it.startsWith("0001-01-01") }

    /**
     * Parses `tailscale status --json` leniently (one malformed peer never hides the rest).
     */
    fun parseTailscaleStatus(rawStatusJson: String): TailscaleStatus? = runCatching {
        val root = json.parseToJsonElement(rawStatusJson).jsonObject
        val backendState = root.str("BackendState")
        val selfObj = root["Self"] as? JsonObject
        val selfIps = selfObj?.strList("TailscaleIPs").orEmpty()
        val capMap = selfObj?.get("CapMap") as? JsonObject
        val currentTailnet = root["CurrentTailnet"] as? JsonObject

        val peers = mutableListOf<TailscalePeer>()
        val peerMap = root["Peer"] as? JsonObject
        if (peerMap != null) {
            for ((_, elem) in peerMap) {
                val p = elem as? JsonObject ?: continue
                val stableId = p.rawIdStr("ID") ?: continue
                val ips = p.strList("TailscaleIPs")
                val altSharer = p.rawIdStr("AltSharerUserID")
                val sharedIn = (altSharer != null && altSharer != "0") || (p.bool("ShareeNode") == true)
                peers += TailscalePeer(
                    stableNodeId = stableId,
                    hostName = p.str("HostName"),
                    magicDnsName = normalizeMagicDnsName(p.str("DNSName")),
                    os = p.str("OS"),
                    tailnetIpv4Addresses = ips.filter(::isTailscaleIpv4Address),
                    tailnetIpv6Addresses = ips.filter(::isTailscaleIpv6Address),
                    userId = p.rawIdStr("UserID"),
                    tags = p.strList("Tags"),
                    sharedIn = sharedIn,
                    online = p.bool("Online") == true,
                    lastSeen = timeOrNull(p.str("LastSeen")),
                    keyExpired = p.bool("Expired") == true,
                    active = p.bool("Active") == true,
                    curAddr = p.str("CurAddr"),
                    relay = p.str("Relay"),
                    peerRelay = p.str("PeerRelay"),
                )
            }
        }

        val users = mutableListOf<TailscaleUser>()
        val userMap = root["User"] as? JsonObject
        if (userMap != null) {
            for ((uid, elem) in userMap) {
                val uObj = elem as? JsonObject
                users += TailscaleUser(userId = uid, loginName = uObj?.str("LoginName"))
            }
        }

        TailscaleStatus(
            running = backendState?.let { it == "Running" },
            backendState = backendState,
            version = root.str("Version"),
            magicDnsName = normalizeMagicDnsName(selfObj?.str("DNSName")),
            tailnetIpv4Addresses = selfIps.filter(::isTailscaleIpv4Address),
            tailnetIpv6Addresses = selfIps.filter(::isTailscaleIpv6Address),
            httpsServeEnabled = capMap?.containsKey("https"),
            selfNodeId = selfObj?.rawIdStr("ID"),
            selfUserId = selfObj?.rawIdStr("UserID"),
            selfTags = selfObj?.strList("Tags").orEmpty(),
            keyExpiry = timeOrNull(selfObj?.str("KeyExpiry")),
            keyExpired = selfObj?.bool("Expired") == true,
            health = root.strList("Health"),
            magicDnsEnabled = currentTailnet?.bool("MagicDNSEnabled"),
            tailnetName = currentTailnet?.str("Name"),
            userspaceNetworking = root.bool("TUN")?.let { !it },
            peers = peers.sortedWith(compareByDescending<TailscalePeer> { it.online }.thenBy { it.displayName.lowercase() }),
            users = users,
        )
    }.getOrNull()

    /**
     * Parses `tailscale debug prefs` (or `/localapi/v0/prefs`):
     * `tailscale down` clears `WantRunning` while keeping `RunSSH`, so both are checked.
     */
    fun parseTailscaleSshEnabled(rawPrefsJson: String): Boolean = runCatching {
        val root = json.parseToJsonElement(rawPrefsJson).jsonObject
        val runSsh = root.bool("RunSSH") == true
        val wantRunning = root.bool("WantRunning") != false
        runSsh && wantRunning
    }.getOrDefault(false)

    /**
     * Parses active Exit Node info from `tailscale status --json`.
     */
    fun parseTailscaleExitNode(rawStatusJson: String): TailscaleExitNode? = runCatching {
        val root = json.parseToJsonElement(rawStatusJson).jsonObject
        val exitStatus = root["ExitNodeStatus"] as? JsonObject ?: return null
        val peerMap = root["Peer"] as? JsonObject
        val exitPeer = peerMap?.values
            ?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { it.bool("ExitNode") == true }
        val dnsLabel = exitPeer?.str("DNSName")?.substringBefore('.')?.takeIf { it.isNotBlank() }
        val hostName = exitPeer?.str("HostName")
        TailscaleExitNode(
            name = dnsLabel ?: hostName,
            online = exitStatus.bool("Online") == true,
        )
    }.getOrNull()

    /**
     * Selects connectable online peers from a parsed [TailscaleStatus] (skipping shared-in nodes
     * and peers without any Tailscale IP or MagicDNS name).
     */
    fun connectablePeers(status: TailscaleStatus): List<TailscalePeer> {
        if (status.running == false) return emptyList()
        return status.peers.filter { peer ->
            !peer.sharedIn && peer.sshTargetHost.isNotBlank()
        }
    }

    // ---- Remote Tailscale CLI / Socket Command Builders (from t3code RemoteOpenTargets & tailscale.ts) ----

    private const val REMOTE_TAILSCALE_BIN_RESOLVE =
        """TS_BIN=""; for cand in tailscale /usr/local/bin/tailscale /opt/homebrew/bin/tailscale /Applications/Tailscale.app/Contents/MacOS/Tailscale; do if command -v "${'$'}cand" >/dev/null 2>&1 || [ -x "${'$'}cand" ]; then TS_BIN="${'$'}cand"; break; fi; done"""

    fun buildRemoteTailscaleStatusCommand(): String =
        """sh -c '$REMOTE_TAILSCALE_BIN_RESOLVE; if [ -n "${'$'}TS_BIN" ]; then "${'$'}TS_BIN" status --json 2>/dev/null; fi'"""

    /**
     * Reads Tailscale SSH preference JSON on a remote host via `tailscale debug prefs`
     * or macOS open-source tailscaled unix socket (`/var/run/tailscaled.socket`).
     */
    fun buildRemoteTailscaleSshPrefsCommand(): String =
        """sh -c 'if [ -S "$MACOS_TAILSCALED_SOCKET" ] && command -v curl >/dev/null 2>&1; then curl -fsS --max-time 2 --unix-socket "$MACOS_TAILSCALED_SOCKET" http://local-tailscaled.sock/localapi/v0/prefs 2>/dev/null; else $REMOTE_TAILSCALE_BIN_RESOLVE; if [ -n "${'$'}TS_BIN" ]; then "${'$'}TS_BIN" debug prefs 2>/dev/null; fi; fi'"""

    // ---- Tailscale SSH Check-Mode Banner & Auth URL Extraction ----

    private val httpsUrlRegex = Regex("""https://[^\s"'<>()]+""", RegexOption.IGNORE_CASE)

    /**
     * Extracts the browser authorization URL sent by Tailscale SSH Check Mode
     * (e.g. `# To authenticate, visit: https://login.tailscale.com/a/1234567890abcdef`).
     */
    fun extractTailscaleCheckUrl(banner: String): String? {
        if (banner.isBlank()) return null
        val urls = httpsUrlRegex.findAll(banner).map { it.value.trimEnd('.', ',', ';', ')') }.toList()
        if (urls.isEmpty()) return null
        val tailscaleAuthUrl = urls.firstOrNull { url ->
            url.contains("login.tailscale.com/a/", ignoreCase = true) ||
                url.contains("tailscale.com/", ignoreCase = true) ||
                banner.contains("Tailscale SSH", ignoreCase = true) ||
                banner.contains("To authenticate, visit", ignoreCase = true)
        }
        return tailscaleAuthUrl
    }

    fun isTailscaleCheckBanner(banner: String): Boolean =
        extractTailscaleCheckUrl(banner) != null ||
            banner.contains("Tailscale SSH requires", ignoreCase = true)
}
