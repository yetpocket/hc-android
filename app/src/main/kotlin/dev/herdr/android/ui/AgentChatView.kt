package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.ApprovalPrompt
import dev.herdr.core.herdr.ChatMessage
import dev.herdr.core.herdr.ChatRole
import dev.herdr.core.herdr.ChatSessionParser
import dev.herdr.core.herdr.PermissionMode
import dev.herdr.core.herdr.ToolStep
import kotlinx.coroutines.launch

private val AVAILABLE_MODELS = listOf(
    "claude-opus-4-6",
    "claude-sonnet-4-6",
    "claude-haiku-4-5",
    "gpt-5-codex",
    "o3-mini",
)

/**
 * Native Coding Agent Chat View rendered over a live Herdr/tmux terminal session:
 * - Meta strip: Agent icon, Model picker, Context Stamina Ring, expandable Subagents Activity Panel
 * - Structured messages: User bubbles, collapsible Thinking cards, tappable Tool Step cards,
 *   inline Approve/Deny cards
 * - Interactive right-edge Chat Minimap with hold-and-scrub floating Prompt Card preview
 * - Rounded mobile Composer: Permission Mode switcher, removable paste/file chips, Attach,
 *   History, Voice Dictation, raw Terminal toggle, and circular Send button
 */
@Composable
fun AgentChatView(
    session: AgentChatSession,
    onSendMessage: (String) -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onPermissionModeChange: (PermissionMode) -> Unit,
    onModelChange: (String) -> Unit,
    onCopyAll: (String) -> Unit,
    onAttachFile: () -> Unit,
    onOpenDictation: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onSwitchToTerminal: () -> Unit = {},
    onSyncJsonl: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var draft by remember { mutableStateOf("") }
    var showModelPicker by remember { mutableStateOf(false) }
    var showActivityPanel by remember { mutableStateOf(false) }
    var scrubbedIdx by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.appBg)
    ) {
        // Chat Meta Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    onClick = { showModelPicker = true },
                    shape = RoundedCornerShape(9.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(HcIcons.Sparkles, null, tint = palette.accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = session.modelName,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Medium,
                            color = palette.fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                session.contextUsagePercent?.let { pct ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StaminaRing(usedPercent = pct, size = 18.dp, strokeWidth = 2.2.dp)
                        Text(
                            text = "${pct}%",
                            fontSize = 10.5.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = palette.mutedFg,
                        )
                    }
                }

                if (session.subagents.isNotEmpty()) {
                    Surface(
                        onClick = { showActivityPanel = !showActivityPanel },
                        shape = RoundedCornerShape(9.dp),
                        color = if (showActivityPanel) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                        border = BorderStroke(0.8.dp, palette.accent.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(StatusColors.Working))
                            Text(
                                text = "${session.subagents.size}",
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ChatMetaIconButton(HcIcons.Refresh, "Sync JSONL", onClick = onSyncJsonl)
                ChatMetaIconButton(HcIcons.Copy, "Copy all transcript") {
                    onCopyAll(ChatSessionParser.formatAllAsTranscript(session))
                }
            }
        }

        // Expandable Subagents & Background Shells Activity Panel
        if (showActivityPanel && session.subagents.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(HcIcons.Cpu, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text("Activity Panel · Subagents & Shells", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    }
                    Icon(
                        HcIcons.Close, "Close",
                        tint = palette.mutedFg,
                        modifier = Modifier.size(14.dp).clickable { showActivityPanel = false },
                    )
                }
                session.subagents.forEach { sub ->
                    val dotColor = if (sub.status == "running") StatusColors.Working else StatusColors.Idle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.appBg)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                            Text(sub.label, fontSize = 11.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                        }
                        CompactBadge(label = sub.status.uppercase(), tint = dotColor)
                    }
                }
            }
        }

        HorizontalDivider(color = palette.border)

        // Messages List + Interactive Right-Edge Chat Minimap Scrubber
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (session.messages.isEmpty()) {
                        item {
                            InsetCard {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("Live Chat Lens", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                    Text(
                                        text = "Synced directly with terminal ${session.terminalAddress}. Send a prompt below or tap refresh to pull full JSONL transcripts.",
                                        fontSize = 12.5.sp,
                                        color = palette.mutedFg,
                                    )
                                }
                            }
                        }
                    }
                    items(session.messages, key = { it.id }) { msg ->
                        ChatMessageBlock(msg)
                    }
                }

                // Interactive Minimap Scrubber
                if (session.messages.size >= 2) {
                    Column(
                        modifier = Modifier
                            .width(18.dp)
                            .fillMaxHeight()
                            .background(palette.surface.copy(alpha = 0.45f))
                            .pointerInput(session.messages) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (scrubbedIdx in session.messages.indices) {
                                            val target = scrubbedIdx
                                            scope.launch { listState.animateScrollToItem(target) }
                                        }
                                        scrubbedIdx = -1
                                    },
                                    onDragCancel = { scrubbedIdx = -1 },
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        val ratio = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        scrubbedIdx = (ratio * (session.messages.lastIndex)).toInt()
                                            .coerceIn(0, session.messages.lastIndex)
                                    },
                                )
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Top),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        session.messages.forEachIndexed { idx, msg ->
                            val selected = idx == scrubbedIdx
                            val color = when {
                                selected -> palette.accent
                                msg.role == ChatRole.USER -> palette.accent.copy(alpha = 0.75f)
                                msg.toolSteps.isNotEmpty() -> StatusColors.Working
                                else -> palette.mutedFg.copy(alpha = 0.45f)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (selected) 12.dp else if (msg.toolSteps.isNotEmpty()) 8.dp else 5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(color)
                                    .clickable { scope.launch { listState.animateScrollToItem(idx) } }
                            )
                        }
                    }
                }
            }

            // Floating Prompt Card Preview while scrubbing Minimap
            if (scrubbedIdx in session.messages.indices) {
                val previewMsg = session.messages[scrubbedIdx]
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceElevated.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 26.dp)
                        .widthIn(max = 240.dp),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Turn ${scrubbedIdx + 1} · ${previewMsg.role.name}",
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent,
                        )
                        Text(
                            text = previewMsg.text.ifBlank { "${previewMsg.toolSteps.size} tool calls" },
                            fontSize = 11.5.sp,
                            color = palette.fg,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Inline Approval Card for Blocked Agents
        session.pendingApproval?.let { approval ->
            ApprovalCard(
                approval = approval,
                onApprove = onApprove,
                onDeny = onDeny,
            )
        }

        // Bottom Rounded Native Chat Composer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Permission Mode pills + Terminal return shortcut
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PermissionMode.entries.forEach { mode ->
                        val active = session.permissionMode == mode
                        Surface(
                            onClick = { onPermissionModeChange(mode) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                            border = BorderStroke(0.85.dp, if (active) palette.accent else palette.border),
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.accent else palette.mutedFg,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Surface(
                    onClick = onSwitchToTerminal,
                    shape = RoundedCornerShape(8.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.8.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(HcIcons.Terminal, null, tint = palette.mutedFg, modifier = Modifier.size(12.dp))
                        Text("TUI", fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                    }
                }
            }

            // Rounded pill input bar
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.appBg,
                border = BorderStroke(0.9.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ComposerIconBtn(HcIcons.Attach, "Attach file", palette.mutedFg, onAttachFile)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = "Message ${session.agentApp}…",
                                fontSize = 13.5.sp,
                                color = palette.subtleFg,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = TextStyle(color = palette.fg, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(palette.accent),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    ComposerIconBtn(HcIcons.History, "History", palette.mutedFg, onOpenHistory)
                    ComposerIconBtn(HcIcons.Mic, "Dictation", palette.accent, onOpenDictation)

                    // Circular Send button
                    val canSend = draft.isNotBlank()
                    Surface(
                        onClick = {
                            if (canSend) {
                                onSendMessage(draft)
                                draft = ""
                            }
                        },
                        shape = CircleShape,
                        color = if (canSend) palette.accent else palette.surfaceElevated,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = HcIcons.ArrowUp,
                                contentDescription = "Send",
                                tint = if (canSend) palette.onAccent else palette.subtleFg,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            containerColor = palette.surface,
            title = { Text("Select Model", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    AVAILABLE_MODELS.forEach { model ->
                        val active = model == session.modelName
                        Surface(
                            onClick = { onModelChange(model); showModelPicker = false },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                            border = BorderStroke(0.8.dp, if (active) palette.accent else palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = model,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.5.sp,
                                    color = if (active) palette.accent else palette.fg,
                                )
                                if (active) Icon(HcIcons.Check, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showModelPicker = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun ChatMessageBlock(msg: ChatMessage) {
    val palette = LocalHcPalette.current
    var expandThinking by remember(msg.id) { mutableStateOf(false) }
    var expandTools by remember(msg.id) { mutableStateOf(true) }

    val isUser = msg.role == ChatRole.USER
    val isSystem = msg.role == ChatRole.SYSTEM

    if (isUser) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 5.dp),
                color = palette.accent.copy(alpha = if (palette.isLight) 0.14f else 0.19f),
                border = BorderStroke(0.85.dp, palette.accent.copy(alpha = 0.35f)),
                modifier = Modifier.widthIn(max = 310.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = msg.text,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = palette.fg,
                    )
                    if (msg.attachments.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            msg.attachments.forEach { file ->
                                CompactBadge(label = file.substringAfterLast('/'), tint = palette.accent)
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (isSystem) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.75.dp, palette.border),
            ) {
                Text(
                    text = msg.text,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.mutedFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        return
    }

    // Assistant turn card
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Collapsible Thinking Card
        if (!msg.thinking.isNullOrBlank()) {
            Surface(
                onClick = { expandThinking = !expandThinking },
                shape = RoundedCornerShape(11.dp),
                color = palette.surface,
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(HcIcons.Sparkles, null, tint = palette.mutedFg, modifier = Modifier.size(13.dp))
                            Text(
                                text = if (expandThinking) "Thinking" else "Thinking · tap to expand",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.mutedFg,
                            )
                        }
                        Icon(
                            imageVector = if (expandThinking) HcIcons.Minimize else HcIcons.ChevronRight,
                            contentDescription = null,
                            tint = palette.subtleFg,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (expandThinking) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = msg.thinking!!,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = palette.mutedFg,
                        )
                    }
                }
            }
        }

        // Tappable Tool Call Cards
        if (msg.toolSteps.isNotEmpty()) {
            ToolStepsCard(
                steps = msg.toolSteps,
                expanded = expandTools,
                onToggle = { expandTools = !expandTools },
            )
        }

        // Assistant response body
        if (msg.text.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg.text,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = palette.fg,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolStepsCard(
    steps: List<ToolStep>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(12.dp),
        color = palette.terminalBg,
        border = BorderStroke(0.85.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(HcIcons.Terminal, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                    Text(
                        text = "${steps.size} tool call${if (steps.size == 1) "" else "s"}",
                        fontSize = 11.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                    )
                }
                Icon(
                    imageVector = if (expanded) HcIcons.Minimize else HcIcons.ChevronRight,
                    contentDescription = null,
                    tint = palette.subtleFg,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (expanded) {
                steps.forEach { step ->
                    val dotColor = when {
                        step.isError -> StatusColors.Blocked
                        step.isRunning -> StatusColors.Working
                        else -> StatusColors.Done
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.surface.copy(alpha = 0.65f))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                            Text(
                                text = "${step.toolName}(${step.summary})",
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Medium,
                                color = palette.fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (step.output.isNotBlank()) {
                            Text(
                                text = step.output,
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalCard(
    approval: ApprovalPrompt,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        color = StatusColors.Blocked.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, StatusColors.Blocked.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(StatusColors.Blocked))
                Text(
                    text = approval.title,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = StatusColors.Blocked,
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = palette.terminalBg,
                border = BorderStroke(0.75.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = approval.commandOrDetail,
                    fontSize = 12.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onApprove,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(38.dp),
                ) {
                    Icon(HcIcons.Check, null, tint = Color(0xFF0E1015), modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Approve", color = Color(0xFF0E1015), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onDeny,
                    border = BorderStroke(1.dp, StatusColors.Blocked.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(38.dp),
                ) {
                    Icon(HcIcons.Close, null, tint = StatusColors.Blocked, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Deny", color = StatusColors.Blocked, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ChatMetaIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = palette.appBg,
        border = BorderStroke(0.75.dp, palette.border),
        modifier = Modifier.size(28.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = palette.mutedFg, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun ComposerIconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(17.dp))
    }
}
