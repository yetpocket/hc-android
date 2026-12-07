package dev.herdr.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.herdr.SpaceState
import dev.herdr.core.herdr.TerminalRecord

private enum class SidebarTab { SPACES, AGENTS }

/**
 * Herdr-App (`hcapp`) & `hctui` aligned workspace navigation drawer:
 * - Dual-tab switcher: **Spaces** (machine-grouped, worktree-indented, expandable tabs, `+` new space)
 *   and **Agents** (priority-sorted: Blocked > Working > Done > Recently > Idle, task notes, pin, delete idle, peek).
 * - Quick links to Inbox, Hosts, SSH Keys, Diff, Files, Web Preview, and Settings.
 */
@Composable
fun WorkspaceDrawerContent(
    workspace: HerdrWorkspace,
    connectionStatus: ConnectionStatus,
    currentDestination: AppDestination,
    inboxCount: Int,
    onSelectSpace: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onFocusTerminal: (String) -> Unit,
    onNewSpace: (name: String, folder: String, machine: String?) -> Unit,
    onNewTab: () -> Unit,
    onTogglePin: (String) -> Unit,
    onSetGoal: (String, String) -> Unit,
    onKillIdleAgent: (String) -> Unit,
    onOpenMultiplexerPicker: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    var tab by remember { mutableStateOf(SidebarTab.SPACES) }
    var showNewSpaceDialog by remember { mutableStateOf(false) }
    var goalDialogTarget by remember { mutableStateOf<TerminalRecord?>(null) }

    ModalDrawerSheet(
        modifier = Modifier.width(310.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxHeight()) {
            // Header with connection badge
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "▤ Herdr",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Surface(
                        onClick = { onNavigate(AppDestination.HOSTS); onCloseDrawer() },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    ) {
                        Text(
                            text = when (connectionStatus) {
                                is ConnectionStatus.Demo -> "Demo"
                                is ConnectionStatus.Connecting -> "Connecting…"
                                is ConnectionStatus.Connected -> connectionStatus.host.name
                                is ConnectionStatus.Error -> "Offline"
                            },
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (connectionStatus) {
                        is ConnectionStatus.Demo -> "Local Interactive Demo · Tap host pill to connect"
                        is ConnectionStatus.Connecting -> connectionStatus.detail
                        is ConnectionStatus.Connected -> connectionStatus.detail
                        is ConnectionStatus.Error -> connectionStatus.message
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Spaces | Agents segmented toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val agentsCount = workspace.sortedAgents().size
                SegmentButton(
                    label = "Spaces (${workspace.spaces.size})",
                    selected = tab == SidebarTab.SPACES,
                    modifier = Modifier.weight(1f),
                    onClick = { tab = SidebarTab.SPACES },
                )
                SegmentButton(
                    label = "Agents ($agentsCount)",
                    selected = tab == SidebarTab.AGENTS,
                    modifier = Modifier.weight(1f),
                    onClick = { tab = SidebarTab.AGENTS },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Main scrollable list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (tab == SidebarTab.SPACES) {
                    val grouped = workspace.spaces.groupBy { it.machine ?: "This machine" }
                    grouped.forEach { (machineLabel, machineSpaces) ->
                        item(key = "hdr-$machineLabel") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "▤ $machineLabel",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "+ Space",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { showNewSpaceDialog = true },
                                )
                            }
                        }
                        items(machineSpaces, key = { it.id }) { space ->
                            SpaceRow(
                                space = space,
                                isActive = space.id == workspace.activeSpaceId && currentDestination == AppDestination.WORKSPACE,
                                workspace = workspace,
                                onSelectSpace = { onSelectSpace(space.id); onCloseDrawer() },
                                onSelectTab = { tabId -> onSelectTab(tabId); onCloseDrawer() },
                                onNewTab = { onSelectSpace(space.id); onNewTab() },
                            )
                        }
                    }

                    if (workspace.recentClosedSpaces.isNotEmpty()) {
                        item {
                            Text(
                                text = "RECENTLY CLOSED",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        items(workspace.recentClosedSpaces.take(4)) { closed ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        onNewSpace(closed.name, closed.folder, closed.machine)
                                        onCloseDrawer()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("↺ ${closed.name}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Reopen", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                } else {
                    val agents = workspace.sortedAgents()
                    if (agents.isEmpty()) {
                        item {
                            Text(
                                text = "No coding agents detected yet. Launch Claude Code, Codex, OpenCode, or Pi inside a Herdr terminal.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        items(agents, key = { it.address }) { agent ->
                            AgentSidebarRow(
                                agent = agent,
                                onClick = { onFocusTerminal(agent.address); onCloseDrawer() },
                                onPin = { onTogglePin(agent.address) },
                                onEditGoal = { goalDialogTarget = agent },
                                onDeleteIdle = if (agent.effectiveStatus() == AgentStatus.IDLE) {
                                    { onKillIdleAgent(agent.address) }
                                } else null,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Navigation Footer (Inbox, Diff, Files, Web Preview, Hosts, Keys, Settings)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DrawerNavItem(
                    label = if (inboxCount > 0) "✦ Agent Inbox ($inboxCount)" else "✦ Agent Inbox",
                    selected = currentDestination == AppDestination.INBOX,
                    badgeColor = if (inboxCount > 0) StatusColors.Blocked else null,
                ) { onNavigate(AppDestination.INBOX); onCloseDrawer() }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DrawerMiniNav("Diff", currentDestination == AppDestination.DIFF, Modifier.weight(1f)) {
                        onNavigate(AppDestination.DIFF); onCloseDrawer()
                    }
                    DrawerMiniNav("Files", currentDestination == AppDestination.FILES, Modifier.weight(1f)) {
                        onNavigate(AppDestination.FILES); onCloseDrawer()
                    }
                    DrawerMiniNav("Preview", currentDestination == AppDestination.WEB_PREVIEW, Modifier.weight(1f)) {
                        onNavigate(AppDestination.WEB_PREVIEW); onCloseDrawer()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DrawerMiniNav("Hosts", currentDestination == AppDestination.HOSTS, Modifier.weight(1f)) {
                        onNavigate(AppDestination.HOSTS); onCloseDrawer()
                    }
                    DrawerMiniNav("Keys", currentDestination == AppDestination.SSH_KEYS, Modifier.weight(1f)) {
                        onNavigate(AppDestination.SSH_KEYS); onCloseDrawer()
                    }
                    DrawerMiniNav("tmux/hc", false, Modifier.weight(1f)) {
                        onCloseDrawer(); onOpenMultiplexerPicker()
                    }
                    DrawerMiniNav("Settings", currentDestination == AppDestination.SETTINGS, Modifier.weight(1f)) {
                        onNavigate(AppDestination.SETTINGS); onCloseDrawer()
                    }
                }
            }
        }
    }

    if (showNewSpaceDialog) {
        var name by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("/srv/work") }
        AlertDialog(
            onDismissRequest = { showNewSpaceDialog = false },
            title = { Text("New Herdr Space") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (optional)") }, singleLine = true)
                    OutlinedTextField(value = folder, onValueChange = { folder = it }, label = { Text("Folder path") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onNewSpace(name, folder, workspace.activeSpace()?.machine)
                    showNewSpaceDialog = false
                    onCloseDrawer()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewSpaceDialog = false }) { Text("Cancel") } },
        )
    }

    goalDialogTarget?.let { target ->
        var goalText by remember(target.address) { mutableStateOf(target.taskGoal.orEmpty()) }
        AlertDialog(
            onDismissRequest = { goalDialogTarget = null },
            title = { Text("Task Note · ${target.address}") },
            text = {
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it },
                    label = { Text("Short goal (synced via herdr.note.goal)") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetGoal(target.address, goalText)
                    goalDialogTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { goalDialogTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SpaceRow(
    space: SpaceState,
    isActive: Boolean,
    workspace: HerdrWorkspace,
    onSelectSpace: () -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
) {
    val status = workspace.spaceStatus(space)
    val startPad = if (space.isWorktree) 18.dp else 4.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPad)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelectSpace),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    text = if (space.isWorktree) "↳ " else "H ",
                    color = MaterialTheme.colorScheme.primary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                )
                Text(
                    text = space.displayName(),
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!space.branch.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = space.branch!!,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (status != AgentStatus.NONE) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusColors.forStatus(status))
                    )
                }
                Text(
                    text = "+",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(onClick = onNewTab).padding(horizontal = 3.dp),
                )
            }
        }

        // Nested tabs (visible for active space or when busy)
        val visibleTabs = space.tabs.filter { it.settledAtMs == null }
        if (isActive || status == AgentStatus.BLOCKED || status == AgentStatus.WORKING) {
            visibleTabs.forEachIndexed { idx, t ->
                val tStatus = workspace.tabStatus(t)
                val tabSelected = isActive && space.activeTabId == t.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 3.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (tabSelected) MaterialTheme.colorScheme.background.copy(alpha = 0.8f) else Color.Transparent)
                        .clickable { onSelectTab(t.id) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "▸ ${t.displayName(idx)}",
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = if (tabSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (tStatus != AgentStatus.NONE) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StatusColors.forStatus(tStatus))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentSidebarRow(
    agent: TerminalRecord,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onEditGoal: () -> Unit,
    onDeleteIdle: (() -> Unit)?,
) {
    val status = agent.effectiveStatus()
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(StatusColors.forStatus(status))
                    )
                    Text(
                        text = agent.taskGoal ?: agent.title.ifBlank { agent.address },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = status.wireWord.uppercase(),
                    fontSize = 9.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = StatusColors.forStatus(status),
                )
            }
            if (!agent.taskSummary.isNullOrBlank()) {
                Text(
                    text = agent.taskSummary!!,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${agent.agentApp ?: "agent"} · ${agent.address}",
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (agent.pinned) "★" else "☆",
                        fontSize = 12.sp,
                        color = if (agent.pinned) StatusColors.Working else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable(onClick = onPin),
                    )
                    Text(
                        text = "Note",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onEditGoal),
                    )
                    if (onDeleteIdle != null) {
                        Text(
                            text = "×",
                            fontSize = 12.sp,
                            color = StatusColors.Blocked,
                            modifier = Modifier.clickable(onClick = onDeleteIdle),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
        modifier = modifier,
    ) {
        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DrawerNavItem(
    label: String,
    selected: Boolean,
    badgeColor: Color? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (badgeColor != null) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(badgeColor))
        }
    }
}

@Composable
private fun DrawerMiniNav(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
