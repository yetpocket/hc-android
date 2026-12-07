package dev.herdr.android.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.ViewportMode
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.HerdrDocument
import dev.herdr.core.terminal.KeyEncoder
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.transport.MoshNativeClient
import kotlinx.coroutines.launch

@Composable
fun HcAppRoot(controller: AppController) {
    val ui by controller.ui.collectAsState()
    val settings by controller.settings.collectAsState()
    val theme = remember(settings.themeId, settings.customThemes) {
        TerminalThemes.byId(settings.themeId, settings.customThemes)
    }
    val strings = remember(settings.languageCode) { AppLocalizations.resolve(settings.languageCode) }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var ctrlState by remember { mutableStateOf(StickyModifierState.OFF) }
    var altState by remember { mutableStateOf(StickyModifierState.OFF) }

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

    CompositionLocalProvider(LocalAppStrings provides strings) {
        HcAppTheme(terminalTheme = theme) {
            if (ui.isAppLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("▤ Herdr", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(strings.unlockTitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Button(onClick = {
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
                        }) { Text("Authenticate") }
                    }
                }
                return@HcAppTheme
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    WorkspaceDrawerContent(
                        workspace = ui.workspace,
                        connectionStatus = ui.connectionStatus,
                        currentDestination = ui.destination,
                        inboxCount = ui.workspace.inboxAgents().size,
                        onSelectSpace = controller::selectSpace,
                        onSelectTab = controller::selectTab,
                        onFocusTerminal = controller::focusTerminal,
                        onNewSpace = controller::newSpace,
                        onNewTab = { controller.newTabInActiveSpace() },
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
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding(),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        if (!settings.zenModeEnabled || ui.destination != AppDestination.WORKSPACE) {
                            HerdrTopBar(
                                ui = ui,
                                onOpenDrawer = { scope.launch { drawerState.open() } },
                                onSelectTab = controller::selectTab,
                                onToggleViewportMode = {
                                    val next = if (ui.viewportMode == ViewportMode.TERMINAL) ViewportMode.CHAT else ViewportMode.TERMINAL
                                    controller.setViewportMode(next)
                                },
                                onSplitH = { controller.splitFocusedPane(HerdrDocument.Axis.ROW) },
                                onSplitV = { controller.splitFocusedPane(HerdrDocument.Axis.COLUMN) },
                                onToggleZoom = { controller.togglePaneZoom() },
                                onToggleObserve = controller::toggleObserveOnly,
                                onOpenPalette = { controller.setShowCommandPalette(true) },
                                onOpenInbox = { controller.navigate(AppDestination.INBOX) },
                                onBackToWorkspace = { controller.navigate(AppDestination.WORKSPACE) },
                            )
                        }
                    },
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        when (ui.destination) {
                            AppDestination.WORKSPACE -> {
                                WorkspaceViewport(
                                    ui = ui,
                                    settings = settings,
                                    theme = theme,
                                    controller = controller,
                                    ctrlState = ctrlState,
                                    altState = altState,
                                    onToggleCtrl = { ctrlState = nextModifierState(ctrlState) },
                                    onToggleAlt = { altState = nextModifierState(altState) },
                                    onConsumeModifiers = {
                                        if (ctrlState == StickyModifierState.ONE_SHOT) ctrlState = StickyModifierState.OFF
                                        if (altState == StickyModifierState.ONE_SHOT) altState = StickyModifierState.OFF
                                    },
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
                            }
                            AppDestination.INBOX -> AgentInboxScreen(
                                workspace = ui.workspace,
                                onOpenAgent = controller::focusTerminal,
                                onApprove = { controller.approveOrDenyAgent(it, true) },
                                onDeny = { controller.approveOrDenyAgent(it, false) },
                            )
                            AppDestination.DIFF -> DiffViewerScreen(
                                gateway = ui.gateway,
                                onRefresh = controller::refreshDiff,
                            )
                            AppDestination.FILES -> FileBrowserScreen(
                                gateway = ui.gateway,
                                onNavigatePath = controller::refreshFiles,
                                onOpenEntry = controller::previewRemoteFile,
                                onClosePreview = controller::closeFilePreview,
                                onUploadFile = { filePicker.launch("*/*") },
                            )
                            AppDestination.WEB_PREVIEW -> WebPreviewScreen(
                                gateway = ui.gateway,
                                onStartForward = { port -> controller.startPortForward(port) },
                                onStopForward = controller::stopPortForward,
                                onUrlChange = controller::setWebPreviewUrl,
                            )
                            AppDestination.HOSTS -> HostsScreen(
                                hosts = ui.hosts,
                                sshKeys = ui.sshKeys,
                                bonjourServers = ui.bonjourServers,
                                isScanningLan = ui.isScanningLan,
                                onConnect = controller::connectHost,
                                onSaveHost = controller::saveHost,
                                onDeleteHost = controller::deleteHost,
                                onImportUri = controller::importHostFromUri,
                                onToggleLanScan = controller::toggleBonjourLanScan,
                            )
                            AppDestination.SSH_KEYS -> SshKeysScreen(
                                keys = ui.sshKeys,
                                knownHosts = ui.knownHosts,
                                pivAwaitingTap = ui.pivAwaitingTap,
                                lastPivCard = ui.lastPivCard,
                                onTogglePivTap = controller::setPivAwaitingTap,
                                onGenerateKey = controller::generateSshKey,
                                onImportKey = controller::importSshKey,
                                onDeleteKey = controller::deleteSshKey,
                                onRemoveKnownHost = controller::removeKnownHost,
                                onToast = controller::toast,
                            )
                            AppDestination.SETTINGS -> SettingsScreen(
                                settings = settings,
                                whisperState = ui.whisper,
                                onUpdateSettings = controller::updateSettings,
                                onImportThemeJson = controller::importThemeFromJson,
                                onPickCustomFont = { fontPicker.launch("*/*") },
                                onApplyAppIcon = controller::applyAppIcon,
                                onAddReplacement = controller::addDictationReplacement,
                                onDeleteReplacement = controller::deleteDictationReplacement,
                                onToast = controller::toast,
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

            // ---- Modal Overlays --------------------------------------------
            if (ui.showCommandPalette) {
                val entries = remember(ui.workspace, ui.hosts, settings.shortcuts) {
                    buildPaletteEntries(ui, controller)
                }
                CommandPaletteDialog(entries = entries, onDismiss = { controller.setShowCommandPalette(false) })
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

            // Interactive SSH Agent Sign Approval Modal
            ui.pendingAgentSign?.let { signReq ->
                AlertDialog(
                    onDismissRequest = { controller.resolvePendingAgentSign(false) },
                    title = { Text("SSH Agent Sign Request") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Remote host ${signReq.remoteHost} requested an SSH agent signature.", fontSize = 13.sp)
                            Text("Key: ${signReq.keyFingerprint}", fontSize = 11.sp, fontFamily = JetBrainsMonoFamily)
                        }
                    },
                    confirmButton = { Button(onClick = { controller.resolvePendingAgentSign(true) }) { Text("Approve Sign") } },
                    dismissButton = { TextButton(onClick = { controller.resolvePendingAgentSign(false) }) { Text("Deny") } },
                )
            }
        }
    }
}

@Composable
private fun HerdrTopBar(
    ui: HcUiState,
    onOpenDrawer: () -> Unit,
    onSelectTab: (String) -> Unit,
    onToggleViewportMode: () -> Unit,
    onSplitH: () -> Unit,
    onSplitV: () -> Unit,
    onToggleZoom: () -> Unit,
    onToggleObserve: () -> Unit,
    onOpenPalette: () -> Unit,
    onOpenInbox: () -> Unit,
    onBackToWorkspace: () -> Unit,
) {
    val activeSpace = ui.workspace.activeSpace()
    val activeTab = ui.workspace.activeTab()
    val inboxCount = ui.workspace.inboxAgents().size
    val strings = LocalAppStrings.current

    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                TopPill("☰", onClick = onOpenDrawer)
                if (ui.destination != AppDestination.WORKSPACE) {
                    TopPill("← ${strings.terminal}", highlight = true, onClick = onBackToWorkspace)
                    Text(ui.destination.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSpace?.displayName() ?: "Herdr",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(ui.workspace.focusedTerminalAddress() ?: "no pane")
                                if (ui.observeOnly) append(" · observe")
                                activeSpace?.branch?.let { append(" · ").append(it) }
                            },
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                // Live Official Mosh SSP Roaming Telemetry badge
                ui.moshTelemetry?.let { t ->
                    val badgeColor = when (t.state) {
                        MoshNativeClient.LinkState.CONNECTED -> StatusColors.Done
                        MoshNativeClient.LinkState.ROAMING -> StatusColors.Working
                        MoshNativeClient.LinkState.OFFLINE -> StatusColors.Blocked
                        MoshNativeClient.LinkState.CONNECTING -> MaterialTheme.colorScheme.primary
                    }
                    val label = when (t.state) {
                        MoshNativeClient.LinkState.ROAMING -> "ROAM#${t.roamCount}"
                        MoshNativeClient.LinkState.OFFLINE -> "OFFLINE"
                        else -> "${t.srttMs}ms"
                    }
                    TopPill(label = label, badgeColor = badgeColor, onClick = {})
                }
                if (ui.destination == AppDestination.WORKSPACE) {
                    TopPill(
                        label = if (ui.viewportMode == ViewportMode.TERMINAL) strings.chat else strings.terminal,
                        highlight = ui.viewportMode == ViewportMode.CHAT,
                        onClick = onToggleViewportMode,
                    )
                }
                if (inboxCount > 0) {
                    TopPill(label = "✦$inboxCount", badgeColor = StatusColors.Blocked, onClick = onOpenInbox)
                }
                TopPill("^P", onClick = onOpenPalette)
            }
        }

        if (ui.destination == AppDestination.WORKSPACE && activeSpace != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.65f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeSpace.tabs.filter { it.settledAtMs == null }.forEachIndexed { idx, tab ->
                    val selected = tab.id == activeSpace.activeTabId
                    val status = ui.workspace.tabStatus(tab)
                    Surface(
                        onClick = { onSelectTab(tab.id) },
                        shape = RoundedCornerShape(6.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
                        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "▸ ${tab.displayName(idx)}",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (status != AgentStatus.NONE) {
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(StatusColors.forStatus(status)))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                TopPill("⊟", onClick = onSplitH)
                TopPill("⊞", onClick = onSplitV)
                TopPill(if (activeTab?.zoomedPaneId != null) "⤡" else "⤢", highlight = activeTab?.zoomedPaneId != null, onClick = onToggleZoom)
                TopPill(if (ui.observeOnly) "👁" else "⌨", highlight = ui.observeOnly, onClick = onToggleObserve)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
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
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onConsumeModifiers: () -> Unit,
    onPaste: () -> Unit,
    onUploadFile: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onCopyWord: (String) -> Unit,
    onOpenDrawer: () -> Unit,
) {
    val focusedAddress = ui.workspace.focusedTerminalAddress()
    val activeTab = ui.workspace.activeTab()
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        ui.workspace.peekTerminalAddress?.let { peekAddr ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Peeking worker terminal: $peekAddr", fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.primary)
                Text("Close Peek ×", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable(onClick = controller::closePeek))
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (focusedAddress == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No active terminal. Open the sidebar to create a space or connect a host.", fontSize = 13.sp)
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
                    rightClickArmed = ui.rightClickArmed,
                    pinchZoomEnabled = settings.pinchZoomFont,
                    swipeTabEnabled = settings.swipePaneGestures,
                    onConsumeModifiers = onConsumeModifiers,
                    onConsumeRightClick = controller::consumeRightClickArmed,
                    onSendBytes = { controller.sendTerminalBytes(it, focusedAddress) },
                    onGridResized = { c, r -> controller.onTerminalGridResized(focusedAddress, c, r) },
                    onFontSizeChanged = { sz -> controller.updateSettings { it.copy(fontSizeSp = sz) } },
                    onSwipeTab = controller::cycleTab,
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
                    onConsumeModifiers = onConsumeModifiers,
                    onCopyWord = onCopyWord,
                )
            }

            if (settings.zenModeEnabled) {
                Row(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TopPill("☰", onClick = onOpenDrawer)
                    TopPill("Exit Zen", highlight = true) { controller.updateSettings { it.copy(zenModeEnabled = false) } }
                }
            }
        }

        if (ui.viewportMode == ViewportMode.TERMINAL && settings.showAccessoryToolbar) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            AccessoryToolbar(
                ctrlState = ctrlState,
                altState = altState,
                rightClickArmed = ui.rightClickArmed,
                zenMode = settings.zenModeEnabled,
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
                onToggleAlt = onToggleAlt,
                onSendSequence = { seq -> controller.sendTerminalText(seq) },
                onArmRightClick = controller::toggleRightClickArmed,
                onOpenDictation = { controller.setShowDictationSheet(true) },
                onOpenShortcuts = { controller.setShowShortcutsSheet(true) },
                onOpenDrawRune = { controller.setShowRuneDrawOverlay(true) },
                onPaste = onPaste,
                onUploadFile = onUploadFile,
                onCopyScreen = { controller.setShowCopyScreenSheet(true) },
                onCaptureScreenshot = onCaptureScreenshot,
                onToggleZen = { controller.updateSettings { it.copy(zenModeEnabled = !it.zenModeEnabled) } },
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
    onConsumeModifiers: () -> Unit,
    onCopyWord: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (node) {
        is HerdrDocument.LayoutNode.Leaf -> {
            val isFocused = node.pane.id == focusedPaneId
            val addr = node.pane.terminal
            val emu = controller.emulatorFor(addr)
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .border(
                        width = if (isFocused) 1.5.dp else 0.5.dp,
                        color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { controller.focusTerminal(addr) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${if (isFocused) "▸ " else ""}${node.pane.name.ifBlank { addr }}",
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("⤢", fontSize = 11.sp, modifier = Modifier.clickable { controller.togglePaneZoom(node.pane.id) })
                        Text("×", fontSize = 11.sp, color = StatusColors.Blocked, modifier = Modifier.clickable { controller.closePane(node.pane.id) })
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
                    rightClickArmed = ui.rightClickArmed && isFocused,
                    pinchZoomEnabled = settings.pinchZoomFont,
                    swipeTabEnabled = settings.swipePaneGestures,
                    onConsumeModifiers = onConsumeModifiers,
                    onConsumeRightClick = controller::consumeRightClickArmed,
                    onSendBytes = { controller.sendTerminalBytes(it, addr) },
                    onGridResized = { c, r -> controller.onTerminalGridResized(addr, c, r) },
                    onFontSizeChanged = { sz -> controller.updateSettings { it.copy(fontSizeSp = sz) } },
                    onSwipeTab = controller::cycleTab,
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
                            onConsumeModifiers = onConsumeModifiers, onCopyWord = onCopyWord,
                            modifier = Modifier.weight(weight.coerceAtLeast(0.2f)).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopPill(
    label: String,
    highlight: Boolean = false,
    badgeColor: Color? = null,
    onClick: () -> Unit,
) {
    val bg = when {
        badgeColor != null -> badgeColor.copy(alpha = 0.2f)
        highlight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
        else -> MaterialTheme.colorScheme.background
    }
    val fg = when {
        badgeColor != null -> badgeColor
        highlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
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
    add(PaletteEntry("cmd-tab-new", "New Tab", "Open a new terminal tab in active space", "tab.new") { controller.newTabInActiveSpace() })
    add(PaletteEntry("cmd-split-h", "Split Pane Right", "Split focused pane side-by-side", "pane.split") { controller.splitFocusedPane(HerdrDocument.Axis.ROW) })
    add(PaletteEntry("cmd-split-v", "Split Pane Down", "Split focused pane top-and-bottom", "pane.split") { controller.splitFocusedPane(HerdrDocument.Axis.COLUMN) })
    add(PaletteEntry("cmd-zoom", "Toggle Pane Zoom", "Expand or restore focused pane", "pane.zoom") { controller.togglePaneZoom() })
    add(PaletteEntry("cmd-mode", "Switch Terminal ↔ Chat View", "Toggle structured agent chat view", "view.mode") {
        controller.setViewportMode(if (ui.viewportMode == ViewportMode.TERMINAL) ViewportMode.CHAT else ViewportMode.TERMINAL)
    })
    add(PaletteEntry("cmd-observe", "Toggle Observe-Only Mode", "Watch without resizing desktop pane", "view.observe") { controller.toggleObserveOnly() })
    add(PaletteEntry("cmd-zen", "Toggle Zen Mode", "Hide chrome for distraction-free terminal", "view.zen") {
        controller.updateSettings { it.copy(zenModeEnabled = !it.zenModeEnabled) }
    })
    add(PaletteEntry("cmd-draw-rune", "Draw Gesture Rune", "Open stroke gesture canvas", "rune.draw") { controller.setShowRuneDrawOverlay(true) })
    add(PaletteEntry("cmd-voice", "Voice Dictation (whisper.cpp)", "Offline whisper.cpp + dictionary", "voice.mic") { controller.setShowDictationSheet(true) })
    add(PaletteEntry("cmd-runes", "Shortcuts & Runes", "Send Herdr/tmux/Claude shortcuts or custom runes", "shortcuts") { controller.setShowShortcutsSheet(true) })
    add(PaletteEntry("cmd-mux", "Remote Herdr & tmux Picker", "Discover and attach remote sessions", "mux.pick") { controller.discoverRemoteMultiplexers() })
    add(PaletteEntry("cmd-inbox", "Open Agent Inbox", "View all Blocked & Done coding agents", "inbox") { controller.navigate(AppDestination.INBOX) })
    add(PaletteEntry("cmd-diff", "Open Git Diff Viewer", "Inspect unstaged diffs in active space", "diff") { controller.navigate(AppDestination.DIFF) })
    add(PaletteEntry("cmd-files", "Open Remote File Browser", "Browse & upload files via SFTP", "files") { controller.navigate(AppDestination.FILES) })
    add(PaletteEntry("cmd-preview", "Open Web Preview Browser", "Tunnel remote dev server via SSH port forward", "preview") { controller.navigate(AppDestination.WEB_PREVIEW) })
    add(PaletteEntry("cmd-hosts", "Hosts, QR Scan & LAN Discovery", "Connect Herdr/Mosh SSP/SSH/tmux/ET hosts", "hosts") { controller.navigate(AppDestination.HOSTS) })
    add(PaletteEntry("cmd-keys", "SSH Keys & NFC YubiKey PIV", "Generate Ed25519 keys & scan NFC PIV cards", "keys") { controller.navigate(AppDestination.SSH_KEYS) })
    add(PaletteEntry("cmd-settings", "Settings, Themes, Fonts & Icons", "Themes, ligatures, biometrics, language", "settings") { controller.navigate(AppDestination.SETTINGS) })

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
