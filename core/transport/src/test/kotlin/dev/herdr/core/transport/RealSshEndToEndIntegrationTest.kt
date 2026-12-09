package dev.herdr.core.transport

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Real headless loopback OpenSSH end-to-end integration test.
 *
 * Spawns an isolated ephemeral `/usr/sbin/sshd` on `127.0.0.1` with a freshly
 * generated Ed25519 host key and a freshly generated `EncryptedKeyStore` user keypair,
 * then exercises real SSH2 auth, TOFU MITM rejection, interactive PTY, SFTP round-trip,
 * SSH `-L` local port forwarding with live HTTP traffic, live host metrics, and
 * `mosh-server` bootstrap.
 */
class RealSshEndToEndIntegrationTest {

    private class EphemeralSshd(
        val tempDir: File,
        val port: Int,
        val username: String,
        val userKey: SshKeyRecord,
        private val configFile: File,
        private var process: Process,
    ) : AutoCloseable {

        fun restartWithNewHostKey() {
            stopProcess()
            val hostKey = File(tempDir, "host_ed25519")
            val hostPub = File(tempDir, "host_ed25519.pub")
            hostKey.delete()
            hostPub.delete()
            execChecked("ssh-keygen", "-t", "ed25519", "-N", "", "-f", hostKey.absolutePath, "-q")
            process = startProcess(configFile, File(tempDir, "sshd.log"))
            waitPortOpen(port)
        }

        private fun stopProcess() {
            runCatching { process.destroy() }
            runCatching { process.waitFor(3, TimeUnit.SECONDS) }
            if (process.isAlive) runCatching { process.destroyForcibly() }
        }

        override fun close() {
            stopProcess()
            tempDir.deleteRecursively()
        }

        companion object {
            fun start(): EphemeralSshd? {
                val sshdBin = File("/usr/sbin/sshd")
                if (!sshdBin.exists() || !sshdBin.canExecute()) return null

                val dir = Files.createTempDirectory("hc-e2e-sshd-").toFile()
                dir.setReadable(true, true)
                dir.setWritable(true, true)
                dir.setExecutable(true, true)

                val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
                val hostKey = File(dir, "host_ed25519")
                execChecked("ssh-keygen", "-t", "ed25519", "-N", "", "-f", hostKey.absolutePath, "-q")

                val userKey = EncryptedKeyStore.generateKeyPair("e2e-ed25519", "ED25519")
                val authKeys = File(dir, "authorized_keys").apply {
                    writeText(userKey.publicKeyOpenSsh + "\n")
                    setReadable(false, false); setReadable(true, true)
                    setWritable(false, false); setWritable(true, true)
                }

                val cfg = File(dir, "sshd_config").apply {
                    writeText(
                        """
                        Port $port
                        ListenAddress 127.0.0.1
                        HostKey ${hostKey.absolutePath}
                        AuthorizedKeysFile ${authKeys.absolutePath}
                        PasswordAuthentication no
                        PubkeyAuthentication yes
                        PermitRootLogin prohibit-password
                        UsePAM no
                        StrictModes no
                        PidFile ${File(dir, "sshd.pid").absolutePath}
                        Subsystem sftp internal-sftp
                        AllowTcpForwarding yes
                        """.trimIndent() + "\n"
                    )
                }

                val logFile = File(dir, "sshd.log")
                val proc = startProcess(cfg, logFile)
                if (!waitPortOpen(port)) {
                    val log = logFile.takeIf { it.exists() }?.readText().orEmpty()
                    proc.destroyForcibly()
                    dir.deleteRecursively()
                    throw IllegalStateException("Ephemeral sshd failed to bind 127.0.0.1:$port: $log")
                }

                val user = System.getProperty("user.name").orEmpty().ifBlank { "root" }
                return EphemeralSshd(dir, port, user, userKey, cfg, proc)
            }

            private fun startProcess(cfg: File, logFile: File): Process =
                ProcessBuilder("/usr/sbin/sshd", "-D", "-e", "-f", cfg.absolutePath)
                    .redirectErrorStream(true)
                    .redirectOutput(logFile)
                    .start()

            private fun waitPortOpen(port: Int, timeoutMs: Long = 5_000L): Boolean {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val ok = runCatching {
                        java.net.Socket("127.0.0.1", port).use { true }
                    }.getOrDefault(false)
                    if (ok) return true
                    Thread.sleep(50)
                }
                return false
            }

            private fun execChecked(vararg cmd: String) {
                val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                val code = p.waitFor()
                check(code == 0) { "Command ${cmd.joinToString(" ")} failed ($code): $out" }
            }
        }
    }

    @Test
    fun fullRealSshPtySftpPortForwardMetricsMoshAndTofuMitmDefense() = runBlocking {
        val sshd = EphemeralSshd.start()
        assumeTrue("Skipping live sshd E2E: /usr/sbin/sshd not available", sshd != null)

        sshd!!.use { server ->
            val host = HostProfile(
                id = "e2e-loopback",
                name = "e2e-loopback",
                host = "127.0.0.1",
                port = server.port,
                username = server.username,
                transport = TransportMode.SSH_SHELL,
                authMethod = AuthMethod.SSH_KEY,
                keyId = server.userKey.id,
            )

            // 1. Live SSH probe & TOFU host key pin
            var pinnedHostKey: KnownHostPin? = null
            val probe = SshConnector.testHost(
                host = host,
                key = server.userKey,
                knownPins = emptyMap(),
                onHostKeyPinned = { pinnedHostKey = it },
            )
            assertTrue("Expected SSH probe reachable & authenticated, got error=${probe.error}", probe.authenticated)
            assertTrue("RTT should be positive", probe.rttMs >= 1L)
            assertNotNull("First connect must pin TOFU host key", pinnedHostKey)
            assertTrue(pinnedHostKey!!.fingerprintSha256.startsWith("SHA256:"))

            // 2. Connect with pinned TOFU key and exercise PTY, SFTP, Port Forward, Metrics, Mosh
            val pin = requireNotNull(pinnedHostKey)
            val pins = mapOf(pin.hostPort to pin)
            SshConnector.connect(host = host, key = server.userKey, knownPins = pins).use { conn ->
                assertTrue(conn.isConnected)

                // 2a. Interactive PTY shell round-trip
                val shell = conn.openInteractiveShell(cols = 80, rows = 24, initialCommand = "echo HC_E2E_PTY_MARKER_99; exit")
                shell.use { handle ->
                    val output = StringBuilder()
                    val buf = ByteArray(4096)
                    val deadline = System.currentTimeMillis() + 5_000L
                    while (System.currentTimeMillis() < deadline && !output.contains("HC_E2E_PTY_MARKER_99")) {
                        if (handle.input.available() > 0) {
                            val n = handle.input.read(buf)
                            if (n > 0) output.append(String(buf, 0, n, Charsets.UTF_8))
                        } else {
                            Thread.sleep(30)
                        }
                    }
                    assertTrue("PTY output should contain marker, got: $output", output.contains("HC_E2E_PTY_MARKER_99"))
                }

                // 2b. SFTP upload -> list -> read round-trip
                val remotePath = File(server.tempDir, "sftp_roundtrip.txt").absolutePath
                val payload = "herdr-sftp-e2e-payload-42\nline2"
                conn.sftpUploadBytes(remotePath, payload.toByteArray(Charsets.UTF_8))
                val listing = conn.sftpList(server.tempDir.absolutePath)
                assertTrue(listing.any { it.name == "sftp_roundtrip.txt" && !it.isDirectory })
                val readBack = conn.sftpReadText(remotePath)
                assertEquals(payload, readBack)

                // 2c. Real HTTP server + SSH -L local port forward tunnel
                val httpServer = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
                val remoteHttpPort = httpServer.localPort
                val httpThread = Thread {
                    runCatching {
                        httpServer.accept().use { sock ->
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val body = "HERDR_TUNNEL_HTTP_200"
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                            sock.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                            sock.getOutputStream().flush()
                        }
                    }
                }.apply { isDaemon = true; start() }

                try {
                    val fwd = conn.startLocalPortForward(0, "127.0.0.1", remoteHttpPort)
                    assertTrue(fwd.localPort in 1..65535)
                    assertEquals(1, conn.listActiveForwards().size)

                    val urlConn = URL("http://127.0.0.1:${fwd.localPort}/").openConnection() as HttpURLConnection
                    urlConn.connectTimeout = 3000
                    urlConn.readTimeout = 3000
                    assertEquals(200, urlConn.responseCode)
                    val body = urlConn.inputStream.bufferedReader().readText()
                    assertEquals("HERDR_TUNNEL_HTTP_200", body)

                    conn.stopLocalPortForward(fwd.localPort)
                    assertTrue(conn.listActiveForwards().isEmpty())
                } finally {
                    runCatching { httpServer.close() }
                    httpThread.join(1000)
                }

                // 2d. Real remote Host Metrics over SSH
                val metrics = conn.fetchHostMetrics()
                assertTrue("Hostname should not be blank", metrics.hostname.isNotBlank())
                assertTrue("CPU cores should be >= 1", metrics.cpuCores >= 1)
                assertTrue("OS info should not be blank", metrics.osInfo.isNotBlank())

                // 2e. Real mosh-server bootstrap over SSH (if mosh-server is installed)
                if (probe.capabilities.hasMosh) {
                    val boot = conn.bootstrapMosh()
                    assertNotNull("mosh-server bootstrap should return port & AES key", boot)
                    assertTrue(boot!!.port in 1..65535)
                    assertTrue(boot.key.length >= 22)
                }
            }

            // 3. Fail-closed TOFU MITM defense: swap server host key -> must reject before auth!
            server.restartWithNewHostKey()
            var rejectedMitm = false
            try {
                SshConnector.connect(
                    host = host,
                    key = server.userKey,
                    knownPins = pins,
                    onHostKeyVerify = { _, _, _, existing ->
                        assertNotNull("Existing TOFU pin must be supplied to verifier", existing)
                        SshConnector.HostKeyPromptResult(accepted = false, pin = false)
                    },
                ).close()
            } catch (_: Throwable) {
                rejectedMitm = true
            }
            assertTrue("Changed SSH host key (MITM) MUST fail closed before authentication", rejectedMitm)
            assertFalse("Sanity check: old pin still present", pins.isEmpty())
        }
    }
}
