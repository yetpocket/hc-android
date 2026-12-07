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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.DictationMode
import dev.herdr.android.state.WhisperUiState
import dev.herdr.android.voice.WhisperVoiceEngine
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.terminal.DictationEngine
import dev.herdr.core.terminal.DictationReplacement
import dev.herdr.core.terminal.ShortcutCategory
import dev.herdr.core.terminal.TerminalShortcut
import dev.herdr.core.terminal.TranscriptionRecord
import dev.herdr.core.transport.RemoteSessionCandidate
import java.util.UUID

/**
 * Command Palette (^P / ⌘K): fuzzy search across Herdr actions, spaces, agents, and shortcuts.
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
    val palette = LocalHcPalette.current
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
        containerColor = palette.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(HcIcons.Search, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text("Command Palette", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Jump to command, space, or agent…", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Surface(
                            onClick = { item.onRun(); onDismiss() },
                            shape = RoundedCornerShape(10.dp),
                            color = palette.appBg,
                            border = BorderStroke(0.75.dp, palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                                    Text(item.subtitle, fontSize = 11.sp, color = palette.mutedFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                CompactBadge(label = item.badge, tint = palette.accent)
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
 * Jump To Sheet: tapped from the centered session identity pill in the Terminal Header.
 * Lets users switch spaces, tabs, panes, or create a new tab/split in one tap.
 */
@Composable
fun JumpToSessionDialog(
    workspace: HerdrWorkspace,
    onSelectSpace: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onSplitH: () -> Unit,
    onSplitV: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val activeSpace = workspace.activeSpace()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Jump To", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { onNewTab(); onDismiss() },
                        shape = RoundedCornerShape(8.dp),
                        color = palette.accent.copy(alpha = 0.16f),
                    ) {
                        Text("+ Tab", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                    Surface(
                        onClick = { onSplitH(); onDismiss() },
                        shape = RoundedCornerShape(8.dp),
                        color = palette.appBg,
                        border = BorderStroke(0.75.dp, palette.border),
                    ) {
                        Icon(HcIcons.SplitH, "Split right", tint = palette.fg, modifier = Modifier.padding(5.dp).size(14.dp))
                    }
                    Surface(
                        onClick = { onSplitV(); onDismiss() },
                        shape = RoundedCornerShape(8.dp),
                        color = palette.appBg,
                        border = BorderStroke(0.75.dp, palette.border),
                    ) {
                        Icon(HcIcons.SplitV, "Split down", tint = palette.fg, modifier = Modifier.padding(5.dp).size(14.dp))
                    }
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeSpace != null) {
                    item { SectionLabel("Tabs in ${activeSpace.displayName()}") }
                    val openTabs = activeSpace.tabs.filter { it.settledAtMs == null }
                    items(openTabs, key = { it.id }) { tab ->
                        val selected = tab.id == activeSpace.activeTabId
                        val st = workspace.tabStatus(tab)
                        Surface(
                            onClick = { onSelectTab(tab.id); onDismiss() },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                            border = BorderStroke(0.8.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(HcIcons.Terminal, null, tint = if (selected) palette.accent else palette.mutedFg, modifier = Modifier.size(14.dp))
                                    Text(tab.displayName(openTabs.indexOf(tab)), fontSize = 13.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                                }
                                if (st != AgentStatus.NONE) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(StatusColors.forStatus(st)))
                                }
                            }
                        }
                    }
                }
                item { SectionLabel("All Spaces (${workspace.spaces.size})", modifier = Modifier.padding(top = 4.dp)) }
                items(workspace.spaces, key = { it.id }) { sp ->
                    val selected = sp.id == workspace.activeSpaceId
                    Surface(
                        onClick = { onSelectSpace(sp.id); onDismiss() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) palette.accent.copy(alpha = 0.14f) else palette.appBg,
                        border = BorderStroke(0.8.dp, palette.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sp.displayName(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                Text("${sp.machine ?: "local"} · ${sp.branch ?: sp.folder}", fontSize = 10.5.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
                            }
                            if (selected) Icon(HcIcons.Check, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Command & Transcription History Sheet: insert a previous command without sending, or run immediately.
 */
@Composable
fun CommandHistoryDialog(
    commands: List<String>,
    transcriptions: List<TranscriptionRecord>,
    onInsert: (String) -> Unit,
    onRun: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(HcIcons.History, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text("History", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(340.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (commands.isNotEmpty()) {
                    item { SectionLabel("Recent Commands") }
                    items(commands) { cmd ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.appBg,
                            border = BorderStroke(0.75.dp, palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = cmd,
                                    fontSize = 12.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = palette.fg,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).clickable { onInsert(cmd); onDismiss() },
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { onInsert(cmd); onDismiss() }) { Text("Insert", fontSize = 11.sp) }
                                    TextButton(onClick = { onRun(cmd); onDismiss() }) { Text("Run ↵", fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
                if (transcriptions.isNotEmpty()) {
                    item { SectionLabel("Voice Transcripts", modifier = Modifier.padding(top = 4.dp)) }
                    items(transcriptions.take(8)) { rec ->
                        Surface(
                            onClick = { onInsert(rec.finalText); onDismiss() },
                            shape = RoundedCornerShape(10.dp),
                            color = palette.appBg,
                            border = BorderStroke(0.75.dp, palette.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = rec.finalText,
                                fontSize = 12.sp,
                                color = palette.fg,
                                modifier = Modifier.padding(10.dp),
                            )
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
    val palette = LocalHcPalette.current
    var selectedCategory by remember { mutableStateOf(ShortcutCategory.HERDR.name) }
    var showCreate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Shortcuts & Runes", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                TextButton(onClick = { showCreate = !showCreate }) {
                    Text(if (showCreate) "List" else "+ New")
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
                    ) { Text("Save Shortcut") }
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ShortcutCategory.entries.forEach { cat ->
                            val sel = selectedCategory == cat.name
                            Surface(
                                onClick = { selectedCategory = cat.name },
                                shape = RoundedCornerShape(9.dp),
                                color = if (sel) palette.accent.copy(alpha = 0.2f) else palette.appBg,
                                border = BorderStroke(0.85.dp, if (sel) palette.accent else palette.border),
                            ) {
                                Text(cat.title, fontSize = 11.5.sp, color = if (sel) palette.accent else palette.fg, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                            }
                        }
                    }

                    val filtered = shortcuts.filter { it.category == selectedCategory }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id }) { sc ->
                            Surface(
                                onClick = { onTrigger(sc); onDismiss() },
                                shape = RoundedCornerShape(10.dp),
                                color = palette.appBg,
                                border = BorderStroke(0.8.dp, palette.border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sc.label, fontSize = 13.sp, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, color = palette.fg)
                                        Text(sc.description, fontSize = 11.sp, color = palette.mutedFg)
                                    }
                                    if (sc.category == ShortcutCategory.RUNES.name) {
                                        Icon(
                                            HcIcons.Close, "Delete",
                                            tint = StatusColors.Blocked,
                                            modifier = Modifier.size(16.dp).clickable { onDeleteShortcut(sc.id) },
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
 * Speech-Bubble Voice & Text Dictation Composer:
 * - Chat Mode (compose/review before sending) vs Command Mode (type straight to shell)
 * - Offline whisper.cpp recording + model picker + Android Speech fallback
 * - Whole-word replacement dictionary preview + recent transcription chips
 */
@Composable
fun VoiceDictationDialog(
    whisperState: WhisperUiState,
    dictationMode: DictationMode = DictationMode.CHAT,
    onDictationModeChange: (DictationMode) -> Unit = {},
    replacements: List<DictationReplacement>,
    recentTranscriptions: List<TranscriptionRecord>,
    onStartWhisperRecord: () -> Boolean,
    onStopWhisperRecord: ((String) -> Unit) -> Unit,
    onDownloadWhisperPreset: (WhisperVoiceEngine.ModelPreset) -> Unit,
    onImportWhisperModel: () -> Unit,
    onCommit: (rawText: String, sendEnter: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var listeningSystem by remember { mutableStateOf(false) }
    var statusMsg by remember(whisperState.loadedModelName) {
        mutableStateOf(
            if (whisperState.loadedModelName != null) {
                "whisper.cpp ready (${whisperState.loadedModelName}) — offline"
            } else {
                "Compose with autocomplete, system speech, or offline whisper.cpp"
            }
        )
    }

    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { statusMsg = "Listening…"; listeningSystem = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listeningSystem = false; statusMsg = "Processing speech…" }
            override fun onError(error: Int) { listeningSystem = false; statusMsg = "Speech ready (code $error)" }
            override fun onResults(results: Bundle?) {
                listeningSystem = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) {
                    rawText = spoken
                    if (dictationMode == DictationMode.COMMAND) {
                        onCommit(spoken, true)
                    }
                }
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
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(HcIcons.Mic, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("Voice & Composer", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = palette.fg)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = palette.appBg,
                    border = BorderStroke(0.75.dp, palette.border),
                ) {
                    Row(modifier = Modifier.padding(2.dp)) {
                        DictationMode.entries.forEach { m ->
                            val sel = dictationMode == m
                            Surface(
                                onClick = { onDictationModeChange(m) },
                                shape = RoundedCornerShape(6.dp),
                                color = if (sel) palette.accent.copy(alpha = 0.2f) else Color.Transparent,
                            ) {
                                Text(
                                    text = m.label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (sel) palette.accent else palette.mutedFg,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(statusMsg, fontSize = 11.sp, color = palette.mutedFg)

                if (whisperState.loadedModelName != null) {
                    Button(
                        enabled = !whisperState.isTranscribing,
                        onClick = {
                            if (whisperState.isRecording) {
                                statusMsg = "Transcribing offline via whisper.cpp…"
                                onStopWhisperRecord { text ->
                                    if (text.isNotBlank()) rawText = text
                                    statusMsg = if (text.isNotBlank()) "Transcribed offline" else "No speech detected"
                                }
                            } else {
                                statusMsg = if (onStartWhisperRecord()) "Recording 16kHz PCM…" else "Grant RECORD_AUDIO permission"
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            when {
                                whisperState.isTranscribing -> "Transcribing…"
                                whisperState.isRecording -> "Stop & Transcribe (whisper.cpp)"
                                else -> "Record Offline (whisper.cpp)"
                            },
                            fontSize = 12.sp,
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.appBg,
                        border = BorderStroke(0.8.dp, palette.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (whisperState.nativeAvailable) "Offline whisper.cpp GGML models:" else "Import a whisper.cpp GGML model:",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.fg,
                            )
                            whisperState.downloadProgress?.let { pct ->
                                Text("Downloading model… $pct%", fontSize = 11.sp, color = palette.accent)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                WhisperVoiceEngine.MODEL_PRESETS.forEach { preset ->
                                    OutlinedButton(
                                        enabled = whisperState.downloadProgress == null,
                                        onClick = { onDownloadWhisperPreset(preset) },
                                    ) { Text("${preset.id} (${preset.sizeHint})", fontSize = 10.sp) }
                                }
                            }
                            TextButton(onClick = onImportWhisperModel) { Text("Import local .bin model", fontSize = 11.sp) }
                        }
                    }
                }

                if (recognizer != null) {
                    OutlinedButton(
                        onClick = {
                            if (listeningSystem) {
                                recognizer.stopListening()
                                listeningSystem = false
                            } else {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                                }
                                runCatching { recognizer.startListening(intent) }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text(if (listeningSystem) "Stop Mic" else "System Speech Dictation", fontSize = 11.5.sp) }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Prompt or Command") },
                    minLines = 2,
                )
                if (previewFinal != rawText.trim() && rawText.isNotBlank()) {
                    Text(
                        text = "After dictionary: $previewFinal",
                        fontSize = 11.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = StatusColors.Done,
                    )
                }
                if (recentTranscriptions.isNotEmpty()) {
                    Text("Recent", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.mutedFg)
                    recentTranscriptions.take(3).forEach { rec ->
                        Text(
                            text = "• ${rec.finalText}",
                            fontSize = 11.5.sp,
                            color = palette.mutedFg,
                            modifier = Modifier.clickable { rawText = rec.finalText },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(enabled = rawText.isNotBlank(), onClick = { onCommit(rawText, false) }) { Text("Insert") }
                Button(enabled = rawText.isNotBlank(), onClick = { onCommit(rawText, true) }, shape = RoundedCornerShape(9.dp)) { Text("Send ↵") }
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
    val palette = LocalHcPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Remote Herdr & tmux Sessions", color = palette.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sessions.isEmpty()) {
                    Text("No active herdr-core or tmux sessions discovered on this host.", fontSize = 12.sp, color = palette.mutedFg)
                }
                sessions.forEach { s ->
                    Surface(
                        onClick = { onAttach(s) },
                        shape = RoundedCornerShape(10.dp),
                        color = palette.appBg,
                        border = BorderStroke(0.8.dp, palette.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                CompactBadge(s.kind.uppercase(), palette.accent)
                                Text(s.name, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily, fontSize = 13.sp, color = palette.fg)
                            }
                            Text(s.detail, fontSize = 11.sp, color = palette.mutedFg)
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
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Terminal Buffer Copy", color = palette.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.terminalBg,
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier.fillMaxWidth().height(340.dp),
            ) {
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    color = palette.fg,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(text))
                    onCopied()
                    onDismiss()
                },
                shape = RoundedCornerShape(9.dp),
            ) { Text("Copy All") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
