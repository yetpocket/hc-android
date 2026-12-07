package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.ActiveSessionSummary
import dev.herdr.android.state.AgentUsageQuota
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.HcUiState
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.HostTestStatus
import dev.herdr.android.state.InboxEntry
import dev.herdr.android.state.SessionConnectionState
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.RemoteDevServer
import dev.herdr.core.transport.TransportMode
import kotlinx.coroutines.launch

/**
 * Real production Home Hub supporting BOTH native Home Styles:
 * - Terminal-focused (HomeV1): Active Session live preview cards/list + Saved Connections + swipeable Inbox & Usages
 * - Agent-focused (HomeV2): Inbox | Spaces swipeable pager + Host filter chips + inline approvals + clean empty states
 */
@Composable
fun HomeHubScreen(
    ui: HcUiState,
    settings: AppSettings,
    onSetHomePage: (Int) -> Unit,
    onSetInboxTab: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectHostFilter: (String?) -> Unit,
    onToggleReorderMode: () -> Unit,
    onReorderSession: (String, Int) -> Unit,
    onResumeSession: (String) -> Unit,
    onReconnectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onCloseAllSessions: () -> Unit,
    onConnectHost: (HostProfile, Boolean) -> Unit,
    onEditHost: (HostProfile) -> Unit,
    onDuplicateHost: (HostProfile) -> Unit,
    onDeleteHost: (String) -> Unit,
    onTestHost: (HostProfile) -> Unit,
    onOpenInboxDetail: (String) -> Unit,
    onOpenInboxEntryTerminal: (InboxEntry, Boolean) -> Unit,
    onApproveAgent: (InboxEntry) -> Unit,
    onDenyAgent: (InboxEntry) -> Unit,
    onReplyAgent: (InboxEntry, String) -> Unit,
    onArchiveAgent: (String) -> Unit,
    onRestoreArchived: () -> Unit,
    onOpenAddChooser: () -> Unit,
    onOpenPairHost: () -> Unit,
    onOpenManualConnect: () -> Unit,
    onOpenLanScanner: () -> Unit,
    onOpenHomeStyleSheet: () -> Unit,
    onOpenServersSheet: () -> Unit,
    onToggleSessionsAsList: () -> Unit,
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

    val activeInbox = remember(ui.inboxEntries, ui.archivedInboxAddresses) {
        ui.inboxEntries.filter { it.address !in ui.archivedInboxAddresses }
    }
    val needsYouCount = activeInbox.count { it.status == AgentStatus.BLOCKED }
    val isAgentMode = settings.homeMode == HomeMode.AGENT_FOCUSED

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.appBg),
    ) {
        // Top Header Bar (adapts 1:1 between Terminal-focused & Agent-focused)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Segmented Switcher Pill (Home | Inbox in Terminals mode; Inbox | Spaces in Agents mode)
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
                        label = if (isAgentMode) "Inbox" else "Home",
                        icon = if (isAgentMode) HcIcons.Inbox else HcIcons.Home,
                        selected = pagerState.currentPage == 0,
                        badgeCount = if (isAgentMode) needsYouCount else 0,
                        onClick = {
                            onSetHomePage(0)
                            scope.launch { pagerState.animateScrollToPage(0) }
                        },
                    )
                    HubSwitchPill(
                        label = if (isAgentMode) "Spaces" else "Inbox",
                        icon = if (isAgentMode) HcIcons.Layers else HcIcons.Inbox,
                        selected = pagerState.currentPage == 1,
                        badgeCount = if (!isAgentMode) needsYouCount else 0,
                        onClick = {
                            onSetHomePage(1)
                            scope.launch { pagerState.animateScrollToPage(1) }
                        },
                    )
                }
            }

            // Right: Quick actions matching HomeHeaderRight
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (settings.showWebServersOnHome && ui.activeSessions.isNotEmpty()) {
                    HeaderIconButton(
                        icon = HcIcons.Globe,
                        contentDescription = "Web Servers",
                        active = ui.gateway.discoveredServers.isNotEmpty(),
                        activeTint = palette.previewBlue,
                        onClick = onOpenServersSheet,
                    )
                }
                if (!isAgentMode && pagerState.currentPage == 0) {
                    HeaderIconButton(
                        icon = if (settings.homeSessionsAsList) HcIcons.GridCards else HcIcons.ListView,
                        contentDescription = "Toggle cards or list",
                        onClick = onToggleSessionsAsList,
                    )
                }
                HeaderIconButton(
                    icon = if (isAgentMode) HcIcons.Sparkles else HcIcons.Terminal,
                    contentDescription = "Home Style",
                    active = true,
                    activeTint = palette.accent,
                    onClick = onOpenHomeStyleSheet,
                )
                HeaderIconButton(
                    icon = HcIcons.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings,
                )
                // Primary '+' Add Connection button
                Surface(
                    onClick = onOpenAddChooser,
                    shape = CircleShape,
                    color = palette.accent,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(HcIcons.Plus, "Add Connection", tint = palette.onAccent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Swipeable 2-Page Content
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
            if (!isAgentMode) {
                if (page == 0) {
                    HomeTerminalsPage(
                        ui = ui,
                        settings = settings,
                        needsYouCount = needsYouCount,
                        onSearchQueryChange = onSearchQueryChange,
                        onToggleReorderMode = onToggleReorderMode,
                        onReorderSession = onReorderSession,
                        onResumeSession = onResumeSession,
                        onReconnectSession = onReconnectSession,
                        onCloseSession = onCloseSession,
                        onCloseAllSessions = onCloseAllSessions,
                        onConnectHost = onConnectHost,
                        onEditHost = onEditHost,
                        onDuplicateHost = onDuplicateHost,
                        onDeleteHost = onDeleteHost,
                        onTestHost = onTestHost,
                        onOpenAddChooser = onOpenAddChooser,
                        onOpenLanScanner = onOpenLanScanner,
                        onOpenHosts = onOpenHosts,
                        onOpenPalette = onOpenPalette,
                        onJumpToInbox = {
                            onSetHomePage(1)
                            scope.launch { pagerState.animateScrollToPage(1) }
                        },
                    )
                } else {
                    InboxAndUsagesPage(
                        ui = ui,
                        settings = settings,
                        onSetInboxTab = onSetInboxTab,
                        onToggleKeepAwake = onToggleKeepAwake,
                        onOpenDetail = onOpenInboxDetail,
                        onOpenTerminal = onOpenInboxEntryTerminal,
                        onApprove = onApproveAgent,
                        onDeny = onDenyAgent,
                        onReply = onReplyAgent,
                        onArchive = onArchiveAgent,
                        onRestoreArchived = onRestoreArchived,
                    )
                }
            } else {
                if (page == 0) {
                    HomeV2InboxPage(
                        ui = ui,
                        activeInbox = activeInbox,
                        onSearchQueryChange = onSearchQueryChange,
                        onSelectHostFilter = onSelectHostFilter,
                        onOpenPairHost = onOpenPairHost,
                        onOpenManualConnect = onOpenManualConnect,
                        onConnectHost = { onConnectHost(it, false) },
                        onOpenDetail = onOpenInboxDetail,
                        onOpenTerminal = onOpenInboxEntryTerminal,
                        onApprove = onApproveAgent,
                        onDeny = onDenyAgent,
                        onReply = onReplyAgent,
                        onArchive = onArchiveAgent,
                        onShowSpaces = {
                            onSetHomePage(1)
                            scope.launch { pagerState.animateScrollToPage(1) }
                        },
                    )
                } else {
                    HomeV2SpacesPage(
                        ui = ui,
                        onSelectHostFilter = onSelectHostFilter,
                        onResumeSession = onResumeSession,
                        onConnectHost = { onConnectHost(it, false) },
                        onOpenAddChooser = onOpenAddChooser,
                        onOpenHosts = onOpenHosts,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// HomeV1 — Terminal-focused Home (Active Sessions + Saved Connections)
// ---------------------------------------------------------------------------

@Composable
private fun HomeTerminalsPage(
    ui: HcUiState,
    settings: AppSettings,
    needsYouCount: Int,
    onSearchQueryChange: (String) -> Unit,
    onToggleReorderMode: () -> Unit,
    onReorderSession: (String, Int) -> Unit,
    onResumeSession: (String) -> Unit,
    onReconnectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onCloseAllSessions: () -> Unit,
    onConnectHost: (HostProfile, Boolean) -> Unit,
    onEditHost: (HostProfile) -> Unit,
    onDuplicateHost: (HostProfile) -> Unit,
    onDeleteHost: (String) -> Unit,
    onTestHost: (HostProfile) -> Unit,
    onOpenAddChooser: () -> Unit,
    onOpenLanScanner: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenPalette: () -> Unit,
    onJumpToInbox: () -> Unit,
) {
    val palette = LocalHcPalette.current
    var showCloseAllConfirm by remember { mutableStateOf(false) }
    var hostPendingDelete by remember { mutableStateOf<HostProfile?>(null) }

    val q = ui.homeSearchQuery.trim().lowercase()
    val filteredSessions = remember(ui.activeSessions, q) {
        if (q.isEmpty()) ui.activeSessions
        else ui.activeSessions.filter {
            it.hostName.lowercase().contains(q) ||
                it.terminalTitle.lowercase().contains(q) ||
                it.targetLabel.lowercase().contains(q)
        }
    }
    val filteredHosts = remember(ui.hosts, q) {
        if (q.isEmpty()) ui.hosts
        else ui.hosts.filter {
            it.displayName.lowercase().contains(q) ||
                it.host.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Search field (appears once there are connections or active sessions)
        if (ui.hosts.isNotEmpty() || ui.activeSessions.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = ui.homeSearchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search sessions & connections…", fontSize = 13.sp, color = palette.mutedFg) },
                    leadingIcon = { Icon(HcIcons.Search, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp)) },
                    trailingIcon = {
                        if (ui.homeSearchQuery.isNotEmpty()) {
                            TextButton(onClick = { onSearchQueryChange("") }) {
                                Text("Clear", fontSize = 11.5.sp)
                            }
                        } else {
                            Icon(
                                HcIcons.Command,
                                contentDescription = "Command Palette",
                                tint = palette.mutedFg,
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .size(16.dp)
                                    .clickable(onClick = onOpenPalette),
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Live Agent Attention Banner (ONLY shown when real agents need approval or are working!)
        if (needsYouCount > 0) {
            item {
                InsetCard(
                    onClick = onJumpToInbox,
                    borderColor = StatusColors.Blocked.copy(alpha = 0.5f),
                    containerColor = StatusColors.Blocked.copy(alpha = 0.08f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(28.dp).clip(CircleShape).background(StatusColors.Blocked.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HcIcons.Sparkles, null, tint = StatusColors.Blocked, modifier = Modifier.size(15.dp))
                            }
                            Column {
                                Text(
                                    text = if (needsYouCount == 1) "1 agent needs your approval" else "$needsYouCount agents need your approval",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.fg,
                                )
                                Text("Tap to review and approve in Inbox", fontSize = 11.5.sp, color = palette.mutedFg)
                            }
                        }
                        Icon(HcIcons.ChevronRight, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Active Sessions Section
        item {
            SectionLabel(
                title = "Active Sessions${if (ui.activeSessions.isNotEmpty()) " (${ui.activeSessions.size})" else ""}",
                trailing = if (ui.activeSessions.isNotEmpty()) {
                    {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ui.activeSessions.size > 1) {
                                Text(
                                    text = if (ui.homeReorderMode) "Done" else "Reorder",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (ui.homeReorderMode) palette.accent else palette.mutedFg,
                                    modifier = Modifier.clickable(onClick = onToggleReorderMode),
                                )
                            }
                            Text(
                                text = "Close All",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = StatusColors.Blocked,
                                modifier = Modifier.clickable { showCloseAllConfirm = true },
                            )
                        }
                    }
                } else null,
            )
        }

        if (filteredSessions.isEmpty()) {
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Terminal, null, tint = palette.mutedFg.copy(alpha = 0.65f), modifier = Modifier.size(24.dp))
                        Text(
                            text = if (q.isNotEmpty()) "No matching active sessions" else "No active sessions",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.fg,
                        )
                        Text(
                            text = if (ui.hosts.isEmpty()) "Add a connection below to start your first SSH, Mosh, or Herdr session."
                            else "Tap any saved connection below to open a live terminal session.",
                            fontSize = 12.sp,
                            color = palette.mutedFg,
                        )
                    }
                }
            }
        } else if (settings.homeSessionsAsList) {
            item {
                InsetCard {
                    filteredSessions.forEachIndexed { idx, session ->
                        ActiveSessionListRow(
                            session = session,
                            reorderMode = ui.homeReorderMode,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < filteredSessions.lastIndex,
                            onMoveUp = { onReorderSession(session.sessionKey, -1) },
                            onMoveDown = { onReorderSession(session.sessionKey, 1) },
                            onClick = { onResumeSession(session.sessionKey) },
                            onReconnect = { onReconnectSession(session.sessionKey) },
                            onClose = { onCloseSession(session.sessionKey) },
                        )
                        if (idx < filteredSessions.lastIndex) {
                            HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 52.dp))
                        }
                    }
                }
            }
        } else {
            items(filteredSessions, key = { "sess-${it.sessionKey}" }) { session ->
                val idx = filteredSessions.indexOfFirst { it.sessionKey == session.sessionKey }
                ActiveSessionPreviewCard(
                    session = session,
                    reorderMode = ui.homeReorderMode,
                    canMoveUp = idx > 0,
                    canMoveDown = idx < filteredSessions.lastIndex,
                    onMoveUp = { onReorderSession(session.sessionKey, -1) },
                    onMoveDown = { onReorderSession(session.sessionKey, 1) },
                    onClick = { onResumeSession(session.sessionKey) },
                    onReconnect = { onReconnectSession(session.sessionKey) },
                    onClose = { onCloseSession(session.sessionKey) },
                    onCloseAll = { showCloseAllConfirm = true },
                )
            }
        }

        // Saved Connections Section
        item {
            SectionLabel(
                title = "Saved Connections${if (ui.hosts.isNotEmpty()) " (${ui.hosts.size})" else ""}",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (ui.hosts.isNotEmpty()) {
                            Text(
                                text = "Manage",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.mutedFg,
                                modifier = Modifier.clickable(onClick = onOpenHosts),
                            )
                        }
                        Text(
                            text = "+ Add",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.clickable(onClick = onOpenAddChooser),
                        )
                    }
                },
            )
        }

        if (ui.hosts.isEmpty()) {
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Server, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                        }
                        Text("No saved connections", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(
                            "Connect via SSH, roaming Mosh, tmux, or Herdr Core. Pair with a QR code or scan your Wi-Fi network.",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.mutedFg,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onOpenAddChooser,
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(11.dp),
                            ) {
                                Icon(HcIcons.Plus, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Add Connection", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onOpenLanScanner,
                                modifier = Modifier.weight(0.9f),
                                shape = RoundedCornerShape(11.dp),
                            ) {
                                Icon(HcIcons.Wifi, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Scan LAN", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        } else if (filteredHosts.isEmpty()) {
            item {
                InsetCard {
                    Text(
                        text = "No saved connections match \"${ui.homeSearchQuery}\"",
                        fontSize = 13.sp,
                        color = palette.mutedFg,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            item {
                InsetCard {
                    filteredHosts.forEachIndexed { idx, host ->
                        val activeCount = ui.activeSessions.count { it.hostId == host.id }
                        val testState = ui.hostTestResults[host.id] ?: HostTestStatus.Idle
                        SavedConnectionRow(
                            host = host,
                            activeSessionCount = activeCount,
                            testStatus = testState,
                            onClick = { onConnectHost(host, false) },
                            onNewSession = { onConnectHost(host, true) },
                            onTest = { onTestHost(host) },
                            onEdit = { onEditHost(host) },
                            onDuplicate = { onDuplicateHost(host) },
                            onDelete = { hostPendingDelete = host },
                        )
                        if (idx < filteredHosts.lastIndex) {
                            HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(14.dp)) }
    }

    if (showCloseAllConfirm) {
        AlertDialog(
            onDismissRequest = { showCloseAllConfirm = false },
            containerColor = palette.surface,
            title = { Text("Close all ${ui.activeSessions.size} sessions?", color = palette.fg) },
            text = { Text("Active SSH and Mosh connections will be closed. Remote tmux and Herdr sessions stay running on your server.", fontSize = 13.sp, color = palette.mutedFg) },
            confirmButton = {
                Button(
                    onClick = { showCloseAllConfirm = false; onCloseAllSessions() },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked, contentColor = Color.White),
                ) { Text("Close All") }
            },
            dismissButton = { TextButton(onClick = { showCloseAllConfirm = false }) { Text("Cancel") } },
        )
    }

    hostPendingDelete?.let { victim ->
        AlertDialog(
            onDismissRequest = { hostPendingDelete = null },
            containerColor = palette.surface,
            title = { Text("Delete ${victim.displayName}?", color = palette.fg) },
            text = { Text("This removes ${victim.targetLabel} from your encrypted vault.", fontSize = 13.sp, color = palette.mutedFg) },
            confirmButton = {
                Button(
                    onClick = { hostPendingDelete = null; onDeleteHost(victim.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Blocked, contentColor = Color.White),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { hostPendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun transportTint(mode: TransportMode): Color = when (mode) {
    TransportMode.MOSH -> Color(0xFF14B8A6) // teal
    TransportMode.HERDR_CORE -> Color(0xFF8B5CF6) // violet
    TransportMode.SSH_SHELL -> Color(0xFF3B82F6) // blue
    TransportMode.TAILSCALE_SSH -> Color(0xFF0EA5E9) // tailscale cyan-blue
    TransportMode.TMUX -> Color(0xFFF59E0B) // amber
    TransportMode.ETERNAL_TERMINAL -> Color(0xFF6366F1) // indigo
    TransportMode.AUTO -> Color(0xFF38BDF8) // sky
}

@Composable
private fun ActiveSessionPreviewCard(
    session: ActiveSessionSummary,
    reorderMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    onCloseAll: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val badgeColor = transportTint(session.resolvedTransport)
    var menuExpanded by remember { mutableStateOf(false) }

    val statusDotColor = when (session.connectionState) {
        is SessionConnectionState.Connected -> StatusColors.Done
        is SessionConnectionState.Connecting, is SessionConnectionState.Authenticating, is SessionConnectionState.Reconnecting -> StatusColors.Working
        else -> StatusColors.Blocked
    }

    InsetCard(onClick = onClick) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Live terminal viewport preview canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.terminalBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth().padding(end = 68.dp)) {
                    if (session.previewLines.isEmpty()) {
                        Text(
                            text = when (val st = session.connectionState) {
                                is SessionConnectionState.Connecting -> st.stage
                                is SessionConnectionState.Reconnecting -> "Reconnecting in ${st.countdownSec}s…"
                                is SessionConnectionState.Disconnected -> st.message
                                else -> "Connected · Ready for input"
                            },
                            fontSize = 10.5.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = palette.mutedFg,
                            maxLines = 2,
                        )
                    } else {
                        session.previewLines.take(4).forEach { line ->
                            Text(
                                text = line,
                                fontSize = 10.sp,
                                lineHeight = 13.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.fg.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Top-right transport badge + live status dot
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    session.rttMs?.let { rtt ->
                        Text("${rtt}ms", fontSize = 9.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                    }
                    CompactBadge(label = session.resolvedTransport.badge.uppercase(), tint = badgeColor)
                }
            }

            HorizontalDivider(color = palette.border)

            // Bottom meta bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusDotColor))
                    Icon(HcIcons.forHostIcon(session.hostIcon), null, tint = palette.mutedFg, modifier = Modifier.size(15.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = session.hostName,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            session.multiplexerLabel?.let { mux ->
                                CompactBadge(label = mux, tint = palette.accent)
                            }
                            if (session.blockedAgentsCount > 0) {
                                CompactBadge(label = "${session.blockedAgentsCount} waiting", tint = StatusColors.Blocked)
                            }
                        }
                        Text(
                            text = session.terminalTitle,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = palette.mutedFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (reorderMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            shape = RoundedCornerShape(7.dp),
                            color = palette.appBg,
                            border = BorderStroke(0.7.dp, palette.border),
                        ) {
                            Icon(HcIcons.ArrowUp, "Move earlier", tint = if (canMoveUp) palette.fg else palette.border, modifier = Modifier.padding(5.dp).size(14.dp))
                        }
                        Surface(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            shape = RoundedCornerShape(7.dp),
                            color = palette.appBg,
                            border = BorderStroke(0.7.dp, palette.border),
                        ) {
                            Icon(HcIcons.ArrowDown, "Move later", tint = if (canMoveDown) palette.fg else palette.border, modifier = Modifier.padding(5.dp).size(14.dp))
                        }
                    }
                } else {
                    Box {
                        Surface(
                            onClick = { menuExpanded = true },
                            shape = CircleShape,
                            color = Color.Transparent,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(HcIcons.MoreVert, "Session options", tint = palette.mutedFg, modifier = Modifier.size(16.dp))
                            }
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("Resume") }, onClick = { menuExpanded = false; onClick() })
                            DropdownMenuItem(text = { Text("Reconnect") }, onClick = { menuExpanded = false; onReconnect() })
                            DropdownMenuItem(text = { Text("Close Session", color = StatusColors.Blocked) }, onClick = { menuExpanded = false; onClose() })
                            DropdownMenuItem(text = { Text("Close All Sessions", color = StatusColors.Blocked) }, onClick = { menuExpanded = false; onCloseAll() })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveSessionListRow(
    session: ActiveSessionSummary,
    reorderMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val badgeColor = transportTint(session.resolvedTransport)
    val dotColor = if (session.isConnected) StatusColors.Done else StatusColors.Blocked

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(session.hostName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CompactBadge(session.resolvedTransport.badge.uppercase(), badgeColor)
                }
                Text(session.terminalTitle, fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (reorderMode) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(HcIcons.ArrowUp, "Up", tint = if (canMoveUp) palette.fg else palette.border, modifier = Modifier.size(18.dp).clickable(enabled = canMoveUp, onClick = onMoveUp))
                Icon(HcIcons.ArrowDown, "Down", tint = if (canMoveDown) palette.fg else palette.border, modifier = Modifier.size(18.dp).clickable(enabled = canMoveDown, onClick = onMoveDown))
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!session.isConnected) {
                    Icon(HcIcons.Refresh, "Reconnect", tint = palette.accent, modifier = Modifier.size(16.dp).clickable(onClick = onReconnect))
                }
                Icon(HcIcons.Close, "Close", tint = palette.mutedFg, modifier = Modifier.size(16.dp).clickable(onClick = onClose))
            }
        }
    }
}

@Composable
private fun SavedConnectionRow(
    host: HostProfile,
    activeSessionCount: Int,
    testStatus: HostTestStatus,
    onClick: () -> Unit,
    onNewSession: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalHcPalette.current
    var menuOpen by remember { mutableStateOf(false) }
    val tint = transportTint(host.transport)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HcIcons.forHostIcon(host.icon), null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CompactBadge(label = host.transport.badge.uppercase(), tint = tint)
                    if (activeSessionCount > 0) {
                        CompactBadge(label = if (activeSessionCount == 1) "LIVE" else "$activeSessionCount LIVE", tint = StatusColors.Done)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.targetLabel,
                        fontSize = 11.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.mutedFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    when (testStatus) {
                        HostTestStatus.Testing -> Text("Testing…", fontSize = 10.5.sp, color = palette.accent)
                        is HostTestStatus.Success -> Text("OK · ${testStatus.rttMs}ms", fontSize = 10.5.sp, color = StatusColors.Done)
                        is HostTestStatus.Failed -> Text("Failed", fontSize = 10.5.sp, color = StatusColors.Blocked)
                        HostTestStatus.Idle -> Unit
                    }
                }
            }
        }

        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(HcIcons.MoreVert, "Connection options", tint = palette.mutedFg, modifier = Modifier.size(17.dp))
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Connect") }, onClick = { menuOpen = false; onClick() })
                DropdownMenuItem(text = { Text("Open New Session") }, onClick = { menuOpen = false; onNewSession() })
                DropdownMenuItem(text = { Text("Test Connection") }, onClick = { menuOpen = false; onTest() })
                DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Delete", color = StatusColors.Blocked) }, onClick = { menuOpen = false; onDelete() })
            }
        }
    }
}

// ---------------------------------------------------------------------------
// HomeV2 — Agent-focused Home (Inbox | Spaces + Host Filter Chips + Empty States)
// ---------------------------------------------------------------------------

@Composable
private fun HomeV2InboxPage(
    ui: HcUiState,
    activeInbox: List<InboxEntry>,
    onSearchQueryChange: (String) -> Unit,
    onSelectHostFilter: (String?) -> Unit,
    onOpenPairHost: () -> Unit,
    onOpenManualConnect: () -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenTerminal: (InboxEntry, Boolean) -> Unit,
    onApprove: (InboxEntry) -> Unit,
    onDeny: (InboxEntry) -> Unit,
    onReply: (InboxEntry, String) -> Unit,
    onArchive: (String) -> Unit,
    onShowSpaces: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val q = ui.homeSearchQuery.trim().lowercase()
    val filtered = remember(activeInbox, ui.homeHostFilterId, q) {
        activeInbox.filter { e ->
            (ui.homeHostFilterId == null || e.hostId == ui.homeHostFilterId) &&
                (q.isEmpty() || e.terminal.title.lowercase().contains(q) ||
                    e.hostName.lowercase().contains(q) ||
                    e.terminal.taskGoal.orEmpty().lowercase().contains(q))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Host Filter Chips (when hosts exist)
        if (ui.hosts.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    HostFilterChip(
                        label = "All hosts",
                        selected = ui.homeHostFilterId == null,
                        liveDot = ui.activeSessions.any { it.isConnected },
                        onClick = { onSelectHostFilter(null) },
                    )
                    ui.hosts.forEach { host ->
                        val live = ui.activeSessions.any { it.hostId == host.id && it.isConnected }
                        HostFilterChip(
                            label = host.displayName,
                            selected = ui.homeHostFilterId == host.id,
                            liveDot = live,
                            onClick = { onSelectHostFilter(host.id) },
                        )
                    }
                }
            }
        }

        if (ui.hosts.isEmpty()) {
            // HomeV2NoHosts empty state
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(HcIcons.Sparkles, null, tint = palette.accent, modifier = Modifier.size(24.dp))
                        }
                        Text("No hosts yet", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                        Text(
                            "Pair a host running Herdr or add an SSH connection to monitor coding agents and approve tool calls from your phone.",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = palette.mutedFg,
                        )
                        Button(onClick = onOpenPairHost, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Icon(HcIcons.QrCode, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Pair a Host", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(onClick = onOpenManualConnect, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Icon(HcIcons.Server, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Add SSH Connection")
                        }
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            // HomeV2NoAgents empty state
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(HcIcons.Inbox, null, tint = palette.mutedFg.copy(alpha = 0.65f), modifier = Modifier.size(28.dp))
                        Text("No running agents", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(
                            "Agents running inside a connected Herdr session appear here automatically with live status and one-tap approvals.",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.mutedFg,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ui.hosts.take(2).forEach { host ->
                                Button(onClick = { onConnectHost(host) }, shape = RoundedCornerShape(10.dp)) {
                                    Text("Open ${host.displayName}", fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(onClick = onShowSpaces, shape = RoundedCornerShape(10.dp)) {
                                Text("Show Spaces", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = ui.homeSearchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Filter agents…", fontSize = 13.sp, color = palette.mutedFg) },
                    leadingIcon = { Icon(HcIcons.Search, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val waiting = filtered.filter { it.status == AgentStatus.BLOCKED }
            val working = filtered.filter { it.status == AgentStatus.WORKING }
            val done = filtered.filter { it.status == AgentStatus.DONE }
            val idle = filtered.filter { it.status == AgentStatus.IDLE || it.status == AgentStatus.NONE }

            if (waiting.isNotEmpty()) {
                item { SectionLabel("Needs You (${waiting.size})") }
                items(waiting, key = { "v2-w-${it.id}" }) { entry ->
                    InboxEntryCard(
                        entry = entry,
                        onOpenDetail = { onOpenDetail(entry.id) },
                        onOpenTerminal = { onOpenTerminal(entry, false) },
                        onOpenChat = { onOpenTerminal(entry, true) },
                        onApprove = { onApprove(entry) },
                        onDeny = { onDeny(entry) },
                        onReply = { onReply(entry, it) },
                        onArchive = { onArchive(entry.address) },
                    )
                }
            }
            if (working.isNotEmpty()) {
                item { SectionLabel("Working (${working.size})") }
                items(working, key = { "v2-wk-${it.id}" }) { entry ->
                    InboxEntryCard(
                        entry = entry,
                        onOpenDetail = { onOpenDetail(entry.id) },
                        onOpenTerminal = { onOpenTerminal(entry, false) },
                        onOpenChat = { onOpenTerminal(entry, true) },
                        onApprove = null,
                        onDeny = null,
                        onReply = { onReply(entry, it) },
                        onArchive = { onArchive(entry.address) },
                    )
                }
            }
            if (done.isNotEmpty()) {
                item { SectionLabel("Done (${done.size})") }
                items(done, key = { "v2-d-${it.id}" }) { entry ->
                    InboxEntryCard(
                        entry = entry,
                        onOpenDetail = { onOpenDetail(entry.id) },
                        onOpenTerminal = { onOpenTerminal(entry, false) },
                        onOpenChat = { onOpenTerminal(entry, true) },
                        onApprove = null,
                        onDeny = null,
                        onReply = { onReply(entry, it) },
                        onArchive = { onArchive(entry.address) },
                    )
                }
            }
            if (idle.isNotEmpty()) {
                item { SectionLabel("Idle (${idle.size})") }
                items(idle, key = { "v2-i-${it.id}" }) { entry ->
                    InboxEntryCard(
                        entry = entry,
                        onOpenDetail = { onOpenDetail(entry.id) },
                        onOpenTerminal = { onOpenTerminal(entry, false) },
                        onOpenChat = { onOpenTerminal(entry, true) },
                        onApprove = null,
                        onDeny = null,
                        onReply = null,
                        onArchive = { onArchive(entry.address) },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(14.dp)) }
    }
}

@Composable
private fun HomeV2SpacesPage(
    ui: HcUiState,
    onSelectHostFilter: (String?) -> Unit,
    onResumeSession: (String) -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onOpenAddChooser: () -> Unit,
    onOpenHosts: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val visibleHosts = remember(ui.hosts, ui.homeHostFilterId) {
        if (ui.homeHostFilterId == null) ui.hosts else ui.hosts.filter { it.id == ui.homeHostFilterId }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ui.hosts.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    HostFilterChip("All hosts", ui.homeHostFilterId == null, ui.activeSessions.any { it.isConnected }) { onSelectHostFilter(null) }
                    ui.hosts.forEach { host ->
                        HostFilterChip(host.displayName, ui.homeHostFilterId == host.id, ui.activeSessions.any { it.hostId == host.id && it.isConnected }) {
                            onSelectHostFilter(host.id)
                        }
                    }
                }
            }
        }

        if (visibleHosts.isEmpty()) {
            item {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(HcIcons.Layers, null, tint = palette.mutedFg, modifier = Modifier.size(26.dp))
                        Text("No workspaces yet", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text("Add a host to launch workspaces and live terminal panes.", fontSize = 12.5.sp, color = palette.mutedFg)
                        Button(onClick = onOpenAddChooser, shape = RoundedCornerShape(10.dp)) { Text("Add Host") }
                    }
                }
            }
        } else {
            items(visibleHosts, key = { "sp-host-${it.id}" }) { host ->
                val hostSessions = ui.activeSessions.filter { it.hostId == host.id }
                InsetCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(HcIcons.forHostIcon(host.icon), null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                Column {
                                    Text(host.displayName, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                    Text(host.targetLabel, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                                }
                            }
                            if (hostSessions.isEmpty()) {
                                Button(
                                    onClick = { onConnectHost(host) },
                                    shape = RoundedCornerShape(9.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) { Text("Connect", fontSize = 12.sp) }
                            } else {
                                CompactBadge("${hostSessions.size} LIVE", StatusColors.Done)
                            }
                        }

                        if (hostSessions.isNotEmpty()) {
                            HorizontalDivider(color = palette.border)
                            hostSessions.forEach { s ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onResumeSession(s.sessionKey) }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(s.terminalTitle, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${s.resolvedTransport.badge.uppercase()}${s.multiplexerLabel?.let { " · $it" } ?: ""}",
                                            fontSize = 11.sp,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = palette.mutedFg,
                                        )
                                    }
                                    Icon(HcIcons.ChevronRight, null, tint = palette.mutedFg, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(onClick = onOpenHosts, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(11.dp)) {
                    Text("Manage All Hosts", fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun HostFilterChip(
    label: String,
    selected: Boolean,
    liveDot: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.surface,
        border = BorderStroke(0.85.dp, if (selected) palette.accent else palette.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (liveDot) Box(Modifier.size(6.5.dp).clip(CircleShape).background(StatusColors.Done))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) palette.accent else palette.fg,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Inbox & Usages Page (Page 1 of HomeV1) + InboxEntryCard + InboxDetailScreen
// ---------------------------------------------------------------------------

@Composable
private fun InboxAndUsagesPage(
    ui: HcUiState,
    settings: AppSettings,
    onSetInboxTab: (Int) -> Unit,
    onToggleKeepAwake: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenTerminal: (InboxEntry, Boolean) -> Unit,
    onApprove: (InboxEntry) -> Unit,
    onDeny: (InboxEntry) -> Unit,
    onReply: (InboxEntry, String) -> Unit,
    onArchive: (String) -> Unit,
    onRestoreArchived: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val visibleEntries = ui.inboxEntries.filter { it.address !in ui.archivedInboxAddresses }

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-tab bar: Inbox | Usages + Keep Awake toggle
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.8.dp, palette.border),
            ) {
                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ReviewTabPill("Inbox (${visibleEntries.size})", ui.inboxTabIndex == 0) { onSetInboxTab(0) }
                    ReviewTabPill("Usages", ui.inboxTabIndex == 1) { onSetInboxTab(1) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ui.archivedInboxAddresses.isNotEmpty()) {
                    TextButton(onClick = onRestoreArchived) {
                        Text("Restore (${ui.archivedInboxAddresses.size})", fontSize = 11.5.sp)
                    }
                }
                HeaderIconButton(
                    icon = HcIcons.Sun,
                    contentDescription = "Keep Screen On",
                    active = settings.keepScreenAwake,
                    activeTint = palette.minimizeYellow,
                    onClick = onToggleKeepAwake,
                )
            }
        }

        if (ui.inboxTabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (visibleEntries.isEmpty()) {
                    item {
                        InsetCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Icon(HcIcons.Inbox, null, tint = palette.mutedFg.copy(alpha = 0.65f), modifier = Modifier.size(28.dp))
                                Text("Inbox is clear", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(
                                    "Connect a Herdr Core host running coding agents to receive live permission approvals, questions, and completions here.",
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = palette.mutedFg,
                                )
                            }
                        }
                    }
                } else {
                    items(visibleEntries, key = { it.id }) { entry ->
                        InboxEntryCard(
                            entry = entry,
                            onOpenDetail = { onOpenDetail(entry.id) },
                            onOpenTerminal = { onOpenTerminal(entry, false) },
                            onOpenChat = { onOpenTerminal(entry, true) },
                            onApprove = if (entry.status == AgentStatus.BLOCKED) ({ onApprove(entry) }) else null,
                            onDeny = if (entry.status == AgentStatus.BLOCKED) ({ onDeny(entry) }) else null,
                            onReply = { onReply(entry, it) },
                            onArchive = { onArchive(entry.address) },
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ui.agentUsages.isEmpty()) {
                    item {
                        InsetCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Icon(HcIcons.Chart, null, tint = palette.mutedFg.copy(alpha = 0.65f), modifier = Modifier.size(28.dp))
                                Text("No usage data yet", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text(
                                    "Rate-limit and token usage meters populate automatically from connected hosts running coding agents.",
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = palette.mutedFg,
                                )
                            }
                        }
                    }
                } else {
                    items(ui.agentUsages, key = { it.id }) { quota ->
                        UsageQuotaCard(quota)
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxEntryCard(
    entry: InboxEntry,
    onOpenDetail: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenChat: () -> Unit,
    onApprove: (() -> Unit)?,
    onDeny: (() -> Unit)?,
    onReply: ((String) -> Unit)?,
    onArchive: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val statusColor = StatusColors.forStatus(entry.status)
    var showReplyBox by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("") }

    InsetCard(
        onClick = onOpenDetail,
        borderColor = if (entry.status == AgentStatus.BLOCKED) StatusColors.Blocked.copy(alpha = 0.45f) else palette.border,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = "${entry.hostName} · ${entry.spaceName}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.mutedFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CompactBadge(
                    label = when (entry.status) {
                        AgentStatus.BLOCKED -> "NEEDS YOU"
                        AgentStatus.WORKING -> "WORKING"
                        AgentStatus.DONE -> "DONE"
                        else -> "IDLE"
                    },
                    tint = statusColor,
                )
            }

            Text(
                text = entry.terminal.taskGoal ?: entry.terminal.title.ifBlank { entry.address },
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.fg,
            )

            val summary = entry.chatSession?.pendingApproval?.commandOrDetail ?: entry.terminal.taskSummary
            if (!summary.isNullOrBlank()) {
                Text(summary, fontSize = 12.5.sp, lineHeight = 17.5.sp, color = palette.mutedFg, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }

            // Inline approval & reply actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onApprove != null && onDeny != null) {
                    Button(
                        onClick = onApprove,
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                    ) { Text("Allow", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        onClick = onDeny,
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                    ) { Text("Deny", fontSize = 11.5.sp, color = StatusColors.Blocked, maxLines = 1, softWrap = false) }
                }
                if (onReply != null) {
                    TextButton(
                        onClick = { showReplyBox = !showReplyBox },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Text("Reply", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onOpenChat,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                ) { Text("Chat", fontSize = 11.5.sp, maxLines = 1, softWrap = false) }
                TextButton(
                    onClick = onOpenTerminal,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                ) { Text("Terminal", fontSize = 11.5.sp, maxLines = 1, softWrap = false) }
            }

            if (showReplyBox && onReply != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = { Text("Send reply to agent…", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            if (replyText.isNotBlank()) {
                                onReply(replyText)
                                replyText = ""
                                showReplyBox = false
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                    ) { Text("Send", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun UsageQuotaCard(quota: AgentUsageQuota) {
    val palette = LocalHcPalette.current
    InsetCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(quota.provider, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                CompactBadge(quota.planLabel, palette.accent)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Session window", fontSize = 12.sp, color = palette.mutedFg)
                    Text("${quota.sessionUsedPercent}% · ${quota.sessionResetLabel}", fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                }
                LinearProgressIndicator(
                    progress = { (quota.sessionUsedPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = palette.accent,
                    trackColor = palette.border,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Weekly window", fontSize = 12.sp, color = palette.mutedFg)
                    Text("${quota.weeklyUsedPercent}% · ${quota.weeklyResetLabel}", fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                }
                LinearProgressIndicator(
                    progress = { (quota.weeklyUsedPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = palette.previewBlue,
                    trackColor = palette.border,
                )
            }
            Text(quota.tokenSummary, fontSize = 11.5.sp, color = palette.mutedFg)
        }
    }
}

/**
 * Dedicated Inbox Detail Screen (`inbox/[id]`) matching `InboxDetailScreen`.
 */
@Composable
fun InboxDetailScreen(
    entry: InboxEntry?,
    onOpenTerminal: (InboxEntry) -> Unit,
    onOpenChat: (InboxEntry) -> Unit,
    onApprove: (InboxEntry) -> Unit,
    onDeny: (InboxEntry) -> Unit,
    onReply: (InboxEntry, String) -> Unit,
    onArchive: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    if (entry == null) {
        Box(modifier = modifier.fillMaxSize().background(palette.appBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Agent event no longer active", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                OutlinedButton(onClick = onBack) { Text("Back to Inbox") }
            }
        }
        return
    }

    var reply by remember { mutableStateOf("") }
    val statusColor = StatusColors.forStatus(entry.status)

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.appBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            InsetCard(borderColor = statusColor.copy(alpha = 0.45f)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactBadge(
                            label = when (entry.status) {
                                AgentStatus.BLOCKED -> "PERMISSION / ACTION NEEDED"
                                AgentStatus.WORKING -> "WORKING"
                                AgentStatus.DONE -> "COMPLETED"
                                else -> "IDLE"
                            },
                            tint = statusColor,
                        )
                        Text(entry.hostName, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                    }
                    Text(
                        text = entry.terminal.taskGoal ?: entry.terminal.title.ifBlank { entry.address },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.fg,
                    )
                    val detail = entry.chatSession?.pendingApproval?.commandOrDetail ?: entry.terminal.taskSummary
                    if (!detail.isNullOrBlank()) {
                        Text(detail, fontSize = 13.5.sp, lineHeight = 20.sp, color = palette.mutedFg)
                    }
                }
            }
        }

        // Metadata card
        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Details")
                    InboxMetaRow("Space", entry.spaceName)
                    InboxMetaRow("Working Dir", entry.terminal.cwd.ifBlank { "~" })
                    InboxMetaRow("Address", entry.address)
                    entry.terminal.agentApp?.let { InboxMetaRow("Agent", it) }
                    if (entry.terminal.turn > 0) InboxMetaRow("Turn", "#${entry.terminal.turn}")
                }
            }
        }

        // Actions
        if (entry.status == AgentStatus.BLOCKED) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onApprove(entry) },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done, contentColor = Color.White),
                    ) { Text("Approve", fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = { onDeny(entry) },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("Deny", color = StatusColors.Blocked, fontWeight = FontWeight.SemiBold) }
                }
            }
        }

        // Reply composer
        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reply to agent", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    OutlinedTextField(
                        value = reply,
                        onValueChange = { reply = it },
                        placeholder = { Text("Type follow-up instructions…", fontSize = 13.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (reply.isNotBlank()) {
                                onReply(entry, reply)
                                reply = ""
                            }
                        },
                        enabled = reply.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Send Reply") }
                }
            }
        }

        // Open Terminal / Chat / Archive
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { onOpenTerminal(entry) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(11.dp)) {
                    Icon(HcIcons.Terminal, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Terminal", fontSize = 13.sp)
                }
                OutlinedButton(onClick = { onOpenChat(entry) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(11.dp)) {
                    Icon(HcIcons.ChatBubble, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Chat", fontSize = 13.sp)
                }
            }
        }

        item {
            TextButton(
                onClick = { onArchive(entry.address); onBack() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Archive from Inbox", color = palette.mutedFg) }
        }
    }
}

@Composable
private fun InboxMetaRow(label: String, value: String) {
    val palette = LocalHcPalette.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = palette.mutedFg)
        Text(value, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------
// HomeStyleSheet & HomeServerSheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeStyleSheet(
    settings: AppSettings,
    onSelectMode: (HomeMode) -> Unit,
    onToggleList: (Boolean) -> Unit,
    onToggleKeepAwake: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Home Style", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = palette.fg)
            Text("Switch anytime between Terminal-focused and Agent-focused layouts.", fontSize = 12.5.sp, color = palette.mutedFg)

            HomeStyleChoiceCard(
                title = "Terminal-focused",
                subtitle = "Active session preview cards and saved SSH / Mosh / Herdr connections.",
                icon = HcIcons.Terminal,
                accentColor = palette.previewBlue,
                selected = settings.homeMode == HomeMode.TERMINAL_FOCUSED,
                isAgentStyle = false,
                onClick = { onSelectMode(HomeMode.TERMINAL_FOCUSED) },
            )
            HomeStyleChoiceCard(
                title = "Agent-focused",
                subtitle = "Inbox approvals, coding agent status, and host spaces front and center.",
                icon = HcIcons.Sparkles,
                accentColor = palette.accent,
                selected = settings.homeMode == HomeMode.AGENT_FOCUSED,
                isAgentStyle = true,
                onClick = { onSelectMode(HomeMode.AGENT_FOCUSED) },
            )

            InsetCard {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Show active sessions as list", fontSize = 13.5.sp, color = palette.fg)
                        Switch(checked = settings.homeSessionsAsList, onCheckedChange = onToggleList)
                    }
                    HorizontalDivider(color = palette.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Keep screen awake", fontSize = 13.5.sp, color = palette.fg)
                        Switch(checked = settings.keepScreenAwake, onCheckedChange = onToggleKeepAwake)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeServerSheet(
    servers: List<RemoteDevServer>,
    loading: Boolean,
    hasConnectedHosts: Boolean,
    onSelectServer: (RemoteDevServer) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Web Servers", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.previewBlue)
                } else {
                    TextButton(onClick = onRefresh) { Text("Refresh", fontSize = 12.5.sp) }
                }
            }

            if (!hasConnectedHosts) {
                Text("Connect to an SSH or Herdr host to discover listening localhost web servers.", fontSize = 13.sp, color = palette.mutedFg)
            } else if (servers.isEmpty()) {
                InsetCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(HcIcons.Globe, null, tint = palette.mutedFg, modifier = Modifier.size(26.dp))
                        Text("No listening web servers detected", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text("Start a dev server (Vite, Next.js, Flask, etc.) on your remote host and tap Refresh.", fontSize = 12.sp, color = palette.mutedFg)
                    }
                }
            } else {
                InsetCard {
                    servers.forEachIndexed { idx, srv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectServer(srv) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(HcIcons.Globe, null, tint = palette.previewBlue, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("${srv.hostName} :${srv.port}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                                    Text("${srv.processName} · forward via SSH tunnel", fontSize = 11.5.sp, color = palette.mutedFg)
                                }
                            }
                            Text("Preview", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.previewBlue)
                        }
                        if (idx < servers.lastIndex) HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared Hub Chrome Helpers
// ---------------------------------------------------------------------------

@Composable
private fun HubSwitchPill(
    label: String,
    icon: ImageVector,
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = if (selected) palette.accent else palette.mutedFg, modifier = Modifier.size(13.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.accent else palette.mutedFg,
                maxLines = 1,
                softWrap = false,
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(StatusColors.Blocked)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(badgeCount.toString(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    activeTint: Color = LocalHcPalette.current.accent,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) activeTint.copy(alpha = 0.14f) else palette.surface,
        border = BorderStroke(0.8.dp, if (active) activeTint.copy(alpha = 0.4f) else palette.border),
        modifier = Modifier.size(32.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = if (active) activeTint else palette.fg, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun ReviewTabPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.accent else palette.mutedFg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
