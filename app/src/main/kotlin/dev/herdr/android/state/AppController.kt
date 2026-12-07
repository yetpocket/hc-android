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
import dev.herdr.core.transport.BonjourSshDiscovery
import dev.herdr.core.transport.DiscoveredSshServer
import dev.herdr.core.transport.EncryptedKeyStore
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.HostUriParser
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.MoshNativeClient
import dev.herdr.core.transport.NetworkRoamingMonitor
import dev.herdr.core.transport.PivSmartCardManager
import dev.herdr.core.transport.RemoteFileEntry
import dev.herdr.core.transport.RemoteSessionCandidate
import dev.herdr.core.transport.SshConnection
import dev.herdr.core.transport.SshConnector
import dev.herdr.core.transport.SshKeyRecord
import dev.herdr.core.transport.TransportMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class AppDestination(val title: String) {
    HOME("Home"),
    WORKSPACE("Terminal"),
    INBOX("Inbox"),
    DIFF("Changes"),
    FILES("Files"),
    WEB_PREVIEW("Preview"),
    HOSTS("Hosts"),
    SSH_KEYS("SSH Keys"),
    SETTINGS("Settings"),
}

enum class ViewportMode { TERMINAL, CHAT }

sealed class ConnectionStatus {
    data object Demo : ConnectionStatus()
    data class Connecting(val hostName: String, val detail: String) : ConnectionStatus()
    data class Connected(val host: HostProfile, val detail: String) : ConnectionStatus()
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
    val currentPath: String = "/srv/work/hc-android",
    val files: List<RemoteFileEntry> = emptyList(),
    val filesLoading: Boolean = false,
    val previewFilePath: String? = null,
    val previewFileContent: String? = null,
    val activeForwards: List<SshConnection.ActiveForward> = emptyList(),
    val webPreviewUrl: String = "http://127.0.0.1:3000",
    val remoteSessions: List<RemoteSessionCandidate> = emptyList(),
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
    val homePageIndex: Int = 0, // 0 = Home, 1 = Inbox & Usages
    val inboxTabIndex: Int = 0, // 0 = Inbox, 1 = Usages
    val viewportMode: ViewportMode = ViewportMode.TERMINAL,
    val paneViewportModes: Map<String, ViewportMode> = emptyMap(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Demo,
    val moshTelemetry: MoshNativeClient.Telemetry? = null,
    val workspace: HerdrWorkspace = HerdrWorkspace(),
    val chatSessions: Map<String, AgentChatSession> = emptyMap(),
    val agentUsages: List<AgentUsageQuota> = emptyList(),
    val archivedInboxAddresses: Set<String> = emptySet(),
    val commandHistory: List<String> = emptyList(),
    val terminalRevision: Long = 0L,
    val observeOnly: Boolean = false,
    val touchMouseEnabled: Boolean = false,
    val rightClickArmed: Boolean = false,
    val isAppLocked: Boolean = false,
    val hosts: List<HostProfile> = emptyList(),
    val sshKeys: List<SshKeyRecord> = emptyList(),
    val knownHosts: List<KnownHostPin> = emptyList(),
    val bonjourServers: List<DiscoveredSshServer> = emptyList(),
    val isScanningLan: Boolean = false,
    val pivAwaitingTap: Boolean = false,
    val lastPivCard: PivSmartCardManager.PivCardInfo? = null,
    val pendingAgentSign: AgentSignApprovalRequest? = null,
    val whisper: WhisperUiState = WhisperUiState(),
    val gateway: HostGatewayState = HostGatewayState(),
    val toastMessage: String? = null,
    val showCommandPalette: Boolean = false,
    val showShortcutsSheet: Boolean = false,
    val showDictationSheet: Boolean = false,
    val showCopyScreenSheet: Boolean = false,
    val showMultiplexerSheet: Boolean = false,
    val showRuneDrawOverlay: Boolean = false,
    val showZenRing: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showJumpToSheet: Boolean = false,
)

class AppController(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = AppSettingsRepository(application)
    private val keyStore = EncryptedKeyStore(application)
    private val bonjour = BonjourSshDiscovery(application)
    val whisperEngine = WhisperVoiceEngine(application)

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )

    private val _ui = MutableStateFlow(HcUiState())
    val ui: StateFlow<HcUiState> = _ui.asStateFlow()

    private val emulators = ConcurrentHashMap<String, VtEmulator>()
    private val attachedChannels = ConcurrentHashMap<String, Long>()
    private val attachJobs = ConcurrentHashMap<String, Job>()

    private var sshConnection: SshConnection? = null
    private var herdrProtocol: HerdrProtocol? = null
    private var herdrClient: HerdrClient? = null
    private var herdrStreamHandle: SshConnection.StreamHandle? = null
    private var directShellHandle: SshConnection.StreamHandle? = null
    private var moshClient: MoshNativeClient? = null
    private var moshTelemetryJob: Job? = null
    private var activeHostProfile: HostProfile? = null
    private var eventsJob: Job? = null
    private var lanScanJob: Job? = null
    private var reconnectJob: Job? = null

    private val roamingMonitor = NetworkRoamingMonitor(application) { summary ->
        handleNetworkTransition(summary)
    }

    private var demoSeed: DemoWorkspaceEngine.DemoSeed = DemoWorkspaceEngine.createSeed()
    private val localIdCounter = java.util.concurrent.atomic.AtomicInteger(100)

    init {
        loadVault()
        loadDemoWorkspace()
        refreshWhisperState()
        roamingMonitor.start()

        AgentNotificationReceiver.onQuickAction = { address, approve ->
            approveOrDenyAgent(address, approve)
        }

        // Enforce biometric lock on startup if enabled
        viewModelScope.launch {
            settings.collect { s ->
                if (s.biometricLockEnabled && _ui.value.terminalRevision <= 1L && !_ui.value.isAppLocked) {
                    _ui.update { it.copy(isAppLocked = true) }
                }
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

    private fun handleNetworkTransition(summary: String) {
        val mosh = moshClient
        if (mosh != null) {
            // True Mosh SSP seamless roaming: rebind UDP socket immediately with zero session drop!
            mosh.notifyNetworkChanged()
            toast("Mosh roamed seamlessly ($summary)")
            return
        }
        // Auto-reconnect SSH / Herdr / ET / tmux after brief debounce when link changes
        val host = activeHostProfile ?: return
        if (host.transport == TransportMode.DEMO_LOCAL) return
        if (summary == "network-lost") return
        val currentlyBroken = herdrProtocol?.connected?.value == false || sshConnection?.isConnected == false
        if (currentlyBroken) {
            reconnectJob?.cancel()
            reconnectJob = viewModelScope.launch {
                delay(1200L)
                toast("Network changed ($summary) — reconnecting ${host.name}…")
                connectHost(host)
            }
        }
    }

    private fun loadVault() {
        val vault = keyStore.load()
        val demoProfile = HostProfile(
            id = "demo-local",
            name = "Demo Herdr Workspace",
            host = "localhost",
            username = "dev",
            transport = TransportMode.DEMO_LOCAL,
        )
        val hosts = if (vault.hosts.any { it.transport == TransportMode.DEMO_LOCAL }) {
            vault.hosts
        } else {
            listOf(
                demoProfile,
                HostProfile(
                    id = "sample-prod-gpu",
                    name = "prod-gpu",
                    host = "10.0.0.42",
                    port = 22,
                    username = "dev",
                    transport = TransportMode.HERDR_CORE,
                ),
                HostProfile(
                    id = "sample-mac-studio",
                    name = "mac-studio",
                    host = "100.64.0.14",
                    port = 22,
                    username = "dev",
                    transport = TransportMode.MOSH,
                ),
            ) + vault.hosts
        }
        _ui.update {
            it.copy(
                hosts = hosts,
                sshKeys = vault.keys,
                knownHosts = vault.knownHosts,
            )
        }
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

    fun loadDemoWorkspace(openWorkspaceImmediately: Boolean = false) {
        disconnectTransportOnly()
        activeHostProfile = null
        demoSeed = DemoWorkspaceEngine.createSeed()
        emulators.values.forEach { it.close() }
        emulators.clear()
        emulators.putAll(demoSeed.emulators)
        val diffs = DiffParser.parseUnifiedDiff(demoSeed.sampleDiff)
        val rootPath = "/srv/work/hc-android"
        _ui.update {
            it.copy(
                connectionStatus = ConnectionStatus.Demo,
                moshTelemetry = null,
                workspace = demoSeed.workspace,
                chatSessions = demoSeed.chatSessions,
                agentUsages = demoSeed.sampleUsages,
                commandHistory = demoSeed.sampleHistory,
                archivedInboxAddresses = emptySet(),
                gateway = it.gateway.copy(
                    diffFiles = diffs,
                    stagedDiffPaths = emptySet(),
                    discardedDiffPaths = emptySet(),
                    currentPath = rootPath,
                    files = demoSeed.sampleFiles[rootPath].orEmpty(),
                    previewFilePath = null,
                    previewFileContent = null,
                ),
                terminalRevision = it.terminalRevision + 1,
                destination = if (openWorkspaceImmediately) AppDestination.WORKSPACE else AppDestination.HOME,
            )
        }
        pushHomeWidgetUpdate()
    }

    fun emulatorFor(address: String): VtEmulator =
        emulators.computeIfAbsent(address) {
            VtEmulator(cols = 80, rows = 28).apply {
                callbacks = VtEmulator.Callbacks(
                    onHerdrStatus = { state, app ->
                        _ui.update { cur ->
                            val existing = cur.workspace.terminals[address]
                            val updated = (existing ?: TerminalRecord(address, "live")).copy(
                                statusWord = state,
                                agentApp = app ?: existing?.agentApp,
                                statusMs = System.currentTimeMillis(),
                            )
                            cur.copy(
                                workspace = cur.workspace.copy(
                                    terminals = cur.workspace.terminals + (address to updated)
                                )
                            )
                        }
                        pushHomeWidgetUpdate()
                    }
                )
            }
        }

    // ---- Connection & Multi-Transport (including True Mosh UDP SSP!) -------

    fun connectHost(host: HostProfile) {
        if (host.transport == TransportMode.DEMO_LOCAL) {
            loadDemoWorkspace(openWorkspaceImmediately = true)
            toast("Switched to Demo Herdr Workspace")
            return
        }
        viewModelScope.launch {
            disconnectTransportOnly()
            activeHostProfile = host
            _ui.update {
                it.copy(
                    connectionStatus = ConnectionStatus.Connecting(host.name, "Connecting via ${host.transport.displayName}…"),
                    moshTelemetry = null,
                    destination = AppDestination.WORKSPACE,
                )
            }
            try {
                val key = host.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
                val jumpHost = host.jumpHostId?.let { id -> _ui.value.hosts.firstOrNull { it.id == id } }
                val jumpKey = jumpHost?.keyId?.let { id -> _ui.value.sshKeys.firstOrNull { it.id == id } }
                val pinMap = _ui.value.knownHosts.associateBy { it.hostPort }

                val conn = SshConnector.connect(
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
                sshConnection = conn

                when (host.transport) {
                    TransportMode.HERDR_CORE -> attachHerdrCore(conn, host)
                    TransportMode.TMUX -> {
                        val safeSession = SshConnection.shellEscape(host.tmuxSession.ifBlank { "main" })
                        val tmuxCmd = "tmux new-session -A -s $safeSession"
                        attachDirectShell(conn, host, tmuxCmd, "SSH + tmux")
                    }
                    TransportMode.MOSH -> attachMoshSsp(conn, host)
                    TransportMode.ETERNAL_TERMINAL -> {
                        val hasEt = conn.checkEternalTerminal()
                        val detail = if (hasEt) "Eternal Terminal · auto-reconnect active" else "SSH shell (etterminal missing)"
                        attachDirectShell(conn, host, null, detail)
                    }
                    TransportMode.SSH_SHELL -> attachDirectShell(conn, host, null, "SSH PTY")
                    TransportMode.DEMO_LOCAL -> loadDemoWorkspace()
                }
                updateHostLastConnected(host.id)
                refreshDiff()
                refreshFiles("~")
                pushHomeWidgetUpdate()
            } catch (t: Throwable) {
                disconnectTransportOnly()
                _ui.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.Error(host.name, t.message ?: t.javaClass.simpleName),
                        toastMessage = "Connection failed: ${t.message}",
                    )
                }
            }
        }
    }

    /**
     * Official `mobile-shell/mosh` + OpenSSL (`EVP_aes_128_ocb`) SSP connection:
     * 1. Bootstraps `mosh-server` over SSH to get UDP port & 22-char AES-128 key.
     * 2. Starts native `libhc_mosh.so` (`MoshNativeClient`) with official anti-replay,
     *    port-hopping, MTU 1280 fragmentation, and local echo prediction.
     * 3. Streams terminal ANSI frames straight into `libghostty.so` (`VtEmulator`).
     */
    private suspend fun attachMoshSsp(conn: SshConnection, host: HostProfile) {
        val bootstrap = conn.bootstrapMosh()
        if (bootstrap == null) {
            toast("mosh-server not installed on ${host.host}; falling back to SSH shell")
            attachDirectShell(conn, host, null, "SSH fallback (mosh-server not found)")
            return
        }
        val addr = "mosh-0"
        emulators.values.forEach { it.close() }
        emulators.clear()
        val emu = emulatorFor(addr)

        val client = MoshNativeClient(
            host = bootstrap.host,
            port = bootstrap.port,
            key22 = bootstrap.key,
            initialCols = emu.cols,
            initialRows = emu.rows,
            onHostBytes = { bytes ->
                emu.feed(bytes)
                bumpTerminalRevision()
            },
        )
        if (!client.start()) {
            toast("Native libhc_mosh.so unavailable on this ABI; falling back to SSH shell")
            attachDirectShell(conn, host, null, "SSH fallback (native mosh unavailable)")
            return
        }
        moshClient = client

        val term = TerminalRecord(
            address = addr,
            state = "live",
            title = "${host.name} · Mosh (OpenSSL)",
            command = "mosh-server :${bootstrap.port}",
        )
        val space = SpaceState(
            id = "sp-mosh",
            name = host.name,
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
        _ui.update {
            it.copy(
                connectionStatus = ConnectionStatus.Connected(host, "Official Mosh + OpenSSL UDP :${bootstrap.port}"),
                workspace = HerdrWorkspace(spaces = listOf(space), activeSpaceId = space.id, terminals = mapOf(addr to term)),
                terminalRevision = it.terminalRevision + 1,
            )
        }

        moshTelemetryJob = viewModelScope.launch {
            client.telemetry.collect { t ->
                _ui.update { cur -> cur.copy(moshTelemetry = t) }
            }
        }
    }

    private suspend fun attachHerdrCore(conn: SshConnection, host: HostProfile) {
        val handle = conn.openHerdrCoreChannel(host.herdrSession, host.hcPath)
        herdrStreamHandle = handle
        val proto = HerdrProtocol(handle.input, handle.output)
        val hello = withContext(Dispatchers.IO) { proto.connectAndHandshake() }
        herdrProtocol = proto
        val client = HerdrClient(proto)
        herdrClient = client

        val docRes = runCatching { client.docGet() }.getOrElse { HerdrClient.DocResult(HerdrDocument.Document(), 0L) }
        val machines = runCatching { client.machineList() }.getOrDefault(emptyList())
        val (eventLines, eventCh) = client.eventsSubscribe()
        val terminals = eventLines.currentTerminals().ifEmpty {
            client.terminalList().associateBy { it.address }
        }

        val spaces = buildSpacesFromDoc(docRes.document, terminals)
        val workspace = HerdrWorkspace(
            spaces = spaces,
            activeSpaceId = spaces.firstOrNull()?.id,
            terminals = terminals,
            machines = machines,
            docVersions = mapOf("local" to docRes.version),
        )
        emulators.values.forEach { it.close() }
        emulators.clear()
        _ui.update {
            it.copy(
                connectionStatus = ConnectionStatus.Connected(
                    host = host,
                    detail = "herdr-core ${hello.version} (gen ${hello.generation})",
                ),
                workspace = workspace,
                terminalRevision = it.terminalRevision + 1,
            )
        }

        workspace.focusedTerminalAddress()?.let { ensureAttached(it) }

        eventsJob = viewModelScope.launch(Dispatchers.IO) {
            for (ev in eventCh) {
                when (ev) {
                    is HerdrProtocol.StreamEvent.Data -> {
                        val delta = eventLines.pushBytes(ev.bytes)
                        if (delta.terminalsChanged) {
                            val updatedTerms = eventLines.currentTerminals()
                            notifyUrgentAgents(_ui.value.workspace.terminals, updatedTerms)
                            _ui.update { cur -> cur.copy(workspace = cur.workspace.copy(terminals = updatedTerms)) }
                            pushHomeWidgetUpdate()
                        }
                        if (delta.docsChanged) {
                            runCatching {
                                val latest = client.docGet()
                                val nextSpaces = buildSpacesFromDoc(latest.document, _ui.value.workspace.terminals)
                                _ui.update { cur ->
                                    cur.copy(
                                        workspace = cur.workspace.copy(
                                            spaces = nextSpaces,
                                            activeSpaceId = cur.workspace.activeSpaceId?.takeIf { id -> nextSpaces.any { it.id == id } }
                                                ?: nextSpaces.firstOrNull()?.id,
                                            docVersions = cur.workspace.docVersions + ("local" to latest.version),
                                        )
                                    )
                                }
                            }
                        }
                        if (delta.machinesChanged) {
                            runCatching { client.machineList() }.getOrNull()?.let { m ->
                                _ui.update { cur -> cur.copy(workspace = cur.workspace.copy(machines = m)) }
                            }
                        }
                    }
                    is HerdrProtocol.StreamEvent.Lost, is HerdrProtocol.StreamEvent.Closed -> break
                    else -> {}
                }
            }
        }
    }

    private suspend fun attachDirectShell(
        conn: SshConnection,
        host: HostProfile,
        initialCommand: String?,
        detail: String,
    ) {
        val addr = "ssh-0"
        val handle = conn.openInteractiveShell(cols = 80, rows = 28, initialCommand = initialCommand)
        directShellHandle = handle
        emulators.values.forEach { it.close() }
        emulators.clear()
        val emu = emulatorFor(addr)
        val term = TerminalRecord(address = addr, state = "live", title = host.name, command = initialCommand ?: "shell")
        val space = SpaceState(
            id = "sp-ssh",
            name = host.name,
            folder = "~",
            tabs = listOf(
                TabState(
                    id = "tb-ssh",
                    name = host.transport.badge,
                    root = HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p-ssh", addr, name = host.name)),
                    focusedPaneId = "p-ssh",
                )
            ),
            activeTabId = "tb-ssh",
        )
        _ui.update {
            it.copy(
                connectionStatus = ConnectionStatus.Connected(host, detail),
                workspace = HerdrWorkspace(
                    spaces = listOf(space),
                    activeSpaceId = space.id,
                    terminals = mapOf(addr to term),
                ),
                terminalRevision = it.terminalRevision + 1,
            )
        }
        attachJobs[addr] = viewModelScope.launch(Dispatchers.IO) {
            val buf = ByteArray(8192)
            while (true) {
                val n = runCatching { handle.input.read(buf) }.getOrDefault(-1)
                if (n <= 0) break
                emu.feed(buf, 0, n)
                bumpTerminalRevision()
            }
        }
    }

    private fun buildSpacesFromDoc(
        doc: HerdrDocument.Document,
        terminals: Map<String, TerminalRecord>,
    ): List<SpaceState> {
        val fromDoc = HerdrWorkspace.fromDocument(doc, null, _ui.value.workspace)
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

    fun ensureAttached(address: String, cols: Int = 80, rows: Int = 28) {
        val client = herdrClient ?: return
        if (attachedChannels.containsKey(address)) return
        attachJobs[address]?.cancel()
        attachJobs[address] = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val observe = _ui.value.observeOnly
                val attached = client.terminalAttach(address, cols, rows, observe = observe, history = true)
                attachedChannels[address] = attached.channel
                val emu = emulatorFor(address)
                for (ev in attached.stream) {
                    when (ev) {
                        is HerdrProtocol.StreamEvent.Data -> {
                            emu.feed(ev.bytes)
                            bumpTerminalRevision()
                        }
                        is HerdrProtocol.StreamEvent.Resize -> {
                            emu.resize(ev.cols, ev.rows)
                            bumpTerminalRevision()
                        }
                        is HerdrProtocol.StreamEvent.Closed, is HerdrProtocol.StreamEvent.Lost -> {
                            attachedChannels.remove(address)
                            break
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    private fun disconnectTransportOnly() {
        reconnectJob?.cancel()
        reconnectJob = null
        moshTelemetryJob?.cancel()
        moshTelemetryJob = null
        runCatching { moshClient?.close() }
        moshClient = null
        eventsJob?.cancel()
        eventsJob = null
        attachJobs.values.forEach { it.cancel() }
        attachJobs.clear()
        attachedChannels.clear()
        runCatching { herdrProtocol?.close() }
        herdrProtocol = null
        herdrClient = null
        runCatching { herdrStreamHandle?.close() }
        herdrStreamHandle = null
        runCatching { directShellHandle?.close() }
        directShellHandle = null
        runCatching { sshConnection?.close() }
        sshConnection = null
    }

    // ---- Terminal Input & Resize -------------------------------------------

    fun sendTerminalBytes(bytes: ByteArray, address: String? = _ui.value.workspace.focusedTerminalAddress()) {
        if (bytes.isEmpty() || address == null) return
        moshClient?.let { mosh ->
            mosh.sendKeystrokes(bytes)
            return
        }
        val client = herdrClient
        if (client != null) {
            val ch = attachedChannels[address]
            viewModelScope.launch(Dispatchers.IO) {
                if (ch != null && !_ui.value.observeOnly) {
                    runCatching { client.sendInput(ch, bytes) }
                } else {
                    runCatching { client.terminalSend(address, bytes.decodeToString()) }
                }
            }
            return
        }
        val shell = directShellHandle
        if (shell != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    shell.output.write(bytes)
                    shell.output.flush()
                }
            }
            return
        }
        val emu = emulatorFor(address)
        val newStatus = DemoWorkspaceEngine.handleDemoInput(address, bytes.decodeToString(), emu)
        if (newStatus != null) updateDemoAgentStatus(address, newStatus)
        bumpTerminalRevision()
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
        val emu = emulatorFor(address)
        emu.resize(cols, rows)
        moshClient?.sendResize(cols, rows)
        val client = herdrClient
        val ch = attachedChannels[address]
        if (client != null && ch != null && !_ui.value.observeOnly) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { client.sendResize(ch, cols, rows) }
            }
        } else {
            directShellHandle?.resize?.invoke(cols, rows)
        }
    }

    fun toggleObserveOnly() {
        val next = !_ui.value.observeOnly
        _ui.update { it.copy(observeOnly = next, toastMessage = if (next) "Observe-only mode" else "Interactive control active") }
        val addr = _ui.value.workspace.focusedTerminalAddress() ?: return
        val client = herdrClient ?: return
        attachedChannels.remove(addr)?.let { ch ->
            viewModelScope.launch(Dispatchers.IO) { runCatching { client.closeStream(ch) } }
        }
        ensureAttached(addr)
    }

    fun toggleTouchMouse() = _ui.update {
        val next = !it.touchMouseEnabled
        it.copy(touchMouseEnabled = next, toastMessage = if (next) "Touch Mouse active" else "Touch Mouse off")
    }
    fun toggleRightClickArmed() = _ui.update { it.copy(rightClickArmed = !it.rightClickArmed) }
    fun consumeRightClickArmed() { if (_ui.value.rightClickArmed) _ui.update { it.copy(rightClickArmed = false) } }

    // ---- Home, Inbox & Workspace Navigation --------------------------------

    fun minimizeToHome() = _ui.update { it.copy(destination = AppDestination.HOME, showZenRing = false) }
    fun setHomePage(index: Int) = _ui.update { it.copy(homePageIndex = index.coerceIn(0, 1)) }
    fun setInboxTab(index: Int) = _ui.update { it.copy(inboxTabIndex = index.coerceIn(0, 1)) }
    fun archiveInboxAgent(address: String) = _ui.update {
        it.copy(archivedInboxAddresses = it.archivedInboxAddresses + address, toastMessage = "Archived $address")
    }
    fun restoreArchivedInbox() = _ui.update {
        it.copy(archivedInboxAddresses = emptySet(), toastMessage = "Restored archived items")
    }

    fun replyToAgent(address: String, reply: String) {
        val clean = reply.trim()
        if (clean.isEmpty()) return
        sendChatMessage(address, clean)
        _ui.update { it.copy(toastMessage = "Sent reply to $address") }
    }

    fun selectSpace(spaceId: String) {
        _ui.update { cur ->
            val nextWs = cur.workspace.selectSpace(spaceId)
            val addr = nextWs.focusedTerminalAddress()
            val rememberedMode = addr?.let { cur.paneViewportModes[it] } ?: ViewportMode.TERMINAL
            cur.copy(workspace = nextWs, destination = AppDestination.WORKSPACE, viewportMode = rememberedMode)
        }
        _ui.value.workspace.focusedTerminalAddress()?.let { ensureAttached(it); markTerminalSeen(it) }
    }

    fun selectTab(tabId: String) {
        _ui.update { cur ->
            val nextWs = cur.workspace.selectTab(tabId)
            val addr = nextWs.focusedTerminalAddress()
            val rememberedMode = addr?.let { cur.paneViewportModes[it] } ?: ViewportMode.TERMINAL
            cur.copy(workspace = nextWs, destination = AppDestination.WORKSPACE, viewportMode = rememberedMode)
        }
        _ui.value.workspace.focusedTerminalAddress()?.let { ensureAttached(it); markTerminalSeen(it) }
    }

    fun focusTerminal(address: String) {
        _ui.update { cur ->
            val nextWs = cur.workspace.focusTerminal(address)
            val rememberedMode = cur.paneViewportModes[address] ?: ViewportMode.TERMINAL
            cur.copy(workspace = nextWs, destination = AppDestination.WORKSPACE, viewportMode = rememberedMode)
        }
        ensureAttached(address)
        markTerminalSeen(address)
    }

    fun cyclePane(delta: Int) {
        val tab = _ui.value.workspace.activeTab() ?: return
        val panes = tab.root.allPanes()
        if (panes.size <= 1) return
        val idx = panes.indexOfFirst { it.id == tab.focusedPaneId }.coerceAtLeast(0)
        val nextPane = panes[(idx + delta + panes.size) % panes.size]
        focusTerminal(nextPane.terminal)
    }

    fun cycleSpace(delta: Int) {
        val spaces = _ui.value.workspace.spaces
        if (spaces.size <= 1) return
        val idx = spaces.indexOfFirst { it.id == _ui.value.workspace.activeSpaceId }.coerceAtLeast(0)
        selectSpace(spaces[(idx + delta + spaces.size) % spaces.size].id)
    }

    fun closePeek() = _ui.update { it.copy(workspace = it.workspace.copy(peekTerminalAddress = null)) }
    fun togglePaneZoom(paneId: String? = null) = _ui.update { it.copy(workspace = it.workspace.toggleZoom(paneId)) }

    fun splitFocusedPane(axis: HerdrDocument.Axis) {
        viewModelScope.launch {
            val activeSpace = _ui.value.workspace.activeSpace() ?: return@launch
            val paneId = "p-${localIdCounter.incrementAndGet()}"
            val splitId = "s-${localIdCounter.incrementAndGet()}"
            val addr = if (herdrClient != null) {
                runCatching { herdrClient!!.terminalRun(cwd = activeSpace.folder, onMachine = activeSpace.machine).address }.getOrElse { return@launch }
            } else {
                val id = "t${localIdCounter.incrementAndGet()}"
                emulatorFor(id).feedText("dev@herdr:${activeSpace.folder}$ ")
                _ui.update { cur ->
                    cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (id to TerminalRecord(id, "live", cwd = activeSpace.folder, title = "shell"))))
                }
                id
            }
            _ui.update { cur -> cur.copy(workspace = cur.workspace.splitFocusedPane(axis, addr, paneId, splitId)) }
            ensureAttached(addr)
            syncDocIfConnected(activeSpace.machine)
        }
    }

    fun newTabInActiveSpace(name: String = "", command: String? = null) {
        viewModelScope.launch {
            val space = _ui.value.workspace.activeSpace() ?: return@launch
            val tabId = "tb-${localIdCounter.incrementAndGet()}"
            val paneId = "p-${localIdCounter.incrementAndGet()}"
            val addr = if (herdrClient != null) {
                runCatching { herdrClient!!.terminalRun(line = command, cwd = space.folder, onMachine = space.machine).address }.getOrElse { return@launch }
            } else {
                val id = "t${localIdCounter.incrementAndGet()}"
                emulatorFor(id).feedText("dev@herdr:${space.folder}$ ${command.orEmpty()}\r\n$ ")
                _ui.update { cur ->
                    cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (id to TerminalRecord(id, "live", cwd = space.folder, title = name.ifBlank { command ?: "shell" }))))
                }
                id
            }
            val newTab = TabState(tabId, name, HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane(paneId, addr)), paneId)
            _ui.update { cur ->
                val updatedSpaces = cur.workspace.spaces.map { s -> if (s.id == space.id) s.copy(tabs = s.tabs + newTab, activeTabId = tabId) else s }
                cur.copy(workspace = cur.workspace.copy(spaces = updatedSpaces, activeSpaceId = space.id))
            }
            ensureAttached(addr)
            syncDocIfConnected(space.machine)
        }
    }

    fun newSpace(name: String, folder: String, machine: String? = null) {
        viewModelScope.launch {
            val spaceId = HerdrDocument.qualify("sp-${localIdCounter.incrementAndGet()}", machine)
            val tabId = HerdrDocument.qualify("tb-${localIdCounter.incrementAndGet()}", machine)
            val paneId = HerdrDocument.qualify("p-${localIdCounter.incrementAndGet()}", machine)
            val addr = if (herdrClient != null) {
                runCatching { herdrClient!!.terminalRun(cwd = folder, onMachine = machine).address }.getOrElse { return@launch }
            } else {
                val id = HerdrDocument.qualify("t${localIdCounter.incrementAndGet()}", machine)
                emulatorFor(id).feedText("dev@herdr:$folder$ ")
                _ui.update { cur ->
                    cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (id to TerminalRecord(id, "live", cwd = folder, machine = machine, title = "shell"))))
                }
                id
            }
            val tab = TabState(tabId, "", HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane(paneId, addr)), paneId)
            val space = SpaceState(spaceId, name, folder, machine = machine, tabs = listOf(tab), activeTabId = tabId)
            _ui.update { cur -> cur.copy(workspace = cur.workspace.copy(spaces = cur.workspace.spaces + space, activeSpaceId = spaceId)) }
            ensureAttached(addr)
            syncDocIfConnected(machine)
        }
    }

    fun closePane(paneId: String) {
        val spaceMachine = _ui.value.workspace.activeSpace()?.machine
        _ui.update { it.copy(workspace = it.workspace.closePane(paneId)) }
        syncDocIfConnected(spaceMachine)
    }

    fun killTerminal(address: String) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { herdrClient?.terminalKill(address) } }
        _ui.update { cur -> cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals - address)) }
        pushHomeWidgetUpdate()
        toast("Closed $address")
    }

    fun setTaskGoal(address: String, goal: String) {
        val trimmed = goal.trim()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { herdrClient?.terminalLabel(address, mapOf("herdr.note.goal" to trimmed.ifEmpty { null }, "hctui.goal" to trimmed.ifEmpty { null })) }
        }
        _ui.update { cur ->
            val t = cur.workspace.terminals[address] ?: return@update cur
            val nextLabels = if (trimmed.isEmpty()) t.labels - "herdr.note.goal" - "hctui.goal"
            else t.labels + ("herdr.note.goal" to trimmed) + ("hctui.goal" to trimmed)
            cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (address to t.copy(labels = nextLabels))))
        }
    }

    fun togglePinTerminal(address: String) {
        val t = _ui.value.workspace.terminals[address] ?: return
        val nextPinned = !t.pinned
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { herdrClient?.terminalLabel(address, mapOf("herdr.pinned" to if (nextPinned) "true" else null)) }
        }
        _ui.update { cur ->
            val nextLabels = if (nextPinned) t.labels + ("herdr.pinned" to "true") else t.labels - "herdr.pinned"
            cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (address to t.copy(labels = nextLabels))))
        }
    }

    fun markTerminalSeen(address: String) {
        val t = _ui.value.workspace.terminals[address] ?: return
        if (t.turn <= 0L || t.seenTurn == t.turn) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { herdrClient?.terminalLabel(address, mapOf("herdr.seen" to t.turn.toString())) }
        }
        _ui.update { cur ->
            cur.copy(workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (address to t.copy(labels = t.labels + ("herdr.seen" to t.turn.toString())))))
        }
        pushHomeWidgetUpdate()
    }

    fun cycleTab(delta: Int) {
        val space = _ui.value.workspace.activeSpace() ?: return
        val open = space.tabs.filter { it.settledAtMs == null }
        if (open.size <= 1) return
        val idx = open.indexOfFirst { it.id == space.activeTabId }.coerceAtLeast(0)
        selectTab(open[(idx + delta + open.size) % open.size].id)
    }

    private fun syncDocIfConnected(machine: String?) {
        val client = herdrClient ?: return
        val key = machine ?: "local"
        val doc = _ui.value.workspace.toDocumentForMachine(machine)
        val version = _ui.value.workspace.docVersions[key] ?: 0L
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val nextVer = client.docSet(doc, version, onMachine = machine)
                _ui.update { cur -> cur.copy(workspace = cur.workspace.copy(docVersions = cur.workspace.docVersions + (key to nextVer))) }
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
        if (herdrClient == null && sshConnection == null) return
        val cwd = _ui.value.workspace.terminals[address]?.cwd?.ifBlank { _ui.value.workspace.activeSpace()?.folder } ?: "."
        val machine = _ui.value.workspace.terminals[address]?.machine
        val agentApp = _ui.value.workspace.terminals[address]?.agentApp ?: "claude-code"
        viewModelScope.launch {
            val cmd = JsonlSessionReader.buildLocateLatestJsonlCommand(cwd)
            val rawJsonl = runCatching {
                herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)?.stdout
                    ?: sshConnection?.execCommand(cmd)?.stdout
                    ?: ""
            }.getOrDefault("")
            val parsed = JsonlSessionReader.parseJsonlTranscript(
                address = address,
                jsonl = rawJsonl,
                agentApp = agentApp,
                existing = _ui.value.chatSessions[address],
            )
            if (parsed != null) {
                _ui.update { cur -> cur.copy(chatSessions = cur.chatSessions + (address to parsed)) }
                toast("Synced ${parsed.messages.size} JSONL messages")
            }
        }
    }

    fun currentChatSession(address: String): AgentChatSession {
        _ui.value.chatSessions[address]?.let { return it }
        val rec = _ui.value.workspace.terminals[address]
        val emu = emulatorFor(address)
        return ChatSessionParser.parseFromTerminalSnapshot(
            address = address,
            lines = emu.screenLines(),
            agentApp = rec?.agentApp ?: "claude-code",
        )
    }

    fun sendChatMessage(address: String, text: String, attachments: List<String> = emptyList()) {
        val fullPayload = buildString {
            append(text.trim())
            if (attachments.isNotEmpty()) {
                append("\n")
                attachments.forEach { append("@").append(it).append(" ") }
            }
        }.trim()
        if (fullPayload.isEmpty()) return
        sendTerminalText(fullPayload + "\r", address)
        _ui.update { cur ->
            val existing = cur.chatSessions[address] ?: currentChatSession(address)
            val userMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.USER, text.trim(), attachments = attachments)
            cur.copy(chatSessions = cur.chatSessions + (address to existing.copy(messages = existing.messages + userMsg)))
        }
    }

    fun approveOrDenyAgent(address: String, approve: Boolean) {
        val session = _ui.value.chatSessions[address]
        val payload = if (approve) session?.pendingApproval?.approvePayload ?: "y\r" else session?.pendingApproval?.denyPayload ?: "n\r"
        sendTerminalText(payload, address)
        _ui.update { cur ->
            val nextSession = (cur.chatSessions[address] ?: currentChatSession(address)).copy(
                pendingApproval = null,
                messages = (cur.chatSessions[address]?.messages.orEmpty()) + ChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = ChatRole.SYSTEM,
                    text = if (approve) "✓ Approved by user" else "✗ Denied by user",
                ),
            )
            cur.copy(
                chatSessions = cur.chatSessions + (address to nextSession),
                toastMessage = if (approve) "Approved $address" else "Denied $address",
            )
        }
        pushHomeWidgetUpdate()
    }

    fun setPermissionMode(address: String, mode: PermissionMode) {
        sendTerminalBytes(KeyEncoder.encodeSpecialKey(SpecialKey.SHIFT_TAB), address)
        _ui.update { cur ->
            val existing = cur.chatSessions[address] ?: currentChatSession(address)
            cur.copy(chatSessions = cur.chatSessions + (address to existing.copy(permissionMode = mode)))
        }
    }

    fun setChatModel(address: String, model: String) {
        _ui.update { cur ->
            val existing = cur.chatSessions[address] ?: currentChatSession(address)
            cur.copy(chatSessions = cur.chatSessions + (address to existing.copy(modelName = model)))
        }
        toast("Model set to $model")
    }

    private fun updateDemoAgentStatus(address: String, statusWord: String) {
        _ui.update { cur ->
            val t = cur.workspace.terminals[address] ?: return@update cur
            val next = t.copy(statusWord = statusWord, statusMs = System.currentTimeMillis(), turn = t.turn + 1)
            val nextChat = cur.chatSessions[address]?.copy(pendingApproval = null)
            cur.copy(
                workspace = cur.workspace.copy(terminals = cur.workspace.terminals + (address to next)),
                chatSessions = if (nextChat != null) cur.chatSessions + (address to nextChat) else cur.chatSessions,
            )
        }
        pushHomeWidgetUpdate()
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
        val ws = _ui.value.workspace
        val agents = ws.sortedAgents()
        val blocked = agents.count { it.effectiveStatus() == AgentStatus.BLOCKED }
        val working = agents.count { it.effectiveStatus() == AgentStatus.WORKING }
        val done = agents.count { it.effectiveStatus() == AgentStatus.DONE }
        val hostLabel = when (val st = _ui.value.connectionStatus) {
            is ConnectionStatus.Connected -> st.host.name
            is ConnectionStatus.Connecting -> st.hostName
            is ConnectionStatus.Demo -> "Demo"
            is ConnectionStatus.Error -> "Offline"
        }
        AgentStatusWidgetProvider.pushUpdate(getApplication(), hostLabel, blocked, working, done)
    }

    // ---- NFC YubiKey PIV & SSH Agent Sign Approval -------------------------

    fun setPivAwaitingTap(awaiting: Boolean) {
        _ui.update { it.copy(pivAwaitingTap = awaiting) }
    }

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

    // ---- Host Gateway: Diff, Files/SFTP, Web Preview, Multiplexer Picker ---

    fun refreshDiff() {
        val cwd = _ui.value.workspace.activeSpace()?.folder ?: "."
        val machine = _ui.value.workspace.activeSpace()?.machine
        if (herdrClient == null && sshConnection == null) {
            _ui.update { it.copy(gateway = it.gateway.copy(diffFiles = DiffParser.parseUnifiedDiff(demoSeed.sampleDiff), diffLoading = false, diffError = null)) }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(gateway = it.gateway.copy(diffLoading = true, diffError = null)) }
            val result = runCatching {
                val raw = herdrClient?.machineExec("git diff", cwd = cwd, onMachine = machine)?.stdout
                    ?: sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} 2>/dev/null && git diff")?.stdout
                    ?: ""
                DiffParser.parseUnifiedDiff(raw)
            }
            _ui.update { cur ->
                result.fold(
                    onSuccess = { files -> cur.copy(gateway = cur.gateway.copy(diffFiles = files, diffLoading = false)) },
                    onFailure = { err -> cur.copy(gateway = cur.gateway.copy(diffLoading = false, diffError = err.message)) },
                )
            }
        }
    }

    fun refreshFiles(path: String = _ui.value.gateway.currentPath) {
        val conn = sshConnection
        if (conn == null) {
            val entries = demoSeed.sampleFiles[path] ?: demoSeed.sampleFiles["/srv/work/hc-android"].orEmpty()
            _ui.update { it.copy(gateway = it.gateway.copy(currentPath = path, files = entries, filesLoading = false, previewFilePath = null)) }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(gateway = it.gateway.copy(filesLoading = true, previewFilePath = null)) }
            val res = runCatching { conn.sftpList(path) }
            _ui.update { cur ->
                res.fold(
                    onSuccess = { list -> cur.copy(gateway = cur.gateway.copy(currentPath = path, files = list, filesLoading = false)) },
                    onFailure = { err -> cur.copy(gateway = cur.gateway.copy(filesLoading = false), toastMessage = "SFTP error: ${err.message}") },
                )
            }
        }
    }

    fun previewRemoteFile(entry: RemoteFileEntry) {
        if (entry.isDirectory) { refreshFiles(entry.fullPath); return }
        val conn = sshConnection
        if (conn == null) {
            val text = demoSeed.sampleFileContents[entry.fullPath]
                ?: "// Preview of ${entry.fullPath}\n// Connect an SSH/Herdr host to read live remote files."
            _ui.update { it.copy(gateway = it.gateway.copy(previewFilePath = entry.fullPath, previewFileContent = text)) }
            return
        }
        viewModelScope.launch {
            val content = runCatching { conn.sftpReadText(entry.fullPath) }.getOrElse { "Failed to read file: ${it.message}" }
            _ui.update { it.copy(gateway = it.gateway.copy(previewFilePath = entry.fullPath, previewFileContent = content)) }
        }
    }

    fun closeFilePreview() = _ui.update { it.copy(gateway = it.gateway.copy(previewFilePath = null, previewFileContent = null)) }

    fun uploadFileBytes(fileName: String, bytes: ByteArray, insertIntoTerminal: Boolean = true) {
        viewModelScope.launch {
            val address = _ui.value.workspace.focusedTerminalAddress()
            val uploadedPath = when {
                herdrClient != null && address != null -> runCatching { herdrClient!!.terminalPut(address, fileName, bytes) }.getOrNull()
                sshConnection != null -> runCatching {
                    sshConnection!!.sftpUploadBytes("${_ui.value.gateway.currentPath.trimEnd('/')}/$fileName", bytes)
                }.getOrNull()
                else -> "/tmp/demo-uploads/$fileName"
            }
            if (uploadedPath != null) {
                if (insertIntoTerminal) sendTerminalText("$uploadedPath ", address)
                toast("Uploaded to $uploadedPath")
                refreshFiles()
            } else toast("Upload failed")
        }
    }

    fun startPortForward(remotePort: Int, localPort: Int = 0) {
        val conn = sshConnection
        if (conn == null) {
            _ui.update { it.copy(gateway = it.gateway.copy(webPreviewUrl = "http://127.0.0.1:$remotePort"), toastMessage = "Demo preview pointed to :$remotePort") }
            return
        }
        viewModelScope.launch {
            runCatching { conn.startLocalPortForward(localPort, "127.0.0.1", remotePort) }
                .onSuccess { fwd ->
                    _ui.update { cur ->
                        cur.copy(
                            gateway = cur.gateway.copy(activeForwards = conn.listActiveForwards(), webPreviewUrl = "http://127.0.0.1:${fwd.localPort}"),
                            toastMessage = "Forwarding 127.0.0.1:${fwd.localPort} → :${fwd.remotePort}",
                        )
                    }
                }
                .onFailure { toast("Port forward failed: ${it.message}") }
        }
    }

    fun stopPortForward(localPort: Int) {
        val conn = sshConnection ?: return
        viewModelScope.launch {
            conn.stopLocalPortForward(localPort)
            _ui.update { it.copy(gateway = it.gateway.copy(activeForwards = conn.listActiveForwards())) }
        }
    }

    fun setWebPreviewUrl(url: String) = _ui.update { it.copy(gateway = it.gateway.copy(webPreviewUrl = url)) }

    fun discoverRemoteMultiplexers() {
        val conn = sshConnection
        if (conn == null) {
            _ui.update {
                it.copy(
                    gateway = it.gateway.copy(
                        remoteSessions = listOf(
                            RemoteSessionCandidate("herdr", "default", "herdr-core 0.2.0 · 5 live terminals", 1, 3),
                            RemoteSessionCandidate("tmux", "main", "3 win · attached", 1, 3),
                        )
                    ),
                    showMultiplexerSheet = true,
                )
            }
            return
        }
        viewModelScope.launch {
            val sessions = runCatching { conn.discoverMultiplexerSessions() }.getOrDefault(emptyList())
            _ui.update { it.copy(gateway = it.gateway.copy(remoteSessions = sessions), showMultiplexerSheet = true) }
        }
    }

    fun attachDiscoveredSession(candidate: RemoteSessionCandidate) {
        _ui.update { it.copy(showMultiplexerSheet = false) }
        val activeHost = (ui.value.connectionStatus as? ConnectionStatus.Connected)?.host ?: return
        val nextHost = if (candidate.kind == "tmux") {
            activeHost.copy(transport = TransportMode.TMUX, tmuxSession = candidate.name)
        } else {
            activeHost.copy(transport = TransportMode.HERDR_CORE, herdrSession = candidate.name)
        }
        connectHost(nextHost)
    }

    // ---- Hosts, Keys, Bonjour LAN Scan, QR URI Import ----------------------

    fun saveHost(host: HostProfile) {
        _ui.update { cur ->
            val exists = cur.hosts.any { it.id == host.id }
            cur.copy(hosts = if (exists) cur.hosts.map { if (it.id == host.id) host else it } else cur.hosts + host)
        }
        persistVault()
        toast("Saved host ${host.name}")
    }

    fun deleteHost(hostId: String) {
        _ui.update { cur -> cur.copy(hosts = cur.hosts.filterNot { it.id == hostId }) }
        persistVault()
    }

    fun importHostFromUri(rawUri: String): Boolean {
        val parsed = HostUriParser.parse(rawUri) ?: return false
        saveHost(parsed)
        return true
    }

    fun generateSshKey(name: String, algorithm: String = "ED25519") {
        viewModelScope.launch(Dispatchers.Default) {
            val record = EncryptedKeyStore.generateKeyPair(name.ifBlank { "hc-${algorithm.lowercase()}" }, algorithm)
            _ui.update { cur -> cur.copy(sshKeys = cur.sshKeys + record) }
            persistVault()
            toast("Generated ${record.algorithm} key ${record.name}")
        }
    }

    fun importSshKey(name: String, privateKeyPem: String, publicKey: String) {
        val fp = EncryptedKeyStore.computeOpenSshSha256(publicKey.toByteArray())
        val rec = SshKeyRecord(
            name = name.ifBlank { "imported-key" },
            algorithm = if (privateKeyPem.contains("RSA")) "RSA" else "ED25519",
            publicKeyOpenSsh = publicKey.trim(),
            privateKeyPem = privateKeyPem.trim(),
            fingerprintSha256 = fp,
        )
        _ui.update { cur -> cur.copy(sshKeys = cur.sshKeys + rec) }
        persistVault()
        toast("Imported SSH key ${rec.name}")
    }

    fun deleteSshKey(keyId: String) {
        _ui.update { cur -> cur.copy(sshKeys = cur.sshKeys.filterNot { it.id == keyId }) }
        persistVault()
    }

    fun removeKnownHost(hostPort: String) {
        _ui.update { cur -> cur.copy(knownHosts = cur.knownHosts.filterNot { it.hostPort == hostPort }) }
        persistVault()
    }

    fun toggleBonjourLanScan() {
        if (_ui.value.isScanningLan) {
            lanScanJob?.cancel(); lanScanJob = null
            _ui.update { it.copy(isScanningLan = false) }
            return
        }
        _ui.update { it.copy(isScanningLan = true, bonjourServers = emptyList()) }
        lanScanJob = viewModelScope.launch {
            bonjour.discover().collect { list -> _ui.update { it.copy(bonjourServers = list) } }
        }
    }

    private fun updateHostLastConnected(hostId: String) {
        val now = System.currentTimeMillis()
        _ui.update { cur -> cur.copy(hosts = cur.hosts.map { if (it.id == hostId) it.copy(lastConnectedMs = now) else it }) }
        persistVault()
    }

    // ---- Voice Dictation, Shortcuts, Settings & Navigation -----------------

    fun commitDictationTranscript(rawText: String, sendEnter: Boolean = false) {
        val finalText = DictationEngine.applyReplacements(rawText, settings.value.dictationReplacements)
        val addr = _ui.value.workspace.focusedTerminalAddress()
        if (_ui.value.viewportMode == ViewportMode.CHAT && addr != null && sendEnter) {
            sendChatMessage(addr, finalText)
        } else {
            sendTerminalText(if (sendEnter) "$finalText\r" else finalText, addr)
        }
        val rec = TranscriptionRecord(UUID.randomUUID().toString(), rawText, finalText, System.currentTimeMillis(), addr)
        updateSettings { it.copy(transcriptions = listOf(rec) + it.transcriptions) }
        _ui.update { it.copy(showDictationSheet = false, toastMessage = "Dictated: $finalText") }
    }

    fun addShortcut(shortcut: TerminalShortcut) {
        updateSettings { it.copy(shortcuts = it.shortcuts + shortcut) }
        toast("Added shortcut ${shortcut.label}")
    }

    fun deleteShortcut(id: String) = updateSettings { it.copy(shortcuts = it.shortcuts.filterNot { s -> s.id == id }) }

    fun addDictationReplacement(spoken: String, replacement: String) {
        val rule = DictationReplacement(UUID.randomUUID().toString(), spoken.trim(), replacement.trim())
        updateSettings { it.copy(dictationReplacements = it.dictationReplacements + rule) }
    }

    fun deleteDictationReplacement(id: String) =
        updateSettings { it.copy(dictationReplacements = it.dictationReplacements.filterNot { r -> r.id == id }) }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepo.update(transform) }
    }

    fun stageDiffFile(path: String) {
        val cwd = _ui.value.workspace.activeSpace()?.folder ?: "."
        val machine = _ui.value.workspace.activeSpace()?.machine
        if (herdrClient != null || sshConnection != null) {
            viewModelScope.launch {
                val cmd = "git add -- ${SshConnection.shellEscape(path)}"
                runCatching {
                    herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)
                        ?: sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} && $cmd")
                }
                refreshDiff()
            }
        }
        _ui.update { cur ->
            val already = path in cur.gateway.stagedDiffPaths
            val next = if (already) cur.gateway.stagedDiffPaths - path else cur.gateway.stagedDiffPaths + path
            cur.copy(
                gateway = cur.gateway.copy(stagedDiffPaths = next),
                toastMessage = if (already) "Unstaged $path" else "Staged $path",
            )
        }
    }

    fun discardDiffFile(path: String) {
        val cwd = _ui.value.workspace.activeSpace()?.folder ?: "."
        val machine = _ui.value.workspace.activeSpace()?.machine
        if (herdrClient != null || sshConnection != null) {
            viewModelScope.launch {
                val cmd = "git checkout -- ${SshConnection.shellEscape(path)}"
                runCatching {
                    herdrClient?.machineExec(cmd, cwd = cwd, onMachine = machine)
                        ?: sshConnection?.execCommand("cd ${SshConnection.shellEscape(cwd)} && $cmd")
                }
                refreshDiff()
            }
        }
        _ui.update { cur ->
            cur.copy(
                gateway = cur.gateway.copy(
                    diffFiles = cur.gateway.diffFiles.filterNot { it.path == path },
                    discardedDiffPaths = cur.gateway.discardedDiffPaths + path,
                ),
                toastMessage = "Discarded changes in $path",
            )
        }
    }

    fun navigate(destination: AppDestination) {
        if (destination == AppDestination.INBOX) {
            _ui.update { it.copy(destination = AppDestination.HOME, homePageIndex = 1) }
            return
        }
        _ui.update { it.copy(destination = destination) }
        if (destination == AppDestination.DIFF) refreshDiff()
        if (destination == AppDestination.FILES && _ui.value.gateway.files.isEmpty()) refreshFiles()
    }

    fun setShowCommandPalette(show: Boolean) = _ui.update { it.copy(showCommandPalette = show) }
    fun setShowShortcutsSheet(show: Boolean) = _ui.update { it.copy(showShortcutsSheet = show) }
    fun setShowDictationSheet(show: Boolean) = _ui.update { it.copy(showDictationSheet = show) }
    fun setShowCopyScreenSheet(show: Boolean) = _ui.update { it.copy(showCopyScreenSheet = show) }
    fun setShowMultiplexerSheet(show: Boolean) = _ui.update { it.copy(showMultiplexerSheet = show) }
    fun setShowRuneDrawOverlay(show: Boolean) = _ui.update { it.copy(showRuneDrawOverlay = show) }
    fun setShowZenRing(show: Boolean) = _ui.update { it.copy(showZenRing = show) }
    fun setShowHistorySheet(show: Boolean) = _ui.update { it.copy(showHistorySheet = show) }
    fun setShowJumpToSheet(show: Boolean) = _ui.update { it.copy(showJumpToSheet = show) }

    fun toast(msg: String) = _ui.update { it.copy(toastMessage = msg) }
    fun clearToast() = _ui.update { it.copy(toastMessage = null) }

    private fun bumpTerminalRevision() = _ui.update { it.copy(terminalRevision = it.terminalRevision + 1) }

    override fun onCleared() {
        super.onCleared()
        roamingMonitor.stop()
        lanScanJob?.cancel()
        whisperEngine.close()
        disconnectTransportOnly()
        emulators.values.forEach { it.close() }
    }
}
