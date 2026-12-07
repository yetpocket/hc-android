package dev.herdr.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import dev.herdr.android.state.ArrowControlStyle
import dev.herdr.android.state.CursorStyle
import dev.herdr.android.state.DictationMode
import dev.herdr.android.state.HomeMode
import dev.herdr.android.state.ToolbarActionIds
import dev.herdr.android.state.WhisperUiState
import dev.herdr.core.terminal.GhosttyNativeBridge
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.transport.MoshNativeClient

enum class SettingsSubPage(val title: String) {
    OVERVIEW("Settings"),
    HOME("Home Layout"),
    TOOLBAR("Toolbar & Zen Ring"),
    THEME("Theme"),
    TYPOGRAPHY("Typography & Cursor"),
    APPEARANCE("App Icon & Language"),
    GESTURES("Gestures & Runes"),
    VOICE("Voice & Dictation"),
}

/**
 * Grouped Inset Settings Hub with drill-down sub-pages:
 * Connections (Hosts, SSH Keys), Workspace (Home, Toolbar & Zen Ring with live preview),
 * Appearance (12 Dark/Light Global Themes + QR import, Typography with live preview, App Icon, Language),
 * Input & Voice (Gestures, Runes, offline whisper.cpp & Dictionary), and Security / Native Engines.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    whisperState: WhisperUiState,
    hostsCount: Int = 0,
    keysCount: Int = 0,
    knownHostsCount: Int = 0,
    initialSubPage: SettingsSubPage = SettingsSubPage.OVERVIEW,
    onBackToHome: () -> Unit = {},
    onOpenPalette: () -> Unit = {},
    onOpenHosts: () -> Unit = {},
    onOpenKeys: () -> Unit = {},
    onOpenDrawRune: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onImportThemeJson: (String) -> Boolean,
    onPickCustomFont: () -> Unit,
    onApplyAppIcon: (String) -> Unit,
    onAddReplacement: (spoken: String, replacement: String) -> Unit,
    onDeleteReplacement: (id: String) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var subPage by remember(initialSubPage) { mutableStateOf(initialSubPage) }

    BackHandler(enabled = subPage != SettingsSubPage.OVERVIEW) {
        subPage = SettingsSubPage.OVERVIEW
    }

    Column(modifier = modifier.fillMaxSize().background(palette.appBg)) {
        // Single unified navigation header (eliminates stacked headers on sub-pages)
        SubScreenHeader(
            title = subPage.title,
            backLabel = if (subPage == SettingsSubPage.OVERVIEW) "Home" else "Settings",
            onBack = {
                if (subPage == SettingsSubPage.OVERVIEW) onBackToHome()
                else subPage = SettingsSubPage.OVERVIEW
            },
            onOpenPalette = onOpenPalette,
        )

        when (subPage) {
            SettingsSubPage.OVERVIEW -> SettingsOverviewPage(
                settings = settings,
                whisperState = whisperState,
                hostsCount = hostsCount,
                keysCount = keysCount,
                knownHostsCount = knownHostsCount,
                onOpenHosts = onOpenHosts,
                onOpenKeys = onOpenKeys,
                onOpenOnboarding = onOpenOnboarding,
                onSelectSubPage = { subPage = it },
                onUpdateSettings = onUpdateSettings,
            )
            SettingsSubPage.HOME -> SettingsHomeLayoutPage(settings, onUpdateSettings)
            SettingsSubPage.TOOLBAR -> SettingsToolbarPage(settings, onUpdateSettings)
            SettingsSubPage.THEME -> SettingsThemePage(settings, onUpdateSettings, onImportThemeJson, onToast)
            SettingsSubPage.TYPOGRAPHY -> SettingsTypographyPage(settings, onUpdateSettings, onPickCustomFont)
            SettingsSubPage.APPEARANCE -> SettingsIconAndLanguagePage(settings, onUpdateSettings, onApplyAppIcon)
            SettingsSubPage.GESTURES -> SettingsGesturesPage(settings, onUpdateSettings, onOpenDrawRune)
            SettingsSubPage.VOICE -> SettingsVoicePage(settings, whisperState, onUpdateSettings, onAddReplacement, onDeleteReplacement)
        }
    }
}

@Composable
private fun SettingsOverviewPage(
    settings: AppSettings,
    whisperState: WhisperUiState,
    hostsCount: Int,
    keysCount: Int,
    knownHostsCount: Int,
    onOpenHosts: () -> Unit,
    onOpenKeys: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onSelectSubPage: (SettingsSubPage) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val palette = LocalHcPalette.current
    val curTheme = remember(settings.themeId, settings.customThemes) {
        TerminalThemes.byId(settings.themeId, settings.customThemes)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Connections
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionLabel("Connections")
                InsetCard {
                    SettingsNavRow(
                        icon = HcIcons.Server,
                        iconBg = palette.previewBlue,
                        title = "Hosts",
                        value = "$hostsCount saved",
                        onClick = onOpenHosts,
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.Key,
                        iconBg = palette.minimizeYellow,
                        title = "SSH Keys & NFC PIV",
                        value = when (keysCount) {
                            0 -> "Vault & PIV"
                            1 -> "1 key"
                            else -> "$keysCount keys"
                        },
                        onClick = onOpenKeys,
                    )
                }
            }
        }

        // Workspace & Controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionLabel("Workspace & Controls")
                InsetCard {
                    SettingsNavRow(
                        icon = HcIcons.Home,
                        iconBg = palette.accent,
                        title = "Home Screen",
                        value = "${settings.homeMode.label} · ${if (settings.homeSessionsAsList) "List" else "Cards"}",
                        onClick = { onSelectSubPage(SettingsSubPage.HOME) },
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.Sliders,
                        iconBg = palette.sidebarGreen,
                        title = "Toolbar & Zen Ring",
                        value = "${settings.arrowControlStyle.label} · ${if (settings.zenModeEnabled) "Zen" else "Bar"}",
                        onClick = { onSelectSubPage(SettingsSubPage.TOOLBAR) },
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.Draw,
                        iconBg = palette.diffOrange,
                        title = "Input, Gestures & Runes",
                        value = if (settings.swipePaneGestures) "Swipes On" else "Off",
                        onClick = { onSelectSubPage(SettingsSubPage.GESTURES) },
                    )
                }
            }
        }

        // Appearance
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionLabel("Appearance")
                InsetCard {
                    SettingsNavRow(
                        icon = HcIcons.Sun,
                        iconBg = palette.accent,
                        title = "Theme",
                        value = curTheme.name,
                        onClick = { onSelectSubPage(SettingsSubPage.THEME) },
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.Terminal,
                        iconBg = palette.previewBlue,
                        title = "Typography & Cursor",
                        value = "${String.format("%.1f", settings.fontSizeSp)}sp · ${settings.cursorStyle.label}",
                        onClick = { onSelectSubPage(SettingsSubPage.TYPOGRAPHY) },
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.GridCards,
                        iconBg = palette.sidebarGreen,
                        title = "App Icon & Language",
                        value = settings.appIconId.replaceFirstChar(Char::uppercase),
                        onClick = { onSelectSubPage(SettingsSubPage.APPEARANCE) },
                    )
                }
            }
        }

        // Voice & Security
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionLabel("Agents, Voice & Security")
                InsetCard {
                    SettingsNavRow(
                        icon = HcIcons.Mic,
                        iconBg = palette.diffOrange,
                        title = "Voice & Dictation",
                        value = whisperState.loadedModelName ?: settings.dictationMode.label,
                        onClick = { onSelectSubPage(SettingsSubPage.VOICE) },
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    ToggleRow(
                        title = "Auto-Reconnect Sessions",
                        subtitle = "Automatically reconnect SSH / Herdr after network changes",
                        checked = settings.autoReconnectEnabled,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) { v -> onUpdateSettings { it.copy(autoReconnectEnabled = v) } }
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    ToggleRow(
                        title = "Biometric App Lock",
                        subtitle = "Require fingerprint, face, or PIN to unlock",
                        checked = settings.biometricLockEnabled,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) { v -> onUpdateSettings { it.copy(biometricLockEnabled = v) } }
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    SettingsNavRow(
                        icon = HcIcons.Shield,
                        iconBg = palette.sidebarGreen,
                        title = "Known Hosts (TOFU Pins)",
                        value = "$knownHostsCount pinned",
                        onClick = onOpenKeys,
                    )
                }
            }
        }

        // About & Setup Guide
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionLabel("About & Native Engines")
                InsetCard {
                    SettingsNavRow(
                        icon = HcIcons.Sparkles,
                        iconBg = palette.accent,
                        title = "Run Setup Guide",
                        value = "Onboarding",
                        onClick = onOpenOnboarding,
                    )
                    HorizontalDivider(color = palette.border, modifier = Modifier.padding(start = 54.dp))
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EngineTelemetryLine("Terminal VT", if (GhosttyNativeBridge.isAvailable) "libghostty.so + Kitty/Sixel" else "JVM VT220 + Kitty/Sixel", GhosttyNativeBridge.isAvailable)
                        EngineTelemetryLine("Mosh SSP", if (MoshNativeClient.isAvailable) "libhc_mosh.so (OpenSSL OCB)" else "SSH fallback", MoshNativeClient.isAvailable)
                        EngineTelemetryLine("Offline Voice", if (whisperState.nativeAvailable) "whisper.cpp (${whisperState.loadedModelName ?: "ready"})" else "System Speech", whisperState.nativeAvailable)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun SettingsHomeLayoutPage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val palette = LocalHcPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionLabel("Home Mode")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeMode.entries.forEach { mode ->
                        val active = settings.homeMode == mode
                        Surface(
                            onClick = { onUpdateSettings { it.copy(homeMode = mode) } },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                            border = BorderStroke(1.dp, if (active) palette.accent else palette.border),
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(mode.label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) palette.accent else palette.fg)
                                Text(
                                    text = if (mode == HomeMode.TERMINAL_FOCUSED) "Open sessions & hosts" else "Agents grouped by attention",
                                    fontSize = 11.sp,
                                    color = palette.mutedFg,
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SectionLabel("Session Display")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    ToggleRow("Sessions as List", "Display open sessions as compact rows instead of preview cards", settings.homeSessionsAsList) { v ->
                        onUpdateSettings { it.copy(homeSessionsAsList = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Combine Sessions", "Merge tabs into one card per host / multiplexer", settings.homeCombineSessions) { v ->
                        onUpdateSettings { it.copy(homeCombineSessions = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Keep Screen On", "Prevent screen sleep while monitoring agents", settings.keepScreenAwake) { v ->
                        onUpdateSettings { it.copy(keepScreenAwake = v) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToolbarPage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val palette = LocalHcPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Live Interactive Toolbar Preview
        item {
            SectionLabel("Live Preview")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Box(modifier = Modifier.padding(vertical = 6.dp)) {
                    AccessoryToolbar(
                        toolbarItems = settings.toolbarItems,
                        arrowControlStyle = settings.arrowControlStyle,
                        glassEffect = settings.toolbarGlassEffect,
                        ctrlState = StickyModifierState.OFF,
                        altState = StickyModifierState.OFF,
                        touchMouseEnabled = false,
                        rightClickArmed = false,
                        zenMode = settings.zenModeEnabled,
                        isChatMode = false,
                        onSpecialKey = {}, onToggleCtrl = {}, onLockCtrl = {}, onToggleAlt = {},
                        onSendSequence = {}, onOpenSidebar = {}, onToggleTouchMouse = {},
                        onArmRightClick = {}, onOpenDictation = {}, onOpenHistory = {},
                        onOpenShortcuts = {}, onOpenDrawRune = {}, onOpenDiff = {},
                        onOpenPreview = {}, onPaste = {}, onUploadFile = {},
                        onCopyScreen = {}, onCaptureScreenshot = {}, onToggleChatMode = {},
                        onToggleKeyboard = {}, onToggleZen = {}, onMinimize = {},
                    )
                }
            }
        }

        // Display Mode & Arrow Control
        item {
            SectionLabel("Display & Navigation Control")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow("Zen Mode", "Hide header & toolbar; use top handle & radial Zen Ring", settings.zenModeEnabled) { v ->
                        onUpdateSettings { it.copy(zenModeEnabled = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Show Bottom Toolbar", "Display one-handed accessory bar in Terminal view", settings.showAccessoryToolbar) { v ->
                        onUpdateSettings { it.copy(showAccessoryToolbar = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Translucent Glass Bar", "Subtle tinted backdrop on terminal toolbar", settings.toolbarGlassEffect) { v ->
                        onUpdateSettings { it.copy(toolbarGlassEffect = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    Text("Arrow Key Control", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ArrowControlStyle.entries.forEach { style ->
                            val active = settings.arrowControlStyle == style
                            Surface(
                                onClick = { onUpdateSettings { it.copy(arrowControlStyle = style) } },
                                shape = RoundedCornerShape(9.dp),
                                color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                                border = BorderStroke(0.9.dp, if (active) palette.accent else palette.border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (style == ArrowControlStyle.DPAD) HcIcons.Dpad else HcIcons.Joystick,
                                        contentDescription = null,
                                        tint = if (active) palette.accent else palette.mutedFg,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(style.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) palette.accent else palette.fg)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Configure Toolbar buttons
        item {
            SectionLabel(
                title = "Configure Toolbar Buttons",
                trailing = {
                    Text(
                        text = "Reset Defaults",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        modifier = Modifier.clickable {
                            onUpdateSettings {
                                it.copy(
                                    toolbarItems = ToolbarActionIds.defaultToolbar,
                                    zenRingItems = ToolbarActionIds.defaultZenRing,
                                )
                            }
                        },
                    )
                },
            )
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tap buttons to show or hide them in the scrollable left strip. Dictation, Chat View, and Keyboard stay pinned on the right.", fontSize = 11.5.sp, color = palette.mutedFg)
                    val rows = ToolbarActionIds.allToolbarOptions.chunked(3)
                    rows.forEach { chunk ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chunk.forEach { (id, label) ->
                                val enabled = id in settings.toolbarItems
                                Surface(
                                    onClick = {
                                        onUpdateSettings { s ->
                                            val next = if (enabled) s.toolbarItems - id else s.toolbarItems + id
                                            s.copy(toolbarItems = next.ifEmpty { ToolbarActionIds.defaultToolbar })
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (enabled) palette.accent.copy(alpha = 0.16f) else palette.appBg,
                                    border = BorderStroke(0.8.dp, if (enabled) palette.accent else palette.border),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (enabled) palette.accent else palette.mutedFg,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsThemePage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onImportThemeJson: (String) -> Boolean,
    onToast: (String) -> Unit,
) {
    val palette = LocalHcPalette.current
    val clipboard = LocalClipboardManager.current
    val themeQrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@rememberLauncherForActivityResult
        if (!onImportThemeJson(raw)) onToast("Invalid theme QR JSON")
    }

    val allThemes = remember(settings.customThemes) { TerminalThemes.all + settings.customThemes }
    val darkThemes = remember(allThemes) { allThemes.filterNot { it.isLight } }
    val lightThemes = remember(allThemes) { allThemes.filter { it.isLight } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleRow("Follow System Appearance", "Automatically match dark or light themes", settings.followSystemTheme) { v ->
                        onUpdateSettings { it.copy(followSystemTheme = v) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                themeQrScanner.launch(
                                    ScanOptions().apply {
                                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        setPrompt("Scan Terminal Theme JSON QR")
                                        setBeepEnabled(false)
                                        setOrientationLocked(false)
                                    }
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Scan Theme QR", fontSize = 11.5.sp) }
                        OutlinedButton(
                            onClick = {
                                val cur = TerminalThemes.byId(settings.themeId, settings.customThemes)
                                clipboard.setText(AnnotatedString(TerminalThemes.exportThemeJson(cur)))
                                onToast("Copied ${cur.name} JSON")
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy JSON", fontSize = 11.5.sp) }
                    }
                }
            }
        }

        item { SectionLabel("Dark Themes (${darkThemes.size})") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                darkThemes.forEach { theme ->
                    ThemeSwatchCard(theme, theme.id == settings.themeId) {
                        onUpdateSettings { it.copy(themeId = theme.id, followSystemTheme = false) }
                    }
                }
            }
        }

        item { SectionLabel("Light Themes (${lightThemes.size})") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                lightThemes.forEach { theme ->
                    ThemeSwatchCard(theme, theme.id == settings.themeId) {
                        onUpdateSettings { it.copy(themeId = theme.id, followSystemTheme = false) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun ThemeSwatchCard(
    theme: TerminalTheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color(theme.background),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) Color(theme.accent) else Color(theme.foreground).copy(alpha = 0.16f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected) {
                    Box(
                        modifier = Modifier.size(18.dp).clip(CircleShape).background(Color(theme.accent)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(HcIcons.Check, null, tint = if (theme.isLight) Color.White else Color(0xFF0E1015), modifier = Modifier.size(11.dp))
                    }
                }
                Text(
                    text = theme.name,
                    color = Color(theme.foreground),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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

@Composable
private fun SettingsTypographyPage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickCustomFont: () -> Unit,
) {
    val palette = LocalHcPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Live Terminal Typography Preview
        item {
            SectionLabel("Live Font Preview")
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.terminalBg,
                border = BorderStroke(0.9.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "dev@herdr:~/hc-android$ ./gradlew check",
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightScale).sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.sidebarGreen,
                    )
                    Text(
                        text = "val ok = (a != b) && (x -> y) => true",
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightScale).sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.fg,
                    )
                }
            }
        }

        item {
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Font Family", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                            Text(
                                text = if (settings.customFontPath.isBlank()) "JetBrains Mono Nerd Font (bundled)"
                                else settings.customFontPath.substringAfterLast('/'),
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFamily,
                                color = palette.mutedFg,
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

                    HorizontalDivider(color = palette.border)
                    ToggleRow("Programming Ligatures", "OpenType liga / calt ligatures (=>, ->, !=)", settings.enableLigatures) { v ->
                        onUpdateSettings { it.copy(enableLigatures = v) }
                    }
                    HorizontalDivider(color = palette.border)

                    Text("Font Size: ${String.format("%.1f", settings.fontSizeSp)} sp", fontSize = 12.5.sp, color = palette.fg)
                    Slider(
                        value = settings.fontSizeSp,
                        onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v) } },
                        valueRange = 8f..22f,
                    )
                    Text("Line Height: ${String.format("%.2f", settings.lineHeightScale)}×", fontSize = 12.5.sp, color = palette.fg)
                    Slider(
                        value = settings.lineHeightScale,
                        onValueChange = { v -> onUpdateSettings { it.copy(lineHeightScale = v) } },
                        valueRange = 0.95f..1.55f,
                    )

                    Text("Cursor Style", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.fg)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CursorStyle.entries.forEach { style ->
                            val active = settings.cursorStyle == style
                            Surface(
                                onClick = { onUpdateSettings { it.copy(cursorStyle = style) } },
                                shape = RoundedCornerShape(9.dp),
                                color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                                border = BorderStroke(0.9.dp, if (active) palette.accent else palette.border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(style.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) palette.accent else palette.fg)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsIconAndLanguagePage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onApplyAppIcon: (String) -> Unit,
) {
    val palette = LocalHcPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SectionLabel("Launcher App Icon")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppIconManager.icons.chunked(3).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { opt ->
                                val selected = settings.appIconId == opt.id
                                Surface(
                                    onClick = { onApplyAppIcon(opt.id) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(opt.previewBg),
                                    border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) palette.accent else palette.border),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text("H", color = Color(opt.previewFg), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                        Text(opt.label, color = Color(opt.previewFg).copy(alpha = 0.85f), fontSize = 10.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionLabel("UI Language")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val options = listOf("system" to "System Default") + AppLocalizations.all.map { it.languageCode to it.languageName }
                    options.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (code, label) ->
                                val active = settings.languageCode == code
                                Surface(
                                    onClick = { onUpdateSettings { it.copy(languageCode = code) } },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                                    border = BorderStroke(0.85.dp, if (active) palette.accent else palette.border),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(label, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.accent else palette.fg)
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGesturesPage(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenDrawRune: () -> Unit,
) {
    val palette = LocalHcPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionLabel("Terminal Gestures")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    ToggleRow("Swipe Tabs, Panes & Spaces", "1-finger swipe switches tabs; 2-finger switches panes & spaces", settings.swipePaneGestures) { v ->
                        onUpdateSettings { it.copy(swipePaneGestures = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Pinch to Zoom Font Size", "Two-finger pinch resizes terminal font with live HUD", settings.pinchZoomFont) { v ->
                        onUpdateSettings { it.copy(pinchZoomFont = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Volume Down Draws Rune", "Hardware Volume Down opens stroke gesture canvas", settings.volumeDownDrawsRune) { v ->
                        onUpdateSettings { it.copy(volumeDownDrawsRune = v) }
                    }
                    HorizontalDivider(color = palette.border)
                    ToggleRow("Observe-Only by Default", "Attach without changing desktop terminal grid size", settings.observeOnlyByDefault) { v ->
                        onUpdateSettings { it.copy(observeOnlyByDefault = v) }
                    }
                }
            }
        }

        item {
            InsetCard(onClick = onOpenDrawRune) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(HcIcons.Draw, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Test or Record Gesture Runes", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
                            Text("${settings.gestureRunes.size} active unistroke runes", fontSize = 11.5.sp, color = palette.mutedFg)
                        }
                    }
                    Icon(HcIcons.ChevronRight, null, tint = palette.subtleFg, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsVoicePage(
    settings: AppSettings,
    whisperState: WhisperUiState,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAddReplacement: (spoken: String, replacement: String) -> Unit,
    onDeleteReplacement: (id: String) -> Unit,
) {
    val palette = LocalHcPalette.current
    var newSpoken by remember { mutableStateOf("") }
    var newReplacement by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionLabel("Dictation Mode")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DictationMode.entries.forEach { mode ->
                            val active = settings.dictationMode == mode
                            Surface(
                                onClick = { onUpdateSettings { it.copy(dictationMode = mode) } },
                                shape = RoundedCornerShape(9.dp),
                                color = if (active) palette.accent.copy(alpha = 0.18f) else palette.appBg,
                                border = BorderStroke(0.9.dp, if (active) palette.accent else palette.border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("${mode.label} Mode", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) palette.accent else palette.fg)
                                    Text(
                                        text = if (mode == DictationMode.CHAT) "Review & edit before sending" else "Type straight into active shell",
                                        fontSize = 10.5.sp,
                                        color = palette.mutedFg,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "Engine: ${if (whisperState.nativeAvailable) "whisper.cpp offline (${whisperState.loadedModelName ?: "no model loaded"})" else "System Speech fallback"}",
                        fontSize = 11.5.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = palette.mutedFg,
                    )
                }
            }
        }

        item {
            SectionLabel("Replacement Dictionary")
            Spacer(Modifier.height(6.dp))
            InsetCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Whole-word case-insensitive replacements applied to finished transcripts (e.g. \"herder\" → \"herdr\").",
                        fontSize = 11.5.sp,
                        color = palette.mutedFg,
                    )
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
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("Add", fontSize = 11.5.sp) }
                    }
                    settings.dictationReplacements.forEach { rule ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("\"${rule.spoken}\"  →  \"${rule.replacement}\"", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = palette.fg)
                            Icon(
                                HcIcons.Close, "Remove",
                                tint = StatusColors.Blocked,
                                modifier = Modifier.size(16.dp).clickable { onDeleteReplacement(rule.id) },
                            )
                        }
                        HorizontalDivider(color = palette.border)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(iconBg.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = iconBg, modifier = Modifier.size(15.dp))
            }
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.fg)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(value, fontSize = 12.sp, color = palette.mutedFg)
            Icon(HcIcons.ChevronRight, null, tint = palette.subtleFg, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun EngineTelemetryLine(label: String, value: String, active: Boolean) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (active) StatusColors.Done else StatusColors.Working)
            )
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.fg)
        }
        Text(value, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily, color = palette.mutedFg)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.fg)
            Text(subtitle, fontSize = 11.sp, color = palette.mutedFg)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
