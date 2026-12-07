package dev.herdr.android

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.herdr.android.state.ActiveSessionSummary
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.AuthPromptRequest
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostGatewayState
import dev.herdr.android.state.HostTestStatus
import dev.herdr.android.state.InboxEntry
import dev.herdr.android.state.SessionConnectionState
import dev.herdr.android.state.WhisperUiState
import dev.herdr.android.ui.AccessoryToolbar
import dev.herdr.android.ui.ConnectScreen
import dev.herdr.android.ui.HcAppTheme
import dev.herdr.android.ui.HomeHubScreen
import dev.herdr.android.ui.HostPairScreen
import dev.herdr.android.ui.HostsScreen
import dev.herdr.android.ui.InboxDetailScreen
import dev.herdr.android.ui.LocalHcPalette
import dev.herdr.android.ui.OnboardingScreen
import dev.herdr.android.ui.OnboardingStep
import dev.herdr.android.ui.SessionAuthenticationOverlay
import dev.herdr.android.ui.SettingsScreen
import dev.herdr.android.ui.SshKeysScreen
import dev.herdr.android.ui.StickyModifierState
import dev.herdr.android.ui.SubScreenHeader
import dev.herdr.android.ui.TerminalCanvasView
import dev.herdr.android.ui.TerminalRestoreOverlay
import dev.herdr.android.ui.TerminalSessionHeader
import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.ApprovalPrompt
import dev.herdr.core.herdr.HerdrDocument
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.herdr.SpaceState
import dev.herdr.core.herdr.TabState
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.terminal.VtEmulator
import dev.herdr.core.transport.EncryptedKeyStore
import dev.herdr.core.transport.HostCapabilities
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.MoshNativeClient
import dev.herdr.core.transport.TransportMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders every real Jetpack Compose screen & flow of hc-android at phone resolution
 * (390×844dp @ xhdpi) using Robolectric Native Graphics and writes PNGs to /tmp/hc-screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreenRenderShowcaseTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val outDir = File(System.getProperty("java.io.tmpdir"), "hc-screenshots").apply { mkdirs() }

    private fun sampleHostFixture(): Pair<List<HostProfile>, HcUiState> {
        val key = EncryptedKeyStore.generateKeyPair("work-ed25519", "ED25519")
        val h1 = HostProfile(
            id = "h1", name = "prod-gpu", icon = "cpu", host = "10.0.0.42", port = 22,
            username = "dev", transport = TransportMode.HERDR_CORE, keyId = key.id, isPaired = true,
        )
        val h2 = HostProfile(
            id = "h2", name = "mac-studio", icon = "laptop", host = "100.64.0.14", port = 22,
            username = "dev", transport = TransportMode.MOSH, keyId = key.id,
        )
        val h3 = HostProfile(
            id = "h3", name = "edge-vps", icon = "cloud", host = "203.0.113.10", port = 2222,
            username = "ops", transport = TransportMode.TMUX, tmuxSession = "main",
        )
        val rec1 = TerminalRecord(
            address = "t1", state = "live", cwd = "/srv/herdr", title = "claude · herdr-core",
            command = "claude", statusWord = "blocked", agentApp = "claude-code", turn = 3,
            labels = mapOf(
                "herdr.note.goal" to "Run full protocol integration suite",
                "herdr.note.summary" to "Waiting for permission to execute ./gradlew test",
            ),
        )
        val space = SpaceState(
            id = "sp1", name = "herdr-core", folder = "/srv/herdr", branch = "main",
            tabs = listOf(TabState("tb1", "main", HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p1", "t1")), "p1")),
            activeTabId = "tb1",
        )
        val session1 = ActiveSessionSummary(
            sessionKey = "s1", hostId = h1.id, hostName = h1.displayName, hostIcon = h1.icon,
            targetLabel = h1.targetLabel, resolvedTransport = TransportMode.HERDR_CORE,
            connectionState = SessionConnectionState.Connected("herdr-core 0.2.0", 14),
            terminalTitle = "claude · herdr-core", multiplexerKind = "herdr", multiplexerLabel = "default",
            previewLines = listOf("dev@prod-gpu:~/herdr$ ./gradlew test", "✓ 48 protocol tests passed", "Approve git commit on main? [y/n]"),
            activeAgentsCount = 1, blockedAgentsCount = 1, rttMs = 14,
        )
        val session2 = ActiveSessionSummary(
            sessionKey = "s2", hostId = h2.id, hostName = h2.displayName, hostIcon = h2.icon,
            targetLabel = h2.targetLabel, resolvedTransport = TransportMode.MOSH,
            connectionState = SessionConnectionState.Connected("Mosh UDP :60001", 21),
            terminalTitle = "zsh · ~/projects",
            previewLines = listOf("dev@mac-studio:~/projects$ git status", "On branch main — working tree clean"),
            rttMs = 21,
        )
        val entry = InboxEntry(
            id = "s1::t1", sessionKey = "s1", hostId = h1.id, hostName = h1.displayName,
            spaceName = "herdr-core", terminal = rec1,
            chatSession = AgentChatSession(
                terminalAddress = "t1", agentApp = "claude-code",
                pendingApproval = ApprovalPrompt("ap1", "Run ./gradlew test", "Execute unit tests across 3 Gradle modules"),
            ),
        )
        val ui = HcUiState(
            destination = AppDestination.HOME,
            activeSessionKey = "s1",
            activeSessions = listOf(session1, session2),
            connectionStatus = ConnectionStatus.Connected(h1, "herdr-core 0.2.0"),
            activeSessionState = SessionConnectionState.Connected("herdr-core 0.2.0", 14),
            moshTelemetry = MoshNativeClient.Telemetry(MoshNativeClient.LinkState.CONNECTED, 14, 0),
            workspace = HerdrWorkspace(spaces = listOf(space), activeSpaceId = "sp1", terminals = mapOf("t1" to rec1)),
            inboxEntries = listOf(entry),
            hosts = listOf(h1, h2, h3),
            hostTestResults = mapOf(
                h1.id to HostTestStatus.Success(14, HostCapabilities("prod-gpu", hasHerdr = true, hasMosh = true, hasTmux = true)),
                h2.id to HostTestStatus.Success(21, HostCapabilities("mac-studio", hasMosh = true, hasTmux = true)),
                h3.id to HostTestStatus.Failed("Connection timed out"),
            ),
            sshKeys = listOf(key),
            knownHosts = listOf(KnownHostPin("10.0.0.42:22", "ssh-ed25519", "SHA256:9xR8m2kL7qP0vN4bC6fD1wZ5tY3hJ8aE2gU9sK1mQ")),
            whisper = WhisperUiState(nativeAvailable = true, loadedModelName = "ggml-base.en.bin"),
            gateway = HostGatewayState(),
        )
        return listOf(h1, h2, h3) to ui
    }

    @Test
    fun renderRealProductionScreens() {
        val (hosts, liveUi) = sampleHostFixture()
        val settings = AppSettings(hasCompletedOnboarding = true)
        val emu = VtEmulator(80, 28).apply {
            feedText("dev@prod-gpu:/srv/herdr$ hc status\r\nherdr-core 0.2.0 · 2 active spaces · mosh UDP 14ms\r\ndev@prod-gpu:/srv/herdr$ ")
        }

        val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
            "01_onboarding_intent.png" to {
                OnboardingScreen(
                    settings = AppSettings(), sshKeys = emptyList(), bonjourServers = emptyList(),
                    isScanningLan = false, hostTestResults = emptyMap(), initialStep = OnboardingStep.INTENT,
                    onUpdateSettings = {}, onSaveHost = {}, onTestHost = {},
                    onGenerateKey = { n, a -> EncryptedKeyStore.generateKeyPair(n, a) },
                    onToggleLanScan = {}, onComplete = {}, onToast = {},
                )
            },
            "02_onboarding_connect_fork.png" to {
                OnboardingScreen(
                    settings = AppSettings(), sshKeys = emptyList(), bonjourServers = emptyList(),
                    isScanningLan = false, hostTestResults = emptyMap(), initialStep = OnboardingStep.CONNECT_FORK,
                    onUpdateSettings = {}, onSaveHost = {}, onTestHost = {},
                    onGenerateKey = { n, a -> EncryptedKeyStore.generateKeyPair(n, a) },
                    onToggleLanScan = {}, onComplete = {}, onToast = {},
                )
            },
            "03_home_v1_empty.png" to {
                HomeHubScreen(
                    ui = HcUiState(), settings = settings.copy(homeMode = HomeMode.TERMINAL_FOCUSED),
                    onSetHomePage = {}, onSetInboxTab = {}, onSearchQueryChange = {}, onSelectHostFilter = {},
                    onToggleReorderMode = {}, onReorderSession = { _, _ -> }, onResumeSession = {}, onReconnectSession = {},
                    onCloseSession = {}, onCloseAllSessions = {}, onConnectHost = { _, _ -> }, onEditHost = {},
                    onDuplicateHost = {}, onDeleteHost = {}, onTestHost = {}, onOpenInboxDetail = {},
                    onOpenInboxEntryTerminal = { _, _ -> }, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                    onArchiveAgent = {}, onRestoreArchived = {}, onOpenAddChooser = {}, onOpenPairHost = {},
                    onOpenManualConnect = {}, onOpenLanScanner = {}, onOpenHomeStyleSheet = {}, onOpenServersSheet = {},
                    onToggleSessionsAsList = {}, onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
                )
            },
            "04_home_v1_active_sessions.png" to {
                HomeHubScreen(
                    ui = liveUi, settings = settings.copy(homeMode = HomeMode.TERMINAL_FOCUSED),
                    onSetHomePage = {}, onSetInboxTab = {}, onSearchQueryChange = {}, onSelectHostFilter = {},
                    onToggleReorderMode = {}, onReorderSession = { _, _ -> }, onResumeSession = {}, onReconnectSession = {},
                    onCloseSession = {}, onCloseAllSessions = {}, onConnectHost = { _, _ -> }, onEditHost = {},
                    onDuplicateHost = {}, onDeleteHost = {}, onTestHost = {}, onOpenInboxDetail = {},
                    onOpenInboxEntryTerminal = { _, _ -> }, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                    onArchiveAgent = {}, onRestoreArchived = {}, onOpenAddChooser = {}, onOpenPairHost = {},
                    onOpenManualConnect = {}, onOpenLanScanner = {}, onOpenHomeStyleSheet = {}, onOpenServersSheet = {},
                    onToggleSessionsAsList = {}, onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
                )
            },
            "05_home_v2_empty.png" to {
                HomeHubScreen(
                    ui = HcUiState(), settings = settings.copy(homeMode = HomeMode.AGENT_FOCUSED),
                    onSetHomePage = {}, onSetInboxTab = {}, onSearchQueryChange = {}, onSelectHostFilter = {},
                    onToggleReorderMode = {}, onReorderSession = { _, _ -> }, onResumeSession = {}, onReconnectSession = {},
                    onCloseSession = {}, onCloseAllSessions = {}, onConnectHost = { _, _ -> }, onEditHost = {},
                    onDuplicateHost = {}, onDeleteHost = {}, onTestHost = {}, onOpenInboxDetail = {},
                    onOpenInboxEntryTerminal = { _, _ -> }, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                    onArchiveAgent = {}, onRestoreArchived = {}, onOpenAddChooser = {}, onOpenPairHost = {},
                    onOpenManualConnect = {}, onOpenLanScanner = {}, onOpenHomeStyleSheet = {}, onOpenServersSheet = {},
                    onToggleSessionsAsList = {}, onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
                )
            },
            "06_home_v2_inbox.png" to {
                HomeHubScreen(
                    ui = liveUi, settings = settings.copy(homeMode = HomeMode.AGENT_FOCUSED),
                    onSetHomePage = {}, onSetInboxTab = {}, onSearchQueryChange = {}, onSelectHostFilter = {},
                    onToggleReorderMode = {}, onReorderSession = { _, _ -> }, onResumeSession = {}, onReconnectSession = {},
                    onCloseSession = {}, onCloseAllSessions = {}, onConnectHost = { _, _ -> }, onEditHost = {},
                    onDuplicateHost = {}, onDeleteHost = {}, onTestHost = {}, onOpenInboxDetail = {},
                    onOpenInboxEntryTerminal = { _, _ -> }, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                    onArchiveAgent = {}, onRestoreArchived = {}, onOpenAddChooser = {}, onOpenPairHost = {},
                    onOpenManualConnect = {}, onOpenLanScanner = {}, onOpenHomeStyleSheet = {}, onOpenServersSheet = {},
                    onToggleSessionsAsList = {}, onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
                )
            },
            "07_connect_screen.png" to {
                ConnectScreen(
                    initial = hosts.first(), allHosts = hosts, sshKeys = liveUi.sshKeys,
                    knownHosts = liveUi.knownHosts, bonjourServers = emptyList(), isScanningLan = false,
                    testStatus = HostTestStatus.Success(14, HostCapabilities("prod-gpu", hasHerdr = true, hasMosh = true)),
                    onBack = {}, onSave = {}, onSaveAndConnect = {}, onTestHost = {},
                    onGenerateKey = { n, a -> EncryptedKeyStore.generateKeyPair(n, a) },
                    onOpenSshKeys = {}, onForgetHostKey = {}, onToggleLanScan = {},
                )
            },
            "08_host_pair_screen.png" to {
                Column(Modifier.fillMaxSize()) {
                    SubScreenHeader("Pair Host", onBack = {}, onOpenPalette = {})
                    HostPairScreen(
                        sshKeys = liveUi.sshKeys,
                        onGenerateKey = { n, a -> EncryptedKeyStore.generateKeyPair(n, a) },
                        onPairedAndConnect = {}, onOpenManualConnect = {}, onToast = {},
                        modifier = Modifier.weight(1f),
                    )
                }
            },
            "09_hosts_screen.png" to {
                Column(Modifier.fillMaxSize()) {
                    SubScreenHeader("Hosts", onBack = {}, onOpenPalette = {})
                    HostsScreen(
                        hosts = hosts, activeSessions = liveUi.activeSessions, hostTestResults = liveUi.hostTestResults,
                        onConnect = {}, onAddHost = {}, onEditHost = {}, onDuplicateHost = {},
                        onDeleteHost = {}, onTestHost = {}, onTestAllHosts = {}, onOpenLanScan = {},
                        modifier = Modifier.weight(1f),
                    )
                }
            },
            "10_ssh_keys_screen.png" to {
                Column(Modifier.fillMaxSize()) {
                    SubScreenHeader("SSH Keys", onBack = {}, onOpenPalette = {})
                    SshKeysScreen(
                        keys = liveUi.sshKeys, hosts = hosts, knownHosts = liveUi.knownHosts,
                        onGenerateKey = { _, _ -> }, onImportKey = { _, _, _, _ -> },
                        onDeleteKey = {}, onRemoveKnownHost = {}, onToast = {},
                        modifier = Modifier.weight(1f),
                    )
                }
            },
            "11_terminal_connected.png" to {
                val palette = LocalHcPalette.current
                Column(Modifier.fillMaxSize().background(palette.appBg)) {
                    TerminalSessionHeader(ui = liveUi, onMinimize = {}, onOpenSidebar = {}, onOpenJumpTo = {}, onOpenDiff = {}, onOpenPreview = {}, onToggleViewportMode = {})
                    Box(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(14.dp)).border(BorderStroke(0.85.dp, palette.border), RoundedCornerShape(14.dp))
                    ) {
                        TerminalCanvasView(
                            emulator = emu, revision = 1L, theme = TerminalThemes.HerdrDark,
                            fontSizeSp = 13.5f, lineHeightScale = 1.18f, enableLigatures = true,
                            customFontPath = "", cursorStyle = settings.cursorStyle,
                            ctrlArmed = false, altArmed = false, touchMouseEnabled = false, rightClickArmed = false,
                            zenModeEnabled = false, pinchZoomEnabled = true, swipeTabEnabled = true,
                            keyboardToggleSignal = 0, onConsumeModifiers = {}, onConsumeRightClick = {},
                            onSendBytes = {}, onGridResized = { _, _ -> }, onFontSizeChanged = {},
                            onSwipeTab = {}, onSwipePane = {}, onSwipeSpace = {}, onOpenZenRing = {}, onWordSelected = {},
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    HorizontalDivider(color = palette.border)
                    AccessoryToolbar(
                        toolbarItems = settings.toolbarItems, arrowControlStyle = settings.arrowControlStyle,
                        glassEffect = true, ctrlState = StickyModifierState.OFF, altState = StickyModifierState.OFF,
                        touchMouseEnabled = false, rightClickArmed = false, zenMode = false, isChatMode = false,
                        onSpecialKey = {}, onToggleCtrl = {}, onLockCtrl = {}, onToggleAlt = {},
                        onSendSequence = {}, onOpenSidebar = {}, onToggleTouchMouse = {}, onArmRightClick = {},
                        onOpenDictation = {}, onOpenHistory = {}, onOpenShortcuts = {}, onOpenDrawRune = {},
                        onOpenDiff = {}, onOpenPreview = {}, onPaste = {}, onUploadFile = {},
                        onCopyScreen = {}, onCaptureScreenshot = {}, onToggleChatMode = {}, onToggleKeyboard = {},
                        onToggleZen = {}, onMinimize = {},
                    )
                }
            },
            "12_terminal_reconnecting_overlay.png" to {
                Box(Modifier.fillMaxSize()) {
                    TerminalRestoreOverlay(
                        hostName = "prod-gpu",
                        state = SessionConnectionState.Reconnecting(attempt = 1, countdownSec = 4, lastError = "Network changed (Wi-Fi → 5G)"),
                        onReconnectNow = {}, onEditHost = {}, onCloseSession = {},
                    )
                }
            },
            "13_terminal_tofu_warning.png" to {
                SessionAuthenticationOverlay(
                    request = AuthPromptRequest.HostKeyVerification(
                        sessionKey = "s1",
                        hostName = "prod-gpu",
                        hostPort = "10.0.0.42:22",
                        algorithm = "ssh-ed25519",
                        newFingerprintSha256 = "SHA256:NEWuntrustedKeyFingerprint999999999",
                        existingPin = liveUi.knownHosts.first(),
                        onDecision = { _, _ -> },
                    )
                )
            },
            "14_inbox_detail_screen.png" to {
                Column(Modifier.fillMaxSize()) {
                    SubScreenHeader("Agent Activity", onBack = {}, onOpenPalette = {})
                    InboxDetailScreen(
                        entry = liveUi.inboxEntries.first(),
                        onOpenTerminal = {}, onOpenChat = {}, onApprove = {}, onDeny = {},
                        onReply = { _, _ -> }, onArchive = {}, onBack = {},
                        modifier = Modifier.weight(1f),
                    )
                }
            },
            "15_settings_hub.png" to {
                SettingsScreen(
                    settings = settings,
                    whisperState = liveUi.whisper,
                    hostsCount = hosts.size,
                    keysCount = liveUi.sshKeys.size,
                    knownHostsCount = liveUi.knownHosts.size,
                    onUpdateSettings = {}, onImportThemeJson = { true }, onPickCustomFont = {},
                    onApplyAppIcon = {}, onAddReplacement = { _, _ -> }, onDeleteReplacement = {}, onToast = {},
                )
            },
        )

        var currentIndex by mutableIntStateOf(0)
        composeRule.setContent {
            HcAppTheme(terminalTheme = TerminalThemes.HerdrDark) {
                Box(modifier = Modifier.fillMaxSize().background(LocalHcPalette.current.appBg)) {
                    screens[currentIndex].second()
                }
            }
        }

        screens.forEachIndexed { idx, (fileName, _) ->
            composeRule.runOnUiThread { currentIndex = idx }
            composeRule.waitForIdle()
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val outFile = File(outDir, fileName)
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            assertTrue("Screenshot $fileName should be non-empty", outFile.length() > 1024L)
        }
    }
}
