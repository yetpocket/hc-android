package dev.herdr.android.state

import android.app.Application
import android.nfc.Tag
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.herdr.android.notifications.AgentNotificationReceiver
import dev.herdr.android.security.AppIconManager
import dev.herdr.android.voice.WhisperVoiceEngine
import dev.herdr.android.widget.AgentStatusWidgetProvider
import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.ChatMessage
import dev.herdr.core.herdr.ChatRole
import dev.herdr.core.herdr.ChatSessionParser
import dev.herdr.core.herdr.DiffParser
import dev.herdr.core.herdr.HerdrClient
import dev.herdr.core.herdr.HerdrDocument
import dev.herdr.core.herdr.HerdrProtocol
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.herdr.JsonlSessionReader
import dev.herdr.core.herdr.PermissionMode
import dev.herdr.core.herdr.SpaceState
import dev.herdr.core.herdr.TabState
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.terminal.DictationEngine
import dev.herdr.core.terminal.DictationReplacement
import dev.herdr.core.terminal.GestureRune
import dev.herdr.core.terminal.KeyEncoder
import dev.herdr.core.terminal.SpecialKey
import dev.herdr.core.terminal.TerminalShortcut
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.terminal.TranscriptionRecord
import dev.herdr.core.terminal.VtEmulator
import dev.herdr.core.transport.AuthMethod
import dev.herdr.core.transport.BonjourSshDiscovery
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.EncryptedKeyStore
import dev.herdr.core.transport.HostMetricsSnapshot
import dev.herdr.core.transport.HostProbeResult
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.HostUriParser
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.MoshNativeClient
import dev.herdr.core.transport.NetworkRoamingMonitor
import dev.herdr.core.transport.PivSmartCardManager
import dev.herdr.core.transport.RemoteDevServer
import dev.herdr.core.transport.RemoteFileEntry
import dev.herdr.core.transport.RemoteSessionCandidate
import dev.herdr.core.transport.SshConnection
import dev.herdr.core.transport.SshConnector
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TailscaleSsh
import dev.herdr.core.transport.TransportMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

enum class AppDestination(val title: String) {
    ONBOARDING("Welcome"),
    HOME("Home"),
    INBOX("Inbox"),
    INBOX_DETAIL("Agent Activity"),
    WORKSPACE("Terminal"),
    CONNECT("Connection"),
    HOST_PAIR("Pair Host"),
    HOSTS("Hosts"),
    SSH_KEYS("SSH Keys"),
    DIFF("Changes"),
    FILES("Files"),
    WEB_PREVIEW("Preview"),
    SETTINGS("Settings"),
}

enum class ViewportMode { TERMINAL, CHAT }

sealed class ConnectionStatus {
    data object Disconnected : ConnectionStatus()
    data class Connecting(val hostName: String, val detail: String) : ConnectionStatus()
    data class Connected(val host: HostProfile, val detail: String) : ConnectionStatus()
    data class Reconnecting(val host: HostProfile, val countdownSec: Int, val message: String) : ConnectionStatus()
    data class Error(val hostName: String, val message: String) : ConnectionStatus()
}

data class AgentSignApprovalRequest(
    val id: String,
    val remoteHost: String,
    val keyFingerprint: String,
    val onDecision: (approved: Boolean) -> Unit,
)

data class HostGatewayState(
    val diffFiles: List<DiffParser.FileDiff> = emptyList(),
    val diffLoading: Boolean = false,
    val diffError: String? = null,
    val stagedDiffPaths: Set<String> = emptySet(),
    val discardedDiffPaths: Set<String> = emptySet(),
    val currentPath: String = "~",
    val files: List<RemoteFileEntry> = emptyList(),
    val filesLoading: Boolean = false,
    val previewFilePath: String? = null,
    val previewFileContent: String? = null,
    val activeForwards: List<SshConnection.ActiveForward> = emptyList(),
    val webPreviewUrl: String = "http://127.0.0.1:3000",
    val remoteSessions: List<RemoteSessionCandidate> = emptyList(),
    val discoveredServers: List<RemoteDevServer> = emptyList(),
    val serversLoading: Boolean = false,
)

data class WhisperUiState(
    val nativeAvailable: Boolean = false,
    val systemInfo: String = "",
    val localModels: List<String> = emptyList(),
    val loadedModelName: String? = null,
    val downloadProgress: Int? = null,
    val isRecording: Boolean = false,
    val isTranscribing: Boolean = false,
)

data class HcUiState(
    val destination: AppDestination = AppDestination.HOME,
    val navigationBackStack: List<AppDestination> = emptyList(),
    val homePageIndex: Int = 0, // HomeV1: 0=Home, 1=Inbox/Usages; HomeV2: 0=Inbox, 1=Spaces
    val inboxTabIndex: Int = 0, // 0=Inbox, 1=Usages
    val selectedInboxEntryId: String? = null,
    val homeHostFilterId: String? = null, // null = All hosts
    val homeSearchQuery: String = "",
    val homeReorderMode: Boolean = false,
    val editingHost: HostProfile? = null, // null = creating new host in CONNECT screen
    val activeSessionKey: String? = null,
    val activeSessions: List<ActiveSessionSummary> = emptyList(),
    val viewportMode: ViewportMode = ViewportMode.TERMINAL,
    val paneViewportModes: Map<String, ViewportMode> = emptyMap(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val activeSessionState: SessionConnectionState = SessionConnectionState.Idle,
    val moshTelemetry: MoshNativeClient.Telemetry? = null,
    val workspace: HerdrWorkspace = HerdrWorkspace(),
    val chatSessions: Map<String, AgentChatSession> = emptyMap(),
    val inboxEntries: List<InboxEntry> = emptyList(),
    val agentUsages: List<AgentUsageQuota> = emptyList(),
    val archivedInboxAddresses: Set<String> = emptySet(),
    val commandHistory: List<String> = emptyList(),
    val terminalRevision: Long = 0L,
    val observeOnly: Boolean = false,
    val touchMouseEnabled: Boolean = false,
    val rightClickArmed: Boolean = false,
    val isAppLocked: Boolean = false,
    val hosts: List<HostProfile> = emptyList(),
    val hostTestResults: Map<String, HostTestStatus> = emptyMap(),
    val sshKeys: List<SshKeyRecord> = emptyList(),
    val knownHosts: List<KnownHostPin> = emptyList(),
    val bonjourServers: List<DiscoveredSshServer> = emptyList(),
    val isScanningLan: Boolean = false,
    val tailscaleLocalStatus: TailscaleSsh.LocalStatus = TailscaleSsh.LocalStatus(),
    val tailnetPeers: List<TailscaleSsh.TailscalePeer> = emptyList(),
    val tailnetPeersLoading: Boolean = false,
    val pivAwaitingTap: Boolean = false,
    val lastPivCard: PivSmartCardManager.PivCardInfo? = null,
    val pendingAuthPrompt: AuthPromptRequest? = null,
    val pendingAgentSign: AgentSignApprovalRequest? = null,
    val whisper: WhisperUiState = WhisperUiState(),
    val gateway: HostGatewayState = HostGatewayState(),
    val activeHostMetrics: HostMetricsSnapshot? = null,
    val metricsLoading: Boolean = false,
    val toastMessage: String? = null,
    val showConnectChooserSheet: Boolean = false,
    val showHomeStyleSheet: Boolean = false,
    val showHomeServersSheet: Boolean = false,
    val showLocalSshSheet: Boolean = false,
    val showTailnetPeersSheet: Boolean = false,
    val showSessionDetailsSheet: Boolean = false,
    val showHostMetricsSheet: Boolean = false,
    val showCommandPalette: Boolean = false,
    val showShortcutsSheet: Boolean = false,
    val showDictationSheet: Boolean = false,
    val showCopyScreenSheet: Boolean = false,
    val showMultiplexerSheet: Boolean = false,
    val showRuneDrawOverlay: Boolean = false,
    val showZenRing: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showJumpToSheet: Boolean = false,
) {
    val backStackDestination: AppDestination
        get() = navigationBackStack.lastOrNull() ?: AppDestination.HOME

    val activeHost: HostProfile?
        get() {
            val activeKey = activeSessionKey ?: return null
            val hostId = activeSessions.firstOrNull { it.sessionKey == activeKey }?.hostId ?: return null
            return hosts.firstOrNull { it.id == hostId }
        }
}

private class LiveSessionRuntime(
    val sessionKey: String,
    var host: HostProfile,
    var resolvedTransport: TransportMode = host.transport,
    var connectionState: SessionConnectionState = SessionConnectionState.Connecting("Connecting…"),
    var sshConnection: SshConnection? = null,
    var herdrProtocol: HerdrProtocol? = null,
    var herdrClient: HerdrClient? = null,
    var herdrStreamHandle: SshConnection.StreamHandle? = null,
    var directShellHandle: SshConnection.StreamHandle? = null,
    var moshClient: MoshNativeClient? = null,
    var moshTelemetry: MoshNativeClient.Telemetry? = null,
    var workspace: HerdrWorkspace = HerdrWorkspace(),
    var chatSessions: Map<String, AgentChatSession> = emptyMap(),
    var gateway: HostGatewayState = HostGatewayState(),
    var multiplexerKind: String? = null,
    var multiplexerLabel: String? = null,
    val emulators: ConcurrentHashMap<String, VtEmulator> = ConcurrentHashMap(),
    val attachedChannels: ConcurrentHashMap<String, Long> = ConcurrentHashMap(),
    val attachJobs: ConcurrentHashMap<String, Job> = ConcurrentHashMap(),
    var eventsJob: Job? = null,
    var moshTelemetryJob: Job? = null,
    var reconnectJob: Job? = null,
    var connectJob: Job? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    var lastActivityMs: Long = System.currentTimeMillis(),
    var rttMs: Int? = null,
    var userDisconnected: Boolean = false,
) {
    fun disconnectTransportOnly() {
        reconnectJob?.cancel(); reconnectJob = null
        moshTelemetryJob?.cancel(); moshTelemetryJob = null
        runCatching { moshClient?.close() }; moshClient = null
        eventsJob?.cancel(); eventsJob = null
        attachJobs.values.forEach { it.cancel() }; attachJobs.clear()
        attachedChannels.clear()
        runCatching { herdrProtocol?.close() }; herdrProtocol = null; herdrClient = null
        runCatching { herdrStreamHandle?.close() }; herdrStreamHandle = null
        runCatching { directShellHandle?.close() }; directShellHandle = null
        runCatching { sshConnection?.close() }; sshConnection = null
    }

    fun closeCompletely() {
        userDisconnected = true
        connectJob?.cancel(); connectJob = null
        disconnectTransportOnly()
        emulators.values.forEach { runCatching { it.close() } }
        emulators.clear()
    }
}

class AppController internal constructor(
    application: Application,
    private val keyStore: EncryptedKeyStore,
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, EncryptedKeyStore(application))

    private val settingsRepo = AppSettingsRepository(application)
    private val bonjour = BonjourSshDiscovery(application)
    val whisperEngine = WhisperVoiceEngine(application)

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )

    private val _ui = MutableStateFlow(HcUiState())
    val ui: StateFlow<HcUiState> = _ui.asStateFlow()

    private val sessions = ConcurrentHashMap<String, LiveSessionRuntime>()
    private val sessionOrder = CopyOnWriteArrayList<String>()
    private val fallbackEmulators = ConcurrentHashMap<String, VtEmulator>()
    private var lanScanJob: Job? = null
    private val localIdCounter = AtomicInteger(100)

    private val roamingMonitor = NetworkRoamingMonitor(application) { summary ->
        handleNetworkTransition(summary)
    }

    init {
        val vault = loadVaultClean()
        refreshWhisperState()
        refreshTailscaleLocalStatus()
        roamingMonitor.start()

        AgentNotificationReceiver.onQuickAction = { address, approve ->
            approveOrDenyAgent(address, approve)
        }

        // Route first-launch users to real Setup Guide (Onboarding), returning users straight to real Home
        viewModelScope.launch {
            val initialSettings = settingsRepo.settingsFlow.first()
            val shouldOnboard = !initialSettings.hasCompletedOnboarding && vault.hosts.isEmpty()
            _ui.update { cur ->
                cur.copy(
                    destination = if (shouldOnboard) AppDestination.ONBOARDING else AppDestination.HOME,
                    observeOnly = initialSettings.observeOnlyByDefault,
                    isAppLocked = initialSettings.biometricLockEnabled,
                )
            }
            settings.collect { s ->
                if (s.whisperModelPath.isNotBlank() && whisperEngine.loadedModelPath != s.whisperModelPath) {
                    val f = File(s.whisperModelPath)
                    if (f.exists()) {
                        whisperEngine.loadModel(f)
                        refreshWhisperState()
                    }
                }
            }
        }
    }

    fun unlockApp() {
        _ui.update { it.copy(isAppLocked = false) }
    }

    private fun loadVaultClean(): EncryptedKeyStore.VaultState {
        val vault = keyStore.load()
        _ui.update {
            it.copy(
                hosts = vault.hosts,
                sshKeys = vault.keys,
                knownHosts = vault.knownHosts,
            )
        }
        return vault
    }

    private fun persistVault() {
        val cur = _ui.value
        keyStore.save(
            EncryptedKeyStore.VaultState(
                hosts = cur.hosts,
                keys = cur.sshKeys,
                knownHosts = cur.knownHosts,
            )
        )
    }

    private fun activeRuntime(): LiveSessionRuntime? =
        _ui.value.activeSessionKey?.let { sessions[it] }

    private fun handleNetworkTransition(summary: String) {
        refreshTailscaleLocalStatus()
        if (summary == "network-lost") return
        var moshRoamed = 0
        sessions.values.forEach { rt ->
            val mosh = rt.moshClient
            if (mosh != null) {
                mosh.notifyNetworkChanged()
                moshRoamed++
            } else if (!rt.userDisconnected && settings.value.autoReconnectEnabled) {
                val broken = rt.herdrProtocol?.connected?.value == false || rt.sshConnection?.isConnected == false
                if (broken && rt.connectionState !is SessionConnectionState.Connecting) {
                    scheduleReconnect(rt, "Network changed ($summary)")
                }
            }
        }
        if (moshRoamed > 0) {
            toast("Mosh roamed seamlessly ($summary)")
        }
    }

    // ---- Onboarding Flow ---------------------------------------------------

    fun completeOnboarding(connectImmediatelyHost: HostProfile? = null) {
        updateSettings { it.copy(hasCompletedOnboarding = true) }
        if (connectImmediatelyHost != null) {
            _ui.update { it.copy(navigationBackStack = emptyList()) }
            connectHost(connectImmediatelyHost)
        } else {
            _ui.update { it.copy(destination = AppDestination.HOME, navigationBackStack = emptyList()) }
        }
    }

    fun openOnboardingGuide() {
        _ui.update { cur ->
            cur.copy(
                navigationBackStack = pushDestination(cur, AppDestination.ONBOARDING),
                destination = AppDestination.ONBOARDING,
            )
        }
    }

    // ---- Multi-Session Management ------------------------------------------

    fun emulatorFor(address: String): VtEmulator {
        val rt = activeRuntime()
        val map = rt?.emulators ?: fallbackEmulators
        return map.computeIfAbsent(address) { createEmulator(rt?.sessionKey, address) }
    }

    fun emulatorForSession(sessionKey: String, address: String): VtEmulator {
        val rt = sessions[sessionKey]
        val map = rt?.emulators ?: fallbackEmulators
        return map.computeIfAbsent(address) { createEmulator(sessionKey, address) }
    }

    private fun createEmulator(sessionKey: String?, address: String): VtEmulator {
        return VtEmulator(cols = 80, rows = 28).apply {
            callbacks = VtEmulator.Callbacks(
                onTitleChanged = { title ->
                    val rt = sessionKey?.let { sessions[it] } ?: activeRuntime() ?: return@Callbacks
                    val existing = rt.workspace.terminals[address] ?: return@Callbacks
                    if (existing.title != title) {
                        rt.workspace = rt.workspace.copy(
                            terminals = rt.workspace.terminals + (address to existing.copy(title = title))
                        )
                        syncUiFromSessions()
                    }
                },
                onCwdChanged = { cwd ->
                    val rt = sessionKey?.let { sessions[it] } ?: activeRuntime() ?: return@Callbacks
                    val existing = rt.workspace.terminals[address] ?: return@Callbacks
                    if (existing.cwd != cwd) {
                        rt.workspace = rt.workspace.copy(
                            terminals = rt.workspace.terminals + (address to existing.copy(cwd = cwd))
                        )
                        syncUiFromSessions()
                    }
                },
                onHerdrStatus = { state, app ->
                    val rt = sessionKey?.let { sessions[it] } ?: activeRuntime() ?: return@Callbacks
                    val existing = rt.workspace.terminals[address]
                    val updated = (existing ?: TerminalRecord(address, "live")).copy(
                        statusWord = state,
                        agentApp = app ?: existing?.agentApp,
                        statusMs = System.currentTimeMillis(),
                    )
                    rt.workspace = rt.workspace.copy(
                        terminals = rt.workspace.terminals + (address to updated)
                    )
                    rt.lastActivityMs = System.currentTimeMillis()
                    syncUiFromSessions()
                    pushHomeWidgetUpdate()
                },
                onReply = { replyBytes ->
                    val rt = sessionKey?.let { sessions[it] } ?: activeRuntime() ?: return@Callbacks
                    sendReplyDirect(rt, address, replyBytes)
                },
            )
        }
    }

    private fun sendReplyDirect(
        rt: LiveSessionRuntime,
        address: String,
        bytes: ByteArray,
    ) {
        if (bytes.isEmpty()) return
        rt.moshClient?.let { it.sendKeystrokes(bytes); return }
        val client = rt.herdrClient
        if (client != null) {
            val ch = rt.attachedChannels[address]
            if (ch != null && !_ui.value.observeOnly) {
                runCatching { rt.herdrProtocol?.sendAutomaticInput(ch, bytes, supportedOnStream = true) }
            }
            return
        }
        rt.directShellHandle?.let { shell ->
            runCatching {
                shell.output.write(bytes)
                shell.output.flush()
            }
        }
    }

    fun resumeSession(sessionKey: String) {
        val rt = sessions[sessionKey] ?: return
        _ui.update { cur ->
            cur.copy(
                activeSessionKey = sessionKey,
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                showSessionDetailsSheet = false,
            )
        }
        syncUiFromSessions()
        rt.workspace.focusedTerminalAddress()?.let { ensureAttached(rt, it) }
    }

    fun reconnectSession(sessionKey: String? = _ui.value.activeSessionKey) {
        val rt = sessionKey?.let { sessions[it] } ?: return
        rt.reconnectJob?.cancel()
        rt.userDisconnected = false
        launchSessionConnect(rt, passwordOverride = null, passphraseOverride = null)
    }

    fun closeSession(sessionKey: String) {
        val rt = sessions.remove(sessionKey) ?: return
        sessionOrder.remove(sessionKey)
        rt.closeCompletely()
        val nextActiveKey = if (_ui.value.activeSessionKey == sessionKey) {
            sessionOrder.firstOrNull()
        } else {
            _ui.value.activeSessionKey
        }
        _ui.update { cur ->
            val goHome = cur.destination == AppDestination.WORKSPACE && nextActiveKey == null
            cur.copy(
                activeSessionKey = nextActiveKey,
                destination = if (goHome) AppDestination.HOME else cur.destination,
                showSessionDetailsSheet = false,
            )
        }
        syncUiFromSessions()
        pushHomeWidgetUpdate()
        toast("Closed session ${rt.host.displayName}")
    }

    fun closeAllSessions() {
        val keys = sessionOrder.toList()
        keys.forEach { key -> sessions.remove(key)?.closeCompletely() }
        sessionOrder.clear()
        _ui.update { cur ->
            cur.copy(
                activeSessionKey = null,
                destination = if (cur.destination == AppDestination.WORKSPACE) AppDestination.HOME else cur.destination,
                homeReorderMode = false,
                showSessionDetailsSheet = false,
            )
        }
        syncUiFromSessions()
        pushHomeWidgetUpdate()
        if (keys.isNotEmpty()) toast("Closed ${keys.size} sessions")
    }

    fun reorderSession(sessionKey: String, delta: Int) {
        val idx = sessionOrder.indexOf(sessionKey)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, sessionOrder.lastIndex)
        if (target == idx) return
        val item = sessionOrder.removeAt(idx)
        sessionOrder.add(target, item)
        syncUiFromSessions()
    }

    fun setHomeReorderMode(enabled: Boolean) = _ui.update { it.copy(homeReorderMode = enabled) }
    fun setHomeSearchQuery(query: String) = _ui.update { it.copy(homeSearchQuery = query) }
    fun setHomeHostFilter(hostId: String?) = _ui.update { it.copy(homeHostFilterId = hostId) }

    // ---- Real SSH / Mosh / Herdr Core / tmux / ET Connection ---------------

    fun connectHost(host: HostProfile, forceNewSession: Boolean = false) {
        // Reuse an existing session for the same host unless user explicitly asks for a new session
        if (!forceNewSession) {
            val existing = sessionOrder.firstOrNull { key -> sessions[key]?.host?.id == host.id }
            if (existing != null) {
                val rt = sessions[existing]
                if (rt != null) {
                    rt.host = host
                    resumeSession(existing)
                    if (rt.connectionState is SessionConnectionState.Disconnected) {
                        reconnectSession(existing)
                    }
                    return
                }
            }
        }

        val sessionKey = "${host.id}-${UUID.randomUUID().toString().take(6)}"
        val rt = LiveSessionRuntime(
            sessionKey = sessionKey,
            host = host,
            resolvedTransport = host.transport,
            connectionState = SessionConnectionState.Connecting("Connecting to ${host.displayName}…"),
        )
        sessions[sessionKey] = rt
        sessionOrder.add(0, sessionKey)

        _ui.update { cur ->
            cur.copy(
                activeSessionKey = sessionKey,
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                viewportMode = ViewportMode.TERMINAL,
                showConnectChooserSheet = false,
                showSessionDetailsSheet = false,
                showTailnetPeersSheet = false,
            )
        }
        syncUiFromSessions()
        launchSessionConnect(rt, passwordOverride = null, passphraseOverride = null)
    }

    private fun launchSessionConnect(
        rt: LiveSessionRuntime,
        passwordOverride: String?,
        passphraseOverride: String?,
    ) {
        rt.connectJob?.cancel()
        rt.connectJob = viewModelScope.launch {
            rt.disconnectTransportOnly()
            rt.userDisconnected = false
            val host = rt.host
            val isExplicitTailscaleSsh = host.transport == TransportMode.TAILSCALE_SSH
            rt.connectionState = SessionConnectionState.Connecting("Connecting via ${host.transport.displayName}…")
            syncUiFromSessions()

            // Tailscale SSH authenticates via WireGuard tailnet identity ("none" auth / Check Mode)
            // first, so skip pre-connect password/passphrase prompts for explicit Tailscale SSH hosts.
            var effectivePassword = passwordOverride ?: host.password.ifEmpty { null }
            if (!isExplicitTailscaleSsh && host.authMethod == AuthMethod.PASSWORD && effectivePassword == null) {
                rt.connectionState = SessionConnectionState.Authenticating("Password required for ${host.username}@${host.host}")
                syncUiFromSessions()
                val deferred = CompletableDeferred<Pair<String?, Boolean>>()
                _ui.update {
                    it.copy(
                        pendingAuthPrompt = AuthPromptRequest.Password(
                            sessionKey = rt.sessionKey,
                            hostName = host.displayName,
                            username = host.username,
                            onSubmit = { pwd, save -> deferred.complete(pwd to save) },
                        )
                    )
                }
                val (enteredPwd, savePwd) = deferred.await()
                _ui.update { it.copy(pendingAuthPrompt = null) }
                if (enteredPwd.isNullOrEmpty()) {
                    rt.connectionState = SessionConnectionState.Disconnected("Authentication cancelled")
                    syncUiFromSessions()
                    return@launch
                }
                effectivePassword = enteredPwd
                if (savePwd) {
                    val updated = host.copy(password = enteredPwd)
                    rt.host = updated
                    saveHost(updated, showToast = false)
                }
            }

            // If SSH key has passphrase, prompt inline
            val key = host.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
            var effectivePassphrase = passphraseOverride
            if (!isExplicitTailscaleSsh && host.authMethod == AuthMethod.SSH_KEY && key?.hasPassphrase == true && effectivePassphrase == null) {
                rt.connectionState = SessionConnectionState.Authenticating("Passphrase required for ${key.name}")
                syncUiFromSessions()
                val deferred = CompletableDeferred<String?>()
                _ui.update {
                    it.copy(
                        pendingAuthPrompt = AuthPromptRequest.KeyPassphrase(
                            sessionKey = rt.sessionKey,
                            hostName = host.displayName,
                            keyName = key.name,
                            onSubmit = { deferred.complete(it) },
                        )
                    )
                }
                effectivePassphrase = deferred.await()
                _ui.update { it.copy(pendingAuthPrompt = null) }
                if (effectivePassphrase == null) {
                    rt.connectionState = SessionConnectionState.Disconnected("Passphrase cancelled")
                    syncUiFromSessions()
                    return@launch
                }
            }

            val handshakeLabel = if (isExplicitTailscaleSsh) {
                "Handshaking Tailscale SSH (${host.host}:${host.port})…"
            } else {
                "Handshaking SSH (${host.host}:${host.port})…"
            }
            rt.connectionState = SessionConnectionState.Connecting(handshakeLabel)
            syncUiFromSessions()

            var cancelInFlightHandshake: (() -> Unit)? = null
            try {
                val startMs = System.currentTimeMillis()
                val jumpHost = host.jumpHostId?.let { id -> _ui.value.hosts.firstOrNull { it.id == id } }
                val jumpKey = jumpHost?.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
                val pinMap = _ui.value.knownHosts.associateBy { it.hostPort }

                val conn = SshConnector.connect(
                    host = host,
                    key = key,
                    passphrase = effectivePassphrase,
                    passwordOverride = effectivePassword,
                    jumpHost = jumpHost,
                    jumpKey = jumpKey,
                    knownPins = pinMap,
                    onHostKeyVerify = { hostPort, algo, newFp, existingPin ->
                        if (existingPin == null) {
                            // First connection TOFU: pin cleanly
                            SshConnector.HostKeyPromptResult(accepted = true, pin = true)
                        } else {
                            // Host key CHANGED — suspend and ask user explicitly (fail-closed MITM protection!)
                            val decision = CompletableDeferred<SshConnector.HostKeyPromptResult>()
                            _ui.update {
                                it.copy(
                                    pendingAuthPrompt = AuthPromptRequest.HostKeyVerification(
                                        sessionKey = rt.sessionKey,
                                        hostName = host.displayName,
                                        hostPort = hostPort,
                                        algorithm = algo,
                                        newFingerprintSha256 = newFp,
                                        existingPin = existingPin,
                                        onDecision = { acc, pin ->
                                            decision.complete(SshConnector.HostKeyPromptResult(acc, pin))
                                        },
                                    )
                                )
                            }
                            val res = runBlocking { decision.await() }
                            _ui.update { it.copy(pendingAuthPrompt = null) }
                            res
                        }
                    },
                    onHostKeyPinned = { pin ->
                        _ui.update { cur ->
                            val nextPins = cur.knownHosts.filterNot { it.hostPort == pin.hostPort } + pin
                            cur.copy(knownHosts = nextPins)
                        }
                        persistVault()
                    },
                    onKeyboardInteractive = { promptText ->
                        val ans = CompletableDeferred<String?>()
                        _ui.update {
                            it.copy(
                                pendingAuthPrompt = AuthPromptRequest.KeyboardInteractive(
                                    sessionKey = rt.sessionKey,
                                    hostName = host.displayName,
                                    prompt = promptText,
                                    onSubmit = { ans.complete(it) },
                                )
                            )
                        }
                        val entered = runBlocking { ans.await() }
                        _ui.update { it.copy(pendingAuthPrompt = null) }
                        entered
                    },
                    onAuthBanner = { message, checkUrl ->
                        if (checkUrl != null || TailscaleSsh.isTailscaleCheckBanner(message)) {
                            rt.connectionState = SessionConnectionState.Authenticating("Tailscale SSH check required")
                            syncUiFromSessions()
                            _ui.update {
                                it.copy(
                                    pendingAuthPrompt = AuthPromptRequest.TailscaleCheck(
                                        sessionKey = rt.sessionKey,
                                        hostName = host.displayName,
                                        message = message,
                                        checkUrl = checkUrl,
                                        onCancel = {
                                            _ui.update { cur ->
                                                if (cur.pendingAuthPrompt?.sessionKey == rt.sessionKey) cur.copy(pendingAuthPrompt = null) else cur
                                            }
                                            cancelInFlightHandshake?.invoke()
                                        },
                                    )
                                )
                            }
                        }
                    },
                    onCancelHandle = { cancel ->
                        cancelInFlightHandshake = cancel
                    },
                )
                // Clear any Tailscale Check Mode prompt once SSH handshake succeeds
                _ui.update { cur ->
                    if (cur.pendingAuthPrompt?.sessionKey == rt.sessionKey) cur.copy(pendingAuthPrompt = null) else cur
                }
                rt.sshConnection = conn
                rt.rttMs = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)

                val chosenTransport = if (host.transport == TransportMode.AUTO) {
                    rt.connectionState = SessionConnectionState.Connecting("Detecting Herdr / Mosh / tmux / Tailscale…")
                    syncUiFromSessions()
                    val caps = runCatching { conn.probeCapabilities() }.getOrDefault(dev.herdr.core.transport.HostCapabilities())
                    when {
                        caps.hasHerdr -> TransportMode.HERDR_CORE
                        caps.hasMosh -> TransportMode.MOSH
                        caps.hasTmux && host.tmuxSession.isNotBlank() -> TransportMode.TMUX
                        caps.hasTailscaleSsh || TailscaleSsh.isTailscaleAddressOrHost(host.host) -> TransportMode.TAILSCALE_SSH
                        else -> TransportMode.SSH_SHELL
                    }
                } else {
                    host.transport
                }
                rt.resolvedTransport = chosenTransport

                when (chosenTransport) {
                    TransportMode.HERDR_CORE -> attachHerdrCore(rt, conn, host)
                    TransportMode.MOSH -> attachMoshSsp(rt, conn, host)
                    TransportMode.TMUX -> {
                        val sessName = host.tmuxSession.ifBlank { "main" }
                        val safeSession = SshConnection.shellEscape(sessName)
                        rt.multiplexerKind = "tmux"
                        rt.multiplexerLabel = sessName
                        attachDirectShell(rt, conn, host, "tmux new-session -A -s $safeSession", "SSH + tmux ($sessName)")
                    }
                    TransportMode.ETERNAL_TERMINAL -> {
                        val hasEt = conn.checkEternalTerminal()
                        val detail = if (hasEt) "Eternal Terminal · auto-reconnect" else "SSH PTY (etterminal not found)"
                        attachDirectShell(rt, conn, host, null, detail)
                    }
                    TransportMode.TAILSCALE_SSH -> {
                        if (host.herdrSession.isNotBlank()) {
                            attachHerdrCore(rt, conn, host)
                        } else {
                            attachDirectShell(rt, conn, host, null, "Tailscale SSH")
                        }
                    }
                    TransportMode.SSH_SHELL, TransportMode.AUTO -> {
                        attachDirectShell(rt, conn, host, null, "SSH PTY")
                    }
                }

                updateHostLastConnected(host.id, markPaired = chosenTransport == TransportMode.HERDR_CORE)
                refreshDiffFor(rt)
                refreshFilesFor(rt, "~")
                refreshServersFor(rt)
                pushHomeWidgetUpdate()
            } catch (t: Throwable) {
                _ui.update { cur ->
                    if (cur.pendingAuthPrompt?.sessionKey == rt.sessionKey) cur.copy(pendingAuthPrompt = null) else cur
                }
                rt.disconnectTransportOnly()
                val msg = t.message ?: t.javaClass.simpleName
                rt.connectionState = SessionConnectionState.Disconnected(msg)
                syncUiFromSessions()
                toast("Connection failed: $msg")
            }
        }
    }

    private suspend fun attachMoshSsp(rt: LiveSessionRuntime, conn: SshConnection, host: HostProfile) {
        rt.connectionState = SessionConnectionState.Connecting("Starting mosh-server over SSH…")
        syncUiFromSessions()
        val bootstrap = conn.bootstrapMosh()
        if (bootstrap == null) {
            toast("mosh-server not found on ${host.host}; falling back to SSH shell")
            rt.resolvedTransport = TransportMode.SSH_SHELL
            attachDirectShell(rt, conn, host, null, "SSH fallback (mosh-server not found)")
            return
        }
        val addr = "mosh-0"
        val emu = emulatorForSession(rt.sessionKey, addr)

        val client = MoshNativeClient(
            host = bootstrap.host,
            port = bootstrap.port,
            key22 = bootstrap.key,
            initialCols = emu.cols,
            initialRows = emu.rows,
            onHostBytes = { bytes ->
                emu.feed(bytes)
                rt.lastActivityMs = System.currentTimeMillis()
                bumpTerminalRevision()
            },
        )
        if (!client.start()) {
            toast("Native Mosh engine unavailable on this ABI; falling back to SSH shell")
            rt.resolvedTransport = TransportMode.SSH_SHELL
            attachDirectShell(rt, conn, host, null, "SSH fallback")
            return
        }
        rt.moshClient = client
        val term = TerminalRecord(
            address = addr,
            state = "live",
            title = "${host.displayName} · Mosh",
            command = "mosh-server :${bootstrap.port}",
        )
        val space = SpaceState(
            id = "sp-mosh",
            name = host.displayName,
            folder = "~",
            tabs = listOf(
                TabState(
                    id = "tb-mosh",
                    name = "mosh",
                    root = HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p-mosh", addr, name = "mosh:${bootstrap.port}")),
                    focusedPaneId = "p-mosh",
                )
            ),
            activeTabId = "tb-mosh",
        )
        rt.workspace = HerdrWorkspace(spaces = listOf(space), activeSpaceId = space.id, terminals = mapOf(addr to term))
        rt.connectionState = SessionConnectionState.Connected("Mosh UDP :${bootstrap.port}", rt.rttMs)
        syncUiFromSessions()

        rt.moshTelemetryJob = viewModelScope.launch {
            client.telemetry.collect { t ->
                rt.moshTelemetry = t
                rt.rttMs = t.srttMs
                if (_ui.value.activeSessionKey == rt.sessionKey) {
                    _ui.update { cur -> cur.copy(moshTelemetry = t) }
                }
            }
        }
    }

    private suspend fun attachHerdrCore(rt: LiveSessionRuntime, conn: SshConnection, host: HostProfile) {
        rt.connectionState = SessionConnectionState.Connecting("Attaching herdr-core…")
        syncUiFromSessions()
        val handle = conn.openHerdrCoreChannel(host.herdrSession, host.hcPath)
        rt.herdrStreamHandle = handle
        val proto = HerdrProtocol(handle.input, handle.output)
        val hello = withContext(Dispatchers.IO) { proto.connectAndHandshake() }
        rt.herdrProtocol = proto
        val client = HerdrClient(proto)
        rt.herdrClient = client
        rt.multiplexerKind = "herdr"
        rt.multiplexerLabel = host.herdrSession.ifBlank { "herdr" }

        val docRes = runCatching { client.docGet() }.getOrElse { HerdrClient.DocResult(HerdrDocument.Document(), 0L) }
        val machines = runCatching { client.machineList() }.getOrDefault(emptyList())
        val (eventLines, eventCh) = client.eventsSubscribe()
        val terminals = eventLines.currentTerminals().ifEmpty {
            client.terminalList().associateBy { it.address }
        }
        val spaces = buildSpacesFromDoc(docRes.document, terminals, rt.workspace)
        rt.workspace = HerdrWorkspace(
            spaces = spaces,
            activeSpaceId = spaces.firstOrNull()?.id,
            terminals = terminals,
            machines = machines,
            docVersions = mapOf("local" to docRes.version),
        )
        rt.connectionState = SessionConnectionState.Connected(
            detail = "herdr-core ${hello.version} (gen ${hello.generation})",
            rttMs = rt.rttMs,
        )
        syncUiFromSessions()

        rt.workspace.focusedTerminalAddress()?.let { ensureAttached(rt, it) }

        rt.eventsJob = viewModelScope.launch(Dispatchers.IO) {
            for (ev in eventCh) {
                when (ev) {
                    is HerdrProtocol.StreamEvent.Data -> {
                        val delta = eventLines.pushBytes(ev.bytes)
                        if (delta.terminalsChanged) {
                            val prev = rt.workspace.terminals
                            val updatedTerms = eventLines.currentTerminals()
                            notifyUrgentAgents(prev, updatedTerms)
                            rt.workspace = rt.workspace.copy(terminals = updatedTerms)
                            rt.lastActivityMs = System.currentTimeMillis()
                            syncUiFromSessions()
                            pushHomeWidgetUpdate()
                        }
                        if (delta.docsChanged) {
                            runCatching {
                                val latest = client.docGet()
                                val nextSpaces = buildSpacesFromDoc(latest.document, rt.workspace.terminals, rt.workspace)
                                rt.workspace = rt.workspace.copy(
                                    spaces = nextSpaces,
                                    activeSpaceId = rt.workspace.activeSpaceId?.takeIf { id -> nextSpaces.any { it.id == id } }
                                        ?: nextSpaces.firstOrNull()?.id,
                                    docVersions = rt.workspace.docVersions + ("local" to latest.version),
                                )
                                syncUiFromSessions()
                            }
                        }
                        if (delta.machinesChanged) {
                            runCatching { client.machineList() }.getOrNull()?.let { m ->
                                rt.workspace = rt.workspace.copy(machines = m)
                                syncUiFromSessions()
                            }
                        }
                    }
                    is HerdrProtocol.StreamEvent.Lost, is HerdrProtocol.StreamEvent.Closed -> {
                        if (!rt.userDisconnected) {
                            scheduleReconnect(rt, "herdr-core stream closed")
                        }
                        break
                    }
                    else -> {}
                }
            }
        }
    }

    private suspend fun attachDirectShell(
        rt: LiveSessionRuntime,
        conn: SshConnection,
        host: HostProfile,
        initialCommand: String?,
        detail: String,
    ) {
        val addr = "ssh-0"
        val handle = conn.openInteractiveShell(cols = 80, rows = 28, initialCommand = initialCommand)
        rt.directShellHandle = handle
        val emu = emulatorForSession(rt.sessionKey, addr)
        val term = TerminalRecord(address = addr, state = "live", title = host.displayName, command = initialCommand ?: "shell")
        val space = SpaceState(
            id = "sp-ssh",
            name = host.displayName,
            folder = "~",
            tabs = listOf(
                TabState(
                    id = "tb-ssh",
                    name = rt.resolvedTransport.badge,
                    root = HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p-ssh", addr, name = host.displayName)),
                    focusedPaneId = "p-ssh",
                )
            ),
            activeTabId = "tb-ssh",
        )
        rt.workspace = HerdrWorkspace(spaces = listOf(space), activeSpaceId = space.id, terminals = mapOf(addr to term))
        rt.connectionState = SessionConnectionState.Connected(detail, rt.rttMs)
        syncUiFromSessions()

        rt.attachJobs[addr] = viewModelScope.launch(Dispatchers.IO) {
            val buf = ByteArray(8192)
            while (true) {
                val n = runCatching { handle.input.read(buf) }.getOrDefault(-1)
                if (n <= 0) break
                emu.feed(buf, 0, n)
                rt.lastActivityMs = System.currentTimeMillis()
                bumpTerminalRevision()
            }
            if (!rt.userDisconnected) {
                scheduleReconnect(rt, "SSH shell stream ended")
            }
        }
    }

    private fun scheduleReconnect(rt: LiveSessionRuntime, reason: String) {
        if (rt.userDisconnected) return
        if (!settings.value.autoReconnectEnabled) {
            rt.connectionState = SessionConnectionState.Disconnected(reason)
            syncUiFromSessions()
            return
        }
        rt.reconnectJob?.cancel()
        rt.reconnectJob = viewModelScope.launch {
            for (sec in 5 downTo 1) {
                rt.connectionState = SessionConnectionState.Reconnecting(attempt = 1, countdownSec = sec, lastError = reason)
                syncUiFromSessions()
                delay(1000L)
            }
            if (!rt.userDisconnected) {
                launchSessionConnect(rt, passwordOverride = null, passphraseOverride = null)
            }
        }
    }

    private fun buildSpacesFromDoc(
        doc: HerdrDocument.Document,
        terminals: Map<String, TerminalRecord>,
        previous: HerdrWorkspace,
    ): List<SpaceState> {
        val fromDoc = HerdrWorkspace.fromDocument(doc, null, previous)
        if (fromDoc.isNotEmpty()) return fromDoc
        val live = terminals.values.filter { it.isLive }
        if (live.isEmpty()) return emptyList()
        val tabs = live.mapIndexed { idx, t ->
            TabState(
                id = "auto-tab-${t.address}",
                name = t.title.ifBlank { "term ${idx + 1}" },
                root = HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("auto-pane-${t.address}", t.address, name = t.command)),
                focusedPaneId = "auto-pane-${t.address}",
            )
        }
        return listOf(
            SpaceState(
                id = "auto-space",
                name = HerdrWorkspace.folderName(live.first().cwd),
                folder = live.first().cwd,
                tabs = tabs,
                activeTabId = tabs.first().id,
            )
        )
    }

    private fun ensureAttached(rt: LiveSessionRuntime, address: String, cols: Int = 80, rows: Int = 28) {
        val client = rt.herdrClient ?: return
        if (rt.attachedChannels.containsKey(address)) return
        rt.attachJobs[address]?.cancel()
        rt.attachJobs[address] = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val observe = _ui.value.observeOnly
                val attached = client.terminalAttach(address, cols, rows, observe = observe, history = true)
                rt.attachedChannels[address] = attached.channel
                val emu = emulatorForSession(rt.sessionKey, address)
                for (ev in attached.stream) {
                    when (ev) {
                        is HerdrProtocol.StreamEvent.Data -> {
                            emu.feed(ev.bytes)
                            rt.lastActivityMs = System.currentTimeMillis()
                            bumpTerminalRevision()
                        }
                        is HerdrProtocol.StreamEvent.Resize -> {
                            emu.resize(ev.cols, ev.rows)
                            bumpTerminalRevision()
                        }
                        is HerdrProtocol.StreamEvent.Closed, is HerdrProtocol.StreamEvent.Lost -> {
                            rt.attachedChannels.remove(address)
                            break
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    // ---- Sync UI State from All Active Sessions ----------------------------

    private fun syncUiFromSessions() {
        val activeKey = _ui.value.activeSessionKey
        val activeRt = activeKey?.let { sessions[it] }

        val summaries = sessionOrder.mapNotNull { key ->
            val rt = sessions[key] ?: return@mapNotNull null
            val focusedAddr = rt.workspace.focusedTerminalAddress()
            val preview = focusedAddr?.let { addr ->
                rt.emulators[addr]?.screenLines()?.map { it.trimEnd() }?.filter { it.isNotBlank() }?.takeLast(5)
            }.orEmpty()
            val title = focusedAddr?.let { rt.workspace.terminals[it]?.title?.ifBlank { null } }
                ?: rt.workspace.activeSpace()?.name
                ?: rt.host.displayName
            val agents = rt.workspace.sortedAgents()
            ActiveSessionSummary(
                sessionKey = rt.sessionKey,
                hostId = rt.host.id,
                hostName = rt.host.displayName,
                hostIcon = rt.host.icon,
                targetLabel = rt.host.targetLabel,
                resolvedTransport = rt.resolvedTransport,
                connectionState = rt.connectionState,
                terminalTitle = title,
                multiplexerKind = rt.multiplexerKind,
                multiplexerLabel = rt.multiplexerLabel,
                previewLines = preview,
                activeAgentsCount = agents.count { it.effectiveStatus() != AgentStatus.NONE },
                blockedAgentsCount = agents.count { it.effectiveStatus() == AgentStatus.BLOCKED },
                rttMs = rt.rttMs,
                startedAtMs = rt.startedAtMs,
                lastActivityMs = rt.lastActivityMs,
            )
        }

        // Aggregate real agent inbox entries across all live sessions
        val allInbox = sessionOrder.flatMap { key ->
            val rt = sessions[key] ?: return@flatMap emptyList()
            rt.workspace.sortedAgents().map { rec ->
                val spaceName = rt.workspace.spaces.firstOrNull { sp ->
                    sp.tabs.any { tb -> tb.root.allPanes().any { it.terminal == rec.address } }
                }?.name ?: rt.host.displayName
                InboxEntry(
                    id = "${rt.sessionKey}::${rec.address}",
                    sessionKey = rt.sessionKey,
                    hostId = rt.host.id,
                    hostName = rt.host.displayName,
                    spaceName = spaceName,
                    terminal = rec,
                    chatSession = rt.chatSessions[rec.address],
                )
            }
        }

        val allServers = sessionOrder.flatMap { key ->
            sessions[key]?.gateway?.discoveredServers.orEmpty()
        }

        val connStatus = if (activeRt == null) {
            ConnectionStatus.Disconnected
        } else {
            when (val st = activeRt.connectionState) {
                is SessionConnectionState.Idle -> ConnectionStatus.Disconnected
                is SessionConnectionState.Connecting -> ConnectionStatus.Connecting(activeRt.host.displayName, st.stage)
                is SessionConnectionState.Authenticating -> ConnectionStatus.Connecting(activeRt.host.displayName, st.reason)
                is SessionConnectionState.Connected -> ConnectionStatus.Connected(activeRt.host, st.detail)
                is SessionConnectionState.Reconnecting -> ConnectionStatus.Reconnecting(activeRt.host, st.countdownSec, st.lastError)
                is SessionConnectionState.Disconnected -> ConnectionStatus.Error(activeRt.host.displayName, st.message)
            }
        }

        _ui.update { cur ->
            cur.copy(
                activeSessions = summaries,
                connectionStatus = connStatus,
                activeSessionState = activeRt?.connectionState ?: SessionConnectionState.Idle,
                moshTelemetry = activeRt?.moshTelemetry,
                workspace = activeRt?.workspace ?: HerdrWorkspace(),
                chatSessions = activeRt?.chatSessions ?: emptyMap(),
                inboxEntries = allInbox,
                gateway = (activeRt?.gateway ?: HostGatewayState()).copy(discoveredServers = allServers),
                terminalRevision = cur.terminalRevision + 1,
            )
        }
    }

    // ---- Terminal Input & Resize -------------------------------------------

    fun sendTerminalBytes(bytes: ByteArray, address: String? = _ui.value.workspace.focusedTerminalAddress()) {
        if (bytes.isEmpty() || address == null) return
        val rt = activeRuntime() ?: return
        rt.moshClient?.let { mosh ->
            mosh.sendKeystrokes(bytes)
            return
        }
        val client = rt.herdrClient
        if (client != null) {
            val ch = rt.attachedChannels[address]
            viewModelScope.launch(Dispatchers.IO) {
                if (ch != null && !_ui.value.observeOnly) {
                    runCatching { client.sendInput(ch, bytes) }
                } else {
                    runCatching { client.terminalSend(address, bytes.decodeToString()) }
                }
            }
            return
        }
        val shell = rt.directShellHandle
        if (shell != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    shell.output.write(bytes)
                    shell.output.flush()
                }
            }
        }
    }

    fun sendTerminalText(text: String, address: String? = _ui.value.workspace.focusedTerminalAddress()) {
        val trimmed = text.trim()
        if (trimmed.isNotEmpty() && (text.endsWith("\r") || text.endsWith("\n")) && !trimmed.startsWith("\u001B")) {
            _ui.update { cur ->
                val next = (listOf(trimmed) + cur.commandHistory.filterNot { it == trimmed }).take(40)
                cur.copy(commandHistory = next)
            }
        }
        sendTerminalBytes(text.toByteArray(Charsets.UTF_8), address)
    }

    fun onTerminalGridResized(address: String, cols: Int, rows: Int) {
        val rt = activeRuntime() ?: return
        val emu = emulatorForSession(rt.sessionKey, address)
        emu.resize(cols, rows)
        rt.moshClient?.sendResize(cols, rows)
        val client = rt.herdrClient
        val ch = rt.attachedChannels[address]
        if (client != null && ch != null && !_ui.value.observeOnly) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { client.sendResize(ch, cols, rows) }
            }
        } else {
            rt.directShellHandle?.resize?.invoke(cols, rows)
        }
    }

    fun toggleObserveOnly() {
        val next = !_ui.value.observeOnly
        _ui.update { it.copy(observeOnly = next, toastMessage = if (next) "Observe-only mode" else "Interactive control active") }
        val rt = activeRuntime() ?: return
        val addr = rt.workspace.focusedTerminalAddress() ?: return
        val client = rt.herdrClient ?: return
        rt.attachedChannels.remove(addr)?.let { ch ->
            viewModelScope.launch(Dispatchers.IO) { runCatching { client.closeStream(ch) } }
        }
        ensureAttached(rt, addr)
    }

    fun toggleTouchMouse() = _ui.update {
        val next = !it.touchMouseEnabled
        it.copy(touchMouseEnabled = next, toastMessage = if (next) "Touch Mouse active" else "Touch Mouse off")
    }
    fun toggleRightClickArmed() = _ui.update { it.copy(rightClickArmed = !it.rightClickArmed) }
    fun consumeRightClickArmed() { if (_ui.value.rightClickArmed) _ui.update { it.copy(rightClickArmed = false) } }

    // ---- Navigation & Workspace Controls -----------------------------------

    private fun pushDestination(cur: HcUiState, target: AppDestination): List<AppDestination> {
        if (target == cur.destination) return cur.navigationBackStack
        if (target == AppDestination.HOME) return emptyList()
        val stack = if (cur.navigationBackStack.lastOrNull() == cur.destination) {
            cur.navigationBackStack
        } else {
            cur.navigationBackStack + cur.destination
        }
        return if (stack.size > 24) stack.takeLast(24) else stack
    }

    fun minimizeToHome() {
        _ui.update {
            it.copy(
                destination = AppDestination.HOME,
                navigationBackStack = emptyList(),
                showZenRing = false,
                showSessionDetailsSheet = false,
            )
        }
        syncUiFromSessions()
    }

    fun setHomePage(index: Int) = _ui.update { it.copy(homePageIndex = index.coerceIn(0, 1)) }
    fun setInboxTab(index: Int) = _ui.update { it.copy(inboxTabIndex = index.coerceIn(0, 1)) }

    fun openConnectForm(editingHost: HostProfile? = null, returnTo: AppDestination = _ui.value.destination) {
        refreshTailscaleLocalStatus()
        _ui.update { cur ->
            val nextStack = if (returnTo == AppDestination.CONNECT) {
                cur.navigationBackStack
            } else {
                pushDestination(cur.copy(destination = returnTo), AppDestination.CONNECT)
            }
            cur.copy(
                editingHost = editingHost,
                navigationBackStack = nextStack,
                destination = AppDestination.CONNECT,
                showConnectChooserSheet = false,
                showTailnetPeersSheet = false,
            )
        }
    }

    fun openHostPair(returnTo: AppDestination = _ui.value.destination) {
        _ui.update { cur ->
            val nextStack = if (returnTo == AppDestination.HOST_PAIR) {
                cur.navigationBackStack
            } else {
                pushDestination(cur.copy(destination = returnTo), AppDestination.HOST_PAIR)
            }
            cur.copy(
                navigationBackStack = nextStack,
                destination = AppDestination.HOST_PAIR,
                showConnectChooserSheet = false,
            )
        }
    }

    fun openInboxDetail(entryId: String) {
        _ui.update { cur ->
            cur.copy(
                selectedInboxEntryId = entryId,
                navigationBackStack = pushDestination(cur, AppDestination.INBOX_DETAIL),
                destination = AppDestination.INBOX_DETAIL,
            )
        }
    }

    fun openInboxEntryInTerminal(entry: InboxEntry, chatMode: Boolean = false) {
        val rt = sessions[entry.sessionKey] ?: return
        rt.workspace = rt.workspace.focusTerminal(entry.address)
        _ui.update { cur ->
            val mode = if (chatMode) ViewportMode.CHAT else ViewportMode.TERMINAL
            cur.copy(
                activeSessionKey = entry.sessionKey,
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                viewportMode = mode,
                paneViewportModes = cur.paneViewportModes + (entry.address to mode),
            )
        }
        syncUiFromSessions()
        ensureAttached(rt, entry.address)
        markTerminalSeen(entry.address)
        if (chatMode) syncRemoteChatJsonl(entry.address)
    }

    fun archiveInboxAgent(address: String) = _ui.update {
        it.copy(archivedInboxAddresses = it.archivedInboxAddresses + address, toastMessage = "Archived $address")
    }

    fun restoreArchivedInbox() = _ui.update {
        it.copy(archivedInboxAddresses = emptySet(), toastMessage = "Restored archived items")
    }

    fun replyToAgent(address: String, reply: String, sessionKey: String? = null) {
        val clean = reply.trim()
        if (clean.isEmpty()) return
        val rt = (sessionKey?.let { sessions[it] }) ?: activeRuntime() ?: return
        sendChatMessageOn(rt, address, clean)
        toast("Sent reply to $address")
    }

    fun selectSpace(spaceId: String) {
        val rt = activeRuntime() ?: return
        rt.workspace = rt.workspace.selectSpace(spaceId)
        val addr = rt.workspace.focusedTerminalAddress()
        val rememberedMode = addr?.let { _ui.value.paneViewportModes[it] } ?: ViewportMode.TERMINAL
        _ui.update { cur ->
            cur.copy(
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                viewportMode = rememberedMode,
            )
        }
        syncUiFromSessions()
        addr?.let { ensureAttached(rt, it); markTerminalSeen(it) }
    }

    fun selectTab(tabId: String) {
        val rt = activeRuntime() ?: return
        rt.workspace = rt.workspace.selectTab(tabId)
        val addr = rt.workspace.focusedTerminalAddress()
        val rememberedMode = addr?.let { _ui.value.paneViewportModes[it] } ?: ViewportMode.TERMINAL
        _ui.update { cur ->
            cur.copy(
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                viewportMode = rememberedMode,
            )
        }
        syncUiFromSessions()
        addr?.let { ensureAttached(rt, it); markTerminalSeen(it) }
    }

    fun focusTerminal(address: String) {
        val rt = activeRuntime() ?: sessions.values.firstOrNull { it.workspace.terminals.containsKey(address) } ?: return
        rt.workspace = rt.workspace.focusTerminal(address)
        val rememberedMode = _ui.value.paneViewportModes[address] ?: ViewportMode.TERMINAL
        _ui.update { cur ->
            cur.copy(
                activeSessionKey = rt.sessionKey,
                navigationBackStack = pushDestination(cur, AppDestination.WORKSPACE),
                destination = AppDestination.WORKSPACE,
                viewportMode = rememberedMode,
            )
        }
        syncUiFromSessions()
        ensureAttached(rt, address)
        markTerminalSeen(address)
    }

    fun cyclePane(delta: Int) {
        val tab = _ui.value.workspace.activeTab() ?: return
        val panes = tab.root.allPanes()
        if (panes.size <= 1) return
        val idx = panes.indexOfFirst { it.id == tab.focusedPaneId }.coerceAtLeast(0)
        focusTerminal(panes[(idx + delta + panes.size) % panes.size].terminal)
    }

    fun cycleSpace(delta: Int) {
        val spaces = _ui.value.workspace.spaces
        if (spaces.size <= 1) return
        val idx = spaces.indexOfFirst { it.id == _ui.value.workspace.activeSpaceId }.coerceAtLeast(0)
        selectSpace(spaces[(idx + delta + spaces.size) % spaces.size].id)
    }

    fun closePeek() {
        val rt = activeRuntime() ?: return
        rt.workspace = rt.workspace.copy(peekTerminalAddress = null)
        syncUiFromSessions()
    }

    fun togglePaneZoom(paneId: String? = null) {
        val rt = activeRuntime() ?: return
        rt.workspace = rt.workspace.toggleZoom(paneId)
        syncUiFromSessions()
    }

    fun splitFocusedPane(axis: HerdrDocument.Axis) {
        val rt = activeRuntime() ?: return
        val client = rt.herdrClient ?: run {
            toast("Split panes require a Herdr Core session")
            return
        }
        viewModelScope.launch {
            val activeSpace = rt.workspace.activeSpace() ?: return@launch
            val paneId = "p-${localIdCounter.incrementAndGet()}"
            val splitId = "s-${localIdCounter.incrementAndGet()}"
            val addr = runCatching {
                client.terminalRun(cwd = activeSpace.folder, onMachine = activeSpace.machine).address
            }.getOrElse { err ->
                toast("Split failed: ${err.message}")
                return@launch
            }
            rt.workspace = rt.workspace.splitFocusedPane(axis, addr, paneId, splitId)
            syncUiFromSessions()
            ensureAttached(rt, addr)
            syncDocIfConnected(rt, activeSpace.machine)
        }
    }

    fun newTabInActiveSpace(name: String = "", command: String? = null) {
        val rt = activeRuntime() ?: return
        val client = rt.herdrClient ?: run {
            toast("Tabs require a Herdr Core session")
            return
        }
        viewModelScope.launch {
            val space = rt.workspace.activeSpace() ?: return@launch
            val tabId = "tb-${localIdCounter.incrementAndGet()}"
            val paneId = "p-${localIdCounter.incrementAndGet()}"
            val addr = runCatching {
                client.terminalRun(line = command, cwd = space.folder, onMachine = space.machine).address
            }.getOrElse { err ->
                toast("New tab failed: ${err.message}")
                return@launch
            }
            val newTab = TabState(tabId, name, HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane(paneId, addr)), paneId)
            val updatedSpaces = rt.workspace.spaces.map { s -> if (s.id == space.id) s.copy(tabs = s.tabs + newTab, activeTabId = tabId) else s }
            rt.workspace = rt.workspace.copy(spaces = updatedSpaces, activeSpaceId = space.id)
            syncUiFromSessions()
            ensureAttached(rt, addr)
            syncDocIfConnected(rt, space.machine)
        }
    }

    fun newSpace(name: String, folder: String, machine: String? = null) {
        val rt = activeRuntime() ?: return
        val client = rt.herdrClient ?: run {
            toast("New spaces require a Herdr Core session")
            return
        }
        viewModelScope.launch {
            val spaceId = HerdrDocument.qualify("sp-${localIdCounter.incrementAndGet()}", machine)
            val tabId = HerdrDocument.qualify("tb-${localIdCounter.incrementAndGet()}", machine)
            val paneId = HerdrDocument.qualify("p-${localIdCounter.incrementAndGet()}", machine)
            val addr = runCatching {
                client.terminalRun(cwd = folder, onMachine = machine).address
            }.getOrElse { err ->
                toast("Create space failed: ${err.message}")
                return@launch
            }
            val tab = TabState(tabId, "", HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane(paneId, addr)), paneId)
            val space = SpaceState(spaceId, name, folder, machine = machine, tabs = listOf(tab), activeTabId = tabId)
            rt.workspace = rt.workspace.copy(spaces = rt.workspace.spaces + space, activeSpaceId = spaceId)
            syncUiFromSessions()
            ensureAttached(rt, addr)
            syncDocIfConnected(rt, machine)
        }
    }

    fun closePane(paneId: String) {
        val rt = activeRuntime() ?: return
        val spaceMachine = rt.workspace.activeSpace()?.machine
        rt.workspace = rt.workspace.closePane(paneId)
        syncUiFromSessions()
        syncDocIfConnected(rt, spaceMachine)
    }

    fun killTerminal(address: String) {
        val rt = activeRuntime() ?: sessions.values.firstOrNull { it.workspace.terminals.containsKey(address) } ?: return
        viewModelScope.launch(Dispatchers.IO) { runCatching { rt.herdrClient?.terminalKill(address) } }
        rt.workspace = rt.workspace.copy(terminals = rt.workspace.terminals - address)
        syncUiFromSessions()
        pushHomeWidgetUpdate()
        toast("Closed $address")
    }

    fun setTaskGoal(address: String, goal: String) {
        val rt = activeRuntime() ?: return
        val trimmed = goal.trim()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { rt.herdrClient?.terminalLabel(address, mapOf("herdr.note.goal" to trimmed.ifEmpty { null }, "hctui.goal" to trimmed.ifEmpty { null })) }
        }
        val t = rt.workspace.terminals[address] ?: return
        val nextLabels = if (trimmed.isEmpty()) t.labels - "herdr.note.goal" - "hctui.goal"
        else t.labels + ("herdr.note.goal" to trimmed) + ("hctui.goal" to trimmed)
        rt.workspace = rt.workspace.copy(terminals = rt.workspace.terminals + (address to t.copy(labels = nextLabels)))
        syncUiFromSessions()
    }

    fun togglePinTerminal(address: String) {
        val rt = activeRuntime() ?: return
        val t = rt.workspace.terminals[address] ?: return
        val nextPinned = !t.pinned
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { rt.herdrClient?.terminalLabel(address, mapOf("herdr.pinned" to if (nextPinned) "true" else null)) }
        }
        val nextLabels = if (nextPinned) t.labels + ("herdr.pinned" to "true") else t.labels - "herdr.pinned"
        rt.workspace = rt.workspace.copy(terminals = rt.workspace.terminals + (address to t.copy(labels = nextLabels)))
        syncUiFromSessions()
    }

    fun markTerminalSeen(address: String) {
        val rt = activeRuntime() ?: return
        val t = rt.workspace.terminals[address] ?: return
        if (t.turn <= 0L || t.seenTurn == t.turn) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { rt.herdrClient?.terminalLabel(address, mapOf("herdr.seen" to t.turn.toString())) }
        }
        rt.workspace = rt.workspace.copy(terminals = rt.workspace.terminals + (address to t.copy(labels = t.labels + ("herdr.seen" to t.turn.toString()))))
        syncUiFromSessions()
        pushHomeWidgetUpdate()
    }

    fun cycleTab(delta: Int) {
        val space = _ui.value.workspace.activeSpace() ?: return
        val open = space.tabs.filter { it.settledAtMs == null }
        if (open.size <= 1) return
        val idx = open.indexOfFirst { it.id == space.activeTabId }.coerceAtLeast(0)
        selectTab(open[(idx + delta + open.size) % open.size].id)
    }

    private fun syncDocIfConnected(rt: LiveSessionRuntime, machine: String?) {
        val client = rt.herdrClient ?: return
        val key = machine ?: "local"
        val doc = rt.workspace.toDocumentForMachine(machine)
        val version = rt.workspace.docVersions[key] ?: 0L
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val nextVer = client.docSet(doc, version, onMachine = machine)
                rt.workspace = rt.workspace.copy(docVersions = rt.workspace.docVersions + (key to nextVer))
                syncUiFromSessions()
            }
        }
    }

    // ---- Chat View, Remote JSONL Session Reader & Approvals ----------------

    fun setViewportMode(mode: ViewportMode) {
        val addr = _ui.value.workspace.focusedTerminalAddress()
        _ui.update { cur ->
            val nextMap = if (addr != null) cur.paneViewportModes + (addr to mode) else cur.paneViewportModes
            cur.copy(viewportMode = mode, paneViewportModes = nextMap)
        }
        if (mode == ViewportMode.CHAT && addr != null) {
            syncRemoteChatJsonl(addr)
        }
    }

    fun syncRemoteChatJsonl(address: String) {
        val rt = activeRuntime() ?: return
        if (rt.herdrClient == null && rt.sshConnection == null) return
        val cwd = rt.workspace.terminals[address]?.cwd?.ifBlank { rt.workspace.activeSpace()?.folder } ?: "."
        val machine = rt.workspace.terminals[address]?.machine
        val agentApp = rt.workspace.terminals[address]?.agentApp ?: "claude-code"
        viewModelScope.launch {
            val cmd = JsonlSessionReader.buildLocateLatestJsonlCommand(cwd)
            val rawJsonl = runCatching {
                rt.herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)?.stdout
                    ?: rt.sshConnection?.execCommand(cmd)?.stdout
                    ?: ""
            }.getOrDefault("")
            val parsed = JsonlSessionReader.parseJsonlTranscript(
                address = address,
                jsonl = rawJsonl,
                agentApp = agentApp,
                existing = rt.chatSessions[address],
            )
            if (parsed != null) {
                rt.chatSessions = rt.chatSessions + (address to parsed)
                syncUiFromSessions()
                toast("Synced ${parsed.messages.size} transcript messages")
            }
        }
    }

    fun currentChatSession(address: String): AgentChatSession {
        val rt = activeRuntime()
        rt?.chatSessions?.get(address)?.let { return it }
        val rec = rt?.workspace?.terminals?.get(address)
        val emu = emulatorFor(address)
        return ChatSessionParser.parseFromTerminalSnapshot(
            address = address,
            lines = emu.screenLines(),
            agentApp = rec?.agentApp ?: "claude-code",
        )
    }

    fun sendChatMessage(address: String, text: String, attachments: List<String> = emptyList()) {
        val rt = activeRuntime() ?: return
        sendChatMessageOn(rt, address, text, attachments)
    }

    private fun sendChatMessageOn(rt: LiveSessionRuntime, address: String, text: String, attachments: List<String> = emptyList()) {
        val fullPayload = buildString {
            append(text.trim())
            if (attachments.isNotEmpty()) {
                append("\n")
                attachments.forEach { append("@").append(it).append(" ") }
            }
        }.trim()
        if (fullPayload.isEmpty()) return
        val bytes = (fullPayload + "\r").toByteArray(Charsets.UTF_8)
        rt.moshClient?.sendKeystrokes(bytes) ?: run {
            val client = rt.herdrClient
            val shell = rt.directShellHandle
            viewModelScope.launch(Dispatchers.IO) {
                if (client != null) {
                    val ch = rt.attachedChannels[address]
                    if (ch != null && !_ui.value.observeOnly) runCatching { client.sendInput(ch, bytes) }
                    else runCatching { client.terminalSend(address, fullPayload + "\r") }
                } else if (shell != null) {
                    runCatching { shell.output.write(bytes); shell.output.flush() }
                }
            }
        }
        val existing = rt.chatSessions[address] ?: currentChatSession(address)
        val userMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.USER, text.trim(), attachments = attachments)
        rt.chatSessions = rt.chatSessions + (address to existing.copy(messages = existing.messages + userMsg))
        syncUiFromSessions()
    }

    fun approveOrDenyAgent(address: String, approve: Boolean, sessionKey: String? = null) {
        val rt = (sessionKey?.let { sessions[it] })
            ?: activeRuntime()
            ?: sessions.values.firstOrNull { it.workspace.terminals.containsKey(address) }
            ?: return
        val session = rt.chatSessions[address]
        val payload = if (approve) session?.pendingApproval?.approvePayload ?: "y\r" else session?.pendingApproval?.denyPayload ?: "n\r"
        val bytes = payload.toByteArray(Charsets.UTF_8)
        rt.moshClient?.sendKeystrokes(bytes) ?: viewModelScope.launch(Dispatchers.IO) {
            val client = rt.herdrClient
            val shell = rt.directShellHandle
            if (client != null) {
                val ch = rt.attachedChannels[address]
                if (ch != null && !_ui.value.observeOnly) runCatching { client.sendInput(ch, bytes) }
                else runCatching { client.terminalSend(address, payload) }
            } else if (shell != null) {
                runCatching { shell.output.write(bytes); shell.output.flush() }
            }
        }
        val nextSession = (rt.chatSessions[address] ?: currentChatSession(address)).copy(
            pendingApproval = null,
            messages = rt.chatSessions[address]?.messages.orEmpty() + ChatMessage(
                id = UUID.randomUUID().toString(),
                role = ChatRole.SYSTEM,
                text = if (approve) "Approved by user" else "Denied by user",
            ),
        )
        rt.chatSessions = rt.chatSessions + (address to nextSession)
        syncUiFromSessions()
        toast(if (approve) "Approved $address" else "Denied $address")
        pushHomeWidgetUpdate()
    }

    fun setPermissionMode(address: String, mode: PermissionMode) {
        val rt = activeRuntime() ?: return
        sendTerminalBytes(KeyEncoder.encodeSpecialKey(SpecialKey.SHIFT_TAB), address)
        val existing = rt.chatSessions[address] ?: currentChatSession(address)
        rt.chatSessions = rt.chatSessions + (address to existing.copy(permissionMode = mode))
        syncUiFromSessions()
    }

    fun setChatModel(address: String, model: String) {
        val rt = activeRuntime() ?: return
        val existing = rt.chatSessions[address] ?: currentChatSession(address)
        rt.chatSessions = rt.chatSessions + (address to existing.copy(modelName = model))
        syncUiFromSessions()
        toast("Model set to $model")
    }

    private fun notifyUrgentAgents(oldTerms: Map<String, TerminalRecord>, newTerms: Map<String, TerminalRecord>) {
        val ctx = getApplication<Application>()
        for ((addr, rec) in newTerms) {
            val prevStatus = oldTerms[addr]?.effectiveStatus()
            val curStatus = rec.effectiveStatus()
            if (curStatus != prevStatus && (curStatus == AgentStatus.BLOCKED || curStatus == AgentStatus.DONE)) {
                AgentNotificationReceiver.notifyAgent(
                    context = ctx,
                    address = addr,
                    title = if (curStatus == AgentStatus.BLOCKED) "Agent needs approval · $addr" else "Agent finished · $addr",
                    body = rec.taskGoal ?: rec.taskSummary ?: rec.title.ifBlank { addr },
                    isBlocked = curStatus == AgentStatus.BLOCKED,
                )
            }
        }
    }

    private fun pushHomeWidgetUpdate() {
        val entries = _ui.value.inboxEntries
        val blocked = entries.count { it.status == AgentStatus.BLOCKED }
        val working = entries.count { it.status == AgentStatus.WORKING }
        val done = entries.count { it.status == AgentStatus.DONE }
        val hostLabel = activeRuntime()?.host?.displayName
            ?: _ui.value.activeSessions.firstOrNull()?.hostName
            ?: "Herdr"
        AgentStatusWidgetProvider.pushUpdate(getApplication(), hostLabel, blocked, working, done)
    }

    // ---- NFC YubiKey PIV & SSH Agent Sign Approval -------------------------

    fun setPivAwaitingTap(awaiting: Boolean) = _ui.update { it.copy(pivAwaitingTap = awaiting) }

    fun onNfcTagDiscovered(tag: Tag) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = PivSmartCardManager.readCardSlot(tag, PivSmartCardManager.PivSlot.AUTH_9A)
            res.onSuccess { info ->
                _ui.update {
                    it.copy(
                        pivAwaitingTap = false,
                        lastPivCard = info,
                        toastMessage = "NFC PIV read: ${info.algorithm} (${info.fingerprintSha256.take(18)}…)",
                    )
                }
            }.onFailure { err ->
                _ui.update { it.copy(pivAwaitingTap = false, toastMessage = "NFC PIV error: ${err.message}") }
            }
        }
    }

    fun resolvePendingAgentSign(approved: Boolean) {
        val req = _ui.value.pendingAgentSign ?: return
        _ui.update { it.copy(pendingAgentSign = null) }
        req.onDecision(approved)
    }

    // ---- Native whisper.cpp Voice Engine -----------------------------------

    fun refreshWhisperState() {
        val models = whisperEngine.listLocalModels().map { it.name }
        val loaded = whisperEngine.loadedModelPath?.substringAfterLast('/')
        _ui.update {
            it.copy(
                whisper = it.whisper.copy(
                    nativeAvailable = whisperEngine.isNativeAvailable,
                    systemInfo = whisperEngine.nativeSystemInfo(),
                    localModels = models,
                    loadedModelName = loaded,
                    isRecording = whisperEngine.isRecording,
                )
            )
        }
    }

    fun downloadWhisperPreset(preset: WhisperVoiceEngine.ModelPreset) {
        viewModelScope.launch {
            _ui.update { it.copy(whisper = it.whisper.copy(downloadProgress = 0)) }
            val res = whisperEngine.downloadPreset(preset) { pct ->
                _ui.update { it.copy(whisper = it.whisper.copy(downloadProgress = pct)) }
            }
            res.onSuccess { file ->
                whisperEngine.loadModel(file)
                updateSettings { it.copy(whisperModelPath = file.absolutePath) }
                _ui.update { it.copy(whisper = it.whisper.copy(downloadProgress = null), toastMessage = "Loaded ${preset.label}") }
                refreshWhisperState()
            }.onFailure { err ->
                _ui.update { it.copy(whisper = it.whisper.copy(downloadProgress = null), toastMessage = "Download failed: ${err.message}") }
            }
        }
    }

    fun importWhisperModelFile(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            val file = whisperEngine.importModelBytes(fileName, bytes)
            val loaded = whisperEngine.loadModel(file)
            if (loaded) {
                updateSettings { it.copy(whisperModelPath = file.absolutePath) }
                toast("Loaded whisper.cpp model: ${file.name}")
            } else {
                toast("Saved ${file.name} (failed to init model)")
            }
            refreshWhisperState()
        }
    }

    fun startWhisperRecording(): Boolean {
        val ok = whisperEngine.startRecording()
        refreshWhisperState()
        return ok
    }

    fun stopWhisperAndTranscribe(onTranscript: (String) -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(whisper = it.whisper.copy(isRecording = false, isTranscribing = true)) }
            val text = whisperEngine.stopAndTranscribe(settings.value.whisperLanguage)
            _ui.update { it.copy(whisper = it.whisper.copy(isTranscribing = false)) }
            refreshWhisperState()
            onTranscript(text)
        }
    }

    // ---- Custom Fonts, Custom Themes, Gesture Runes, App Icons -------------

    fun importCustomFont(fileName: String, bytes: ByteArray) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = File(getApplication<Application>().filesDir, "fonts").apply { mkdirs() }
            val target = File(dir, fileName.substringAfterLast('/').ifBlank { "custom.ttf" })
            target.writeBytes(bytes)
            updateSettings { it.copy(customFontPath = target.absolutePath) }
            toast("Imported font ${target.name}")
        }
    }

    fun importThemeFromJson(rawJson: String): Boolean {
        val parsed = TerminalThemes.parseThemeJson(rawJson) ?: return false
        updateSettings { s ->
            val updated = s.customThemes.filterNot { it.id == parsed.id } + parsed
            s.copy(customThemes = updated, themeId = parsed.id)
        }
        toast("Imported theme ${parsed.name}")
        return true
    }

    fun applyAppIcon(iconId: String) {
        AppIconManager.applyIcon(getApplication(), iconId)
        updateSettings { it.copy(appIconId = iconId) }
        toast("App icon switched to $iconId")
    }

    fun saveGestureRune(rune: GestureRune) {
        updateSettings { it.copy(gestureRunes = it.gestureRunes + rune) }
        toast("Saved gesture rune ${rune.name}")
    }

    fun executeGestureRune(rune: GestureRune, onPasteRequested: () -> Unit) {
        when {
            rune.actionKey == "zoom" -> togglePaneZoom()
            rune.actionKey == "split_h" -> splitFocusedPane(HerdrDocument.Axis.ROW)
            rune.actionKey == "ctrl_c" -> sendTerminalText("\u0003")
            rune.actionKey == "clear" -> sendTerminalText("\u000C")
            rune.actionKey == "mic" -> setShowDictationSheet(true)
            rune.actionKey == "paste" -> onPasteRequested()
            rune.actionKey.startsWith("seq:") -> sendTerminalText(rune.actionKey.removePrefix("seq:"))
        }
        toast("Rune ${rune.name}: ${rune.actionLabel}")
    }

    // ---- Real Host Gateway: Diff, Files/SFTP, Web Preview, Servers, Metrics -

    fun refreshDiff() {
        val rt = activeRuntime() ?: return
        refreshDiffFor(rt)
    }

    private fun refreshDiffFor(rt: LiveSessionRuntime) {
        val cwd = rt.workspace.activeSpace()?.folder ?: "."
        val machine = rt.workspace.activeSpace()?.machine
        if (rt.herdrClient == null && rt.sshConnection == null) {
            rt.gateway = rt.gateway.copy(diffFiles = emptyList(), diffLoading = false, diffError = null)
            syncUiFromSessions()
            return
        }
        viewModelScope.launch {
            rt.gateway = rt.gateway.copy(diffLoading = true, diffError = null)
            syncUiFromSessions()
            val result = runCatching {
                val raw = rt.herdrClient?.machineExec("git diff", cwd = cwd, onMachine = machine)?.stdout
                    ?: rt.sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} 2>/dev/null && git diff")?.stdout
                    ?: ""
                DiffParser.parseUnifiedDiff(raw)
            }
            rt.gateway = result.fold(
                onSuccess = { files -> rt.gateway.copy(diffFiles = files, diffLoading = false, diffError = null) },
                onFailure = { err -> rt.gateway.copy(diffLoading = false, diffError = err.message) },
            )
            syncUiFromSessions()
        }
    }

    fun stageDiffFile(path: String) {
        val rt = activeRuntime() ?: return
        val cwd = rt.workspace.activeSpace()?.folder ?: "."
        val machine = rt.workspace.activeSpace()?.machine
        viewModelScope.launch {
            val safePath = SshConnection.shellEscape(path)
            val cmd = "git add -- $safePath"
            val ok = runCatching {
                rt.herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)
                    ?: rt.sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} && $cmd")
            }.isSuccess
            if (ok) {
                rt.gateway = rt.gateway.copy(stagedDiffPaths = rt.gateway.stagedDiffPaths + path)
                toast("Staged $path")
                refreshDiffFor(rt)
            } else {
                toast("Failed to stage $path")
            }
        }
    }

    fun discardDiffFile(path: String) {
        val rt = activeRuntime() ?: return
        val cwd = rt.workspace.activeSpace()?.folder ?: "."
        val machine = rt.workspace.activeSpace()?.machine
        viewModelScope.launch {
            val safePath = SshConnection.shellEscape(path)
            val cmd = "git checkout -- $safePath"
            val ok = runCatching {
                rt.herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)
                    ?: rt.sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} && $cmd")
            }.isSuccess
            if (ok) {
                rt.gateway = rt.gateway.copy(discardedDiffPaths = rt.gateway.discardedDiffPaths + path)
                toast("Discarded changes in $path")
                refreshDiffFor(rt)
            } else {
                toast("Failed to discard $path")
            }
        }
    }

    fun refreshFiles(path: String = _ui.value.gateway.currentPath) {
        val rt = activeRuntime() ?: return
        refreshFilesFor(rt, path)
    }

    private fun refreshFilesFor(rt: LiveSessionRuntime, path: String) {
        val conn = rt.sshConnection ?: return
        viewModelScope.launch {
            rt.gateway = rt.gateway.copy(filesLoading = true, previewFilePath = null)
            syncUiFromSessions()
            val res = runCatching { conn.sftpList(path) }
            res.fold(
                onSuccess = { list ->
                    val resolvedPath = list.firstOrNull()?.fullPath?.substringBeforeLast('/')?.ifBlank { "/" } ?: path
                    rt.gateway = rt.gateway.copy(currentPath = resolvedPath, files = list, filesLoading = false)
                },
                onFailure = { err ->
                    rt.gateway = rt.gateway.copy(filesLoading = false)
                    toast("SFTP error: ${err.message}")
                },
            )
            syncUiFromSessions()
        }
    }

    fun previewRemoteFile(entry: RemoteFileEntry) {
        val rt = activeRuntime() ?: return
        if (entry.isDirectory) { refreshFilesFor(rt, entry.fullPath); return }
        val conn = rt.sshConnection ?: return
        viewModelScope.launch {
            val content = runCatching { conn.sftpReadText(entry.fullPath) }.getOrElse { "Failed to read file: ${it.message}" }
            rt.gateway = rt.gateway.copy(previewFilePath = entry.fullPath, previewFileContent = content)
            syncUiFromSessions()
        }
    }

    fun closeFilePreview() {
        val rt = activeRuntime() ?: return
        rt.gateway = rt.gateway.copy(previewFilePath = null, previewFileContent = null)
        syncUiFromSessions()
    }

    fun uploadFileBytes(fileName: String, bytes: ByteArray, insertIntoTerminal: Boolean = true) {
        val rt = activeRuntime() ?: run {
            toast("Connect a host first to upload files")
            return
        }
        viewModelScope.launch {
            val address = rt.workspace.focusedTerminalAddress()
            val uploadedPath = when {
                rt.herdrClient != null && address != null -> runCatching { rt.herdrClient!!.terminalPut(address, fileName, bytes) }.getOrNull()
                rt.sshConnection != null -> runCatching {
                    val base = rt.gateway.currentPath.trimEnd('/').ifBlank { "~" }
                    rt.sshConnection!!.sftpUploadBytes("$base/$fileName", bytes)
                }.getOrNull()
                else -> null
            }
            if (uploadedPath != null) {
                if (insertIntoTerminal) sendTerminalText("$uploadedPath ", address)
                toast("Uploaded to $uploadedPath")
                refreshFilesFor(rt, rt.gateway.currentPath)
            } else {
                toast("Upload failed")
            }
        }
    }

    fun refreshAllDiscoveredServers() {
        sessions.values.forEach { rt -> refreshServersFor(rt) }
    }

    private fun refreshServersFor(rt: LiveSessionRuntime) {
        val conn = rt.sshConnection ?: return
        viewModelScope.launch {
            rt.gateway = rt.gateway.copy(serversLoading = true)
            syncUiFromSessions()
            val list = runCatching { conn.discoverListeningPorts() }.getOrDefault(emptyList())
            rt.gateway = rt.gateway.copy(discoveredServers = list, serversLoading = false)
            syncUiFromSessions()
        }
    }

    fun openDevServerInPreview(server: RemoteDevServer) {
        val rt = sessions.values.firstOrNull { it.host.id == server.hostId } ?: activeRuntime() ?: return
        _ui.update { cur ->
            cur.copy(
                activeSessionKey = rt.sessionKey,
                showHomeServersSheet = false,
                navigationBackStack = pushDestination(cur, AppDestination.WEB_PREVIEW),
                destination = AppDestination.WEB_PREVIEW,
            )
        }
        syncUiFromSessions()
        startPortForward(server.port)
    }

    fun startPortForward(remotePort: Int, localPort: Int = 0) {
        val rt = activeRuntime() ?: run {
            toast("Connect a host first to forward ports")
            return
        }
        val conn = rt.sshConnection ?: run {
            toast("SSH transport not connected")
            return
        }
        viewModelScope.launch {
            runCatching { conn.startLocalPortForward(localPort, "127.0.0.1", remotePort) }
                .onSuccess { fwd ->
                    rt.gateway = rt.gateway.copy(
                        activeForwards = conn.listActiveForwards(),
                        webPreviewUrl = "http://127.0.0.1:${fwd.localPort}",
                    )
                    syncUiFromSessions()
                    toast("Forwarding 127.0.0.1:${fwd.localPort} → :${fwd.remotePort}")
                }
                .onFailure { toast("Port forward failed: ${it.message}") }
        }
    }

    fun stopPortForward(localPort: Int) {
        val rt = activeRuntime() ?: return
        val conn = rt.sshConnection ?: return
        viewModelScope.launch {
            conn.stopLocalPortForward(localPort)
            rt.gateway = rt.gateway.copy(activeForwards = conn.listActiveForwards())
            syncUiFromSessions()
        }
    }

    fun setWebPreviewUrl(url: String) {
        val rt = activeRuntime() ?: return
        rt.gateway = rt.gateway.copy(webPreviewUrl = url)
        syncUiFromSessions()
    }

    fun discoverRemoteMultiplexers() {
        val rt = activeRuntime() ?: run {
            toast("Connect a host first to discover tmux / Herdr sessions")
            return
        }
        val conn = rt.sshConnection ?: return
        viewModelScope.launch {
            val found = runCatching { conn.discoverMultiplexerSessions() }.getOrDefault(emptyList())
            rt.gateway = rt.gateway.copy(remoteSessions = found)
            _ui.update { it.copy(showMultiplexerSheet = true) }
            syncUiFromSessions()
        }
    }

    fun attachDiscoveredSession(candidate: RemoteSessionCandidate) {
        _ui.update { it.copy(showMultiplexerSheet = false) }
        val rt = activeRuntime() ?: return
        val nextHost = if (candidate.kind == "tmux") {
            rt.host.copy(transport = TransportMode.TMUX, tmuxSession = candidate.name)
        } else {
            rt.host.copy(transport = TransportMode.HERDR_CORE, herdrSession = candidate.name)
        }
        rt.host = nextHost
        launchSessionConnect(rt, passwordOverride = null, passphraseOverride = null)
    }

    fun fetchHostMetrics(sessionKey: String? = _ui.value.activeSessionKey) {
        val rt = sessionKey?.let { sessions[it] } ?: activeRuntime() ?: run {
            toast("Connect a host to view live metrics")
            return
        }
        val conn = rt.sshConnection ?: run {
            toast("Host is not connected")
            return
        }
        _ui.update { it.copy(showHostMetricsSheet = true, metricsLoading = true) }
        viewModelScope.launch {
            val snap = runCatching { conn.fetchHostMetrics() }.getOrNull()
            _ui.update { it.copy(activeHostMetrics = snap, metricsLoading = false) }
            if (snap == null) toast("Unable to read host metrics")
        }
    }

    // ---- Hosts CRUD, Real Reachability Testing, Keys, Bonjour LAN, QR URI --

    fun saveHost(host: HostProfile, showToast: Boolean = true) {
        _ui.update { cur ->
            val exists = cur.hosts.any { it.id == host.id }
            cur.copy(hosts = if (exists) cur.hosts.map { if (it.id == host.id) host else it } else cur.hosts + host)
        }
        persistVault()
        if (showToast) toast("Saved ${host.displayName}")
    }

    fun duplicateHost(host: HostProfile) {
        val copy = host.copy(
            id = UUID.randomUUID().toString(),
            name = "${host.displayName} Copy",
            lastConnectedMs = 0L,
        )
        saveHost(copy, showToast = false)
        toast("Duplicated ${host.displayName}")
    }

    fun deleteHost(hostId: String) {
        // Also close any active sessions for this host
        sessionOrder.filter { sessions[it]?.host?.id == hostId }.forEach { closeSession(it) }
        _ui.update { cur ->
            cur.copy(
                hosts = cur.hosts.filterNot { it.id == hostId },
                hostTestResults = cur.hostTestResults - hostId,
            )
        }
        persistVault()
        toast("Deleted host")
    }

    fun testHost(host: HostProfile, onComplete: ((HostProbeResult) -> Unit)? = null) {
        viewModelScope.launch {
            _ui.update { it.copy(hostTestResults = it.hostTestResults + (host.id to HostTestStatus.Testing)) }
            val key = host.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
            val jumpHost = host.jumpHostId?.let { id -> _ui.value.hosts.firstOrNull { it.id == id } }
            val jumpKey = jumpHost?.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
            val pinMap = _ui.value.knownHosts.associateBy { it.hostPort }
            val result = SshConnector.testHost(
                host = host,
                key = key,
                jumpHost = jumpHost,
                jumpKey = jumpKey,
                knownPins = pinMap,
                onHostKeyPinned = { pin ->
                    _ui.update { cur ->
                        val nextPins = cur.knownHosts.filterNot { it.hostPort == pin.hostPort } + pin
                        cur.copy(knownHosts = nextPins)
                    }
                    persistVault()
                },
            )
            val status = if (result.authenticated) {
                HostTestStatus.Success(result.rttMs, result.capabilities)
            } else {
                HostTestStatus.Failed(result.error ?: "Unreachable")
            }
            _ui.update { it.copy(hostTestResults = it.hostTestResults + (host.id to status)) }
            onComplete?.invoke(result)
        }
    }

    fun testAllHosts() {
        val list = _ui.value.hosts
        if (list.isEmpty()) return
        list.forEach { testHost(it) }
    }

    fun importHostFromUri(rawUri: String): Boolean {
        val parsed = HostUriParser.parse(rawUri) ?: return false
        saveHost(parsed, showToast = false)
        toast("Added ${parsed.displayName}")
        return true
    }

    fun generateSshKey(name: String, algorithm: String): SshKeyRecord {
        val record = EncryptedKeyStore.generateKeyPair(name.ifBlank { "herdr-${algorithm.lowercase()}" }, algorithm)
        _ui.update { it.copy(sshKeys = it.sshKeys + record) }
        persistVault()
        toast("Generated ${record.algorithm} key ${record.name}")
        return record
    }

    fun importSshKey(name: String, privateKeyPem: String, publicKeyOpenSsh: String = "", hasPassphrase: Boolean = false) {
        val fp = EncryptedKeyStore.computeOpenSshSha256(privateKeyPem.toByteArray(Charsets.UTF_8))
        val algo = when {
            privateKeyPem.contains("ED25519", ignoreCase = true) -> "ED25519"
            privateKeyPem.contains("RSA", ignoreCase = true) -> "RSA"
            else -> "ECDSA"
        }
        val record = SshKeyRecord(
            name = name.ifBlank { "imported-key" },
            algorithm = algo,
            publicKeyOpenSsh = publicKeyOpenSsh.ifBlank { "imported ($algo)" },
            privateKeyPem = privateKeyPem.trim(),
            fingerprintSha256 = fp,
            hasPassphrase = hasPassphrase,
        )
        _ui.update { it.copy(sshKeys = it.sshKeys + record) }
        persistVault()
        toast("Imported key ${record.name}")
    }

    fun deleteSshKey(keyId: String) {
        _ui.update { cur ->
            cur.copy(
                sshKeys = cur.sshKeys.filterNot { it.id == keyId },
                hosts = cur.hosts.map { if (it.keyId == keyId) it.copy(keyId = null) else it },
            )
        }
        persistVault()
    }

    fun removeKnownHost(hostPort: String) {
        _ui.update { cur -> cur.copy(knownHosts = cur.knownHosts.filterNot { it.hostPort == hostPort }) }
        persistVault()
        toast("Removed pinned host key for $hostPort")
    }

    fun toggleBonjourLanScan() {
        if (_ui.value.isScanningLan) {
            lanScanJob?.cancel()
            lanScanJob = null
            _ui.update { it.copy(isScanningLan = false) }
            return
        }
        _ui.update { it.copy(isScanningLan = true, bonjourServers = emptyList()) }
        lanScanJob = viewModelScope.launch {
            bonjour.discover().collect { list -> _ui.update { it.copy(bonjourServers = list) } }
        }
    }

    fun openLocalSshScanner() {
        _ui.update { it.copy(showLocalSshSheet = true, showConnectChooserSheet = false) }
        if (!_ui.value.isScanningLan) toggleBonjourLanScan()
    }

    fun closeLocalSshScanner() {
        _ui.update { it.copy(showLocalSshSheet = false) }
        if (_ui.value.isScanningLan) toggleBonjourLanScan()
    }

    // ---- Tailscale SSH Status & Remote Tailnet Peer Discovery ---------------

    fun refreshTailscaleLocalStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = runCatching { TailscaleSsh.detectLocalStatus(getApplication()) }
                .getOrDefault(TailscaleSsh.LocalStatus())
            _ui.update { it.copy(tailscaleLocalStatus = status) }
        }
    }

    fun openTailnetPeersPicker() {
        _ui.update { it.copy(showTailnetPeersSheet = true, showConnectChooserSheet = false) }
        refreshTailscaleLocalStatus()
        refreshTailnetPeers()
    }

    fun closeTailnetPeersPicker() {
        _ui.update { it.copy(showTailnetPeersSheet = false) }
    }

    fun refreshTailnetPeers() {
        refreshTailscaleLocalStatus()
        val liveConnections = sessions.values.mapNotNull { it.sshConnection?.takeIf(SshConnection::isConnected) }
        if (liveConnections.isEmpty()) {
            _ui.update { it.copy(tailnetPeersLoading = false) }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(tailnetPeersLoading = true) }
            val merged = linkedMapOf<String, TailscaleSsh.TailscalePeer>()
            for (conn in liveConnections) {
                val found = runCatching { conn.discoverTailnetPeers() }.getOrDefault(emptyList())
                for (peer in found) {
                    merged.putIfAbsent(peer.stableNodeId, peer)
                }
            }
            val sorted = merged.values.sortedWith(
                compareByDescending<TailscaleSsh.TailscalePeer> { it.online }.thenBy { it.displayName.lowercase() }
            )
            _ui.update { it.copy(tailnetPeers = sorted, tailnetPeersLoading = false) }
        }
    }

    private fun updateHostLastConnected(hostId: String, markPaired: Boolean = false) {
        val now = System.currentTimeMillis()
        _ui.update { cur ->
            cur.copy(
                hosts = cur.hosts.map {
                    if (it.id == hostId) it.copy(lastConnectedMs = now, isPaired = it.isPaired || markPaired) else it
                }
            )
        }
        persistVault()
    }

    // ---- Settings, Shortcuts, Dictation & UI Overlays ----------------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepo.update(transform) }
    }

    fun addShortcut(shortcut: TerminalShortcut) {
        updateSettings { it.copy(shortcuts = it.shortcuts + shortcut) }
    }

    fun addShortcut(label: String, sequence: String) {
        val sc = TerminalShortcut(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            description = "Custom shortcut",
            category = "Custom",
            sequence = sequence,
        )
        addShortcut(sc)
    }

    fun deleteShortcut(id: String) = updateSettings { s -> s.copy(shortcuts = s.shortcuts.filterNot { it.id == id }) }

    fun addDictationReplacement(spoken: String, replacement: String) {
        val rule = DictationReplacement(UUID.randomUUID().toString(), spoken.trim(), replacement.trim())
        updateSettings { it.copy(dictationReplacements = it.dictationReplacements + rule) }
    }

    fun deleteDictationReplacement(id: String) = updateSettings { s -> s.copy(dictationReplacements = s.dictationReplacements.filterNot { it.id == id }) }

    fun commitDictationTranscript(rawText: String, sendEnter: Boolean) {
        val processed = DictationEngine.applyReplacements(rawText, settings.value.dictationReplacements)
        if (processed.isBlank()) return
        val record = TranscriptionRecord(
            id = UUID.randomUUID().toString(),
            rawText = rawText,
            finalText = processed,
            timestampMs = System.currentTimeMillis(),
            targetTerminal = _ui.value.workspace.focusedTerminalAddress(),
        )
        updateSettings { it.copy(transcriptions = listOf(record) + it.transcriptions.take(49)) }
        val payload = if (sendEnter) "$processed\r" else "$processed "
        sendTerminalText(payload)
        _ui.update { it.copy(showDictationSheet = false) }
    }

    fun navigate(destination: AppDestination) {
        _ui.update { cur ->
            cur.copy(
                navigationBackStack = pushDestination(cur, destination),
                destination = destination,
                homePageIndex = when (destination) {
                    AppDestination.INBOX -> 1
                    AppDestination.HOME -> 0
                    else -> cur.homePageIndex
                },
            )
        }
        when (destination) {
            AppDestination.DIFF -> refreshDiff()
            AppDestination.FILES -> refreshFiles()
            AppDestination.WEB_PREVIEW -> refreshAllDiscoveredServers()
            AppDestination.CONNECT, AppDestination.HOSTS -> refreshTailscaleLocalStatus()
            else -> {}
        }
    }

    /**
     * Returns true when an Android back gesture / back button should step back inside the app
     * instead of exiting the Activity.
     */
    fun canNavigateBack(state: HcUiState = _ui.value): Boolean {
        if (hasActiveOverlay(state)) return true
        if ((state.destination == AppDestination.DIFF || state.destination == AppDestination.FILES) &&
            state.gateway.previewFilePath != null
        ) {
            return true
        }
        if (state.destination == AppDestination.WORKSPACE) {
            if (state.workspace.peekTerminalAddress != null) return true
            return true // Workspace always steps back (Chat -> Terminal -> previous screen / Home)
        }
        if (state.destination == AppDestination.HOME || state.destination == AppDestination.INBOX) {
            if (state.homeReorderMode || state.homeSearchQuery.isNotEmpty()) return true
            if (state.destination == AppDestination.INBOX || state.homePageIndex != 0) return true
            return state.navigationBackStack.isNotEmpty()
        }
        if (state.destination == AppDestination.ONBOARDING) {
            return state.navigationBackStack.isNotEmpty()
        }
        return true
    }

    private fun hasActiveOverlay(s: HcUiState): Boolean =
        s.showRuneDrawOverlay ||
            s.showZenRing ||
            s.pendingAuthPrompt != null ||
            s.pendingAgentSign != null ||
            s.showConnectChooserSheet ||
            s.showHomeStyleSheet ||
            s.showHomeServersSheet ||
            s.showLocalSshSheet ||
            s.showTailnetPeersSheet ||
            s.showSessionDetailsSheet ||
            s.showHostMetricsSheet ||
            s.showCommandPalette ||
            s.showJumpToSheet ||
            s.showHistorySheet ||
            s.showShortcutsSheet ||
            s.showDictationSheet ||
            s.showMultiplexerSheet ||
            s.showCopyScreenSheet

    private fun cancelPendingAuthPrompt(prompt: AuthPromptRequest) {
        when (prompt) {
            is AuthPromptRequest.Password -> prompt.onSubmit(null, false)
            is AuthPromptRequest.KeyPassphrase -> prompt.onSubmit(null)
            is AuthPromptRequest.KeyboardInteractive -> prompt.onSubmit(null)
            is AuthPromptRequest.HostKeyVerification -> prompt.onDecision(false, false)
            is AuthPromptRequest.TailscaleCheck -> prompt.onCancel()
        }
    }

    /**
     * Handles Android system Back gesture / top-bar Back action by stepping back one level:
     * overlays/sheets -> file preview / terminal peek / chat->terminal -> Home sub-state ->
     * navigation back stack -> fallback parent destination.
     * Returns true if consumed, false if at root Home so the OS can exit/background the app.
     */
    fun navigateBack(): Boolean {
        val cur = _ui.value
        // 1. Dismiss highest-priority overlay / modal sheet
        when {
            cur.showRuneDrawOverlay -> { _ui.update { it.copy(showRuneDrawOverlay = false) }; return true }
            cur.showZenRing -> { _ui.update { it.copy(showZenRing = false) }; return true }
            cur.pendingAuthPrompt != null -> { cancelPendingAuthPrompt(cur.pendingAuthPrompt); return true }
            cur.pendingAgentSign != null -> { resolvePendingAgentSign(false); return true }
            cur.showCommandPalette -> { _ui.update { it.copy(showCommandPalette = false) }; return true }
            cur.showJumpToSheet -> { _ui.update { it.copy(showJumpToSheet = false) }; return true }
            cur.showHistorySheet -> { _ui.update { it.copy(showHistorySheet = false) }; return true }
            cur.showShortcutsSheet -> { _ui.update { it.copy(showShortcutsSheet = false) }; return true }
            cur.showDictationSheet -> { _ui.update { it.copy(showDictationSheet = false) }; return true }
            cur.showCopyScreenSheet -> { _ui.update { it.copy(showCopyScreenSheet = false) }; return true }
            cur.showMultiplexerSheet -> { _ui.update { it.copy(showMultiplexerSheet = false) }; return true }
            cur.showHostMetricsSheet -> { _ui.update { it.copy(showHostMetricsSheet = false) }; return true }
            cur.showSessionDetailsSheet -> { _ui.update { it.copy(showSessionDetailsSheet = false) }; return true }
            cur.showTailnetPeersSheet -> { closeTailnetPeersPicker(); return true }
            cur.showLocalSshSheet -> { closeLocalSshScanner(); return true }
            cur.showHomeServersSheet -> { _ui.update { it.copy(showHomeServersSheet = false) }; return true }
            cur.showHomeStyleSheet -> { _ui.update { it.copy(showHomeStyleSheet = false) }; return true }
            cur.showConnectChooserSheet -> { _ui.update { it.copy(showConnectChooserSheet = false) }; return true }
        }

        // 2. Screen-local sub-state step-back
        if ((cur.destination == AppDestination.DIFF || cur.destination == AppDestination.FILES) &&
            cur.gateway.previewFilePath != null
        ) {
            closeFilePreview()
            return true
        }

        if (cur.destination == AppDestination.WORKSPACE) {
            if (cur.workspace.peekTerminalAddress != null) {
                closePeek()
                return true
            }
            if (cur.viewportMode == ViewportMode.CHAT) {
                setViewportMode(ViewportMode.TERMINAL)
                return true
            }
        }

        if (cur.destination == AppDestination.HOME || cur.destination == AppDestination.INBOX) {
            if (cur.homeReorderMode) {
                _ui.update { it.copy(homeReorderMode = false) }
                return true
            }
            if (cur.homeSearchQuery.isNotEmpty()) {
                _ui.update { it.copy(homeSearchQuery = "") }
                return true
            }
            if (cur.destination == AppDestination.INBOX || cur.homePageIndex != 0) {
                _ui.update { it.copy(destination = AppDestination.HOME, homePageIndex = 0) }
                return true
            }
        }

        // 3. Pop navigation back stack
        if (cur.navigationBackStack.isNotEmpty()) {
            val prev = cur.navigationBackStack.last()
            val remaining = cur.navigationBackStack.dropLast(1)
            val resolvedPrev = if (prev == AppDestination.WORKSPACE && cur.activeSessionKey == null) {
                AppDestination.HOME
            } else {
                prev
            }
            _ui.update {
                it.copy(
                    destination = resolvedPrev,
                    navigationBackStack = if (resolvedPrev == AppDestination.HOME) emptyList() else remaining,
                    homePageIndex = when (resolvedPrev) {
                        AppDestination.INBOX -> 1
                        AppDestination.HOME -> 0
                        else -> it.homePageIndex
                    },
                )
            }
            syncUiFromSessions()
            return true
        }

        // 4. Fallback parent for non-root screens with empty stack
        val fallback = when (cur.destination) {
            AppDestination.HOME, AppDestination.ONBOARDING -> return false
            AppDestination.DIFF, AppDestination.FILES, AppDestination.WEB_PREVIEW ->
                if (cur.activeSessionKey != null) AppDestination.WORKSPACE else AppDestination.HOME
            else -> AppDestination.HOME
        }
        _ui.update {
            it.copy(
                destination = fallback,
                navigationBackStack = emptyList(),
                homePageIndex = if (fallback == AppDestination.HOME) 0 else it.homePageIndex,
            )
        }
        syncUiFromSessions()
        return true
    }

    fun setShowConnectChooserSheet(show: Boolean) = _ui.update { it.copy(showConnectChooserSheet = show) }
    fun setShowHomeStyleSheet(show: Boolean) = _ui.update { it.copy(showHomeStyleSheet = show) }
    fun setShowHomeServersSheet(show: Boolean) {
        _ui.update { it.copy(showHomeServersSheet = show) }
        if (show) refreshAllDiscoveredServers()
    }
    fun setShowSessionDetailsSheet(show: Boolean) = _ui.update { it.copy(showSessionDetailsSheet = show) }
    fun setShowHostMetricsSheet(show: Boolean) = _ui.update { it.copy(showHostMetricsSheet = show) }
    fun setShowCommandPalette(show: Boolean) = _ui.update { it.copy(showCommandPalette = show) }
    fun setShowShortcutsSheet(show: Boolean) = _ui.update { it.copy(showShortcutsSheet = show) }
    fun setShowDictationSheet(show: Boolean) = _ui.update { it.copy(showDictationSheet = show) }
    fun setShowCopyScreenSheet(show: Boolean) = _ui.update { it.copy(showCopyScreenSheet = show) }
    fun setShowMultiplexerSheet(show: Boolean) = _ui.update { it.copy(showMultiplexerSheet = show) }
    fun setShowRuneDrawOverlay(show: Boolean) = _ui.update { it.copy(showRuneDrawOverlay = show) }
    fun setShowZenRing(show: Boolean) = _ui.update { it.copy(showZenRing = show) }
    fun setShowHistorySheet(show: Boolean) = _ui.update { it.copy(showHistorySheet = show) }
    fun setShowJumpToSheet(show: Boolean) = _ui.update { it.copy(showJumpToSheet = show) }

    fun toast(message: String) = _ui.update { it.copy(toastMessage = message) }
    fun clearToast() = _ui.update { it.copy(toastMessage = null) }

    private fun bumpTerminalRevision() = _ui.update { it.copy(terminalRevision = it.terminalRevision + 1) }

    override fun onCleared() {
        super.onCleared()
        lanScanJob?.cancel()
        roamingMonitor.stop()
        whisperEngine.close()
        sessions.values.forEach { it.closeCompletely() }
        sessions.clear()
        fallbackEmulators.values.forEach { runCatching { it.close() } }
        fallbackEmulators.clear()
    }
}
