package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.ApprovalPrompt
import dev.herdr.core.herdr.ChatMessage
import dev.herdr.core.herdr.ChatRole
import dev.herdr.core.herdr.ChatSessionParser
import dev.herdr.core.herdr.PermissionMode
import dev.herdr.core.herdr.ToolStep

private val AVAILABLE_MODELS = listOf(
    "claude-opus-4-6",
    "claude-sonnet-4-6",
    "claude-haiku-4-5",
    "gpt-5-codex",
    "o3-mini",
)

/**
 * Dual-mode structured Coding Agent Chat View aligned with `herdr-app` (`hcapp`) chat mode:
 * - Collapsible Thinking & Tool/Bash Step Cards
 * - Inline Approve / Deny banner for blocked agents
 * - Bottom Permission Mode Switcher (Ask / Auto / Plan) & Model Picker
 * - Copy All Transcript, File/Photo Attachment upload, Voice Dictation composer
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
    onSyncJsonl: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    var showModelPicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Chat Meta Bar: agent badge, model picker, context %, Copy All
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "✦ ${session.agentApp}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Surface(
                    onClick = { showModelPicker = true },
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = "${session.modelName} ▾",
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                session.contextUsagePercent?.let { pct ->
                    Text(
                        text = "${pct}% ctx",
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Sync JSONL",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onSyncJsonl),
                )
                Text(
                    text = "Copy All",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        onCopyAll(ChatSessionParser.formatAllAsTranscript(session))
                    },
                )
            }
        }

        // Subagent pulse bar
        if (session.subagents.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Subagents:", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                session.subagents.take(3).forEach { sub ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(StatusColors.Working))
                        Text(sub.label, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Messages list + right-edge Session Minimap scrubber
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (session.messages.isEmpty()) {
                    item {
                        Text(
                            text = "Chat view syncs directly with terminal ${session.terminalAddress}. Tap Sync JSONL to pull full Claude/Codex logs or send a prompt below.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(session.messages, key = { it.id }) { msg ->
                    ChatMessageCard(msg)
                }
            }

            if (session.messages.size >= 2) {
                Column(
                    modifier = Modifier
                        .width(18.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Top),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    session.messages.forEachIndexed { idx, msg ->
                        val color = when {
                            msg.role == ChatRole.USER -> MaterialTheme.colorScheme.primary
                            msg.toolSteps.isNotEmpty() -> StatusColors.Working
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (msg.toolSteps.isNotEmpty()) 8.dp else 5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(color)
                                .clickable { scope.launch { listState.animateScrollToItem(idx) } }
                        )
                    }
                }
            }
        }

        // Pending approval card for blocked agents
        session.pendingApproval?.let { approval ->
            ApprovalCard(
                approval = approval,
                onApprove = onApprove,
                onDeny = onDeny,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Bottom Permission Mode Switcher + Composer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PermissionMode.entries.forEach { mode ->
                        val active = session.permissionMode == mode
                        Surface(
                            onClick = { onPermissionModeChange(mode) },
                            shape = RoundedCornerShape(6.dp),
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "📎 Upload",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onAttachFile),
                    )
                    Text(
                        text = "🎙 Mic",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onOpenDictation),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Message ${session.agentApp}…", fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                Button(
                    onClick = {
                        if (draft.isNotBlank()) {
                            onSendMessage(draft)
                            draft = ""
                        }
                    },
                    enabled = draft.isNotBlank(),
                ) {
                    Text("Send")
                }
            }
        }
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("Select Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AVAILABLE_MODELS.forEach { model ->
                        Surface(
                            onClick = { onModelChange(model); showModelPicker = false },
                            shape = RoundedCornerShape(8.dp),
                            color = if (model == session.modelName) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = model,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                color = if (model == session.modelName) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showModelPicker = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun ChatMessageCard(msg: ChatMessage) {
    var expandThinking by remember(msg.id) { mutableStateOf(false) }
    var expandTools by remember(msg.id) { mutableStateOf(false) }

    val isUser = msg.role == ChatRole.USER
    val isSystem = msg.role == ChatRole.SYSTEM
    val containerColor = when {
        isUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        isSystem -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = when (msg.role) {
                    ChatRole.USER -> "You"
                    ChatRole.ASSISTANT -> "Agent"
                    ChatRole.TOOL -> "Tool"
                    ChatRole.SYSTEM -> "System"
                },
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!msg.thinking.isNullOrBlank()) {
                Surface(
                    onClick = { expandThinking = !expandThinking },
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = if (expandThinking) "▾ Thinking" else "▸ Thinking (tap to expand)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (expandThinking) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = msg.thinking!!,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (msg.toolSteps.isNotEmpty()) {
                ToolStepsGroup(
                    steps = msg.toolSteps,
                    expanded = expandTools,
                    onToggle = { expandTools = !expandTools },
                )
            }

            if (msg.text.isNotBlank()) {
                Text(
                    text = msg.text,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

@Composable
private fun ToolStepsGroup(
    steps: List<ToolStep>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "${if (expanded) "▾" else "▸"} ${steps.size} tool step${if (steps.size == 1) "" else "s"}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = JetBrainsMonoFamily,
                color = MaterialTheme.colorScheme.primary,
            )
            if (expanded) {
                steps.forEach { step ->
                    Column(modifier = Modifier.padding(start = 6.dp, top = 2.dp)) {
                        Text(
                            text = "${if (step.isRunning) "◐" else "⏺"} ${step.toolName}(${step.summary})",
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (step.output.isNotBlank()) {
                            Text(
                                text = step.output,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    Surface(
        color = StatusColors.Blocked.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, StatusColors.Blocked.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "⚠ ${approval.title}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = StatusColors.Blocked,
            )
            Text(
                text = approval.commandOrDetail,
                fontSize = 12.sp,
                fontFamily = JetBrainsMonoFamily,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onApprove,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Approve", color = Color(0xFF0E1015), fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onDeny,
                    border = BorderStroke(1.dp, StatusColors.Blocked),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Deny", color = StatusColors.Blocked)
                }
            }
        }
    }
}
