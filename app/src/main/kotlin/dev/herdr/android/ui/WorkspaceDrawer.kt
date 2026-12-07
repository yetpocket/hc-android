package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
 * Redesigned Workspace Sidebar Drawer:
 * - Connection header card + quick Home/Host access
 * - Active tab pane controls (Split H, Split V, Zoom, Observe-Only, New Tab)
 * - Dual-tab switcher: Spaces (machine-grouped, worktree-indented, nested tabs) &
 *   Agents (priority-sorted with goal notes, pin, and idle cleanup)
 * - Clean bottom navigation grid for Home, Inbox, Diff, Files, Preview, Hosts, Keys, Settings, & tmux/hc
 */
@Composable
fun WorkspaceDrawerContent(
    workspace: HerdrWorkspace,
    connectionStatus: ConnectionStatus,
    currentDestination: AppDestination,
    inboxCount: Int,
    observeOnly: Boolean,
    isPaneZoomed: Boolean,
    onSelectSpace: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onFocusTerminal: (String) -> Unit,
    onNewSpace: (name: String, folder: String, machine: String?) -> Unit,
    onNewTab: () -> Unit,
    onSplitH: () -> Unit,
    onSplitV: () -> Unit,
    onToggleZoom: () -> Unit,
    onToggleObserve: () -> Unit,
    onTogglePin: (String) -> Unit,
    onSetGoal: (String, String) -> Unit,
    onKillIdleAgent: (String) -> Unit,
    onOpenMultiplexerPicker: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    val palette = LocalHcPalette.current
    var tab by remember { mutableStateOf(SidebarTab.SPACES) }
    var showNewSpaceDialog by remember { mutableStateOf(false) }
    var goalDialogTarget by remember { mutableStateOf<TerminalRecord?>(null) }

    ModalDrawerSheet(
        modifier = Modifier.width(316.dp),
        drawerContainerColor = palette.surface,
    ) {
        Column(modifier = Modifier.fillMaxHeight()) {
            // Connection Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.appBg)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accent.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Terminal, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                        }
                        Text(
                            text = "Herdr",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.fg,
                        )
                    }
                    Surface(
                        onClick = { onNavigate(AppDestination.HOSTS); onCloseDrawer() },
                        shape = RoundedCornerShape(9.dp),
                        color = palette.accent.copy(alpha = 0.16f),
                        border = BorderStroke(0.8.dp, palette.accent.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = when (connectionStatus) {
                                is ConnectionStatus.Disconnected -> "Offline"
                                is ConnectionStatus.Connecting -> "Connecting…"
                                is ConnectionStatus.Connected -> connectionStatus.host.displayName
                                is ConnectionStatus.Reconnecting -> "Reconnecting…"
                                is ConnectionStatus.Error -> "Disconnected"
                            },
                            color = palette.accent,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                // Active Pane Quick Actions Strip (Split H / Split V / Zoom / Observe / + Tab)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    DrawerActionChip(HcIcons.SplitH, "Split R", false, Modifier.weight(1f)) { onSplitH(); onCloseDrawer() }
                    DrawerActionChip(HcIcons.SplitV, "Split D", false, Modifier.weight(1f)) { onSplitV(); onCloseDrawer() }
                    DrawerActionChip(HcIcons.Zoom, "Zoom", isPaneZoomed, Modifier.weight(1f)) { onToggleZoom(); onCloseDrawer() }
                    DrawerActionChip(HcIcons.Eye, "Watch", observeOnly, Modifier.weight(1f)) { onToggleObserve(); onCloseDrawer() }
                }
            }

            HorizontalDivider(color = palette.border)

            // Spaces | Agents segmented toggle
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.appBg,
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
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
            }

            // Main scrollable Spaces / Agents list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tab == SidebarTab.SPACES) {
                    val grouped = workspace.spaces.groupBy { it.machine ?: "This machine" }
                    grouped.forEach { (machineLabel, machineSpaces) ->
                        item(key = "hdr-$machineLabel") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(HcIcons.Server, null, tint = palette.accent, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = machineLabel.uppercase(),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.6.sp,
                                        color = palette.mutedFg,
                                    )
                                }
                                Text(
                                    text = "+ Space",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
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
                            SectionLabel("Recently Closed", modifier = Modifier.padding(top = 6.dp))
                        }
                        items(workspace.recentClosedSpaces.take(4)) { closed ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onNewSpace(closed.name, closed.folder, closed.machine)
                                        onCloseDrawer()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(closed.name, fontSize = 12.sp, color = palette.mutedFg)
                                Text("Reopen", fontSize = 11.sp, color = palette.accent)
                            }
                        }
                    }
                } else {
                    val agents = workspace.sortedAgents()
                    if (agents.isEmpty()) {
                        item {
                            Text(
                                text = "No coding agents detected yet. Launch Claude Code, Codex, or OpenCode inside a Herdr terminal.",
                                fontSize = 12.sp,
                                color = palette.mutedFg,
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
                item { Spacer(Modifier.height(6.dp)) }
            }

            HorizontalDivider(color = palette.border)

            // Bottom Navigation Footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.appBg.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DrawerMiniNav(HcIcons.Home, "Home", currentDestination == AppDestination.HOME, Modifier.weight(1f)) {
                        onNavigate(AppDestination.HOME); onCloseDrawer()
                    }
                    DrawerMiniNav(
                        HcIcons.Inbox,
                        if (inboxCount > 0) "Inbox ($inboxCount)" else "Inbox",
                        currentDestination == AppDestination.INBOX,
                        Modifier.weight(1f),
                        badgeColor = if (inboxCount > 0) StatusColors.Blocked else null,
                    ) { onNavigate(AppDestination.INBOX); onCloseDrawer() }
                    DrawerMiniNav(HcIcons.Layers, "Sessions", false, Modifier.weight(1f)) {
                        onCloseDrawer(); onOpenMultiplexerPicker()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DrawerMiniNav(HcIcons.Diff, "Diff", currentDestination == AppDestination.DIFF, Modifier.weight(1f)) {
                        onNavigate(AppDestination.DIFF); onCloseDrawer()
                    }
                    DrawerMiniNav(HcIcons.Folder, "Files", currentDestination == AppDestination.FILES, Modifier.weight(1f)) {
                        onNavigate(AppDestination.FILES); onCloseDrawer()
                    }
                    DrawerMiniNav(HcIcons.Globe, "Preview", currentDestination == AppDestination.WEB_PREVIEW, Modifier.weight(1f)) {
                        onNavigate(AppDestination.WEB_PREVIEW); onCloseDrawer()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DrawerMiniNav(HcIcons.Server, "Hosts", currentDestination == AppDestination.HOSTS, Modifier.weight(1f)) {
                        onNavigate(AppDestination.HOSTS); onCloseDrawer()
                    }
                    DrawerMiniNav(HcIcons.Key, "Keys", currentDestination == AppDestination.SSH_KEYS, Modifier.weight(1f)) {
                        onNavigate(AppDestination.SSH_KEYS); onCloseDrawer()
                    }
                    DrawerMiniNav(HcIcons.Settings, "Settings", currentDestination == AppDestination.SETTINGS, Modifier.weight(1f)) {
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
            containerColor = palette.surface,
            title = { Text("New Herdr Space", color = palette.fg) },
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
            containerColor = palette.surface,
            title = { Text("Task Note · ${target.address}", color = palette.fg) },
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
    val palette = LocalHcPalette.current
    val status = workspace.spaceStatus(space)
    val startPad = if (space.isWorktree) 14.dp else 0.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPad)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) palette.accent.copy(alpha = 0.13f) else palette.appBg.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelectSpace),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (space.isWorktree) HcIcons.GitBranch else HcIcons.Folder,
                    contentDescription = null,
                    tint = if (isActive) palette.accent else palette.mutedFg,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = space.displayName(),
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = palette.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!space.branch.isNullOrBlank()) {
                    Text(
                        text = space.branch!!,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.mutedFg,
                        maxLines = 1,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (status != AgentStatus.NONE) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(StatusColors.forStatus(status)))
                }
                Icon(
                    imageVector = HcIcons.Plus,
                    contentDescription = "New tab",
                    tint = palette.mutedFg,
                    modifier = Modifier.size(15.dp).clickable(onClick = onNewTab),
                )
            }
        }

        val visibleTabs = space.tabs.filter { it.settledAtMs == null }
        if (isActive || status == AgentStatus.BLOCKED || status == AgentStatus.WORKING) {
            visibleTabs.forEachIndexed { idx, t ->
                val tStatus = workspace.tabStatus(t)
                val tabSelected = isActive && space.activeTabId == t.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 4.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (tabSelected) palette.surface else Color.Transparent)
                        .clickable { onSelectTab(t.id) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        Icon(HcIcons.Terminal, null, tint = if (tabSelected) palette.accent else palette.subtleFg, modifier = Modifier.size(12.dp))
                        Text(
                            text = t.displayName(idx),
                            fontSize = 12.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = if (tabSelected) palette.accent else palette.mutedFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (tStatus != AgentStatus.NONE) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(StatusColors.forStatus(tStatus)))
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
    val palette = LocalHcPalette.current
    val status = agent.effectiveStatus()
    val statusColor = StatusColors.forStatus(status)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = palette.appBg.copy(alpha = 0.7f),
        border = BorderStroke(0.75.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = agent.taskGoal ?: agent.title.ifBlank { agent.address },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CompactBadge(label = status.wireWord.uppercase(), tint = statusColor)
            }
            if (!agent.taskSummary.isNullOrBlank()) {
                Text(
                    text = agent.taskSummary!!,
                    fontSize = 11.sp,
                    color = palette.mutedFg,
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
                    color = palette.subtleFg,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (agent.pinned) "Pinned" else "Pin",
                        fontSize = 10.5.sp,
                        color = if (agent.pinned) StatusColors.Working else palette.mutedFg,
                        modifier = Modifier.clickable(onClick = onPin),
                    )
                    Text(
                        text = "Note",
                        fontSize = 10.5.sp,
                        color = palette.accent,
                        modifier = Modifier.clickable(onClick = onEditGoal),
                    )
                    if (onDeleteIdle != null) {
                        Icon(
                            HcIcons.Close, "Close",
                            tint = StatusColors.Blocked,
                            modifier = Modifier.size(13.dp).clickable(onClick = onDeleteIdle),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerActionChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) palette.accent.copy(alpha = 0.2f) else palette.surface,
        border = BorderStroke(0.75.dp, if (active) palette.accent else palette.border),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(icon, label, tint = if (active) palette.accent else palette.mutedFg, modifier = Modifier.size(13.dp))
            Text(label, fontSize = 9.5.sp, color = if (active) palette.accent else palette.mutedFg, maxLines = 1)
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
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
        modifier = modifier,
    ) {
        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.accent else palette.mutedFg,
            )
        }
    }
}

@Composable
private fun DrawerMiniNav(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else palette.surface,
        border = BorderStroke(0.75.dp, if (selected) palette.accent.copy(alpha = 0.45f) else palette.border),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = badgeColor ?: if (selected) palette.accent else palette.mutedFg,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.accent else palette.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
