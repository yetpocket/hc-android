package dev.herdr.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.herdr.android.i18n.AppLocalizations
import dev.herdr.android.security.AppIconManager
import dev.herdr.android.state.AppSettings
import dev.herdr.android.state.CursorStyle
import dev.herdr.android.state.WhisperUiState
import dev.herdr.core.terminal.GhosttyNativeBridge
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.transport.MoshNativeClient

/**
 * Full Settings Hub for Herdr Android:
 * - Native engine status (`libghostty.so`, `Mosh SSP OCB3`, `whisper.cpp`)
 * - 11+ Terminal Themes + Camera QR Theme Import + JSON Export
 * - Typography, Ligatures, Custom External `.ttf` Font Importer, Cursor Style
 * - Zen Mode, Gestures, Volume-Down Draw Rune, Observe-only Default
 * - Biometric App Lock, 6 Switchable Launcher Icons, 7-Language Switcher
 * - Voice Dictation Replacement Dictionary
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    whisperState: WhisperUiState,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onImportThemeJson: (String) -> Boolean,
    onPickCustomFont: () -> Unit,
    onApplyAppIcon: (String) -> Unit,
    onAddReplacement: (spoken: String, replacement: String) -> Unit,
    onDeleteReplacement: (id: String) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var newSpoken by remember { mutableStateOf("") }
    var newReplacement by remember { mutableStateOf("") }

    val themeQrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@rememberLauncherForActivityResult
        if (!onImportThemeJson(raw)) {
            onToast("Invalid theme QR JSON")
        }
    }

    val allThemes = remember(settings.customThemes) { TerminalThemes.all + settings.customThemes }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Settings", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        // Native Engines Telemetry
        item {
            SettingsSection("Native Engines") {
                Text(
                    text = "• Terminal VT: ${if (GhosttyNativeBridge.isAvailable) "libghostty.so (native arm64-v8a)" else "JVM fallback"} + Kitty/Sixel",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                )
                Text(
                    text = "• Roaming Transport: ${if (MoshNativeClient.isAvailable) "libhc_mosh.so (official mosh + OpenSSL EVP_aes_128_ocb)" else "SSH fallback"}",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                )
                Text(
                    text = "• Voice Engine: ${if (whisperState.nativeAvailable) "whisper.cpp (${whisperState.loadedModelName ?: "no model loaded"})" else "System Speech"}",
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                )
            }
        }

        // Language Switcher (7 languages + System)
        item {
            SettingsSection("Language / 语言 / 言語") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val options = listOf("system" to "System") + AppLocalizations.all.map { it.languageCode to it.languageName }
                    options.forEach { (code, label) ->
                        val active = settings.languageCode == code
                        Surface(
                            onClick = { onUpdateSettings { it.copy(languageCode = code) } },
                            shape = RoundedCornerShape(7.dp),
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        ) {
                            Text(label, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
            }
        }

        // App Icon Picker (6 Launcher Aliases)
        item {
            SettingsSection("App Icon") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppIconManager.icons.forEach { opt ->
                        val selected = settings.appIconId == opt.id
                        Surface(
                            onClick = { onApplyAppIcon(opt.id) },
                            shape = RoundedCornerShape(10.dp),
                            color = Color(opt.previewBg),
                            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("H", color = Color(opt.previewFg), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                Text(opt.label, color = Color(opt.previewFg).copy(alpha = 0.85f), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        // Terminal Themes + QR Import / Export
        item {
            SettingsSection("Terminal Theme") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        themeQrScanner.launch(
                            ScanOptions().apply {
                                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                setPrompt("Scan Terminal Theme JSON QR")
                                setBeepEnabled(false)
                                setOrientationLocked(false)
                            }
                        )
                    }) { Text("Scan Theme QR", fontSize = 11.sp) }
                    OutlinedButton(onClick = {
                        val cur = TerminalThemes.byId(settings.themeId, settings.customThemes)
                        clipboard.setText(AnnotatedString(TerminalThemes.exportThemeJson(cur)))
                        onToast("Copied ${cur.name} JSON")
                    }) { Text("Copy Theme JSON", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    allThemes.forEach { theme ->
                        val selected = theme.id == settings.themeId
                        Surface(
                            onClick = { onUpdateSettings { it.copy(themeId = theme.id) } },
                            shape = RoundedCornerShape(8.dp),
                            color = Color(theme.background),
                            border = BorderStroke(
                                if (selected) 2.dp else 1.dp,
                                if (selected) Color(theme.accent) else Color(theme.foreground).copy(alpha = 0.2f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${if (selected) "✓ " else ""}${theme.name}",
                                    color = Color(theme.foreground),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(1, 2, 3, 4, 5).forEach { idx ->
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(theme.ansi[idx]))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Typography, Ligatures, Custom External Font & Cursor
        item {
            SettingsSection("Terminal Typography & Fonts") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Font Family", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (settings.customFontPath.isBlank()) "JetBrains Mono Nerd Font (bundled)"
                            else settings.customFontPath.substringAfterLast('/'),
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onPickCustomFont) { Text("Import .ttf", fontSize = 11.sp) }
                        if (settings.customFontPath.isNotBlank()) {
                            OutlinedButton(onClick = { onUpdateSettings { it.copy(customFontPath = "") } }) {
                                Text("Reset", fontSize = 11.sp)
                            }
                        }
                    }
                }

                ToggleRow(
                    title = "Programming Ligatures",
                    subtitle = "Enable OpenType liga / calt ligatures (=>, ->, !=)",
                    checked = settings.enableLigatures,
                ) { v -> onUpdateSettings { it.copy(enableLigatures = v) } }

                Text("Font Size: ${String.format("%.1f", settings.fontSizeSp)} sp", fontSize = 12.sp)
                Slider(
                    value = settings.fontSizeSp,
                    onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v) } },
                    valueRange = 8f..22f,
                )
                Text("Line Height: ${String.format("%.2f", settings.lineHeightScale)}×", fontSize = 12.sp)
                Slider(
                    value = settings.lineHeightScale,
                    onValueChange = { v -> onUpdateSettings { it.copy(lineHeightScale = v) } },
                    valueRange = 0.95f..1.55f,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CursorStyle.entries.forEach { style ->
                        val active = settings.cursorStyle == style
                        Surface(
                            onClick = { onUpdateSettings { it.copy(cursorStyle = style) } },
                            shape = RoundedCornerShape(7.dp),
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        ) {
                            Text(style.label, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
            }
        }

        // Security, Zen Mode, Gestures & Controls
        item {
            SettingsSection("Security, Zen Mode & Gestures") {
                ToggleRow(
                    title = "Biometric App Lock",
                    subtitle = "Require fingerprint / face / device PIN to unlock Herdr",
                    checked = settings.biometricLockEnabled,
                ) { v -> onUpdateSettings { it.copy(biometricLockEnabled = v) } }

                ToggleRow(
                    title = "Zen Mode",
                    subtitle = "Hide top chrome for full-screen terminal focus",
                    checked = settings.zenModeEnabled,
                ) { v -> onUpdateSettings { it.copy(zenModeEnabled = v) } }

                ToggleRow(
                    title = "Volume Down Draws Gesture Rune",
                    subtitle = "Press hardware Volume Down key to open Draw-Rune canvas",
                    checked = settings.volumeDownDrawsRune,
                ) { v -> onUpdateSettings { it.copy(volumeDownDrawsRune = v) } }

                ToggleRow(
                    title = "Swipe to Switch Tabs",
                    subtitle = "Horizontal drag switches active tab in space",
                    checked = settings.swipePaneGestures,
                ) { v -> onUpdateSettings { it.copy(swipePaneGestures = v) } }

                ToggleRow(
                    title = "Pinch to Zoom Font Size",
                    subtitle = "Two-finger pinch adjusts terminal font size live",
                    checked = settings.pinchZoomFont,
                ) { v -> onUpdateSettings { it.copy(pinchZoomFont = v) } }

                ToggleRow(
                    title = "Show Accessory Toolbar",
                    subtitle = "Esc, Tab, ⇧Tab, Ctrl, Alt, D-Pad, Mic, Runes, Draw, Shot",
                    checked = settings.showAccessoryToolbar,
                ) { v -> onUpdateSettings { it.copy(showAccessoryToolbar = v) } }

                ToggleRow(
                    title = "Observe-Only by Default",
                    subtitle = "Attach without taking desktop pane size until toggled",
                    checked = settings.observeOnlyByDefault,
                ) { v -> onUpdateSettings { it.copy(observeOnlyByDefault = v) } }

                ToggleRow(
                    title = "Keep Screen Awake",
                    subtitle = "Prevent sleep while watching live agents",
                    checked = settings.keepScreenAwake,
                ) { v -> onUpdateSettings { it.copy(keepScreenAwake = v) } }
            }
        }

        // Voice Dictation Replacement Dictionary
        item {
            SettingsSection("Voice Dictation Dictionary") {
                Text(
                    text = "Whole-word case-insensitive replacements applied to finished voice transcripts (e.g. \"herder\" → \"herdr\").",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newSpoken,
                        onValueChange = { newSpoken = it },
                        label = { Text("Spoken", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = newReplacement,
                        onValueChange = { newReplacement = it },
                        label = { Text("Replace", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = newSpoken.isNotBlank() && newReplacement.isNotBlank(),
                        onClick = {
                            onAddReplacement(newSpoken, newReplacement)
                            newSpoken = ""
                            newReplacement = ""
                        },
                    ) { Text("Add", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(8.dp))
                settings.dictationReplacements.forEach { rule ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("\"${rule.spoken}\"  →  \"${rule.replacement}\"", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily)
                        Text(
                            text = "×",
                            color = StatusColors.Blocked,
                            modifier = Modifier.clickable { onDeleteReplacement(rule.id) }.padding(horizontal = 8.dp),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
