package dev.herdr.core.transport

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.util.UUID

@Serializable
enum class TransportMode(val displayName: String, val badge: String) {
    AUTO("Auto (Herdr / Mosh / SSH)", "auto"),
    HERDR_CORE("Herdr Core (hc connect)", "herdr"),
    MOSH("Mosh (Roaming UDP)", "mosh"),
    SSH_SHELL("SSH Terminal", "ssh"),
    TAILSCALE_SSH("Tailscale SSH", "tailscale"),
    TMUX("SSH + tmux", "tmux"),
    ETERNAL_TERMINAL("Eternal Terminal (ET)", "et"),
}

@Serializable
enum class AuthMethod(val displayName: String) {
    SSH_KEY("SSH Key"),
    PASSWORD("Password"),
}

@Serializable
enum class AgentKeyScope(val displayName: String) {
    CONNECTION("Connection key only"),
    ALL("All vault keys"),
}

@Serializable
enum class AgentApprovalPolicy(val displayName: String) {
    ASK("Ask every time"),
    SESSION("Once per session"),
    AUTO("Allow automatically"),
}

@Serializable
data class PortForwardRule(
    val id: String = UUID.randomUUID().toString(),
    val localPort: Int,
    val remoteHost: String = "127.0.0.1",
    val remotePort: Int,
    val label: String = "",
)

@Serializable
data class HostProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val icon: String = "server", // server
    val host: String,
    val port: Int = 22,
    val username: String = "root",
    val transport: TransportMode = TransportMode.AUTO,
    val authMethod: AuthMethod = AuthMethod.SSH_KEY,
    val keyId: String? = null,
    val password: String = "",
    val herdrSession: String = "",
    val hcPath: String = "",
    val tmuxSession: String = "",
    val jumpHostId: String? = null,
    val agentForwarding: Boolean = false,
    val agentKeyScope: AgentKeyScope = AgentKeyScope.CONNECTION,
    val agentApprovalPolicy: AgentApprovalPolicy = AgentApprovalPolicy.ASK,
    val moshPortRange: String = "",
    val moshPath: String = "",
    val moshUseRemoteIp: Boolean = false,
    val etPort: Int = 2022,
    val hookPort: Int = 0,
    val isPaired: Boolean = false,
    val portForwards: List<PortForwardRule> = emptyList(),
    val lastConnectedMs: Long = 0L,
) {
    val targetLabel: String
        get() {
            val portPart = if (port == 22) "" else ":$port"
            return "$username@$host$portPart"
        }

    val displayName: String
        get() = name.ifBlank { host }
}

@Serializable
data class SshKeyRecord(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val algorithm: String, // "ED25519" | "RSA" | "ECDSA"
    val publicKeyOpenSsh: String,
    val privateKeyPem: String,
    val fingerprintSha256: String,
    val hasPassphrase: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class KnownHostPin(
    val hostPort: String,
    val algorithm: String,
    val fingerprintSha256: String,
    val pinnedAtMs: Long = System.currentTimeMillis(),
)

data class RemoteSessionCandidate(
    val kind: String, // "herdr" | "tmux"
    val name: String,
    val detail: String,
    val attachedCount: Int = 0,
    val windowsOrTabs: Int = 1,
)

data class RemoteFileEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedEpochSec: Long,
    val permissions: String,
)

data class RemoteDevServer(
    val hostId: String,
    val hostName: String,
    val port: Int,
    val processName: String,
    val bindAddress: String = "127.0.0.1",
)

data class HostCapabilities(
    val remoteHostname: String = "",
    val hasHerdr: Boolean = false,
    val hasMosh: Boolean = false,
    val hasTmux: Boolean = false,
    val hasEt: Boolean = false,
    val hasTailscaleSsh: Boolean = false,
)

data class HostProbeResult(
    val reachable: Boolean,
    val authenticated: Boolean,
    val rttMs: Long = 0L,
    val capabilities: HostCapabilities = HostCapabilities(),
    val error: String? = null,
)

data class HostMetricsSnapshot(
    val hostname: String,
    val osInfo: String,
    val uptime: String,
    val cpuCores: Int,
    val loadAvg: String,
    val memUsedMb: Long,
    val memTotalMb: Long,
    val diskUsedPercent: Int,
    val diskSummary: String,
    val capturedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Parses QR pairing payloads (`hc://pair?...`, `herdr://pair?...`, `ssh://user@host:port`,
 * or JSON host setup payloads) into a [HostProfile].
 */
object HostUriParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): HostProfile? {
        val text = raw.trim()
        if (text.isEmpty() || text.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
        val parsed = when {
            text.startsWith("{") -> parseJson(text)
            text.startsWith("ssh://", ignoreCase = true) ||
                text.startsWith("hc://", ignoreCase = true) ||
                text.startsWith("herdr://", ignoreCase = true) ||
                text.startsWith("tailscale://", ignoreCase = true) -> parseUri(text)
            else -> {
                val atIdx = text.indexOf('@')
                val user = if (atIdx > 0) text.substring(0, atIdx) else "root"
                val hostPort = if (atIdx > 0) text.substring(atIdx + 1) else text
                val colonIdx = hostPort.lastIndexOf(':')
                val host = if (colonIdx > 0) hostPort.substring(0, colonIdx) else hostPort
                val port = if (colonIdx > 0) hostPort.substring(colonIdx + 1).toIntOrNull() ?: 22 else 22
                HostProfile(name = host, host = host, port = port, username = user)
            }
        } ?: return null
        return parsed.takeIf { isSafeHost(it.host) && isSafeUser(it.username) && it.port in 1..65535 }
    }

    private fun isSafeHost(h: String): Boolean =
        h.isNotBlank() && h.length <= 253 && h.all { it.isLetterOrDigit() || it in ".-_:" }

    private fun isSafeUser(u: String): Boolean =
        u.isNotBlank() && u.length <= 64 && u.all { it.isLetterOrDigit() || it in "._-@" }

    private fun parseJson(text: String): HostProfile? = runCatching {
        val obj = json.parseToJsonElement(text).jsonObject
        val host = obj["host"]?.jsonPrimitive?.contentOrNull
            ?: obj["hostname"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val user = obj["user"]?.jsonPrimitive?.contentOrNull
            ?: obj["username"]?.jsonPrimitive?.contentOrNull
            ?: "root"
        val port = obj["port"]?.jsonPrimitive?.intOrNull ?: 22
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: host
        val session = obj["session"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val transportStr = obj["transport"]?.jsonPrimitive?.contentOrNull?.lowercase()
        val transport = when (transportStr) {
            "auto" -> TransportMode.AUTO
            "mosh" -> TransportMode.MOSH
            "et", "eternal" -> TransportMode.ETERNAL_TERMINAL
            "tmux" -> TransportMode.TMUX
            "tailscale", "tailscale-ssh", "ts" -> TransportMode.TAILSCALE_SSH
            "ssh" -> TransportMode.SSH_SHELL
            else -> TransportMode.HERDR_CORE
        }
        HostProfile(
            name = name,
            host = host,
            port = port,
            username = user,
            transport = transport,
            herdrSession = session,
            isPaired = transport == TransportMode.HERDR_CORE,
        )
    }.getOrNull()

    private fun parseUri(text: String): HostProfile? = runCatching {
        val uri = URI(text)
        val params = parseQuery(uri.rawQuery.orEmpty())
        val host = params["host"] ?: uri.host ?: return null
        val port = params["port"]?.toIntOrNull() ?: if (uri.port > 0) uri.port else 22
        val user = params["user"] ?: uri.userInfo?.substringBefore(':') ?: "root"
        val name = params["name"] ?: host
        val session = params["session"].orEmpty()
        val isPairScheme = uri.scheme.equals("hc", true) || uri.scheme.equals("herdr", true)
        val transport = when (params["transport"]?.lowercase()) {
            "auto" -> TransportMode.AUTO
            "mosh" -> TransportMode.MOSH
            "et" -> TransportMode.ETERNAL_TERMINAL
            "tmux" -> TransportMode.TMUX
            "tailscale", "tailscale-ssh", "ts" -> TransportMode.TAILSCALE_SSH
            "ssh" -> TransportMode.SSH_SHELL
            else -> when {
                uri.scheme.equals("tailscale", true) -> TransportMode.TAILSCALE_SSH
                uri.scheme.equals("ssh", true) -> TransportMode.SSH_SHELL
                else -> TransportMode.HERDR_CORE
            }
        }
        HostProfile(
            name = name,
            host = host,
            port = port,
            username = user,
            transport = transport,
            herdrSession = session,
            isPaired = isPairScheme,
        )
    }.getOrNull()

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else URLDecoder.decode(pair.substring(0, eq), "UTF-8") to
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
    }
}
