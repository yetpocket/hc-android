package dev.herdr.core.herdr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream

/**
 * Herdr attention priority (matches herdr-app/src/model.rs & hctui):
 *   BLOCKED (4) > DONE (3) > WORKING (2) > IDLE (1) > NONE (0)
 */
enum class AgentStatus(val wireWord: String, val priority: Int) {
    BLOCKED("blocked", 4),
    DONE("done", 3),
    WORKING("working", 2),
    IDLE("idle", 1),
    NONE("", 0);

    companion object {
        fun fromWord(word: String?): AgentStatus = when (word?.lowercase()) {
            "blocked", "error", "needs_approval" -> BLOCKED
            "done", "completed" -> DONE
            "working", "running", "busy" -> WORKING
            "idle", "waiting" -> IDLE
            else -> NONE
        }
    }
}

data class TerminalRecord(
    val address: String,
    val state: String,
    val cwd: String = "",
    val title: String = "",
    val command: String = "",
    val parent: String? = null,
    val machine: String? = null,
    val kept: Boolean = false,
    val statusWord: String? = null,
    val agentApp: String? = null,
    val statusMs: Long = 0L,
    val turn: Long = 0L,
    val labels: Map<String, String> = emptyMap(),
) {
    val isLive: Boolean get() = state == "live"
    val seenTurn: Long? get() = labels["herdr.seen"]?.toLongOrNull()
    val pinned: Boolean get() = labels["herdr.pinned"] == "true" || labels["hctui.pinned"] == "true"
    val taskGoal: String?
        get() = labels["herdr.note.goal"]
            ?: labels["hctui.goal"]
            ?: labels["herdr.goal"]
    val taskSummary: String?
        get() = labels["herdr.note.summary"]
            ?: labels["herdr.summary"]

    fun effectiveStatus(): AgentStatus {
        val raw = AgentStatus.fromWord(statusWord)
        if (raw == AgentStatus.DONE && seenTurn != null && seenTurn!! >= turn && turn > 0L) {
            return AgentStatus.IDLE
        }
        return raw
    }

    fun isRecentlyFinished(nowMs: Long): Boolean {
        val eff = effectiveStatus()
        val twoHoursMs = 2L * 60L * 60L * 1000L
        return (eff == AgentStatus.DONE || (eff == AgentStatus.IDLE && turn > 0L)) &&
            statusMs > 0L &&
            (nowMs - statusMs) in 0L..twoHoursMs
    }
}

data class MachineInfo(
    val name: String,
    val id: String = name,
    val host: String = "",
    val state: String = "connected",
    val keepsRunningAfterLogout: Boolean? = null,
    val logoutLingerUser: String? = null,
)

data class TabState(
    val id: String,
    val name: String,
    val root: HerdrDocument.LayoutNode,
    val focusedPaneId: String?,
    val zoomedPaneId: String? = null,
    val settledAtMs: Long? = null,
) {
    fun addresses(): List<String> = root.allPanes().map { it.terminal }.filter { it.isNotEmpty() }

    fun displayName(indexInSpace: Int): String = name.ifBlank { (indexInSpace + 1).toString() }

    fun focusedPane(): HerdrDocument.Pane? =
        focusedPaneId?.let { root.findPane(it) } ?: root.allPanes().firstOrNull()
}

data class SpaceState(
    val id: String,
    val name: String,
    val folder: String,
    val machine: String? = null,
    val branch: String? = null,
    val isWorktree: Boolean = false,
    val tabs: List<TabState> = emptyList(),
    val activeTabId: String? = null,
) {
    fun activeTab(): TabState? =
        tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    fun displayName(): String = name.ifBlank { HerdrWorkspace.folderName(folder) }

    fun allAddresses(): List<String> = tabs.flatMap { it.addresses() }
}

data class ClosedSpaceRecord(
    val name: String,
    val folder: String,
    val machine: String? = null,
)

/**
 * Full Herdr client workspace model aligned with herdr-app & hctui.
 */
data class HerdrWorkspace(
    val spaces: List<SpaceState> = emptyList(),
    val activeSpaceId: String? = null,
    val terminals: Map<String, TerminalRecord> = emptyMap(),
    val machines: List<MachineInfo> = emptyList(),
    val recentClosedSpaces: List<ClosedSpaceRecord> = emptyList(),
    val peekTerminalAddress: String? = null,
    val docVersions: Map<String, Long> = emptyMap(),
) {
    fun activeSpace(): SpaceState? =
        spaces.firstOrNull { it.id == activeSpaceId } ?: spaces.firstOrNull()

    fun activeTab(): TabState? = activeSpace()?.activeTab()

    fun focusedPane(): HerdrDocument.Pane? = activeTab()?.focusedPane()

    fun focusedTerminalAddress(): String? =
        peekTerminalAddress ?: focusedPane()?.terminal?.takeIf { it.isNotEmpty() }

    fun rollupStatus(addresses: Collection<String>): AgentStatus =
        addresses.mapNotNull { terminals[it]?.effectiveStatus() }
            .maxByOrNull { it.priority }
            ?: AgentStatus.NONE

    fun spaceStatus(space: SpaceState): AgentStatus = rollupStatus(space.allAddresses())

    fun tabStatus(tab: TabState): AgentStatus = rollupStatus(tab.addresses())

    /**
     * All agent terminals sorted by Herdr attention priority:
     * pinned first within group, then Blocked > Working > Done > Recently > Idle, most recent first.
     */
    fun sortedAgents(): List<TerminalRecord> =
        terminals.values
            .filter { it.isLive && (it.statusWord != null || it.agentApp != null || it.taskGoal != null) }
            .sortedWith(
                compareByDescending<TerminalRecord> { it.effectiveStatus().priority }
                    .thenByDescending { it.pinned }
                    .thenByDescending { it.statusMs }
                    .thenBy { it.address }
            )

    fun inboxAgents(): List<TerminalRecord> =
        sortedAgents().filter {
            val st = it.effectiveStatus()
            st == AgentStatus.BLOCKED || st == AgentStatus.DONE
        }

    fun selectSpace(spaceId: String): HerdrWorkspace =
        copy(activeSpaceId = spaceId, peekTerminalAddress = null)

    fun selectTab(tabId: String): HerdrWorkspace {
        val owner = spaces.firstOrNull { s -> s.tabs.any { it.id == tabId } } ?: return this
        val updatedSpaces = spaces.map { s ->
            if (s.id == owner.id) {
                s.copy(
                    activeTabId = tabId,
                    tabs = s.tabs.map { t -> if (t.id == tabId) t.copy(settledAtMs = null) else t },
                )
            } else s
        }
        return copy(spaces = updatedSpaces, activeSpaceId = owner.id, peekTerminalAddress = null)
    }

    fun focusTerminal(address: String): HerdrWorkspace {
        for (space in spaces) {
            for (tab in space.tabs) {
                val pane = tab.root.findPaneByTerminal(address)
                if (pane != null) {
                    val updatedSpaces = spaces.map { s ->
                        if (s.id != space.id) s
                        else s.copy(
                            activeTabId = tab.id,
                            tabs = s.tabs.map { t ->
                                if (t.id != tab.id) t
                                else t.copy(
                                    focusedPaneId = pane.id,
                                    zoomedPaneId = if (t.zoomedPaneId != null) pane.id else null,
                                    settledAtMs = null,
                                )
                            }
                        )
                    }
                    return copy(spaces = updatedSpaces, activeSpaceId = space.id, peekTerminalAddress = null)
                }
            }
        }
        // Worker without a pane opens in Peek (matching herdr-app!)
        return copy(peekTerminalAddress = address)
    }

    fun toggleZoom(paneId: String? = focusedPane()?.id): HerdrWorkspace {
        val space = activeSpace() ?: return this
        val tab = space.activeTab() ?: return this
        val target = paneId ?: return this
        val nextZoom = if (tab.zoomedPaneId == target) null else target
        return updateTab(space.id, tab.id) { it.copy(zoomedPaneId = nextZoom, focusedPaneId = target) }
    }

    fun splitFocusedPane(axis: HerdrDocument.Axis, newTerminalAddress: String, newPaneId: String, newSplitId: String): HerdrWorkspace {
        val space = activeSpace() ?: return this
        val tab = space.activeTab() ?: return this
        val targetPane = tab.focusedPane() ?: return this
        val newPane = HerdrDocument.Pane(id = newPaneId, terminal = newTerminalAddress)
        val nextRoot = tab.root.splitPane(targetPane.id, axis, newPane, newSplitId)
        return updateTab(space.id, tab.id) {
            it.copy(root = nextRoot, focusedPaneId = newPaneId, zoomedPaneId = null)
        }
    }

    fun closePane(paneId: String): HerdrWorkspace {
        val ownerSpace = spaces.firstOrNull { s -> s.tabs.any { it.root.findPane(paneId) != null } } ?: return this
        val ownerTab = ownerSpace.tabs.first { it.root.findPane(paneId) != null }
        val nextRoot = ownerTab.root.removePane(paneId)
        if (nextRoot == null) {
            return closeTab(ownerTab.id)
        }
        val nextFocus = if (ownerTab.focusedPaneId == paneId) nextRoot.allPanes().firstOrNull()?.id else ownerTab.focusedPaneId
        val nextZoom = if (ownerTab.zoomedPaneId == paneId) null else ownerTab.zoomedPaneId
        return updateTab(ownerSpace.id, ownerTab.id) {
            it.copy(root = nextRoot, focusedPaneId = nextFocus, zoomedPaneId = nextZoom)
        }
    }

    fun closeTab(tabId: String): HerdrWorkspace {
        val owner = spaces.firstOrNull { s -> s.tabs.any { it.id == tabId } } ?: return this
        val remainingTabs = owner.tabs.filterNot { it.id == tabId }
        if (remainingTabs.isEmpty()) {
            return closeSpace(owner.id)
        }
        val nextActive = if (owner.activeTabId == tabId) remainingTabs.first().id else owner.activeTabId
        return copy(spaces = spaces.map { s ->
            if (s.id == owner.id) s.copy(tabs = remainingTabs, activeTabId = nextActive) else s
        })
    }

    fun closeSpace(spaceId: String): HerdrWorkspace {
        val target = spaces.firstOrNull { it.id == spaceId } ?: return this
        val remaining = spaces.filterNot { it.id == spaceId }
        val nextActive = if (activeSpaceId == spaceId) remaining.firstOrNull()?.id else activeSpaceId
        val closedEntry = ClosedSpaceRecord(target.displayName(), target.folder, target.machine)
        val updatedRecent = (listOf(closedEntry) + recentClosedSpaces.filterNot { it.folder == target.folder && it.machine == target.machine }).take(12)
        return copy(spaces = remaining, activeSpaceId = nextActive, recentClosedSpaces = updatedRecent)
    }

    fun settleTab(tabId: String, nowMs: Long = System.currentTimeMillis()): HerdrWorkspace {
        val owner = spaces.firstOrNull { s -> s.tabs.any { it.id == tabId } } ?: return this
        val updatedTabs = owner.tabs.map { if (it.id == tabId) it.copy(settledAtMs = nowMs) else it }
        val nextActive = if (owner.activeTabId == tabId) {
            updatedTabs.firstOrNull { it.settledAtMs == null }?.id ?: owner.activeTabId
        } else owner.activeTabId
        return copy(spaces = spaces.map { if (it.id == owner.id) it.copy(tabs = updatedTabs, activeTabId = nextActive) else it })
    }

    fun unsettleTab(tabId: String): HerdrWorkspace {
        val owner = spaces.firstOrNull { s -> s.tabs.any { it.id == tabId } } ?: return this
        return updateTab(owner.id, tabId) { it.copy(settledAtMs = null) }
    }

    fun renameSpace(spaceId: String, newName: String): HerdrWorkspace =
        copy(spaces = spaces.map { if (it.id == spaceId) it.copy(name = newName) else it })

    fun renameTab(tabId: String, newName: String): HerdrWorkspace {
        val owner = spaces.firstOrNull { s -> s.tabs.any { it.id == tabId } } ?: return this
        return updateTab(owner.id, tabId) { it.copy(name = newName) }
    }

    fun toDocumentForMachine(machine: String?): HerdrDocument.Document {
        val docSpaces = spaces.filter { it.machine == machine }.map { space ->
            HerdrDocument.DocSpace(
                id = HerdrDocument.localId(space.id, machine),
                name = space.name,
                folder = space.folder,
                tabs = space.tabs.map { tab ->
                    HerdrDocument.DocTab(
                        id = HerdrDocument.localId(tab.id, machine),
                        name = tab.name,
                        root = HerdrDocument.nodeToJson(tab.root, machine),
                    )
                }
            )
        }
        return HerdrDocument.Document(docSpaces)
    }

    private fun updateTab(spaceId: String, tabId: String, transform: (TabState) -> TabState): HerdrWorkspace =
        copy(spaces = spaces.map { s ->
            if (s.id != spaceId) s
            else s.copy(tabs = s.tabs.map { t -> if (t.id == tabId) transform(t) else t })
        })

    companion object {
        fun fromDocument(
            doc: HerdrDocument.Document,
            machine: String? = null,
            existing: HerdrWorkspace = HerdrWorkspace(),
        ): List<SpaceState> {
            val seenSpaces = HashSet<String>()
            val out = mutableListOf<SpaceState>()
            for (s in doc.spaces) {
                val localSpaceId = HerdrDocument.localId(s.id, machine)
                if (localSpaceId.isNotEmpty() && !seenSpaces.add(localSpaceId)) continue
                val qualifiedSpaceId = HerdrDocument.qualify(localSpaceId, machine)
                val prevSpace = existing.spaces.firstOrNull { it.id == qualifiedSpaceId }

                val seenTabs = HashSet<String>()
                val tabs = mutableListOf<TabState>()
                for (t in s.tabs) {
                    val localTabId = HerdrDocument.localId(t.id, machine)
                    if (localTabId.isNotEmpty() && !seenTabs.add(localTabId)) continue
                    val qualifiedTabId = HerdrDocument.qualify(localTabId, machine)
                    val prevTab = prevSpace?.tabs?.firstOrNull { it.id == qualifiedTabId }
                    val root = HerdrDocument.nodeFromJson(t.root, machine)
                    val focused = prevTab?.focusedPaneId?.takeIf { root.findPane(it) != null }
                        ?: root.allPanes().firstOrNull()?.id
                    tabs += TabState(
                        id = qualifiedTabId,
                        name = t.name,
                        root = root,
                        focusedPaneId = focused,
                        zoomedPaneId = prevTab?.zoomedPaneId?.takeIf { root.findPane(it) != null },
                        settledAtMs = prevTab?.settledAtMs,
                    )
                }
                val activeTab = prevSpace?.activeTabId?.takeIf { id -> tabs.any { it.id == id } }
                    ?: tabs.firstOrNull()?.id
                out += SpaceState(
                    id = qualifiedSpaceId,
                    name = s.name,
                    folder = s.folder,
                    machine = machine,
                    tabs = tabs,
                    activeTabId = activeTab,
                )
            }
            return out
        }

        fun folderName(path: String, home: String = ""): String {
            val trimmed = path.trimEnd('/', '\\')
            val homeTrimmed = home.trimEnd('/', '\\')
            if (path.isEmpty() || (homeTrimmed.isNotEmpty() && trimmed == homeTrimmed)) return "~"
            if (trimmed.isEmpty()) return path.take(1)
            return trimmed.split('/', '\\').lastOrNull { it.isNotEmpty() } ?: trimmed
        }
    }
}

/**
 * Incremental NDJSON event stream accumulator for `events.subscribe` (mirrors herdr-app/src/hc.rs EventLines).
 */
class EventLines(
    snapshot: JsonObject,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    data class Delta(
        val docsChanged: Boolean = false,
        val terminalsChanged: Boolean = false,
        val machinesChanged: Boolean = false,
    )

    private val pending = ByteArrayOutputStream()
    private val terminalsByAddress = LinkedHashMap<String, TerminalRecord>()
    var seq: Long = snapshot["seq"]?.jsonPrimitive?.longOrNull ?: 0L
        private set

    init {
        (snapshot["terminals"] as? JsonArray)?.forEach { el ->
            parseTerminalRecord(el)?.let { terminalsByAddress[it.address] = it }
        }
    }

    fun currentTerminals(): Map<String, TerminalRecord> = LinkedHashMap(terminalsByAddress)

    fun pushBytes(bytes: ByteArray): Delta {
        pending.write(bytes)
        val raw = pending.toByteArray()
        var docs = false
        var terminals = false
        var machines = false
        var start = 0
        for (i in raw.indices) {
            if (raw[i] == '\n'.code.toByte()) {
                val line = String(raw, start, i - start, Charsets.UTF_8).trim()
                start = i + 1
                if (line.isNotEmpty()) {
                    val d = applyLine(line)
                    docs = docs || d.docsChanged
                    terminals = terminals || d.terminalsChanged
                    machines = machines || d.machinesChanged
                }
            }
        }
        pending.reset()
        if (start < raw.size) {
            pending.write(raw, start, raw.size - start)
        }
        return Delta(docsChanged = docs, terminalsChanged = terminals, machinesChanged = machines)
    }

    private fun applyLine(line: String): Delta {
        val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return Delta()
        val method = obj["method"]?.jsonPrimitive?.contentOrNull ?: return Delta()
        val params = obj["params"] as? JsonObject ?: return Delta()
        val eventSeq = params["seq"]?.jsonPrimitive?.longOrNull
        if (eventSeq != null && eventSeq <= seq) return Delta()
        if (eventSeq != null) seq = eventSeq

        return when (method) {
            "terminal.started", "terminal.updated", "terminal.status", "terminal.label", "terminal.exited" -> {
                val rec = (params["terminal"] ?: params).let { parseTerminalRecord(it) }
                if (rec != null) {
                    val merged = mergeRecord(terminalsByAddress[rec.address], rec)
                    terminalsByAddress[rec.address] = merged
                    Delta(terminalsChanged = true)
                } else {
                    Delta()
                }
            }
            "terminal.removed" -> {
                val addr = params["address"]?.jsonPrimitive?.contentOrNull
                    ?: params["terminal"]?.jsonPrimitive?.contentOrNull
                if (addr != null) {
                    terminalsByAddress.remove(addr)
                    Delta(terminalsChanged = true)
                } else Delta()
            }
            "doc.changed", "doc.updated" -> Delta(docsChanged = true)
            "machine.changed", "machine.connected", "machine.disconnected" -> Delta(machinesChanged = true)
            "events.resync", "events.missed" -> Delta(docsChanged = true, terminalsChanged = true, machinesChanged = true)
            else -> Delta()
        }
    }

    private fun mergeRecord(old: TerminalRecord?, next: TerminalRecord): TerminalRecord {
        if (old == null) return next
        return next.copy(
            cwd = next.cwd.ifEmpty { old.cwd },
            title = next.title.ifEmpty { old.title },
            command = next.command.ifEmpty { old.command },
            parent = next.parent ?: old.parent,
            labels = if (next.labels.isEmpty()) old.labels else old.labels + next.labels,
        )
    }

    companion object {
        fun parseTerminalRecord(el: JsonElement): TerminalRecord? {
            val obj = el as? JsonObject ?: return null
            val address = obj["address"]?.jsonPrimitive?.contentOrNull
                ?: obj["id"]?.jsonPrimitive?.contentOrNull
                ?: return null
            val statusEl = obj["status"]
            val statusWord = when (statusEl) {
                is JsonObject -> statusEl["state"]?.jsonPrimitive?.contentOrNull
                else -> statusEl?.jsonPrimitive?.contentOrNull
            }
            val agentApp = (statusEl as? JsonObject)?.get("app")?.jsonPrimitive?.contentOrNull
                ?: obj["app"]?.jsonPrimitive?.contentOrNull
            val labels = (obj["labels"] as? JsonObject)?.mapNotNull { (k, v) ->
                v.jsonPrimitive.contentOrNull?.let { k to it }
            }?.toMap().orEmpty()
            val machine = address.substringBefore('/', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
            return TerminalRecord(
                address = address,
                state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "live",
                cwd = obj["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                command = obj["command"]?.jsonPrimitive?.contentOrNull
                    ?: (obj["argv"] as? JsonArray)?.joinToString(" ") { it.jsonPrimitive.contentOrNull.orEmpty() }
                    ?: "",
                parent = obj["parent"]?.jsonPrimitive?.contentOrNull,
                machine = machine,
                kept = obj["keep"]?.jsonPrimitive?.booleanOrNull ?: false,
                statusWord = statusWord,
                agentApp = agentApp,
                statusMs = obj["status_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
                turn = obj["turn"]?.jsonPrimitive?.longOrNull ?: 0L,
                labels = labels,
            )
        }
    }
}
