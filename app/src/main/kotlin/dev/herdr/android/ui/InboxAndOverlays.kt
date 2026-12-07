package dev.herdr.android.ui

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.terminal.DictationEngine
import dev.herdr.core.terminal.DictationReplacement
import dev.herdr.core.terminal.ShortcutCategory
import dev.herdr.core.terminal.TerminalShortcut
import dev.herdr.core.terminal.TranscriptionRecord
import dev.herdr.core.transport.RemoteSessionCandidate
import java.util.UUID

/**
 * Unified Agent Inbox (Herdr Attention Rollup):
 * lists every Blocked & Done agent across all machines with one-tap Approve / Deny / Open.
 */
@Composable
fun AgentInboxScreen(
    workspace: HerdrWorkspace,
    onOpenAgent: (String) -> Unit,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inbox = workspace.inboxAgents()
    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("✦ Agent Inbox (${inbox.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "Blocked & Done across machines",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (inbox.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("All agents caught up ✓", color = StatusColors.Done, fontSize = 14.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(inbox, key = { it.address }) { agent ->
                    InboxAgentCard(
                        agent = agent,
                        onOpen = { onOpenAgent(agent.address) },
                        onApprove = { onApprove(agent.address) },
                        onDeny = { onDeny(agent.address) },
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxAgentCard(
    agent: TerminalRecord,
    onOpen: () -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val status = agent.effectiveStatus()
    val statusColor = StatusColors.forStatus(status)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = agent.taskGoal ?: agent.title.ifBlank { agent.address },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = status.wireWord.uppercase(),
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = statusColor,
                )
            }
            if (!agent.taskSummary.isNullOrBlank()) {
                Text(agent.taskSummary!!, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = "${agent.agentApp ?: "agent"} · ${agent.address} · ${agent.cwd}",
                fontSize = 10.sp,
                fontFamily = JetBrainsMonoFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status == AgentStatus.BLOCKED) {
                    Button(
                        onClick = onApprove,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.Done),
                    ) { Text("Approve", color = Color(0xFF0E1015), fontSize = 12.sp) }
                    OutlinedButton(onClick = onDeny) { Text("Deny", color = StatusColors.Blocked, fontSize = 12.sp) }
                }
                OutlinedButton(onClick = onOpen) { Text("Open Pane", fontSize = 12.sp) }
            }
        }
    }
}

/**
 * Herdr Command Palette (^P): fuzzy search across Herdr actions, spaces, agents, and shortcuts.
 */
data class PaletteEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val onRun: () -> Unit,
)

@Composable
fun CommandPaletteDialog(
    entries: List<PaletteEntry>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, entries) {
        if (query.isBlank()) entries
        else entries.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.subtitle.contains(query, ignoreCase = true) ||
                it.badge.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Command Palette (^P)", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Type command, space, agent, or rune…", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Surface(
                            onClick = { item.onRun(); onDismiss() },
                            shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(item.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    text = item.badge,
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Categorized Shortcuts & Custom Runes Sheet + inline creator.
 */
@Composable
fun ShortcutsAndRunesDialog(
    shortcuts: List<TerminalShortcut>,
    onTrigger: (TerminalShortcut) -> Unit,
    onAddShortcut: (TerminalShortcut) -> Unit,
    onDeleteShortcut: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedCategory by remember { mutableStateOf(ShortcutCategory.HERDR.name) }
    var showCreate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Shortcuts & Runes", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showCreate = !showCreate }) {
                    Text(if (showCreate) "List" else "+ New Rune")
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showCreate) {
                    var label by remember { mutableStateOf("") }
                    var desc by remember { mutableStateOf("") }
                    var seq by remember { mutableStateOf("") }
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label (e.g. Deploy)") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(value = seq, onValueChange = { seq = it }, label = { Text("Command / Key Sequence (\\r for Enter)") })
                    Button(
                        enabled = label.isNotBlank() && seq.isNotBlank(),
                        onClick = {
                            val expanded = seq.replace("\\r", "\r").replace("\\n", "\n").replace("\\e", "\u001B")
                            onAddShortcut(
                                TerminalShortcut(
                                    id = UUID.randomUUID().toString(),
                                    label = label.trim(),
                                    description = desc.ifBlank { seq },
                                    category = ShortcutCategory.RUNES.name,
                                    sequence = expanded,
                                )
                            )
                            showCreate = false
                            selectedCategory = ShortcutCategory.RUNES.name
                        },
                    ) { Text("Save Rune") }
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ShortcutCategory.entries.forEach { cat ->
                            val sel = selectedCategory == cat.name
                            Surface(
                                onClick = { selectedCategory = cat.name },
                                shape = RoundedCornerShape(7.dp),
                                color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                            ) {
                                Text(cat.title, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }

                    val filtered = shortcuts.filter { it.category == selectedCategory }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id }) { sc ->
                            Surface(
                                onClick = { onTrigger(sc); onDismiss() },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sc.label, fontSize = 13.sp, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold)
                                        Text(sc.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (sc.category == ShortcutCategory.RUNES.name) {
                                        Text(
                                            text = "×",
                                            color = StatusColors.Blocked,
                                            modifier = Modifier.clickable { onDeleteShortcut(sc.id) }.padding(6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Voice-to-Text Dictation Dialog with live Android SpeechRecognizer,
 * automatic whole-word replacement preview ("herder" -> "herdr"), and transcription history.
 */
@Composable
fun VoiceDictationDialog(
    replacements: List<DictationReplacement>,
    recentTranscriptions: List<TranscriptionRecord>,
    onCommit: (rawText: String, sendEnter: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Tap Start Listening or type to test replacements") }

    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { statusMsg = "Listening… speak now"; listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; statusMsg = "Processing speech…" }
            override fun onError(error: Int) { listening = false; statusMsg = "Voice recognizer ready (code $error)" }
            override fun onResults(results: Bundle?) {
                listening = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) rawText = spoken
                statusMsg = "Captured transcript"
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (part.isNotBlank()) rawText = part
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose { runCatching { recognizer?.destroy() } }
    }

    val previewFinal = remember(rawText, replacements) {
        DictationEngine.applyReplacements(rawText, replacements)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎙 Voice Dictation", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(statusMsg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = recognizer != null,
                        onClick = {
                            if (listening) {
                                recognizer?.stopListening()
                                listening = false
                            } else {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                                }
                                runCatching { recognizer?.startListening(intent) }
                            }
                        },
                    ) { Text(if (listening) "Stop" else "Start Listening", fontSize = 12.sp) }
                }
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Raw transcript") },
                    minLines = 2,
                )
                if (previewFinal != rawText.trim() && rawText.isNotBlank()) {
                    Text(
                        text = "After dictionary: $previewFinal",
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = StatusColors.Done,
                    )
                }
                if (recentTranscriptions.isNotEmpty()) {
                    Text("Recent", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    recentTranscriptions.take(3).forEach { rec ->
                        Text(
                            text = "• ${rec.finalText}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { rawText = rec.finalText },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(enabled = rawText.isNotBlank(), onClick = { onCommit(rawText, false) }) { Text("Insert") }
                Button(enabled = rawText.isNotBlank(), onClick = { onCommit(rawText, true) }) { Text("Send ↵") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun MultiplexerPickerDialog(
    sessions: List<RemoteSessionCandidate>,
    onAttach: (RemoteSessionCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remote Herdr & tmux Sessions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sessions.isEmpty()) {
                    Text("No active herdr-core or tmux sessions discovered on this host.", fontSize = 12.sp)
                }
                sessions.forEach { s ->
                    Surface(
                        onClick = { onAttach(s) },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("[${s.kind}] ${s.name}", fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily, fontSize = 13.sp)
                            Text(s.detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun CopyScreenDialog(
    text: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Terminal Buffer Copy") },
        text = {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth().height(340.dp),
            ) {
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                clipboard.setText(AnnotatedString(text))
                onCopied()
                onDismiss()
            }) { Text("Copy All") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
