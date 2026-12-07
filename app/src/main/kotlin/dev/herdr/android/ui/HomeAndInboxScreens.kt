package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.AgentUsageQuota
import dev.herdr.android.state.AppDestination
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.ConnectionStatus
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.HomeMode
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.SpaceState
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.terminal.VtEmulator
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.TransportMode
import kotlinx.coroutines.launch

/**
 * Swipeable Home ↔ Inbox & Usages Hub:
 * - Page 0: Home (Terminal-focused live Session Preview Cards / List View + Saved Hosts,
 *           or Agent-focused live workspace summary)
 * - Page 1: Inbox & Usages (Needs You / Working / Done / Idle with inline Approve / Deny /
 *           Answer… / Archive & Context Stamina Rings + Agent Rate-Limit Usage Cards)
 */
@Composable
fun HomeHubScreen(
    ui: HcUiState,
    settings: AppSettings,
    emulatorProvider: (String) -> VtEmulator,
    onSetHomePage: (Int) -> Unit,
    onSetInboxTab: (Int) -> Unit,
    onOpenSpace: (String) -> Unit,
    onFocusTerminal: (String) -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onApproveAgent: (String) -> Unit,
    onDenyAgent: (String) -> Unit,
    onReplyAgent: (String, String) -> Unit,
    onArchiveAgent: (String) -> Unit,
    onRestoreArchived: () -> Unit,
    onCloseAllIdle: () -> Unit,
    onToggleHomeMode: () -> Unit,
    onToggleSessionsAsList: () -> Unit,
    onToggleCombineSessions: () -> Unit,
    onToggleKeepAwake: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPalette: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val pagerState = rememberPagerState(initialPage = ui.homePageIndex, pageCount = { 2 })
    val scope = rememberCoroutineScope()

    LaunchedEffect(ui.homePageIndex) {
        if (pagerState.currentPage != ui.homePageIndex) {
            pagerState.animateScrollToPage(ui.homePageIndex)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != ui.homePageIndex) {
            onSetHomePage(pagerState.currentPage)
        }
    }

    val activeInboxCount = ui.workspace.inboxAgents()
        .count { it.address !in ui.archivedInboxAddresses }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.appBg)
    ) {
        // Top Hub Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Segmented Home | Inbox switcher pill
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(0.85.dp, palette.border),
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HubSwitchPill(
                        label = "Home",
                        icon = HcIcons.Home,
                        selected = pagerState.currentPage == 0,
                        badgeCount = 0,
                        onClick = {
                            onSetHomePage(0)
                            scope.launch { pagerState.animateScrollToPage(0) }
                        },
                    )
                    HubSwitchPill(
                        label = "Inbox",
                        icon = HcIcons.Inbox,
                        selected = pagerState.currentPage == 1,
                        badgeCount = activeInboxCount,
                        onClick = {
                            onSetHomePage(1)
                            scope.launch { pagerState.animateScrollToPage(1) }
                        },
                    )
                }
            }

            // Right: Customizable Home header quick icons
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderIconButton(
                    icon = HcIcons.Sun,
                    contentDescription = "Keep screen on",
                    active = settings.keepScreenAwake,
                    activeTint = palette.minimizeYellow,
                    onClick = onToggleKeepAwake,
                )
                HeaderIconButton(
                    icon = if (settings.homeSessionsAsList) HcIcons.GridCards else HcIcons.ListView,
                    contentDescription = "Toggle cards or list",
                    onClick = onToggleSessionsAsList,
                )
                HeaderIconButton(
                    icon = HcIcons.Search,
                    contentDescription = "Command palette",
                    onClick = onOpenPalette,
                )
                HeaderIconButton(
                    icon = HcIcons.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings,
                )
            }
        }

        // Swipeable Home <-> Inbox Pager
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
            if (page == 0) {
                HomeWorkspacePage(
                    ui = ui,
                    settings = settings,
                    emulatorProvider = emulatorProvider,
                    onOpenSpace = onOpenSpace,
                    onFocusTerminal = onFocusTerminal,
                    onConnectHost = onConnectHost,
                    onApproveAgent = onApproveAgent,
                    onDenyAgent = onDenyAgent,
                    onCloseAllIdle = onCloseAllIdle,
                    onToggleHomeMode = onToggleHomeMode,
                    onToggleCombineSessions = onToggleCombineSessions,
                    onOpenHosts = onOpenHosts,
                    onSwipeToInbox = {
                        onSetHomePage(1)
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                )
            } else {
                InboxAndUsagesPage(
                    ui = ui,
                    onSetInboxTab = onSetInboxTab,
                    onFocusTerminal = onFocusTerminal,
                    onApproveAgent = onApproveAgent,
                    onDenyAgent = onDenyAgent,
                    onReplyAgent = onReplyAgent,
                    onArchiveAgent = onArchiveAgent,
                    onRestoreArchived = onRestoreArchived,
                )
            }
        }
    }
}

@Composable
private fun HomeWorkspacePage(
    ui: HcUiState,
    settings: AppSettings,
    emulatorProvider: (String) -> VtEmulator,
    onOpenSpace: (String) -> Unit,
    onFocusTerminal: (String) -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onApproveAgent: (String) -> Unit,
    onDenyAgent: (String) -> Unit,
    onCloseAllIdle: () -> Unit,
    onToggleHomeMode: () -> Unit,
    onToggleCombineSessions: () -> Unit,
    onOpenHosts: () -> Unit,
    onSwipeToInbox: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val allAgents = ui.workspace.sortedAgents()
    val blockedCount = allAgents.count { it.effectiveStatus() == AgentStatus.BLOCKED }
    val workingCount = allAgents.count { it.effectiveStatus() == AgentStatus.WORKING }
    val doneCount = allAgents.count { it.effectiveStatus() == AgentStatus.DONE }

    val displayedSpaces = remember(ui.workspace.spaces, settings.homeCombineSessions) {
        if (!settings.homeCombineSessions) {
            ui.workspace.spaces
        } else {
            ui.workspace.spaces.groupBy { it.machine ?: "local" }.values.map { it.first() }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Brand + Connection Status Strip & Home Mode Selector
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Herdr",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                            color = palette.fg,
                        )
                        val (connLabel, connColor) = when (val st = ui.connectionStatus) {
                            is ConnectionStatus.Demo -> "DEMO" to palette.accent
                            is ConnectionStatus.Connecting -> "CONNECTING" to StatusColors.Working
                            is ConnectionStatus.Connected -> st.host.transport.badge.uppercase() to palette.sidebarGreen
                            is ConnectionStatus.Error -> "OFFLINE" to StatusColors.Blocked
                        }
                        CompactBadge(label = connLabel, tint = connColor)
                    }
                    Text(
                        text = when (val st = ui.connectionStatus) {
                            is ConnectionStatus.Demo -> "Local workspace · Swipe left for Inbox"
                            is ConnectionStatus.Connecting -> st.detail
                            is ConnectionStatus.Connected -> "${st.host.name} · ${st.detail}"
                            is ConnectionStatus.Error -> st.message
                        },
                        fontSize = 12.sp,
                        color = palette.mutedFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Terminal / Agents mode pill
                Surface(
                    onClick = onToggleHomeMode,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    border = BorderStroke(0.85.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = if (settings.homeMode == HomeMode.AGENT_FOCUSED) HcIcons.Sparkles else HcIcons.Terminal,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = settings.homeMode.label,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.fg,
                        )
                    }
                }
            }
        }

        // Live Agent Attention Summary Banner (tappable to jump to Inbox)
        if (blockedCount > 0 || workingCount > 0 || doneCount > 0) {
            item {
                InsetCard(
                    onClick = onSwipeToInbox,
                    borderColor = if (blockedCount > 0) StatusColors.Blocked.copy(alpha = 0.45f) else palette.border,
                    containerColor = if (blockedCount > 0) StatusColors.Blocked.copy(alpha = 0.08f) else palette.surface,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        (if (blockedCount > 0) StatusColors.Blocked else palette.accent)
                                            .copy(alpha = 0.18f)
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = HcIcons.Sparkles,
                                    contentDescription = null,
                                    tint = if (blockedCount > 0) StatusColors.Blocked else palette.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = if (blockedCount > 0) "$blockedCount agent needs approval" else "Agents active across hosts",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.fg,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (blockedCount > 0) StatusCountChip("Needs you", blockedCount, StatusColors.Blocked)
                                    if (workingCount > 0) StatusCountChip("Working", workingCount, StatusColors.Working)
                                    if (doneCount > 0) StatusCountChip("Done", doneCount, StatusColors.Done)
                                }
                            }
                        }
                        Icon(
                            imageVector = HcIcons.ChevronRight,
                            contentDescription = "Open Inbox",
                            tint = palette.mutedFg,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Agent-focused mode: inline priority agents list right on Home
        if (settings.homeMode == HomeMode.AGENT_FOCUSED && allAgents.isNotEmpty()) {
            item {
                SectionLabel(title = "Priority Agents")
            }
            items(allAgents.take(4), key = { "home-ag-${it.address}" }) { agent ->
                val status = agent.effectiveStatus()
                val chat = ui.chatSessions[agent.address]
                CompactHomeAgentCard(
                    agent = agent,
                    contextPercent = chat?.contextUsagePercent ?: 24,
                    modelName = chat?.modelName,
                    onClick = { onFocusTerminal(agent.address) },
                    onApprove = if (status == AgentStatus.BLOCKED) ({ onApproveAgent(agent.address) }) else null,
                    onDeny = if (status == AgentStatus.BLOCKED) ({ onDenyAgent(agent.address) }) else null,
                )
            }
        }

        // Active Sessions Section (Preview Cards or List)
        item {
            SectionLabel(
                title = "Active Sessions (${displayedSpaces.size})",
                trailing = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (settings.homeCombineSessions) "Combined" else "Combine",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (settings.homeCombineSessions) palette.accent else palette.mutedFg,
                            modifier = Modifier.clickable(onClick = onToggleCombineSessions),
                        )
                        Text(
                            text = "Close Idle",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.mutedFg,
                            modifier = Modifier.clickable(onClick = onCloseAllIdle),
                        )
                    }
                },
            )
        }

        if (settings.homeSessionsAsList) {
            item {
                InsetCard {
                    displayedSpaces.forEachIndexed { idx, space ->
                        val status = ui.workspace.spaceStatus(space)
                        val addr = space.tabs.firstOrNull { it.id == space.activeTabId }?.root?.allPanes()?.firstOrNull()?.terminal
                        val pct = addr?.let { ui.chatSessions[it]?.contextUsagePercent } ?: 22
                        SessionListRow(
                            space = space,
                            status = status,
                            contextPercent = pct,
                            onClick = { onOpenSpace(space.id) },
                        )
                        if (idx < displayedSpaces.lastIndex) {
                            HorizontalDivider(
                                color = palette.border,
                                modifier = Modifier.padding(start = 48.dp),
                            )
                        }
                    }
                }
            }
        } else {
            items(displayedSpaces, key = { "card-${it.id}" }) { space ->
                val activeTab = space.tabs.firstOrNull { it.id == space.activeTabId } ?: space.tabs.firstOrNull()
                val primaryAddr = activeTab?.root?.allPanes()?.firstOrNull()?.terminal
                val previewLines = remember(primaryAddr, ui.terminalRevision) {
                    primaryAddr?.let { addr ->
                        emulatorProvider(addr)
                            .screenLines()
                            .map { it.trimEnd() }
                            .filter { it.isNotBlank() }
                            .take(4)
                    }.orEmpty()
                }
                val status = ui.workspace.spaceStatus(space)
                val chat = primaryAddr?.let { ui.chatSessions[it] }
                SessionPreviewCard(
                    space = space,
                    status = status,
                    primaryAddress = primaryAddr ?: "term",
                    previewLines = previewLines,
                    contextPercent = chat?.contextUsagePercent,
                    tabCount = space.tabs.count { it.settledAtMs == null },
                    transportBadge = if (space.machine != null) "HERDR" else "LOCAL",
                    onClick = { onOpenSpace(space.id) },
                )
            }
        }

        // Saved Hosts Section
        item {
            SectionLabel(
                title = "Saved Hosts",
                trailing = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Manage",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.clickable(onClick = onOpenHosts),
                        )
                    }
                },
            )
        }

        item {
            InsetCard {
                ui.hosts.forEachIndexed { idx, host ->
                    HomeHostRow(
                        host = host,
                        isConnected = (ui.connectionStatus as? ConnectionStatus.Connected)?.host?.id == host.id ||
                            (ui.connectionStatus is ConnectionStatus.Demo && host.transport == TransportMode.DEMO_LOCAL),
                        onClick = { onConnectHost(host) },
                    )
                    if (idx < ui.hosts.lastIndex) {
                        HorizontalDivider(
                            color = palette.border,
                            modifier = Modifier.padding(start = 52.dp),
                        )
                    }
                }
            }
        }

        // Quick Connect Actions Row (Add Host / Scan QR / LAN Scan)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionPill(
                    icon = HcIcons.Plus,
                    label = "Add Host",
                    tint = palette.accent,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenHosts,
                )
                QuickActionPill(
                    icon = HcIcons.QrCode,
                    label = "Scan QR",
                    tint = palette.sidebarGreen,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenHosts,
                )
                QuickActionPill(
                    icon = HcIcons.Wifi,
                    label = "LAN Scan",
                    tint = palette.previewBlue,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenHosts,
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SessionPreviewCard(
    space: SpaceState,
    status: AgentStatus,
    primaryAddress: String,
    previewLines: List<String>,
    contextPercent: Int?,
    tabCount: Int,
    transportBadge: String,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val statusColor = StatusColors.forStatus(status)

    InsetCard(
        onClick = onClick,
        borderColor = if (status == AgentStatus.BLOCKED) StatusColors.Blocked.copy(alpha = 0.45f) else palette.border,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.accent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (space.machine != null) HcIcons.Server else HcIcons.Terminal,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = space.displayName(),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (status != AgentStatus.NONE) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${space.machine ?: "local"} · $primaryAddress",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                                maxLines = 1,
                            )
                            space.branch?.let { br ->
                                Text(
                                    text = br,
                                    fontSize = 10.5.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (contextPercent != null) {
                        StaminaRing(usedPercent = contextPercent, size = 20.dp, strokeWidth = 2.4.dp)
                    }
                    CompactBadge(
                        label = if (tabCount > 1) "$transportBadge · $tabCount" else transportBadge,
                        tint = if (status == AgentStatus.BLOCKED) StatusColors.Blocked else palette.sidebarGreen,
                    )
                }
            }

            // Live miniature elevated terminal preview viewport
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = palette.terminalBg,
                border = BorderStroke(0.75.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val lines = if (previewLines.isEmpty()) listOf("$ ready") else previewLines
                    lines.forEachIndexed { idx, line ->
                        Text(
                            text = line,
                            fontSize = 10.5.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = if (idx == 0) palette.fg else palette.mutedFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionListRow(
    space: SpaceState,
    status: AgentStatus,
    contextPercent: Int,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (space.machine != null) HcIcons.Server else HcIcons.Terminal,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = space.displayName(),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${space.machine ?: "local"} · ${space.branch ?: space.folder}",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.mutedFg,
                    maxLines = 1,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (status != AgentStatus.NONE) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(StatusColors.forStatus(status)))
            }
            StaminaRing(usedPercent = contextPercent, size = 18.dp, strokeWidth = 2.2.dp)
            Icon(HcIcons.ChevronRight, null, tint = palette.subtleFg, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun CompactHomeAgentCard(
    agent: TerminalRecord,
    contextPercent: Int,
    modelName: String?,
    onClick: () -> Unit,
    onApprove: (() -> Unit)?,
    onDeny: (() -> Unit)?,
) {
    val palette = LocalHcPalette.current
    val status = agent.effectiveStatus()
    val statusColor = StatusColors.forStatus(status)
    InsetCard(
        onClick = onClick,
        borderColor = if (status == AgentStatus.BLOCKED) statusColor.copy(alpha = 0.5f) else palette.border,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = agent.taskGoal ?: agent.title.ifBlank { agent.address },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StaminaRing(usedPercent = contextPercent, size = 18.dp, strokeWidth = 2.2.dp)
                    CompactBadge(label = status.wireWord.uppercase(), tint = statusColor)
                }
            }
            if (!agent.taskSummary.isNullOrBlank()) {
                Text(
                    text = agent.taskSummary!!,
                    fontSize = 12.sp,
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
                    text = listOfNotNull(agent.agentApp, modelName, agent.address).joinToString(" · "),
                    fontSize = 10.5.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.subtleFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                if (onApprove != null && onDeny != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = onDeny,
                            shape = RoundedCornerShape(8.dp),
                            color = StatusColors.Blocked.copy(alpha = 0.14f),
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Icon(HcIcons.Close, "Deny", tint = StatusColors.Blocked, modifier = Modifier.size(14.dp))
                            }
                        }
                        Surface(
                            onClick = onApprove,
                            shape = RoundedCornerShape(8.dp),
                            color = StatusColors.Done,
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Icon(HcIcons.Check, "Approve", tint = Color(0xFF0E1015), modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHostRow(
    host: HostProfile,
    isConnected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        (if (isConnected) palette.sidebarGreen else palette.fg)
                            .copy(alpha = if (isConnected) 0.16f else 0.08f)
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HcIcons.Server,
                    contentDescription = null,
                    tint = if (isConnected) palette.sidebarGreen else palette.mutedFg,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = host.name.ifBlank { host.host },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                    )
                    if (isConnected) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.sidebarGreen))
                    }
                }
                Text(
                    text = host.targetLabel,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.mutedFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CompactBadge(label = host.transport.badge.uppercase(), tint = palette.accent)
            Icon(HcIcons.ChevronRight, null, tint = palette.subtleFg, modifier = Modifier.size(16.dp))
        }
    }
}

// ---- Page 1: Agent Inbox & Quotas / Usages ---------------------------------

@Composable
fun InboxAndUsagesPage(
    ui: HcUiState,
    onSetInboxTab: (Int) -> Unit,
    onFocusTerminal: (String) -> Unit,
    onApproveAgent: (String) -> Unit,
    onDenyAgent: (String) -> Unit,
    onReplyAgent: (String, String) -> Unit,
    onArchiveAgent: (String) -> Unit,
    onRestoreArchived: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val visibleAgents = remember(ui.workspace.terminals, ui.archivedInboxAddresses) {
        ui.workspace.sortedAgents().filterNot { it.address in ui.archivedInboxAddresses }
    }
    val needsYou = visibleAgents.filter { it.effectiveStatus() == AgentStatus.BLOCKED }
    val working = visibleAgents.filter { it.effectiveStatus() == AgentStatus.WORKING }
    val done = visibleAgents.filter { it.effectiveStatus() == AgentStatus.DONE }
    val idle = visibleAgents.filter { it.effectiveStatus() == AgentStatus.IDLE }

    Column(modifier = modifier.fillMaxSize()) {
        // Sub-tab segmented switch: Inbox | Usages
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.85.dp, palette.border),
            ) {
                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    SubTabPill("Inbox (${visibleAgents.size})", ui.inboxTabIndex == 0) { onSetInboxTab(0) }
                    SubTabPill("Usages", ui.inboxTabIndex == 1) { onSetInboxTab(1) }
                }
            }

            if (ui.archivedInboxAddresses.isNotEmpty() && ui.inboxTabIndex == 0) {
                Text(
                    text = "Restore (${ui.archivedInboxAddresses.size})",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    modifier = Modifier.clickable(onClick = onRestoreArchived),
                )
            }
        }

        if (ui.inboxTabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (visibleAgents.isEmpty()) {
                    item {
                        InsetCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(HcIcons.Check, null, tint = StatusColors.Done, modifier = Modifier.size(28.dp))
                                Text("All agents caught up", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text("Approvals, turn completions, and background agent activity appear here.", fontSize = 12.sp, color = palette.mutedFg)
                            }
                        }
                    }
                } else {
                    if (needsYou.isNotEmpty()) {
                        item { SectionLabel("Needs You (${needsYou.size})") }
                        items(needsYou, key = { "ny-${it.address}" }) { agent ->
                            InboxAgentDetailCard(
                                agent = agent,
                                contextPercent = ui.chatSessions[agent.address]?.contextUsagePercent ?: 34,
                                modelName = ui.chatSessions[agent.address]?.modelName ?: "claude-sonnet-4-6",
                                onOpen = { onFocusTerminal(agent.address) },
                                onApprove = { onApproveAgent(agent.address) },
                                onDeny = { onDenyAgent(agent.address) },
                                onReply = { onReplyAgent(agent.address, it) },
                                onArchive = { onArchiveAgent(agent.address) },
                            )
                        }
                    }
                    if (working.isNotEmpty()) {
                        item { SectionLabel("Working (${working.size})") }
                        items(working, key = { "wk-${it.address}" }) { agent ->
                            InboxAgentDetailCard(
                                agent = agent,
                                contextPercent = ui.chatSessions[agent.address]?.contextUsagePercent ?: 18,
                                modelName = ui.chatSessions[agent.address]?.modelName ?: "gpt-5-codex",
                                onOpen = { onFocusTerminal(agent.address) },
                                onApprove = null,
                                onDeny = null,
                                onReply = { onReplyAgent(agent.address, it) },
                                onArchive = { onArchiveAgent(agent.address) },
                            )
                        }
                    }
                    if (done.isNotEmpty()) {
                        item { SectionLabel("Done (${done.size})") }
                        items(done, key = { "dn-${it.address}" }) { agent ->
                            InboxAgentDetailCard(
                                agent = agent,
                                contextPercent = ui.chatSessions[agent.address]?.contextUsagePercent ?: 52,
                                modelName = ui.chatSessions[agent.address]?.modelName ?: "claude-opus-4-6",
                                onOpen = { onFocusTerminal(agent.address) },
                                onApprove = null,
                                onDeny = null,
                                onReply = { onReplyAgent(agent.address, it) },
                                onArchive = { onArchiveAgent(agent.address) },
                            )
                        }
                    }
                    if (idle.isNotEmpty()) {
                        item { SectionLabel("Idle (${idle.size})") }
                        items(idle, key = { "id-${it.address}" }) { agent ->
                            InboxAgentDetailCard(
                                agent = agent,
                                contextPercent = ui.chatSessions[agent.address]?.contextUsagePercent ?: 12,
                                modelName = ui.chatSessions[agent.address]?.modelName ?: "claude-haiku-4-5",
                                onOpen = { onFocusTerminal(agent.address) },
                                onApprove = null,
                                onDeny = null,
                                onReply = null,
                                onArchive = { onArchiveAgent(agent.address) },
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        } else {
            // Usages & Rate-Limit Quota Cards
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { SectionLabel("Agent Quotas & Rate Limits") }
                items(ui.agentUsages, key = { it.id }) { usage ->
                    UsageQuotaCard(usage)
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun InboxAgentDetailCard(
    agent: TerminalRecord,
    contextPercent: Int,
    modelName: String,
    onOpen: () -> Unit,
    onApprove: (() -> Unit)?,
    onDeny: (() -> Unit)?,
    onReply: ((String) -> Unit)?,
    onArchive: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val status = agent.effectiveStatus()
    val statusColor = StatusColors.forStatus(status)
    var showReplyBox by remember(agent.address) { mutableStateOf(false) }
    var replyDraft by remember(agent.address) { mutableStateOf("") }

    InsetCard(
        onClick = onOpen,
        borderColor = if (status == AgentStatus.BLOCKED) statusColor.copy(alpha = 0.55f) else palette.border,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = agent.taskGoal ?: agent.title.ifBlank { agent.address },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    StaminaRing(usedPercent = contextPercent, size = 20.dp, strokeWidth = 2.4.dp)
                    Text(
                        text = "${contextPercent}%",
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.mutedFg,
                    )
                }
            }

            if (!agent.taskSummary.isNullOrBlank()) {
                Text(
                    text = agent.taskSummary!!,
                    fontSize = 12.5.sp,
                    color = palette.mutedFg,
                    lineHeight = 17.5.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactBadge(label = agent.agentApp ?: "agent", tint = palette.accent)
                CompactBadge(label = modelName, tint = palette.mutedFg)
                Text(
                    text = agent.cwd.substringAfterLast('/').ifBlank { agent.address },
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.subtleFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Inline Approval / Answer / Archive action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onApprove != null && onDeny != null) {
                    Button(
                        onClick = onApprove,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(HcIcons.Check, null, tint = Color(0xFF0E1015), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Approve", color = Color(0xFF0E1015), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onDeny,
                        border = BorderStroke(1.dp, StatusColors.Blocked.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(HcIcons.Close, null, tint = StatusColors.Blocked, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Deny", color = StatusColors.Blocked, fontSize = 12.sp)
                    }
                }
                if (onReply != null) {
                    Surface(
                        onClick = { showReplyBox = !showReplyBox },
                        shape = RoundedCornerShape(9.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(0.8.dp, palette.border),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                            Text("Answer…", fontSize = 11.5.sp, color = palette.fg)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = onArchive,
                    shape = RoundedCornerShape(9.dp),
                    color = Color.Transparent,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(HcIcons.Archive, "Archive", tint = palette.subtleFg, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (showReplyBox && onReply != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it },
                        placeholder = { Text("Reply to agent…", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = replyDraft.isNotBlank(),
                        onClick = {
                            onReply(replyDraft)
                            replyDraft = ""
                            showReplyBox = false
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Send", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun UsageQuotaCard(usage: AgentUsageQuota) {
    val palette = LocalHcPalette.current
    val sessionColor = when {
        usage.sessionUsedPercent >= 80 -> StatusColors.Blocked
        usage.sessionUsedPercent >= 55 -> StatusColors.Working
        else -> palette.sidebarGreen
    }
    val weeklyColor = when {
        usage.weeklyUsedPercent >= 80 -> StatusColors.Blocked
        usage.weeklyUsedPercent >= 55 -> StatusColors.Working
        else -> palette.accent
    }

    InsetCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(HcIcons.Chart, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(usage.provider, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(usage.tokenSummary, fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactBadge(label = usage.planLabel, tint = palette.accent)
                    if (usage.activeSessions > 0) {
                        CompactBadge(label = "${usage.activeSessions} live", tint = palette.sidebarGreen)
                    }
                }
            }

            QuotaMeterRow(
                title = "5h Session Window",
                percent = usage.sessionUsedPercent,
                resetHint = usage.sessionResetLabel,
                barColor = sessionColor,
            )
            QuotaMeterRow(
                title = "7-Day Quota",
                percent = usage.weeklyUsedPercent,
                resetHint = usage.weeklyResetLabel,
                barColor = weeklyColor,
            )
        }
    }
}

@Composable
private fun QuotaMeterRow(
    title: String,
    percent: Int,
    resetHint: String,
    barColor: Color,
) {
    val palette = LocalHcPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.fg)
            Text(
                text = "$percent% · $resetHint",
                fontSize = 11.sp,
                fontFamily = JetBrainsMonoFamily,
                color = palette.mutedFg,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(palette.fg.copy(alpha = 0.1f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = (percent.coerceIn(0, 100) / 100f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun HubSwitchPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) palette.accent else palette.mutedFg,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.accent else palette.mutedFg,
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(StatusColors.Blocked),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeCount.toString(),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0E1015),
                    )
                }
            }
        }
    }
}

@Composable
private fun SubTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.accent else palette.mutedFg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun HeaderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean = false,
    activeTint: Color? = null,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val tint = if (active) (activeTint ?: palette.accent) else palette.mutedFg
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) tint.copy(alpha = 0.16f) else palette.surface,
        border = BorderStroke(0.85.dp, if (active) tint.copy(alpha = 0.45f) else palette.border),
        modifier = Modifier.size(34.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = palette.surface,
        border = BorderStroke(0.85.dp, palette.border),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.fg, maxLines = 1)
        }
    }
}

@Composable
private fun StatusCountChip(label: String, count: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Text("$count $label", fontSize = 11.sp, color = color, fontWeight = FontWeight.Medium)
    }
}
