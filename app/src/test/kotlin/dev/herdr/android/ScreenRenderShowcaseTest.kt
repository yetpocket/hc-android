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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.ArrowControlStyle
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.DemoWorkspaceEngine
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostGatewayState
import dev.herdr.android.state.ViewportMode
import dev.herdr.android.state.WhisperUiState
import dev.herdr.android.ui.AccessoryToolbar
import dev.herdr.android.ui.AgentChatView
import dev.herdr.android.ui.DiffViewerScreen
import dev.herdr.android.ui.HcAppTheme
import dev.herdr.android.ui.HomeHubScreen
import dev.herdr.android.ui.HostsScreen
import dev.herdr.android.ui.LocalHcPalette
import dev.herdr.android.ui.SettingsScreen
import dev.herdr.android.ui.SettingsSubPage
import dev.herdr.android.ui.SshKeysScreen
import dev.herdr.android.ui.StickyModifierState
import dev.herdr.android.ui.SubScreenHeader
import dev.herdr.android.ui.TerminalCanvasView
import dev.herdr.android.ui.TerminalSessionHeader
import dev.herdr.android.ui.WebPreviewScreen
import dev.herdr.android.ui.WorkspaceDrawerContent
import dev.herdr.android.ui.ZenRingOverlay
import dev.herdr.core.herdr.DiffParser
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.terminal.VtEmulator
import dev.herdr.core.transport.EncryptedKeyStore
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
 * Renders every real Jetpack Compose screen of hc-android at phone resolution
 * (390×844dp @ xhdpi) using Robolectric Native Graphics and writes PNGs to /tmp/hc-screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreenRenderShowcaseTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val outDir = File(System.getProperty("java.io.tmpdir"), "hc-screenshots").apply { mkdirs() }

    private fun buildDemoFixtures(): Triple<DemoWorkspaceEngine.DemoSeed, HcUiState, AppSettings> {
        val seed = DemoWorkspaceEngine.createSeed(nowMs = 1_765_000_000_000L)
        val diffs = DiffParser.parseUnifiedDiff(seed.sampleDiff)
        val rootPath = "/srv/work/hc-android"
        val hosts = listOf(
            HostProfile(id = "demo-local", name = "Demo Herdr Workspace", host = "localhost", username = "dev", transport = TransportMode.DEMO_LOCAL),
            HostProfile(id = "prod-gpu", name = "prod-gpu", host = "10.0.0.42", port = 22, username = "dev", transport = TransportMode.HERDR_CORE),
            HostProfile(id = "mac-studio", name = "mac-studio", host = "100.64.0.14", port = 22, username = "dev", transport = TransportMode.MOSH),
        )
        val keys = listOf(
            EncryptedKeyStore.generateKeyPair("hc-ed25519-primary", "ED25519"),
        )
        val pins = listOf(
            KnownHostPin("10.0.0.42:22", "ssh-ed25519", "SHA256:9xR8m2kL7qP0vN4bC6fD1wZ5tY3hJ8aE2gU9sK1mQ"),
        )
        val ui = HcUiState(
            destination = AppDestination.HOME,
            homePageIndex = 0,
            inboxTabIndex = 0,
            viewportMode = ViewportMode.TERMINAL,
            connectionStatus = ConnectionStatus.Demo,
            moshTelemetry = MoshNativeClient.Telemetry(MoshNativeClient.LinkState.CONNECTED, 22, 0),
            workspace = seed.workspace,
            chatSessions = seed.chatSessions,
            agentUsages = seed.sampleUsages,
            commandHistory = seed.sampleHistory,
            hosts = hosts,
            sshKeys = keys,
            knownHosts = pins,
            whisper = WhisperUiState(nativeAvailable = true, loadedModelName = "ggml-base.en.bin"),
            gateway = HostGatewayState(
                diffFiles = diffs,
                currentPath = rootPath,
                files = seed.sampleFiles[rootPath].orEmpty(),
                webPreviewUrl = "http://127.0.0.1:3000",
            ),
        )
        return Triple(seed, ui, AppSettings())
    }

    private fun captureScreen(
        fileName: String,
        theme: TerminalTheme = TerminalThemes.HerdrDark,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            HcAppTheme(terminalTheme = theme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LocalHcPalette.current.appBg)
                ) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("Captured bitmap for $fileName must have positive dimensions", bitmap.width > 0 && bitmap.height > 0)
        val target = File(outDir, fileName)
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        assertTrue("Screenshot $fileName must be written", target.exists() && target.length() > 1000L)
    }

    @Test
    fun render01_HomeDark() {
        val (seed, ui, settings) = buildDemoFixtures()
        captureScreen("01_home_dark.png") {
            HomeHubScreen(
                ui = ui.copy(homePageIndex = 0),
                settings = settings,
                emulatorProvider = { addr -> seed.emulators[addr] ?: VtEmulator() },
                onSetHomePage = {}, onSetInboxTab = {}, onOpenSpace = {}, onFocusTerminal = {},
                onConnectHost = {}, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                onArchiveAgent = {}, onRestoreArchived = {}, onCloseAllIdle = {},
                onToggleHomeMode = {}, onToggleSessionsAsList = {}, onToggleCombineSessions = {},
                onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
            )
        }
    }

    @Test
    fun render02_HomeLightAgentMode() {
        val (seed, ui, settings) = buildDemoFixtures()
        captureScreen("02_home_light_agents.png", theme = TerminalThemes.HerdrPaperLight) {
            HomeHubScreen(
                ui = ui.copy(homePageIndex = 0),
                settings = settings.copy(homeMode = HomeMode.AGENT_FOCUSED, homeSessionsAsList = true),
                emulatorProvider = { addr -> seed.emulators[addr] ?: VtEmulator() },
                onSetHomePage = {}, onSetInboxTab = {}, onOpenSpace = {}, onFocusTerminal = {},
                onConnectHost = {}, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                onArchiveAgent = {}, onRestoreArchived = {}, onCloseAllIdle = {},
                onToggleHomeMode = {}, onToggleSessionsAsList = {}, onToggleCombineSessions = {},
                onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
            )
        }
    }

    @Test
    fun render03_Inbox() {
        val (seed, ui, settings) = buildDemoFixtures()
        captureScreen("03_inbox.png") {
            HomeHubScreen(
                ui = ui.copy(homePageIndex = 1, inboxTabIndex = 0),
                settings = settings,
                emulatorProvider = { addr -> seed.emulators[addr] ?: VtEmulator() },
                onSetHomePage = {}, onSetInboxTab = {}, onOpenSpace = {}, onFocusTerminal = {},
                onConnectHost = {}, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                onArchiveAgent = {}, onRestoreArchived = {}, onCloseAllIdle = {},
                onToggleHomeMode = {}, onToggleSessionsAsList = {}, onToggleCombineSessions = {},
                onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
            )
        }
    }

    @Test
    fun render04_Usages() {
        val (seed, ui, settings) = buildDemoFixtures()
        captureScreen("04_usages.png") {
            HomeHubScreen(
                ui = ui.copy(homePageIndex = 1, inboxTabIndex = 1),
                settings = settings,
                emulatorProvider = { addr -> seed.emulators[addr] ?: VtEmulator() },
                onSetHomePage = {}, onSetInboxTab = {}, onOpenSpace = {}, onFocusTerminal = {},
                onConnectHost = {}, onApproveAgent = {}, onDenyAgent = {}, onReplyAgent = { _, _ -> },
                onArchiveAgent = {}, onRestoreArchived = {}, onCloseAllIdle = {},
                onToggleHomeMode = {}, onToggleSessionsAsList = {}, onToggleCombineSessions = {},
                onToggleKeepAwake = {}, onOpenHosts = {}, onOpenSettings = {}, onOpenPalette = {},
            )
        }
    }

    @Test
    fun render05_TerminalDark() {
        val (seed, ui, settings) = buildDemoFixtures()
        val emu = seed.emulators["t1"]!!
        captureScreen("05_terminal_dark.png") {
            val palette = LocalHcPalette.current
            Column(modifier = Modifier.fillMaxSize().background(palette.appBg)) {
                TerminalSessionHeader(
                    ui = ui.copy(destination = AppDestination.WORKSPACE),
                    onMinimize = {}, onOpenSidebar = {}, onOpenJumpTo = {},
                    onOpenDiff = {}, onOpenPreview = {}, onToggleViewportMode = {},
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(0.85.dp, palette.border, RoundedCornerShape(14.dp))
                ) {
                    TerminalCanvasView(
                        emulator = emu, revision = 1L, theme = TerminalThemes.HerdrDark,
                        fontSizeSp = 12.5f, lineHeightScale = 1.18f, cursorStyle = settings.cursorStyle,
                        ctrlArmed = false, altArmed = false, rightClickArmed = false,
                        pinchZoomEnabled = true, swipeTabEnabled = true,
                        onConsumeModifiers = {}, onConsumeRightClick = {}, onSendBytes = {},
                        onGridResized = { _, _ -> }, onFontSizeChanged = {}, onSwipeTab = {}, onWordSelected = {},
                    )
                }
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = palette.border)
                AccessoryToolbar(
                    toolbarItems = settings.toolbarItems,
                    arrowControlStyle = ArrowControlStyle.DPAD,
                    glassEffect = true,
                    ctrlState = StickyModifierState.ONE_SHOT,
                    altState = StickyModifierState.OFF,
                    touchMouseEnabled = false, rightClickArmed = false, zenMode = false, isChatMode = false,
                    onSpecialKey = {}, onToggleCtrl = {}, onLockCtrl = {}, onToggleAlt = {},
                    onSendSequence = {}, onOpenSidebar = {}, onToggleTouchMouse = {}, onArmRightClick = {},
                    onOpenDictation = {}, onOpenHistory = {}, onOpenShortcuts = {}, onOpenDrawRune = {},
                    onOpenDiff = {}, onOpenPreview = {}, onPaste = {}, onUploadFile = {},
                    onCopyScreen = {}, onCaptureScreenshot = {}, onToggleChatMode = {},
                    onToggleKeyboard = {}, onToggleZen = {}, onMinimize = {},
                )
            }
        }
    }

    @Test
    fun render06_TerminalZenRing() {
        val (seed, _, settings) = buildDemoFixtures()
        val emu = seed.emulators["t1"]!!
        captureScreen("06_terminal_zen_ring.png") {
            Box(modifier = Modifier.fillMaxSize()) {
                TerminalCanvasView(
                    emulator = emu, revision = 1L, theme = TerminalThemes.HerdrDark,
                    fontSizeSp = 12.5f, lineHeightScale = 1.18f, cursorStyle = settings.cursorStyle,
                    ctrlArmed = false, altArmed = false, rightClickArmed = false,
                    zenModeEnabled = true, pinchZoomEnabled = true, swipeTabEnabled = true,
                    onConsumeModifiers = {}, onConsumeRightClick = {}, onSendBytes = {},
                    onGridResized = { _, _ -> }, onFontSizeChanged = {}, onSwipeTab = {}, onWordSelected = {},
                )
                ZenRingOverlay(
                    actionIds = settings.zenRingItems,
                    onAction = {},
                    onDismiss = {},
                )
            }
        }
    }

    @Test
    fun render07_WorkspaceSidebar() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("07_workspace_sidebar.png") {
            WorkspaceDrawerContent(
                workspace = ui.workspace,
                connectionStatus = ui.connectionStatus,
                currentDestination = AppDestination.WORKSPACE,
                inboxCount = 2,
                observeOnly = false,
                isPaneZoomed = true,
                onSelectSpace = {}, onSelectTab = {}, onFocusTerminal = {},
                onNewSpace = { _, _, _ -> }, onNewTab = {}, onSplitH = {}, onSplitV = {},
                onToggleZoom = {}, onToggleObserve = {}, onTogglePin = {},
                onSetGoal = { _, _ -> }, onKillIdleAgent = {}, onOpenMultiplexerPicker = {},
                onNavigate = {}, onCloseDrawer = {},
            )
        }
    }

    @Test
    fun render08_ChatView() {
        val (seed, ui, _) = buildDemoFixtures()
        captureScreen("08_chat_view.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                TerminalSessionHeader(
                    ui = ui.copy(destination = AppDestination.WORKSPACE, viewportMode = ViewportMode.CHAT),
                    onMinimize = {}, onOpenSidebar = {}, onOpenJumpTo = {},
                    onOpenDiff = {}, onOpenPreview = {}, onToggleViewportMode = {},
                )
                AgentChatView(
                    session = seed.chatSessions["t1"]!!,
                    onSendMessage = {}, onApprove = {}, onDeny = {},
                    onPermissionModeChange = {}, onModelChange = {},
                    onCopyAll = {}, onAttachFile = {}, onOpenDictation = {},
                    onOpenHistory = {}, onSwitchToTerminal = {}, onSyncJsonl = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun render09_DiffChanges() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("09_diff_changes.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                SubScreenHeader("Changes", onBack = {}, onOpenPalette = {})
                DiffViewerScreen(
                    gateway = ui.gateway.copy(stagedDiffPaths = setOf("core/terminal/src/main/kotlin/dev/herdr/core/terminal/DictationEngine.kt")),
                    onRefresh = {}, initialTab = 0, modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun render10_FilesBrowser() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("10_files_browser.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                SubScreenHeader("Files", onBack = {}, onOpenPalette = {})
                DiffViewerScreen(
                    gateway = ui.gateway,
                    onRefresh = {}, initialTab = 1, modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun render11_WebPreview() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("11_web_preview.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                SubScreenHeader("Preview", onBack = {}, onOpenPalette = {})
                WebPreviewScreen(
                    gateway = ui.gateway,
                    isDemoMode = true,
                    onStartForward = {}, onStopForward = {}, onUrlChange = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun render12_SettingsOverview() {
        val (_, ui, settings) = buildDemoFixtures()
        captureScreen("12_settings_overview.png") {
            SettingsScreen(
                settings = settings,
                whisperState = ui.whisper,
                hostsCount = ui.hosts.size,
                keysCount = ui.sshKeys.size,
                initialSubPage = SettingsSubPage.OVERVIEW,
                onUpdateSettings = {}, onImportThemeJson = { true },
                onPickCustomFont = {}, onApplyAppIcon = {},
                onAddReplacement = { _, _ -> }, onDeleteReplacement = {}, onToast = {},
            )
        }
    }

    @Test
    fun render13_SettingsToolbar() {
        val (_, ui, settings) = buildDemoFixtures()
        captureScreen("13_settings_toolbar.png") {
            SettingsScreen(
                settings = settings,
                whisperState = ui.whisper,
                initialSubPage = SettingsSubPage.TOOLBAR,
                onUpdateSettings = {}, onImportThemeJson = { true },
                onPickCustomFont = {}, onApplyAppIcon = {},
                onAddReplacement = { _, _ -> }, onDeleteReplacement = {}, onToast = {},
            )
        }
    }

    @Test
    fun render14_SettingsThemes() {
        val (_, ui, settings) = buildDemoFixtures()
        captureScreen("14_settings_themes.png") {
            SettingsScreen(
                settings = settings,
                whisperState = ui.whisper,
                initialSubPage = SettingsSubPage.THEME,
                onUpdateSettings = {}, onImportThemeJson = { true },
                onPickCustomFont = {}, onApplyAppIcon = {},
                onAddReplacement = { _, _ -> }, onDeleteReplacement = {}, onToast = {},
            )
        }
    }

    @Test
    fun render15_Hosts() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("15_hosts.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                SubScreenHeader("Hosts", onBack = {}, onOpenPalette = {})
                HostsScreen(
                    hosts = ui.hosts,
                    sshKeys = ui.sshKeys,
                    bonjourServers = emptyList(),
                    isScanningLan = false,
                    onConnect = {}, onSaveHost = {}, onDeleteHost = {},
                    onImportUri = { true }, onToggleLanScan = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun render16_SshKeys() {
        val (_, ui, _) = buildDemoFixtures()
        captureScreen("16_ssh_keys.png") {
            Column(modifier = Modifier.fillMaxSize()) {
                SubScreenHeader("SSH Keys", onBack = {}, onOpenPalette = {})
                SshKeysScreen(
                    keys = ui.sshKeys,
                    knownHosts = ui.knownHosts,
                    onGenerateKey = { _, _ -> }, onImportKey = { _, _, _ -> },
                    onDeleteKey = {}, onRemoveKnownHost = {}, onToast = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
