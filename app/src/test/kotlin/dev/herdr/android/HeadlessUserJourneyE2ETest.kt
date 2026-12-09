package dev.herdr.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.aead.AeadConfig
import dev.herdr.android.state.AppController
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostTestStatus
import dev.herdr.android.ui.HcAppRoot
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.EncryptedKeyStore
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Full headless end-to-end user journey test:
 * Drives the REAL [HcAppRoot] Compose UI + REAL [AppController] + REAL Tink AES-256-GCM
 * [EncryptedKeyStore] + REAL DataStore settings against a live loopback `/usr/sbin/sshd`:
 *
 * 1. Cold start -> First-launch Onboarding (verifies ZERO mock/demo pages)
 * 2. Intent toggle -> Connect Fork -> Skip -> Clean empty Home
 * 3. `+ Add Connection` -> ConnectChooserSheet -> Full-screen ConnectScreen
 * 4. Generate Ed25519 key -> Connect live SSH host -> Live PTY command execution & VtEmulator output
 * 5. SFTP listing + Host Metrics + SSH -L Port Forward on live session
 * 6. Minimize to Home -> Live Active Session card with real terminal preview lines
 * 7. Hosts -> Test All (live RTT probe) -> SSH Keys (Used-by & TOFU pin) -> Settings -> Agent Home -> Close Session
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class HeadlessUserJourneyE2ETest {

    @get:Rule
    val composeRule = createComposeRule()

    private val shotDir = File(System.getProperty("java.io.tmpdir"), "hc-e2e-screenshots").apply { mkdirs() }

    private fun saveStepShot(name: String) {
        composeRule.waitForIdle()
        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(shotDir, name)).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    private fun waitUntil(timeoutMs: Long = 15_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            if (predicate()) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(30)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun fullUserJourneyFromColdLaunchToLiveSshTerminalAndBack() {
        val sshdBin = File("/usr/sbin/sshd")
        assumeTrue("Skipping headless UI+SSH E2E: /usr/sbin/sshd not found", sshdBin.exists() && sshdBin.canExecute())

        val app = ApplicationProvider.getApplicationContext<Application>()
        // Clean vault file so this simulates a brand-new install
        File(app.filesDir, "hc_vault.enc").delete()

        AeadConfig.register()
        val testAead = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM")).getPrimitive(Aead::class.java)
        val keyStore = EncryptedKeyStore(app, aeadOverride = testAead)
        val controller = AppController(app, keyStore)

        // Pre-generate an Ed25519 key via controller so our local ephemeral sshd can authorize it
        // (First verify onboarding starts cleanly when vault has zero hosts!)
        composeRule.setContent {
            HcAppRoot(controller = controller)
        }

        // ── Step 1: Cold start lands on real Onboarding (ZERO mock workspace!) ──
        waitUntil { controller.ui.value.destination == AppDestination.ONBOARDING }
        composeRule.onNodeWithText("Welcome to Herdr").assertIsDisplayed()
        assertTrue(
            "Must never show mock Demo Herdr Workspace on launch",
            composeRule.onAllNodesWithText("Demo Herdr Workspace").fetchSemanticsNodes().isEmpty(),
        )
        saveStepShot("01_cold_launch_onboarding.png")

        // ── Step 2: Interactive Onboarding flow -> Skip to real empty Home ──
        composeRule.onNodeWithText("Agent-focused").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Terminal-focused").performClick()
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connect your first machine").assertIsDisplayed()
        composeRule.onNodeWithText("Easy Pair with QR").assertIsDisplayed()
        composeRule.onNodeWithText("Manual SSH Connection").assertIsDisplayed()
        saveStepShot("02_onboarding_connect_fork.png")

        composeRule.onNodeWithText("Skip").performClick()
        waitUntil { controller.ui.value.destination == AppDestination.HOME }
        composeRule.onNodeWithText("No active sessions").assertIsDisplayed()
        composeRule.onNodeWithText("No saved connections").assertIsDisplayed()
        saveStepShot("03_empty_real_home.png")

        // ── Step 3: Home `+ Add Connection` -> ConnectChooserSheet -> Full ConnectScreen ──
        composeRule.onNodeWithText("Add Connection").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Manual SSH / Herdr Host").assertIsDisplayed()
        composeRule.onNodeWithText("Manual SSH / Herdr Host").performClick()
        waitUntil { controller.ui.value.destination == AppDestination.CONNECT }
        composeRule.onNodeWithText("New Connection").assertIsDisplayed()
        saveStepShot("04_connect_screen_new.png")

        // ── Step 4: Spin up REAL ephemeral OpenSSH server & connect through AppController ──
        val sshDir = Files.createTempDirectory("hc-ui-e2e-sshd-").toFile()
        var sshdProc: Process? = null
        val devServer = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        try {
            val sshPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val hostKey = File(sshDir, "host_ed25519")
            val kg = ProcessBuilder("ssh-keygen", "-t", "ed25519", "-N", "", "-f", hostKey.absolutePath, "-q").start()
            assertEquals(0, kg.waitFor())

            val keyRecord = controller.generateSshKey("phone-e2e-ed25519", "ED25519")
            val authKeys = File(sshDir, "authorized_keys").apply { writeText(keyRecord.publicKeyOpenSsh + "\n") }
            val cfg = File(sshDir, "sshd_config").apply {
                writeText(
                    """
                    Port $sshPort
                    ListenAddress 127.0.0.1
                    HostKey ${hostKey.absolutePath}
                    AuthorizedKeysFile ${authKeys.absolutePath}
                    PasswordAuthentication no
                    PubkeyAuthentication yes
                    PermitRootLogin prohibit-password
                    UsePAM no
                    StrictModes no
                    PidFile ${File(sshDir, "sshd.pid").absolutePath}
                    Subsystem sftp internal-sftp
                    AllowTcpForwarding yes
                    """.trimIndent() + "\n"
                )
            }
            sshdProc = ProcessBuilder("/usr/sbin/sshd", "-D", "-e", "-f", cfg.absolutePath)
                .redirectErrorStream(true)
                .redirectOutput(File(sshDir, "sshd.log"))
                .start()
            waitUntil(5_000L) {
                runCatching { Socket("127.0.0.1", sshPort).use { true } }.getOrDefault(false)
            }

            val hostProfile = HostProfile(
                id = "e2e-box",
                name = "e2e-box",
                icon = "cpu",
                host = "127.0.0.1",
                port = sshPort,
                username = System.getProperty("user.name").orEmpty().ifBlank { "root" },
                transport = TransportMode.SSH_SHELL,
                authMethod = AuthMethod.SSH_KEY,
                keyId = keyRecord.id,
            )
            controller.saveHost(hostProfile)
            controller.connectHost(hostProfile)

            // Wait for live SSH2 handshake + interactive PTY shell to open
            waitUntil(10_000L) {
                controller.ui.value.destination == AppDestination.WORKSPACE &&
                    controller.ui.value.connectionStatus is ConnectionStatus.Connected
            }
            assertTrue("TOFU host key must be pinned on first connect", controller.ui.value.knownHosts.any { it.hostPort == "127.0.0.1:$sshPort" })

            // Send real shell command into live SSH PTY and assert VtEmulator renders output!
            val focusedAddr = controller.ui.value.workspace.focusedTerminalAddress()
            assertNotNull(focusedAddr)
            controller.sendTerminalText("echo HC_E2E_TERMINAL_VERIFIED\r", focusedAddr)
            waitUntil(8_000L) {
                controller.emulatorFor(focusedAddr!!).extractAllText().contains("HC_E2E_TERMINAL_VERIFIED")
            }
            saveStepShot("05_live_ssh_terminal.png")

            // ── Step 5: Live SFTP + Host Metrics + SSH -L Port Forward on active session ──
            File(sshDir, "e2e_probe_file.txt").writeText("hello-from-sftp")
            controller.refreshFiles(sshDir.absolutePath)
            waitUntil(5_000L) { controller.ui.value.gateway.files.any { it.name == "e2e_probe_file.txt" } }

            controller.fetchHostMetrics()
            waitUntil(5_000L) { controller.ui.value.activeHostMetrics != null && !controller.ui.value.metricsLoading }
            assertTrue(controller.ui.value.activeHostMetrics!!.cpuCores >= 1)
            controller.setShowHostMetricsSheet(false)

            controller.startPortForward(devServer.localPort)
            waitUntil(5_000L) { controller.ui.value.gateway.activeForwards.any { it.remotePort == devServer.localPort } }

            // ── Step 6: Minimize to Home -> verify LIVE session card & saved connection ──
            composeRule.onNodeWithContentDescription("Minimize to Home").performClick()
            waitUntil { controller.ui.value.destination == AppDestination.HOME }
            composeRule.onNodeWithText("Active Sessions (1)", ignoreCase = true).assertIsDisplayed()
            composeRule.onNodeWithText("Saved Connections (1)", ignoreCase = true).assertIsDisplayed()
            assertEquals(1, controller.ui.value.activeSessions.size)
            assertTrue(controller.ui.value.activeSessions.first().isConnected)
            saveStepShot("06_home_live_session_card.png")

            // ── Step 7: HostsScreen -> Test All (live RTT probe) ──
            controller.navigate(AppDestination.HOSTS)
            waitUntil { controller.ui.value.destination == AppDestination.HOSTS }
            composeRule.onNodeWithText("Test All").performClick()
            waitUntil(8_000L) { controller.ui.value.hostTestResults[hostProfile.id] is HostTestStatus.Success }
            saveStepShot("07_hosts_live_rtt_probe.png")

            // ── Step 8: SSH Keys -> Verify Used-By host & TOFU pin ──
            controller.navigate(AppDestination.SSH_KEYS)
            waitUntil { controller.ui.value.destination == AppDestination.SSH_KEYS }
            composeRule.onNodeWithText("Used by e2e-box").assertIsDisplayed()
            composeRule.onNodeWithText("127.0.0.1:$sshPort").assertIsDisplayed()

            // ── Step 9: Settings -> Verify counts & Setup Guide ──
            controller.navigate(AppDestination.SETTINGS)
            waitUntil { controller.ui.value.destination == AppDestination.SETTINGS }
            composeRule.onNodeWithText("1 saved").assertIsDisplayed()
            composeRule.onNodeWithText("1 key").assertIsDisplayed()

            // ── Step 10: Agent-focused Home mode -> Close session -> Verify clean empty sessions ──
            controller.updateSettings { it.copy(homeMode = HomeMode.AGENT_FOCUSED) }
            controller.navigate(AppDestination.HOME)
            waitUntil { controller.settings.value.homeMode == HomeMode.AGENT_FOCUSED }
            composeRule.onNodeWithText("Spaces").assertIsDisplayed()

            controller.closeAllSessions()
            waitUntil { controller.ui.value.activeSessions.isEmpty() }

            // Verify encrypted vault persisted host, key, and TOFU pin cleanly to disk
            val reloaded = keyStore.load()
            assertEquals(1, reloaded.hosts.size)
            assertEquals("e2e-box", reloaded.hosts.first().name)
            assertEquals(1, reloaded.keys.size)
            assertTrue(reloaded.knownHosts.any { it.hostPort == "127.0.0.1:$sshPort" })
        } finally {
            controller.closeAllSessions()
            runCatching { devServer.close() }
            runCatching { sshdProc?.destroy() }
            runCatching { sshdProc?.waitFor(3, TimeUnit.SECONDS) }
            if (sshdProc?.isAlive == true) runCatching { sshdProc.destroyForcibly() }
            sshDir.deleteRecursively()
        }
    }
}
