package dev.herdr.core.transport

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * Full-featured SSH2 transport manager backed by mwiede/jsch 2.28.8:
 * - Ed25519 / ECDSA / RSA / password / keyboard-interactive / ProxyJump (jump host)
 * - Herdr Core remote attach (`hc connect` with automatic PATH discovery)
 * - Interactive PTY shells + tmux discovery/attach
 * - Mosh & Eternal Terminal bootstrap over SSH
 * - SFTP directory browsing, file preview, and photo/file upload
 * - Local port forwarding for embedded Web Preview browser
 */
class SshConnection(
    val host: HostProfile,
    private val session: Session,
    private val jumpSession: Session? = null,
) : Closeable {

    data class StreamHandle(
        val input: InputStream,
        val output: OutputStream,
        val resize: ((cols: Int, rows: Int) -> Unit)? = null,
        private val onClose: () -> Unit,
    ) : Closeable {
        override fun close() = onClose()
    }

    data class ExecOutput(
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
    )

    data class MoshBootstrapInfo(
        val port: Int,
        val key: String,
        val host: String,
    )

    data class ActiveForward(
        val localPort: Int,
        val remoteHost: String,
        val remotePort: Int,
    )

    private val activeForwards = ConcurrentHashMap<Int, ActiveForward>()

    val isConnected: Boolean get() = session.isConnected

    /**
     * Opens an SSH exec channel to `hc connect` for framed herdr-core protocol communication.
     */
    suspend fun openHerdrCoreChannel(
        sessionName: String = host.herdrSession,
        hcBinaryOverride: String = host.hcPath,
    ): StreamHandle = withContext(Dispatchers.IO) {
        val cmd = buildHerdrConnectCommand(sessionName, hcBinaryOverride)
        val ch = session.openChannel("exec") as ChannelExec
        ch.setCommand(cmd)
        ch.setPty(false)
        val input = ch.inputStream
        val output = ch.outputStream
        ch.connect(15_000)
        StreamHandle(
            input = input,
            output = output,
            resize = null,
            onClose = { runCatching { ch.disconnect() } },
        )
    }

    /**
     * Opens an interactive PTY shell (plain SSH or attaching to tmux/herdr).
     */
    suspend fun openInteractiveShell(
        cols: Int,
        rows: Int,
        initialCommand: String? = null,
    ): StreamHandle = withContext(Dispatchers.IO) {
        val ch = session.openChannel("shell") as ChannelShell
        ch.setPtyType("xterm-256color")
        ch.setPtySize(cols.coerceAtLeast(10), rows.coerceAtLeast(4), 0, 0)
        ch.setAgentForwarding(host.agentForwarding)
        val input = ch.inputStream
        val output = ch.outputStream
        ch.connect(15_000)
        if (!initialCommand.isNullOrBlank()) {
            output.write((initialCommand + "\n").toByteArray(Charsets.UTF_8))
            output.flush()
        }
        StreamHandle(
            input = input,
            output = output,
            resize = { c, r -> runCatching { ch.setPtySize(c, r, 0, 0) } },
            onClose = { runCatching { ch.disconnect() } },
        )
    }

    suspend fun execCommand(command: String, timeoutMs: Int = 15_000): ExecOutput = withContext(Dispatchers.IO) {
        val ch = session.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        ch.outputStream = null
        val inStream = ch.inputStream
        val errStream = ch.errStream
        ch.connect(timeoutMs)

        val buf = ByteArray(8192)
        val errBuf = ByteArray(4096)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!ch.isClosed && System.currentTimeMillis() < deadline) {
            while (inStream.available() > 0) {
                val n = inStream.read(buf)
                if (n <= 0) break
                stdout.write(buf, 0, n)
            }
            while (errStream.available() > 0) {
                val n = errStream.read(errBuf)
                if (n <= 0) break
                stderr.write(errBuf, 0, n)
            }
            if (!ch.isClosed) Thread.sleep(15)
        }
        while (inStream.available() > 0) {
            val n = inStream.read(buf); if (n <= 0) break; stdout.write(buf, 0, n)
        }
        while (errStream.available() > 0) {
            val n = errStream.read(errBuf); if (n <= 0) break; stderr.write(errBuf, 0, n)
        }
        val code = ch.exitStatus
        ch.disconnect()
        ExecOutput(
            stdout = stdout.toString(Charsets.UTF_8.name()),
            stderr = stderr.toString(Charsets.UTF_8.name()),
            exitCode = code,
        )
    }

    /**
     * Discovers live tmux and herdr-core sessions on this remote host.
     */
    suspend fun discoverMultiplexerSessions(): List<RemoteSessionCandidate> {
        val out = mutableListOf<RemoteSessionCandidate>()
        val tmuxRes = execCommand(
            """PATH="${'$'}HOME/.local/bin:${'$'}HOME/.cargo/bin:/opt/homebrew/bin:/usr/local/bin:${'$'}PATH" tmux list-sessions -F "#{session_name}|#{session_windows}|#{session_attached}|#{session_activity_string}" 2>/dev/null || true"""
        )
        out += parseTmuxSessionList(tmuxRes.stdout)

        val hcRes = execCommand(
            """PATH="${'$'}HOME/.local/bin:${'$'}HOME/.cargo/bin:/opt/homebrew/bin:/usr/local/bin:${'$'}PATH" hc status 2>/dev/null || true"""
        )
        if (hcRes.stdout.isNotBlank()) {
            out += RemoteSessionCandidate(
                kind = "herdr",
                name = host.herdrSession.ifBlank { "default" },
                detail = hcRes.stdout.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { "herdr-core running" },
            )
        }
        return out
    }

    /**
     * Bootstraps a Mosh server over SSH and extracts `MOSH CONNECT <port> <key>`,
     * strictly validating port range and 22-char base64 AES-128 key format.
     */
    suspend fun bootstrapMosh(): MoshBootstrapInfo? {
        val res = execCommand(
            """PATH="${'$'}HOME/.local/bin:${'$'}HOME/.cargo/bin:/opt/homebrew/bin:/usr/local/bin:${'$'}PATH" mosh-server new -s -c 256 -l LANG=en_US.UTF-8 2>&1"""
        )
        return parseMoshConnectLine(res.stdout, host.host)
    }

    /**
     * Checks Eternal Terminal (`etserver` / `etterminal`) availability on the remote host.
     */
    suspend fun checkEternalTerminal(): Boolean {
        val res = execCommand("command -v etterminal >/dev/null 2>&1 && echo OK || echo NO")
        return res.stdout.trim() == "OK"
    }

    // ---- SFTP Remote File Browser & Upload ---------------------------------

    suspend fun sftpList(remotePath: String): List<RemoteFileEntry> = withContext(Dispatchers.IO) {
        val sftp = session.openChannel("sftp") as ChannelSftp
        try {
            sftp.connect(15_000)
            val resolved = if (remotePath.isBlank() || remotePath == "~") sftp.home else remotePath
            @Suppress("UNCHECKED_CAST")
            val entries = sftp.ls(resolved) as java.util.Vector<ChannelSftp.LsEntry>
            entries
                .filter { it.filename != "." && it.filename != ".." }
                .map { entry ->
                    val attrs = entry.attrs
                    val cleanBase = resolved.trimEnd('/')
                    RemoteFileEntry(
                        name = entry.filename,
                        fullPath = "$cleanBase/${entry.filename}",
                        isDirectory = attrs.isDir,
                        sizeBytes = attrs.size,
                        modifiedEpochSec = attrs.mTime.toLong(),
                        permissions = attrs.permissionsString ?: "",
                    )
                }
                .sortedWith(compareByDescending<RemoteFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    suspend fun sftpReadText(remotePath: String, maxBytes: Int = 256 * 1024): String = withContext(Dispatchers.IO) {
        val sftp = session.openChannel("sftp") as ChannelSftp
        try {
            sftp.connect(15_000)
            sftp.get(remotePath).use { stream ->
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < maxBytes) {
                    val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                    if (n <= 0) break
                    baos.write(buf, 0, n)
                    total += n
                }
                baos.toString(Charsets.UTF_8.name())
            }
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    suspend fun sftpUploadBytes(remotePath: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val sftp = session.openChannel("sftp") as ChannelSftp
        try {
            sftp.connect(15_000)
            val target = if (remotePath.startsWith("~/")) {
                sftp.home.trimEnd('/') + "/" + remotePath.removePrefix("~/")
            } else remotePath
            sftp.put(ByteArrayInputStream(bytes), target, ChannelSftp.OVERWRITE)
            target
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    // ---- Local Port Forwarding (Host Gateway Web Preview) ------------------

    suspend fun startLocalPortForward(
        requestedLocalPort: Int,
        remoteHost: String = "127.0.0.1",
        remotePort: Int,
    ): ActiveForward = withContext(Dispatchers.IO) {
        val boundPort = session.setPortForwardingL(
            "127.0.0.1",
            requestedLocalPort.coerceAtLeast(0),
            remoteHost,
            remotePort,
        )
        val fwd = ActiveForward(boundPort, remoteHost, remotePort)
        activeForwards[boundPort] = fwd
        fwd
    }

    suspend fun stopLocalPortForward(localPort: Int) = withContext(Dispatchers.IO) {
        runCatching { session.delPortForwardingL("127.0.0.1", localPort) }
        activeForwards.remove(localPort)
    }

    fun listActiveForwards(): List<ActiveForward> = activeForwards.values.toList()

    override fun close() {
        activeForwards.keys.toList().forEach { port ->
            runCatching { session.delPortForwardingL("127.0.0.1", port) }
        }
        activeForwards.clear()
        runCatching { session.disconnect() }
        runCatching { jumpSession?.disconnect() }
    }

    companion object {
        /**
         * POSIX-safe single-quoted shell argument escaping.
         */
        fun shellEscape(value: String): String =
            "'" + value.replace("'", "'\"'\"'") + "'"

        fun parseMoshConnectLine(stdout: String, host: String): MoshBootstrapInfo? {
            val match = Regex("""MOSH CONNECT (\d{1,5}) ([A-Za-z0-9+/]{22}={0,2})""").find(stdout) ?: return null
            val port = match.groupValues[1].toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return MoshBootstrapInfo(port = port, key = match.groupValues[2], host = host)
        }

        fun buildHerdrConnectCommand(sessionName: String = "", hcBinaryOverride: String = ""): String {
            val sessionArg = if (sessionName.isNotBlank()) " --session ${shellEscape(sessionName)}" else ""
            if (hcBinaryOverride.isNotBlank()) {
                return "${shellEscape(hcBinaryOverride)} connect$sessionArg"
            }
            return """PATH="${'$'}HOME/.local/bin:${'$'}HOME/.cargo/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:${'$'}PATH" exec hc connect$sessionArg"""
        }

        fun parseTmuxSessionList(stdout: String): List<RemoteSessionCandidate> {
            return stdout.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.contains('|') }
                .mapNotNull { line ->
                    val parts = line.split('|')
                    val name = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val windows = parts.getOrNull(1)?.toIntOrNull() ?: 1
                    val attached = parts.getOrNull(2)?.toIntOrNull() ?: 0
                    val activity = parts.getOrNull(3).orEmpty()
                    RemoteSessionCandidate(
                        kind = "tmux",
                        name = name,
                        detail = "$windows win · ${if (attached > 0) "attached" else "detached"}${if (activity.isNotEmpty()) " · $activity" else ""}",
                        attachedCount = attached,
                        windowsOrTabs = windows,
                    )
                }
                .toList()
        }
    }
}

/**
 * Factory for establishing SSH2 connections with TOFU host-key verification, ProxyJump,
 * keyboard-interactive prompts, and encrypted key lookup.
 */
object SshConnector {

    data class HostKeyPromptResult(val accepted: Boolean, val pin: Boolean = true)

    /**
     * Fail-closed TOFU host key verifier:
     * - First connection to an unknown host pins its SHA-256 fingerprint (when accepted).
     * - Any changed host key for a previously pinned host is REJECTED BEFORE authentication
     *   runs (MITM protection) unless explicitly unpinned by the user.
     */
    suspend fun connect(
        host: HostProfile,
        key: SshKeyRecord? = null,
        passphrase: String? = null,
        jumpHost: HostProfile? = null,
        jumpKey: SshKeyRecord? = null,
        knownPins: Map<String, KnownHostPin> = emptyMap(),
        onHostKeyVerify: (hostPort: String, algorithm: String, fingerprintSha256: String, existingPin: KnownHostPin?) -> HostKeyPromptResult =
            { _, _, _, existing -> HostKeyPromptResult(accepted = existing == null, pin = existing == null) },
        onHostKeyPinned: (KnownHostPin) -> Unit = {},
        onKeyboardInteractive: ((prompt: String) -> String?)? = null,
    ): SshConnection = withContext(Dispatchers.IO) {
        val jsch = JSch()
        var jumpSession: Session? = null
        var targetHost = host.host
        var targetPort = host.port

        if (jumpHost != null) {
            jumpSession = createSession(jsch, jumpHost, "${jumpHost.host}:${jumpHost.port}", jumpKey, null, knownPins, onHostKeyVerify, onHostKeyPinned, onKeyboardInteractive)
            jumpSession.connect(15_000)
            val localTunnelPort = jumpSession.setPortForwardingL("127.0.0.1", 0, host.host, host.port)
            targetHost = "127.0.0.1"
            targetPort = localTunnelPort
        }

        val targetProfile = host.copy(host = targetHost, port = targetPort)
        val session = createSession(
            jsch = jsch,
            host = targetProfile,
            logicalHostPort = "${host.host}:${host.port}",
            key = key,
            passphrase = passphrase,
            knownPins = knownPins,
            onHostKeyVerify = onHostKeyVerify,
            onHostKeyPinned = onHostKeyPinned,
            onKeyboardInteractive = onKeyboardInteractive,
        )
        try {
            session.connect(15_000)
            SshConnection(host = host, session = session, jumpSession = jumpSession)
        } catch (t: Throwable) {
            runCatching { session.disconnect() }
            runCatching { jumpSession?.disconnect() }
            throw t
        }
    }

    private fun createSession(
        jsch: JSch,
        host: HostProfile,
        logicalHostPort: String,
        key: SshKeyRecord?,
        passphrase: String?,
        knownPins: Map<String, KnownHostPin>,
        onHostKeyVerify: (String, String, String, KnownHostPin?) -> HostKeyPromptResult,
        onHostKeyPinned: (KnownHostPin) -> Unit,
        onKeyboardInteractive: ((String) -> String?)?,
    ): Session {
        // Install fail-closed TOFU HostKeyRepository BEFORE handshake so credentials are never sent to a MITM host
        jsch.setHostKeyRepository(
            StrictTofuHostKeyRepository(
                logicalHostPort = logicalHostPort,
                knownPins = knownPins,
                onHostKeyVerify = onHostKeyVerify,
                onHostKeyPinned = onHostKeyPinned,
            )
        )
        if ((host.authMethod == AuthMethod.SSH_KEY || host.authMethod == AuthMethod.NFC_PIV_SMARTCARD) && key != null) {
            jsch.addIdentity(
                key.name,
                key.privateKeyPem.toByteArray(Charsets.UTF_8),
                key.publicKeyOpenSsh.toByteArray(Charsets.UTF_8),
                passphrase?.toByteArray(Charsets.UTF_8),
            )
        }
        val session = jsch.getSession(host.username, host.host, host.port)
        if (host.authMethod == AuthMethod.PASSWORD && host.password.isNotEmpty()) {
            session.setPassword(host.password)
        }
        val config = Properties().apply {
            put("StrictHostKeyChecking", "yes")
            put("PreferredAuthentications", when (host.authMethod) {
                AuthMethod.SSH_KEY, AuthMethod.NFC_PIV_SMARTCARD -> "publickey,keyboard-interactive,password"
                AuthMethod.PASSWORD -> "password,keyboard-interactive,publickey"
                AuthMethod.KEYBOARD_INTERACTIVE -> "keyboard-interactive,password,publickey"
            })
        }
        session.setConfig(config)
        session.serverAliveInterval = 20_000
        session.serverAliveCountMax = 3
        session.userInfo = object : UserInfo, UIKeyboardInteractive {
            override fun getPassphrase(): String? = passphrase
            override fun getPassword(): String? = host.password.ifEmpty { null }
            override fun promptPassword(message: String?): Boolean = host.password.isNotEmpty()
            override fun promptPassphrase(message: String?): Boolean = !passphrase.isNullOrEmpty()
            override fun promptYesNo(message: String?): Boolean = false
            override fun showMessage(message: String?) {}
            override fun promptKeyboardInteractive(
                destination: String?,
                name: String?,
                instruction: String?,
                prompt: Array<out String>?,
                echo: BooleanArray?,
            ): Array<String>? {
                val p = prompt ?: return emptyArray()
                return Array(p.size) { idx ->
                    onKeyboardInteractive?.invoke(p[idx]) ?: host.password
                }
            }
        }
        return session
    }

    internal class StrictTofuHostKeyRepository(
        private val logicalHostPort: String,
        private val knownPins: Map<String, KnownHostPin>,
        private val onHostKeyVerify: (String, String, String, KnownHostPin?) -> HostKeyPromptResult,
        private val onHostKeyPinned: (KnownHostPin) -> Unit,
    ) : HostKeyRepository {

        override fun check(host: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.NOT_INCLUDED
            val fp = EncryptedKeyStore.computeOpenSshSha256(key)
            val existing = knownPins[logicalHostPort]
            if (existing != null) {
                return if (existing.fingerprintSha256 == fp) {
                    HostKeyRepository.OK
                } else {
                    val decision = onHostKeyVerify(logicalHostPort, existing.algorithm, fp, existing)
                    if (decision.accepted) {
                        if (decision.pin) onHostKeyPinned(KnownHostPin(logicalHostPort, existing.algorithm, fp))
                        HostKeyRepository.OK
                    } else {
                        HostKeyRepository.CHANGED
                    }
                }
            }
            val decision = onHostKeyVerify(logicalHostPort, "ssh", fp, null)
            return if (decision.accepted) {
                if (decision.pin) onHostKeyPinned(KnownHostPin(logicalHostPort, "ssh", fp))
                HostKeyRepository.OK
            } else {
                HostKeyRepository.NOT_INCLUDED
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "hc-android-tofu"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
}
