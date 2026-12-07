package dev.herdr.android.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.i18n.AppLocalizations
import dev.herdr.android.i18n.LocalAppStrings
import dev.herdr.android.security.BiometricAuthHelper
import dev.herdr.android.security.TerminalScreenshotExporter
import dev.herdr.android.state.AppController
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostTestStatus
import dev.herdr.android.state.SessionConnectionState
import dev.herdr.android.state.ToolbarActionIds
import dev.herdr.android.state.ViewportMode
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.HerdrDocument
import dev.herdr.core.terminal.KeyEncoder
import dev.herdr.core.terminal.SpecialKey
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.MoshNativeClient
import dev.herdr.core.transport.TransportMode
import kotlinx.coroutines.launch

@Composable
fun HcAppRoot(controller: AppController) {
    val ui by controller.ui.collectAsState()
    val settings by controller.settings.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val theme = remember(settings.themeId, settings.customThemes, settings.followSystemTheme, systemDark) {
        if (settings.followSystemTheme) {
            if (systemDark) TerminalThemes.HerdrDark else TerminalThemes.HerdrPaperLight
        } else {
            TerminalThemes.byId(settings.themeId, settings.customThemes)
        }
    }
    val strings = remember(settings.languageCode) { AppLocalizations.resolve(settings.languageCode) }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var ctrlState by remember { mutableStateOf(StickyModifierState.OFF) }
    var altState by remember { mutableStateOf(StickyModifierState.OFF) }
    var keyboardToggleSignal by remember { mutableIntStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val name = queryFileName(context, uri) ?: "upload.bin"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) controller.uploadFileBytes(name, bytes)
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val name = queryFileName(context, uri) ?: "custom.ttf"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) controller.importCustomFont(name, bytes)
            }
        }
    }

    val whisperModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val name = queryFileName(context, uri) ?: "ggml-model.bin"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) controller.importWhisperModelFile(name, bytes)
            }
        }
    }

    val doPaste: () -> Unit = {
        val text = clipboard.getText()?.text.orEmpty()
        if (text.isNotEmpty()) {
            val addr = ui.workspace.focusedTerminalAddress()
            val bp = addr?.let { controller.emulatorFor(it).snapshot().bracketedPaste } ?: false
            controller.sendTerminalBytes(KeyEncoder.encodePaste(text, bp), addr)
        }
    }

    LaunchedEffect(ui.toastMessage) {
        ui.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            controller.clearToast()
        }
    }

    // Intercept Android back gesture / back button to step back cleanly instead of exiting the app
    BackHandler(enabled = !ui.isAppLocked && (drawerState.isOpen || controller.canNavigateBack(ui))) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            controller.navigateBack()
        }
    }

    CompositionLocalProvider(LocalAppStrings provides strings) {
        HcAppTheme(terminalTheme = theme) {
            val palette = LocalHcPalette.current

            if (ui.isAppLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.appBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Lock, null, tint = palette.accent, modifier = Modifier.size(30.dp))
                        }
                        Text("Herdr", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                        Text(strings.unlockTitle, color = palette.mutedFg, fontSize = 13.sp)
                        Button(
                            onClick = {
                                if (BiometricAuthHelper.canAuthenticate(context)) {
                                    BiometricAuthHelper.authenticate(
                                        context = context,
                                        title = strings.unlockTitle,
                                        onSuccess = { controller.unlockApp() },
                                        onError = { controller.toast(it) },
                                    )
                                } else {
                                    controller.unlockApp()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("Unlock") }
                    }
                }
                return@HcAppTheme
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = ui.destination == AppDestination.WORKSPACE,
                drawerContent = {
                    WorkspaceDrawerContent(
                        workspace = ui.workspace,
                        connectionStatus = ui.connectionStatus,
                        currentDestination = ui.destination,
                        inboxCount = ui.workspace.inboxAgents().count { it.address !in ui.archivedInboxAddresses },
                        observeOnly = ui.observeOnly,
                        isPaneZoomed = ui.workspace.activeTab()?.zoomedPaneId != null,
                        onSelectSpace = controller::selectSpace,
                        onSelectTab = controller::selectTab,
                        onFocusTerminal = controller::focusTerminal,
                        onNewSpace = controller::newSpace,
                        onNewTab = { controller.newTabInActiveSpace() },
                        onSplitH = { controller.splitFocusedPane(HerdrDocument.Axis.ROW) },
                        onSplitV = { controller.splitFocusedPane(HerdrDocument.Axis.COLUMN) },
                        onToggleZoom = { controller.togglePaneZoom() },
                        onToggleObserve = controller::toggleObserveOnly,
                        onTogglePin = controller::togglePinTerminal,
                        onSetGoal = controller::setTaskGoal,
                        onKillIdleAgent = controller::killTerminal,
                        onOpenMultiplexerPicker = controller::discoverRemoteMultiplexers,
                        onNavigate = controller::navigate,
                        onCloseDrawer = { scope.launch { drawerState.close() } },
                    )
                },
            ) {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.appBg)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding(),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = palette.appBg,
                    topBar = {
                        when (ui.destination) {
                            AppDestination.ONBOARDING,
                            AppDestination.HOME,
                            AppDestination.INBOX,
                            AppDestination.CONNECT,
                            AppDestination.SETTINGS -> Unit
                            AppDestination.WORKSPACE -> {
                                if (!settings.zenModeEnabled) {
                                    TerminalSessionHeader(
                                        ui = ui,
                                        onMinimize = controller::minimizeToHome,
                                        onOpenSidebar = { scope.launch { drawerState.open() } },
                                        onOpenJumpTo = { controller.setShowSessionDetailsSheet(true) },
                                        onOpenDiff = { controller.navigate(AppDestination.DIFF) },
                                        onOpenPreview = { controller.navigate(AppDestination.WEB_PREVIEW) },
                                        onToggleViewportMode = {
                                            val next = if (ui.viewportMode == ViewportMode.TERMINAL) ViewportMode.CHAT else ViewportMode.TERMINAL
                                            controller.setViewportMode(next)
                                        },
                                    )
                                }
                            }
                            else -> {
                                SubScreenHeader(
                                    title = ui.destination.title,
                                    onBack = { controller.navigateBack() },
                                    onOpenPalette = { controller.setShowCommandPalette(true) },
                                )
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        when (ui.destination) {
                            AppDestination.ONBOARDING -> {
                                OnboardingScreen(
                                    settings = settings,
                                    sshKeys = ui.sshKeys,
                                    bonjourServers = ui.bonjourServers,
                                    isScanningLan = ui.isScanningLan,
                                    hostTestResults = ui.hostTestResults,
                                    onUpdateSettings = controller::updateSettings,
                                    onSaveHost = { controller.saveHost(it) },
                                    onTestHost = { controller.testHost(it) },
                                    onGenerateKey = controller::generateSshKey,
                                    onToggleLanScan = controller::toggleBonjourLanScan,
                                    onComplete = controller::completeOnboarding,
                                    onToast = controller::toast,
                                )
                            }
                            AppDestination.HOME, AppDestination.INBOX -> {
                                HomeHubScreen(
                                    ui = ui,
                                    settings = settings,
                                    onSetHomePage = controller::setHomePage,
                                    onSetInboxTab = controller::setInboxTab,
                                    onSearchQueryChange = controller::setHomeSearchQuery,
                                    onSelectHostFilter = controller::setHomeHostFilter,
                                    onToggleReorderMode = { controller.setHomeReorderMode(!ui.homeReorderMode) },
                                    onReorderSession = controller::reorderSession,
                                    onResumeSession = controller::resumeSession,
                                    onReconnectSession = controller::reconnectSession,
                                    onCloseSession = controller::closeSession,
                                    onCloseAllSessions = controller::closeAllSessions,
                                    onConnectHost = controller::connectHost,
                                    onEditHost = { controller.openConnectForm(editingHost = it, returnTo = AppDestination.HOME) },
                                    onDuplicateHost = controller::duplicateHost,
                                    onDeleteHost = controller::deleteHost,
                                    onTestHost = { controller.testHost(it) },
                                    onOpenInboxDetail = controller::openInboxDetail,
                                    onOpenInboxEntryTerminal = controller::openInboxEntryInTerminal,
                                    onApproveAgent = { controller.approveOrDenyAgent(it.address, true, it.sessionKey) },
                                    onDenyAgent = { controller.approveOrDenyAgent(it.address, false, it.sessionKey) },
                                    onReplyAgent = { entry, msg -> controller.replyToAgent(entry.address, msg, entry.sessionKey) },
                                    onArchiveAgent = controller::archiveInboxAgent,
                                    onRestoreArchived = controller::restoreArchivedInbox,
                                    onOpenAddChooser = { controller.setShowConnectChooserSheet(true) },
                                    onOpenPairHost = { controller.openHostPair(returnTo = AppDestination.HOME) },
                                    onOpenManualConnect = { controller.openConnectForm(null, returnTo = AppDestination.HOME) },
                                    onOpenLanScanner = controller::openLocalSshScanner,
                                    onOpenHomeStyleSheet = { controller.setShowHomeStyleSheet(true) },
                                    onOpenServersSheet = { controller.setShowHomeServersSheet(true) },
                                    onToggleSessionsAsList = {
                                        controller.updateSettings { it.copy(homeSessionsAsList = !it.homeSessionsAsList) }
                                    },
                                    onToggleKeepAwake = {
                                        controller.updateSettings { it.copy(keepScreenAwake = !it.keepScreenAwake) }
                                    },
                                    onOpenHosts = { controller.navigate(AppDestination.HOSTS) },
                                    onOpenSettings = { controller.navigate(AppDestination.SETTINGS) },
                                    onOpenPalette = { controller.setShowCommandPalette(true) },
                                )
                            }
                            AppDestination.INBOX_DETAIL -> {
                                val entry = ui.inboxEntries.firstOrNull { it.id == ui.selectedInboxEntryId }
                                InboxDetailScreen(
                                    entry = entry,
                                    onOpenTerminal = { controller.openInboxEntryInTerminal(it, chatMode = false) },
                                    onOpenChat = { controller.openInboxEntryInTerminal(it, chatMode = true) },
                                    onApprove = { controller.approveOrDenyAgent(it.address, true, it.sessionKey) },
                                    onDeny = { controller.approveOrDenyAgent(it.address, false, it.sessionKey) },
                                    onReply = { e, text -> controller.replyToAgent(e.address, text, e.sessionKey) },
                                    onArchive = controller::archiveInboxAgent,
                                    onBack = { controller.navigateBack() },
                                )
                            }
                            AppDestination.CONNECT -> {
                                val editTarget = ui.editingHost
                                ConnectScreen(
                                    initial = editTarget,
                                    allHosts = ui.hosts,
                                    sshKeys = ui.sshKeys,
                                    knownHosts = ui.knownHosts,
                                    bonjourServers = ui.bonjourServers,
                                    isScanningLan = ui.isScanningLan,
                                    testStatus = editTarget?.let { ui.hostTestResults[it.id] } ?: HostTestStatus.Idle,
                                    onBack = { controller.navigateBack() },
                                    onSave = { saved ->
                                        controller.saveHost(saved)
                                        controller.navigateBack()
                                    },
                                    onSaveAndConnect = { saved ->
                                        controller.saveHost(saved, showToast = false)
                                        controller.connectHost(saved)
                                    },
                                    onTestHost = { controller.testHost(it) },
                                    onGenerateKey = controller::generateSshKey,
                                    onOpenSshKeys = { controller.navigate(AppDestination.SSH_KEYS) },
                                    onForgetHostKey = controller::removeKnownHost,
                                    onToggleLanScan = controller::toggleBonjourLanScan,
                                    tailscaleLocalStatus = ui.tailscaleLocalStatus,
                                    tailnetPeers = ui.tailnetPeers,
                                    tailnetPeersLoading = ui.tailnetPeersLoading,
                                    onRefreshTailnetPeers = controller::refreshTailnetPeers,
                                )
                            }
                            AppDestination.HOST_PAIR -> {
                                HostPairScreen(
                                    sshKeys = ui.sshKeys,
                                    onGenerateKey = controller::generateSshKey,
                                    onPairedAndConnect = { host ->
                                        controller.saveHost(host, showToast = false)
                                        controller.connectHost(host)
                                    },
                                    onOpenManualConnect = { controller.openConnectForm(null, returnTo = ui.backStackDestination) },
                                    onToast = controller::toast,
                                )
                            }
                            AppDestination.WORKSPACE -> {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    WorkspaceViewport(
                                        ui = ui,
                                        settings = settings,
                                        theme = theme,
                                        controller = controller,
                                        ctrlState = ctrlState,
                                        altState = altState,
                                        keyboardToggleSignal = keyboardToggleSignal,
                                        onToggleCtrl = { ctrlState = nextModifierState(ctrlState) },
                                        onLockCtrl = { ctrlState = if (ctrlState == StickyModifierState.LOCKED) StickyModifierState.OFF else StickyModifierState.LOCKED },
                                        onToggleAlt = { altState = nextModifierState(altState) },
                                        onConsumeModifiers = {
                                            if (ctrlState == StickyModifierState.ONE_SHOT) ctrlState = StickyModifierState.OFF
                                            if (altState == StickyModifierState.ONE_SHOT) altState = StickyModifierState.OFF
                                        },
                                        onToggleKeyboard = { keyboardToggleSignal++ },
                                        onPaste = doPaste,
                                        onUploadFile = { filePicker.launch("*/*") },
                                        onCaptureScreenshot = {
                                            val addr = ui.workspace.focusedTerminalAddress()
                                            if (addr != null) {
                                                val snap = controller.emulatorFor(addr).snapshot()
                                                TerminalScreenshotExporter.captureAndShare(context, snap, theme, settings.customFontPath)
                                                    .onFailure { controller.toast("Screenshot failed: ${it.message}") }
                                            }
                                        },
                                        onCopyWord = { word ->
                                            clipboard.setText(AnnotatedString(word))
                                            controller.toast("Copied \"$word\"")
                                        },
                                        onOpenDrawer = { scope.launch { drawerState.open() } },
                                    )

                                    // Real Terminal Restore / Connecting / Reconnecting Overlay
                                    if (ui.activeSessionState !is SessionConnectionState.Connected && ui.activeSessionState !is SessionConnectionState.Idle) {
                                        TerminalRestoreOverlay(
                                            hostName = ui.activeHost?.displayName
                                                ?: ui.activeSessions.firstOrNull { it.sessionKey == ui.activeSessionKey }?.hostName
                                                ?: "Host",
                                            state = ui.activeSessionState,
                                            onReconnectNow = { controller.reconnectSession() },
                                            onEditHost = {
                                                ui.activeHost?.let { controller.openConnectForm(it, returnTo = AppDestination.WORKSPACE) }
                                                    ?: controller.navigate(AppDestination.HOSTS)
                                            },
                                            onCloseSession = {
                                                val key = ui.activeSessionKey
                                                if (key != null) controller.closeSession(key) else controller.minimizeToHome()
                                            },
                                        )
                                    }
                                }
                            }
                            AppDestination.DIFF -> DiffViewerScreen(
                                gateway = ui.gateway,
                                onRefresh = controller::refreshDiff,
                                onStageFile = controller::stageDiffFile,
                                onDiscardFile = controller::discardDiffFile,
                                onNavigatePath = controller::refreshFiles,
                                onOpenEntry = controller::previewRemoteFile,
                                onClosePreview = controller::closeFilePreview,
                                onUploadFile = { filePicker.launch("*/*") },
                                initialTab = 0,
                            )
                            AppDestination.FILES -> DiffViewerScreen(
                                gateway = ui.gateway,
                                onRefresh = controller::refreshDiff,
                                onStageFile = controller::stageDiffFile,
                                onDiscardFile = controller::discardDiffFile,
                                onNavigatePath = controller::refreshFiles,
                                onOpenEntry = controller::previewRemoteFile,
                                onClosePreview = controller::closeFilePreview,
                                onUploadFile = { filePicker.launch("*/*") },
                                initialTab = 1,
                            )
                            AppDestination.WEB_PREVIEW -> WebPreviewScreen(
                                gateway = ui.gateway,
                                isConnected = ui.connectionStatus is ConnectionStatus.Connected,
                                onStartForward = { port -> controller.startPortForward(port) },
                                onStopForward = controller::stopPortForward,
                                onUrlChange = controller::setWebPreviewUrl,
                            )
                            AppDestination.HOSTS -> HostsScreen(
                                hosts = ui.hosts,
                                activeSessions = ui.activeSessions,
                                hostTestResults = ui.hostTestResults,
                                onConnect = { controller.connectHost(it) },
                                onAddHost = { controller.setShowConnectChooserSheet(true) },
                                onEditHost = { controller.openConnectForm(it, returnTo = AppDestination.HOSTS) },
                                onDuplicateHost = controller::duplicateHost,
                                onDeleteHost = controller::deleteHost,
                                onTestHost = { controller.testHost(it) },
                                onTestAllHosts = controller::testAllHosts,
                                onOpenLanScan = controller::openLocalSshScanner,
                            )
                            AppDestination.SSH_KEYS -> SshKeysScreen(
                                keys = ui.sshKeys,
                                hosts = ui.hosts,
                                knownHosts = ui.knownHosts,
                                pivAwaitingTap = ui.pivAwaitingTap,
                                lastPivCard = ui.lastPivCard,
                                onTogglePivTap = controller::setPivAwaitingTap,
                                onGenerateKey = { name, algo -> controller.generateSshKey(name, algo) },
                                onImportKey = controller::importSshKey,
                                onDeleteKey = controller::deleteSshKey,
                                onRemoveKnownHost = controller::removeKnownHost,
                                onToast = controller::toast,
                            )
                            AppDestination.SETTINGS -> SettingsScreen(
                                settings = settings,
                                whisperState = ui.whisper,
                                hostsCount = ui.hosts.size,
                                keysCount = ui.sshKeys.size,
                                knownHostsCount = ui.knownHosts.size,
                                onBackToHome = { controller.navigateBack() },
                                onOpenPalette = { controller.setShowCommandPalette(true) },
                                onOpenHosts = { controller.navigate(AppDestination.HOSTS) },
                                onOpenKeys = { controller.navigate(AppDestination.SSH_KEYS) },
                                onOpenDrawRune = { controller.setShowRuneDrawOverlay(true) },
                                onOpenOnboarding = controller::openOnboardingGuide,
                                onUpdateSettings = controller::updateSettings,
                                onImportThemeJson = controller::importThemeFromJson,
                                onPickCustomFont = { fontPicker.launch("*/*") },
                                onApplyAppIcon = controller::applyAppIcon,
                                onAddReplacement = controller::addDictationReplacement,
                                onDeleteReplacement = controller::deleteDictationReplacement,
                                onToast = controller::toast,
                            )
                        }

                        // Real interactive SSH Authentication / TOFU Host Key Verification Overlay
                        ui.pendingAuthPrompt?.let { prompt ->
                            SessionAuthenticationOverlay(request = prompt)
                        }

                        if (ui.showZenRing) {
                            ZenRingOverlay(
                                actionIds = settings.zenRingItems,
                                onAction = { id ->
                                    when (id) {
                                        ToolbarActionIds.CTRL -> ctrlState = nextModifierState(ctrlState)
                                        ToolbarActionIds.ESC -> controller.sendTerminalBytes(KeyEncoder.encodeSpecialKey(SpecialKey.ESCAPE))
                                        ToolbarActionIds.TAB -> controller.sendTerminalBytes(KeyEncoder.encodeSpecialKey(SpecialKey.TAB))
                                        ToolbarActionIds.DPAD -> controller.updateSettings { it.copy(zenModeEnabled = false) }
                                        ToolbarActionIds.SIDEBAR -> scope.launch { drawerState.open() }
                                        ToolbarActionIds.HISTORY -> controller.setShowHistorySheet(true)
                                        ToolbarActionIds.DIFF -> controller.navigate(AppDestination.DIFF)
                                        ToolbarActionIds.PREVIEW -> controller.navigate(AppDestination.WEB_PREVIEW)
                                        ToolbarActionIds.CLOSE -> controller.minimizeToHome()
                                        "dictation" -> controller.setShowDictationSheet(true)
                                        "chat" -> {
                                            val next = if (ui.viewportMode == ViewportMode.TERMINAL) ViewportMode.CHAT else ViewportMode.TERMINAL
                                            controller.setViewportMode(next)
                                        }
                                        "keyboard" -> keyboardToggleSignal++
                                    }
                                },
                                onDismiss = { controller.setShowZenRing(false) },
                            )
                        }

                        if (ui.showRuneDrawOverlay) {
                            RuneDrawOverlay(
                                runes = settings.gestureRunes,
                                onRecognized = { rune -> controller.executeGestureRune(rune, doPaste) },
                                onSaveCustomRune = controller::saveGestureRune,
                                onDismiss = { controller.setShowRuneDrawOverlay(false) },
                            )
                        }
                    }
                }
            }

            // ---- Bottom Sheets & Modals ------------------------------------
            if (ui.showConnectChooserSheet) {
                ConnectChooserSheet(
                    onPickPair = { controller.openHostPair(returnTo = ui.destination) },
                    onPickManualSsh = { controller.openConnectForm(null, returnTo = ui.destination) },
                    onPickLanScan = controller::openLocalSshScanner,
                    onPickTailscaleSsh = controller::openTailnetPeersPicker,
                    onDismiss = { controller.setShowConnectChooserSheet(false) },
                )
            }

            if (ui.showTailnetPeersSheet) {
                TailnetPeersSheet(
                    localStatus = ui.tailscaleLocalStatus,
                    peers = ui.tailnetPeers,
                    loading = ui.tailnetPeersLoading,
                    onRefresh = controller::refreshTailnetPeers,
                    onSelectPeer = { peer ->
                        controller.closeTailnetPeersPicker()
                        controller.openConnectForm(
                            editingHost = HostProfile(
                                name = peer.displayName,
                                host = peer.sshTargetHost,
                                port = 22,
                                username = "root",
                                transport = TransportMode.TAILSCALE_SSH,
                            ),
                            returnTo = ui.destination,
                        )
                    },
                    onOpenManualTailscale = {
                        controller.closeTailnetPeersPicker()
                        controller.openConnectForm(
                            editingHost = HostProfile(
                                name = "",
                                host = "",
                                port = 22,
                                username = "root",
                                transport = TransportMode.TAILSCALE_SSH,
                            ),
                            returnTo = ui.destination,
                        )
                    },
                    onDismiss = controller::closeTailnetPeersPicker,
                )
            }

            if (ui.showHomeStyleSheet) {
                HomeStyleSheet(
                    settings = settings,
                    onSelectMode = { mode ->
                        controller.updateSettings { it.copy(homeMode = mode) }
                        controller.setShowHomeStyleSheet(false)
                    },
                    onToggleList = { v -> controller.updateSettings { it.copy(homeSessionsAsList = v) } },
                    onToggleKeepAwake = { v -> controller.updateSettings { it.copy(keepScreenAwake = v) } },
                    onDismiss = { controller.setShowHomeStyleSheet(false) },
                )
            }

            if (ui.showHomeServersSheet) {
                HomeServerSheet(
                    servers = ui.gateway.discoveredServers,
                    loading = ui.gateway.serversLoading,
                    hasConnectedHosts = ui.activeSessions.any { it.isConnected },
                    onSelectServer = controller::openDevServerInPreview,
                    onRefresh = controller::refreshAllDiscoveredServers,
                    onDismiss = { controller.setShowHomeServersSheet(false) },
                )
            }

            if (ui.showLocalSshSheet) {
                LocalSshServersSheet(
                    servers = ui.bonjourServers,
                    isScanning = ui.isScanningLan,
                    onSelect = { srv ->
                        controller.closeLocalSshScanner()
                        controller.openConnectForm(
                            editingHost = dev.herdr.core.transport.HostProfile(
                                name = srv.serviceName,
                                host = srv.hostAddress,
                                port = srv.port,
                                username = "root",
                            ),
                            returnTo = ui.destination,
                        )
                    },
                    onDismiss = controller::closeLocalSshScanner,
                )
            }

            if (ui.showSessionDetailsSheet) {
                val activeHost = ui.activeHost
                val pin = activeHost?.let { h -> ui.knownHosts.firstOrNull { it.hostPort == "${h.host}:${h.port}" } }
                SessionDetailsSheet(
                    activeSessionKey = ui.activeSessionKey,
                    sessions = ui.activeSessions,
                    activeHost = activeHost,
                    knownPin = pin,
                    onSwitchSession = controller::resumeSession,
                    onReconnect = {
                        controller.setShowSessionDetailsSheet(false)
                        controller.reconnectSession()
                    },
                    onOpenMetrics = {
                        controller.setShowSessionDetailsSheet(false)
                        controller.fetchHostMetrics()
                    },
                    onOpenMultiplexers = {
                        controller.setShowSessionDetailsSheet(false)
                        controller.discoverRemoteMultiplexers()
                    },
                    onEditHost = {
                        controller.setShowSessionDetailsSheet(false)
                        activeHost?.let { controller.openConnectForm(it, returnTo = AppDestination.WORKSPACE) }
                    },
                    onCloseSession = controller::closeSession,
                    onDismiss = { controller.setShowSessionDetailsSheet(false) },
                )
            }

            if (ui.showHostMetricsSheet) {
                HostMetricsSheet(
                    metrics = ui.activeHostMetrics,
                    loading = ui.metricsLoading,
                    onRefresh = { controller.fetchHostMetrics() },
                    onDismiss = { controller.setShowHostMetricsSheet(false) },
                )
            }

            if (ui.showCommandPalette) {
                val entries = remember(ui.workspace, ui.hosts, settings.shortcuts) {
                    buildPaletteEntries(ui, controller)
                }
                CommandPaletteDialog(entries = entries, onDismiss = { controller.setShowCommandPalette(false) })
            }

            if (ui.showJumpToSheet) {
                JumpToSessionDialog(
                    workspace = ui.workspace,
                    onSelectSpace = controller::selectSpace,
                    onSelectTab = controller::selectTab,
                    onNewTab = { controller.newTabInActiveSpace() },
                    onSplitH = { controller.splitFocusedPane(HerdrDocument.Axis.ROW) },
                    onSplitV = { controller.splitFocusedPane(HerdrDocument.Axis.COLUMN) },
                    onDismiss = { controller.setShowJumpToSheet(false) },
                )
            }

            if (ui.showHistorySheet) {
                CommandHistoryDialog(
                    commands = ui.commandHistory,
                    transcriptions = settings.transcriptions,
                    onInsert = { controller.sendTerminalText(it) },
                    onRun = { controller.sendTerminalText("$it\r") },
                    onDismiss = { controller.setShowHistorySheet(false) },
                )
            }

            if (ui.showShortcutsSheet) {
                ShortcutsAndRunesDialog(
                    shortcuts = settings.shortcuts,
                    onTrigger = { sc -> controller.sendTerminalText(sc.sequence) },
                    onAddShortcut = controller::addShortcut,
                    onDeleteShortcut = controller::deleteShortcut,
                    onDismiss = { controller.setShowShortcutsSheet(false) },
                )
            }

            if (ui.showDictationSheet) {
                VoiceDictationDialog(
                    whisperState = ui.whisper,
                    dictationMode = settings.dictationMode,
                    onDictationModeChange = { m -> controller.updateSettings { it.copy(dictationMode = m) } },
                    replacements = settings.dictationReplacements,
                    recentTranscriptions = settings.transcriptions,
                    onStartWhisperRecord = controller::startWhisperRecording,
                    onStopWhisperRecord = controller::stopWhisperAndTranscribe,
                    onDownloadWhisperPreset = controller::downloadWhisperPreset,
                    onImportWhisperModel = { whisperModelPicker.launch("*/*") },
                    onCommit = controller::commitDictationTranscript,
                    onDismiss = { controller.setShowDictationSheet(false) },
                )
            }

            if (ui.showMultiplexerSheet) {
                MultiplexerPickerDialog(
                    sessions = ui.gateway.remoteSessions,
                    onAttach = controller::attachDiscoveredSession,
                    onDismiss = { controller.setShowMultiplexerSheet(false) },
                )
            }

            if (ui.showCopyScreenSheet) {
                val addr = ui.workspace.focusedTerminalAddress()
                val text = addr?.let { controller.emulatorFor(it).extractAllText() }.orEmpty()
                CopyScreenDialog(
                    text = text,
                    onDismiss = { controller.setShowCopyScreenSheet(false) },
                    onCopied = { controller.toast("Copied terminal buffer") },
                )
            }

            ui.pendingAgentSign?.let { signReq ->
                AlertDialog(
                    onDismissRequest = { controller.resolvePendingAgentSign(false) },
                    containerColor = palette.surface,
                    title = { Text("SSH Agent Sign Request", color = palette.fg) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Remote host ${signReq.remoteHost} requested an SSH agent signature.", fontSize = 13.sp, color = palette.fg)
                            Text("Key: ${signReq.keyFingerprint}", fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                        }
                    },
                    confirmButton = { Button(onClick = { controller.resolvePendingAgentSign(true) }) { Text("Approve Sign") } },
                    dismissButton = { TextButton(onClick = { controller.resolvePendingAgentSign(false) }) { Text("Deny") } },
                )
            }
        }
    }
}

/**
 * Signature single-row Terminal Session Header with themed round buttons:
 * - Left: Yellow Minimize (→ Home) + Green Sidebar (→ Workspace Drawer)
 * - Center: Tappable Session Identity Pill (Title + Transport Badge + Status Dot → Jump To)
 * - Right: Orange Diff (glows when git diffs exist) + Blue Web Preview + Chat/Terminal toggle
 */
@Composable
fun TerminalSessionHeader(
    ui: HcUiState,
    onMinimize: () -> Unit,
    onOpenSidebar: () -> Unit,
    onOpenJumpTo: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenPreview: () -> Unit,
    onToggleViewportMode: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val activeSpace = ui.workspace.activeSpace()
    val focusedAddr = ui.workspace.focusedTerminalAddress()
    val focusedStatus = focusedAddr?.let { ui.workspace.terminals[it]?.effectiveStatus() } ?: AgentStatus.NONE
    val diffCount = ui.gateway.diffFiles.size

    val transportLabel = ui.moshTelemetry?.let { t ->
        when (t.state) {
            MoshNativeClient.LinkState.ROAMING -> "ROAM"
            MoshNativeClient.LinkState.OFFLINE -> "OFF"
            else -> "${t.srttMs}ms"
        }
    } ?: when (val st = ui.connectionStatus) {
        is ConnectionStatus.Disconnected -> "OFF"
        is ConnectionStatus.Connecting -> "SYNC"
        is ConnectionStatus.Connected -> st.host.transport.badge.uppercase()
        is ConnectionStatus.Reconnecting -> "${st.countdownSec}s"
        is ConnectionStatus.Error -> "OFF"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.appBg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Left: Yellow Minimize & Green Sidebar round buttons
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundHeaderAction(
                icon = HcIcons.Minimize,
                tint = palette.minimizeYellow,
                contentDescription = "Minimize to Home",
                onClick = onMinimize,
            )
            RoundHeaderAction(
                icon = HcIcons.Sidebar,
                tint = palette.sidebarGreen,
                contentDescription = "Workspace Sidebar",
                onClick = onOpenSidebar,
            )
        }

        // Center: Session Identity Pill (tap opens Jump To sheet)
        Surface(
            onClick = onOpenJumpTo,
            shape = RoundedCornerShape(14.dp),
            color = palette.surface,
            border = BorderStroke(0.85.dp, palette.border),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (focusedStatus != AgentStatus.NONE) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(StatusColors.forStatus(focusedStatus))
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = activeSpace?.displayName() ?: "Herdr",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(5.dp))
                CompactBadge(
                    label = if (ui.observeOnly) "OBS" else transportLabel,
                    tint = if (ui.observeOnly) StatusColors.Working else palette.accent,
                )
            }
        }

        // Right: Orange Diff + Blue Preview + Chat/Terminal toggle
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundHeaderAction(
                icon = HcIcons.Diff,
                tint = palette.diffOrange,
                contentDescription = "Git Diff & Files",
                filled = diffCount > 0,
                badgeCount = diffCount,
                onClick = onOpenDiff,
            )
            RoundHeaderAction(
                icon = HcIcons.Globe,
                tint = palette.previewBlue,
                contentDescription = "Web Preview",
                onClick = onOpenPreview,
            )
            RoundHeaderAction(
                icon = if (ui.viewportMode == ViewportMode.TERMINAL) HcIcons.Sparkles else HcIcons.Terminal,
                tint = palette.accent,
                contentDescription = "Switch Terminal and Chat View",
                filled = ui.viewportMode == ViewportMode.CHAT,
                onClick = onToggleViewportMode,
            )
        }
    }
}

@Composable
fun SubScreenHeader(
    title: String,
    backLabel: String = "Back",
    onBack: () -> Unit,
    onOpenPalette: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Column(modifier = Modifier.fillMaxWidth().background(palette.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = onBack,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(HcIcons.ChevronLeft, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text(backLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    }
                }
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
            }
            Surface(
                onClick = onOpenPalette,
                shape = CircleShape,
                color = palette.appBg,
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(HcIcons.Search, "Command Palette", tint = palette.mutedFg, modifier = Modifier.size(15.dp))
                }
            }
        }
        HorizontalDivider(color = palette.border)
    }
}

@Composable
private fun WorkspaceViewport(
    ui: HcUiState,
    settings: AppSettings,
    theme: TerminalTheme,
    controller: AppController,
    ctrlState: StickyModifierState,
    altState: StickyModifierState,
    keyboardToggleSignal: Int,
    onToggleCtrl: () -> Unit,
    onLockCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onConsumeModifiers: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onPaste: () -> Unit,
    onUploadFile: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onCopyWord: (String) -> Unit,
    onOpenDrawer: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val focusedAddress = ui.workspace.focusedTerminalAddress()
    val activeTab = ui.workspace.activeTab()
    val clipboard = LocalClipboardManager.current
    var zenPeekHeader by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(palette.appBg)) {
        ui.workspace.peekTerminalAddress?.let { peekAddr ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.accent.copy(alpha = 0.16f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Peeking worker terminal: $peekAddr", fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.accent)
                Text("Close ×", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent, modifier = Modifier.clickable(onClick = controller::closePeek))
            }
        }

        // Elevated Terminal / Chat Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (ui.viewportMode == ViewportMode.TERMINAL && !settings.zenModeEnabled) {
                        Modifier
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(0.85.dp, palette.border, RoundedCornerShape(14.dp))
                    } else Modifier
                )
        ) {
            if (focusedAddress == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No active terminal. Open Sidebar or Home to start a session.", fontSize = 13.sp, color = palette.mutedFg)
                }
            } else if (ui.viewportMode == ViewportMode.CHAT) {
                val chatSession = remember(focusedAddress, ui.chatSessions, ui.terminalRevision) {
                    controller.currentChatSession(focusedAddress)
                }
                AgentChatView(
                    session = chatSession,
                    onSendMessage = { controller.sendChatMessage(focusedAddress, it) },
                    onApprove = { controller.approveOrDenyAgent(focusedAddress, true) },
                    onDeny = { controller.approveOrDenyAgent(focusedAddress, false) },
                    onPermissionModeChange = { controller.setPermissionMode(focusedAddress, it) },
                    onModelChange = { controller.setChatModel(focusedAddress, it) },
                    onCopyAll = { transcript ->
                        clipboard.setText(AnnotatedString(transcript))
                        controller.toast("Copied full chat transcript")
                    },
                    onAttachFile = onUploadFile,
                    onOpenDictation = { controller.setShowDictationSheet(true) },
                    onOpenHistory = { controller.setShowHistorySheet(true) },
                    onSwitchToTerminal = { controller.setViewportMode(ViewportMode.TERMINAL) },
                    onSyncJsonl = { controller.syncRemoteChatJsonl(focusedAddress) },
                )
            } else if (ui.workspace.peekTerminalAddress != null || activeTab == null || activeTab.zoomedPaneId != null) {
                val emu = controller.emulatorFor(focusedAddress)
                TerminalCanvasView(
                    emulator = emu,
                    revision = ui.terminalRevision,
                    theme = theme,
                    fontSizeSp = settings.fontSizeSp,
                    lineHeightScale = settings.lineHeightScale,
                    enableLigatures = settings.enableLigatures,
                    customFontPath = settings.customFontPath,
                    cursorStyle = settings.cursorStyle,
                    ctrlArmed = ctrlState != StickyModifierState.OFF,
                    altArmed = altState != StickyModifierState.OFF,
                    touchMouseEnabled = ui.touchMouseEnabled,
                    rightClickArmed = ui.rightClickArmed,
                    zenModeEnabled = settings.zenModeEnabled,
                    pinchZoomEnabled = settings.pinchZoomFont,
                    swipeTabEnabled = settings.swipePaneGestures,
                    keyboardToggleSignal = keyboardToggleSignal,
                    onConsumeModifiers = onConsumeModifiers,
                    onConsumeRightClick = controller::consumeRightClickArmed,
                    onSendBytes = { controller.sendTerminalBytes(it, focusedAddress) },
                    onGridResized = { c, r -> controller.onTerminalGridResized(focusedAddress, c, r) },
                    onFontSizeChanged = { sz -> controller.updateSettings { it.copy(fontSizeSp = sz) } },
                    onSwipeTab = controller::cycleTab,
                    onSwipePane = controller::cyclePane,
                    onSwipeSpace = controller::cycleSpace,
                    onOpenZenRing = { controller.setShowZenRing(true) },
                    onWordSelected = onCopyWord,
                )
            } else {
                PaneTreeRenderer(
                    node = activeTab.root,
                    focusedPaneId = activeTab.focusedPaneId,
                    ui = ui,
                    settings = settings,
                    theme = theme,
                    controller = controller,
                    ctrlArmed = ctrlState != StickyModifierState.OFF,
                    altArmed = altState != StickyModifierState.OFF,
                    keyboardToggleSignal = keyboardToggleSignal,
                    onConsumeModifiers = onConsumeModifiers,
                    onCopyWord = onCopyWord,
                )
            }

            // Zen Mode Top Handle & Peek Controls
            if (settings.zenModeEnabled) {
                Column(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        onClick = { zenPeekHeader = !zenPeekHeader },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surface.copy(alpha = 0.85f),
                        border = BorderStroke(0.75.dp, palette.border),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(StatusColors.Done))
                            Text(
                                text = ui.workspace.activeSpace()?.displayName() ?: "Zen",
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                            )
                        }
                    }
                    if (zenPeekHeader) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = palette.surface.copy(alpha = 0.95f),
                            border = BorderStroke(0.85.dp, palette.border),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RoundHeaderAction(HcIcons.Minimize, palette.minimizeYellow, "Home", size = 28.dp) {
                                    zenPeekHeader = false
                                    controller.minimizeToHome()
                                }
                                RoundHeaderAction(HcIcons.Sidebar, palette.sidebarGreen, "Sidebar", size = 28.dp) {
                                    zenPeekHeader = false
                                    onOpenDrawer()
                                }
                                Surface(
                                    onClick = { zenPeekHeader = false; controller.setShowZenRing(true) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.accent.copy(alpha = 0.18f),
                                ) {
                                    Text("Zen Ring", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.accent, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                                Surface(
                                    onClick = { zenPeekHeader = false; controller.updateSettings { it.copy(zenModeEnabled = false) } },
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.appBg,
                                ) {
                                    Text("Exit Zen", fontSize = 11.sp, color = palette.fg, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom One-Handed Terminal Toolbar (hidden in Chat View & Zen Mode)
        if (ui.viewportMode == ViewportMode.TERMINAL && settings.showAccessoryToolbar && !settings.zenModeEnabled) {
            Spacer(Modifier.height(2.dp))
            HorizontalDivider(color = palette.border)
            AccessoryToolbar(
                toolbarItems = settings.toolbarItems,
                arrowControlStyle = settings.arrowControlStyle,
                glassEffect = settings.toolbarGlassEffect,
                ctrlState = ctrlState,
                altState = altState,
                touchMouseEnabled = ui.touchMouseEnabled,
                rightClickArmed = ui.rightClickArmed,
                zenMode = settings.zenModeEnabled,
                isChatMode = false,
                onSpecialKey = { key ->
                    val bytes = KeyEncoder.encodeSpecialKey(
                        key = key,
                        ctrl = ctrlState != StickyModifierState.OFF,
                        alt = altState != StickyModifierState.OFF,
                    )
                    controller.sendTerminalBytes(bytes)
                    onConsumeModifiers()
                },
                onToggleCtrl = onToggleCtrl,
                onLockCtrl = onLockCtrl,
                onToggleAlt = onToggleAlt,
                onSendSequence = { seq -> controller.sendTerminalText(seq) },
                onOpenSidebar = onOpenDrawer,
                onToggleTouchMouse = controller::toggleTouchMouse,
                onArmRightClick = controller::toggleRightClickArmed,
                onOpenDictation = { controller.setShowDictationSheet(true) },
                onOpenHistory = { controller.setShowHistorySheet(true) },
                onOpenShortcuts = { controller.setShowShortcutsSheet(true) },
                onOpenDrawRune = { controller.setShowRuneDrawOverlay(true) },
                onOpenDiff = { controller.navigate(AppDestination.DIFF) },
                onOpenPreview = { controller.navigate(AppDestination.WEB_PREVIEW) },
                onPaste = onPaste,
                onUploadFile = onUploadFile,
                onCopyScreen = { controller.setShowCopyScreenSheet(true) },
                onCaptureScreenshot = onCaptureScreenshot,
                onToggleChatMode = { controller.setViewportMode(ViewportMode.CHAT) },
                onToggleKeyboard = onToggleKeyboard,
                onToggleZen = { controller.updateSettings { it.copy(zenModeEnabled = !it.zenModeEnabled) } },
                onMinimize = controller::minimizeToHome,
            )
        }
    }
}

@Composable
private fun PaneTreeRenderer(
    node: HerdrDocument.LayoutNode,
    focusedPaneId: String?,
    ui: HcUiState,
    settings: AppSettings,
    theme: TerminalTheme,
    controller: AppController,
    ctrlArmed: Boolean,
    altArmed: Boolean,
    keyboardToggleSignal: Int,
    onConsumeModifiers: () -> Unit,
    onCopyWord: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    when (node) {
        is HerdrDocument.LayoutNode.Leaf -> {
            val isFocused = node.pane.id == focusedPaneId
            val addr = node.pane.terminal
            val emu = controller.emulatorFor(addr)
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .border(
                        width = if (isFocused) 1.5.dp else 0.6.dp,
                        color = if (isFocused) palette.accent else palette.border,
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface)
                        .clickable { controller.focusTerminal(addr) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isFocused) palette.accent else palette.subtleFg)
                        )
                        Text(
                            text = node.pane.name.ifBlank { addr },
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isFocused) palette.accent else palette.mutedFg,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            HcIcons.Zoom, "Zoom",
                            tint = palette.mutedFg,
                            modifier = Modifier.size(13.dp).clickable { controller.togglePaneZoom(node.pane.id) },
                        )
                        Icon(
                            HcIcons.Close, "Close pane",
                            tint = StatusColors.Blocked,
                            modifier = Modifier.size(13.dp).clickable { controller.closePane(node.pane.id) },
                        )
                    }
                }
                TerminalCanvasView(
                    emulator = emu,
                    revision = ui.terminalRevision,
                    theme = theme,
                    fontSizeSp = settings.fontSizeSp,
                    lineHeightScale = settings.lineHeightScale,
                    enableLigatures = settings.enableLigatures,
                    customFontPath = settings.customFontPath,
                    cursorStyle = settings.cursorStyle,
                    ctrlArmed = ctrlArmed && isFocused,
                    altArmed = altArmed && isFocused,
                    touchMouseEnabled = ui.touchMouseEnabled && isFocused,
                    rightClickArmed = ui.rightClickArmed && isFocused,
                    zenModeEnabled = settings.zenModeEnabled,
                    pinchZoomEnabled = settings.pinchZoomFont,
                    swipeTabEnabled = settings.swipePaneGestures,
                    keyboardToggleSignal = if (isFocused) keyboardToggleSignal else 0,
                    onConsumeModifiers = onConsumeModifiers,
                    onConsumeRightClick = controller::consumeRightClickArmed,
                    onSendBytes = { controller.sendTerminalBytes(it, addr) },
                    onGridResized = { c, r -> controller.onTerminalGridResized(addr, c, r) },
                    onFontSizeChanged = { sz -> controller.updateSettings { it.copy(fontSizeSp = sz) } },
                    onSwipeTab = controller::cycleTab,
                    onSwipePane = controller::cyclePane,
                    onSwipeSpace = controller::cycleSpace,
                    onOpenZenRing = { controller.setShowZenRing(true) },
                    onWordSelected = onCopyWord,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        is HerdrDocument.LayoutNode.Split -> {
            if (node.axis == HerdrDocument.Axis.ROW) {
                Row(modifier = modifier.fillMaxSize()) {
                    node.children.forEachIndexed { i, child ->
                        val weight = (node.sizes.getOrNull(i) as? HerdrDocument.PaneSize.Weight)?.value ?: 1f
                        PaneTreeRenderer(
                            node = child, focusedPaneId = focusedPaneId, ui = ui, settings = settings,
                            theme = theme, controller = controller, ctrlArmed = ctrlArmed, altArmed = altArmed,
                            keyboardToggleSignal = keyboardToggleSignal,
                            onConsumeModifiers = onConsumeModifiers, onCopyWord = onCopyWord,
                            modifier = Modifier.weight(weight.coerceAtLeast(0.2f)).fillMaxHeight(),
                        )
                    }
                }
            } else {
                Column(modifier = modifier.fillMaxSize()) {
                    node.children.forEachIndexed { i, child ->
                        val weight = (node.sizes.getOrNull(i) as? HerdrDocument.PaneSize.Weight)?.value ?: 1f
                        PaneTreeRenderer(
                            node = child, focusedPaneId = focusedPaneId, ui = ui, settings = settings,
                            theme = theme, controller = controller, ctrlArmed = ctrlArmed, altArmed = altArmed,
                            keyboardToggleSignal = keyboardToggleSignal,
                            onConsumeModifiers = onConsumeModifiers, onCopyWord = onCopyWord,
                            modifier = Modifier.weight(weight.coerceAtLeast(0.2f)).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

private fun nextModifierState(current: StickyModifierState): StickyModifierState = when (current) {
    StickyModifierState.OFF -> StickyModifierState.ONE_SHOT
    StickyModifierState.ONE_SHOT -> StickyModifierState.LOCKED
    StickyModifierState.LOCKED -> StickyModifierState.OFF
}

private fun queryFileName(context: android.content.Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getString(0)
    }
    return uri.lastPathSegment
}

private fun buildPaletteEntries(
    ui: HcUiState,
    controller: AppController,
): List<PaletteEntry> = buildList {
    add(PaletteEntry("cmd-home", "Go to Home Workspace", "Session preview cards & saved hosts", "home") { controller.minimizeToHome() })
    add(PaletteEntry("cmd-inbox", "Open Agent Inbox & Usages", "Approvals, statuses & rate-limit quotas", "inbox") { controller.navigate(AppDestination.INBOX) })
    add(PaletteEntry("cmd-tab-new", "New Tab", "Open a new terminal tab in active space", "tab.new") { controller.newTabInActiveSpace() })
    add(PaletteEntry("cmd-split-h", "Split Pane Right", "Split focused pane side-by-side", "pane.split") { controller.splitFocusedPane(HerdrDocument.Axis.ROW) })
    add(PaletteEntry("cmd-split-v", "Split Pane Down", "Split focused pane top-and-bottom", "pane.split") { controller.splitFocusedPane(HerdrDocument.Axis.COLUMN) })
    add(PaletteEntry("cmd-zoom", "Toggle Pane Zoom", "Expand or restore focused pane", "pane.zoom") { controller.togglePaneZoom() })
    add(PaletteEntry("cmd-mode", "Switch Terminal ↔ Chat View", "Toggle structured agent chat view", "view.mode") {
        controller.setViewportMode(if (ui.viewportMode == ViewportMode.TERMINAL) ViewportMode.CHAT else ViewportMode.TERMINAL)
    })
    add(PaletteEntry("cmd-observe", "Toggle Observe-Only Mode", "Watch without resizing desktop pane", "view.observe") { controller.toggleObserveOnly() })
    add(PaletteEntry("cmd-zen", "Toggle Zen Mode", "Full-screen terminal with top handle & Zen Ring", "view.zen") {
        controller.updateSettings { it.copy(zenModeEnabled = !it.zenModeEnabled) }
    })
    add(PaletteEntry("cmd-zen-ring", "Open Radial Zen Ring", "Quick radial controls overlay", "zen.ring") { controller.setShowZenRing(true) })
    add(PaletteEntry("cmd-history", "Command & Dictation History", "Insert or re-run previous commands", "history") { controller.setShowHistorySheet(true) })
    add(PaletteEntry("cmd-draw-rune", "Draw Gesture Rune", "Open stroke gesture canvas", "rune.draw") { controller.setShowRuneDrawOverlay(true) })
    add(PaletteEntry("cmd-voice", "Voice & Dictation Composer", "Offline whisper.cpp + dictionary", "voice.mic") { controller.setShowDictationSheet(true) })
    add(PaletteEntry("cmd-runes", "Shortcuts & Runes", "Send Herdr/tmux/Claude shortcuts or custom runes", "shortcuts") { controller.setShowShortcutsSheet(true) })
    add(PaletteEntry("cmd-mux", "Remote Herdr & tmux Picker", "Discover and attach remote sessions", "mux.pick") { controller.discoverRemoteMultiplexers() })
    add(PaletteEntry("cmd-diff", "Code Changes & Git Diff", "Review, stage & discard pending changes", "diff") { controller.navigate(AppDestination.DIFF) })
    add(PaletteEntry("cmd-files", "Remote File Browser", "Browse & upload files via SFTP", "files") { controller.navigate(AppDestination.FILES) })
    add(PaletteEntry("cmd-preview", "Web Preview Browser", "Tunnel remote dev server via SSH port forward", "preview") { controller.navigate(AppDestination.WEB_PREVIEW) })
    add(PaletteEntry("cmd-hosts", "Hosts, QR Scan & LAN Discovery", "Connect Herdr/Mosh/SSH/tmux/ET hosts", "hosts") { controller.navigate(AppDestination.HOSTS) })
    add(PaletteEntry("cmd-keys", "SSH Keys & NFC YubiKey PIV", "Generate Ed25519 keys & scan NFC PIV cards", "keys") { controller.navigate(AppDestination.SSH_KEYS) })
    add(PaletteEntry("cmd-settings", "Settings, Themes & Toolbar", "Themes, fonts, toolbar, biometrics, language", "settings") { controller.navigate(AppDestination.SETTINGS) })

    ui.workspace.sortedAgents().forEach { agent ->
        add(
            PaletteEntry(
                id = "agent-${agent.address}",
                title = "Agent: ${agent.taskGoal ?: agent.title.ifBlank { agent.address }}",
                subtitle = "${agent.agentApp ?: "agent"} · ${agent.address} · ${agent.effectiveStatus().wireWord}",
                badge = "focus",
            ) { controller.focusTerminal(agent.address) }
        )
    }

    ui.workspace.spaces.forEach { sp ->
        add(
            PaletteEntry(
                id = "space-${sp.id}",
                title = "Space: ${sp.displayName()}",
                subtitle = "${sp.machine ?: "This machine"} · ${sp.folder}",
                badge = "space",
            ) { controller.selectSpace(sp.id) }
        )
    }
}
