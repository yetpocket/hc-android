package dev.herdr.android.state

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.herdr.core.terminal.DictationEngine
import dev.herdr.core.terminal.DictationReplacement
import dev.herdr.core.terminal.GestureRune
import dev.herdr.core.terminal.KeyEncoder
import dev.herdr.core.terminal.RuneStrokeRecognizer
import dev.herdr.core.terminal.TerminalShortcut
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes
import dev.herdr.core.terminal.TranscriptionRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.hcSettingsDataStore by preferencesDataStore(name = "hc_android_settings")

@Serializable
enum class CursorStyle(val label: String) {
    BLOCK("Block"),
    BAR("Bar"),
    UNDERLINE("Underline"),
}

@Serializable
enum class HomeMode(val label: String) {
    TERMINAL_FOCUSED("Terminals"),
    AGENT_FOCUSED("Agents"),
}

@Serializable
enum class ArrowControlStyle(val label: String) {
    DPAD("D-Pad"),
    JOYSTICK("Joystick"),
}

@Serializable
enum class DictationMode(val label: String) {
    CHAT("Chat"),
    COMMAND("Command"),
}

object ToolbarActionIds {
    const val CTRL = "ctrl"
    const val ESC = "esc"
    const val TAB = "tab"
    const val SHIFT_TAB = "shift_tab"
    const val DPAD = "dpad"
    const val SIDEBAR = "sidebar"
    const val PASTE = "paste"
    const val HISTORY = "history"
    const val SHORTCUTS = "shortcuts"
    const val MOUSE = "mouse"
    const val RCLICK = "rclick"
    const val ENTER = "enter"
    const val DRAW_RUNE = "draw_rune"
    const val COPY = "copy"
    const val SHOT = "shot"
    const val DIFF = "diff"
    const val PREVIEW = "preview"
    const val ZEN = "zen"
    const val CLOSE = "close"

    val defaultToolbar: List<String> = listOf(
        CTRL, ESC, TAB, DPAD, SIDEBAR, PASTE, HISTORY, SHORTCUTS, MOUSE, RCLICK, ZEN,
    )

    val allToolbarOptions: List<Pair<String, String>> = listOf(
        CTRL to "Ctrl",
        ESC to "Esc",
        TAB to "Tab",
        SHIFT_TAB to "⇧Tab",
        DPAD to "D-Pad / Stick",
        SIDEBAR to "Sidebar",
        PASTE to "Paste",
        HISTORY to "History",
        SHORTCUTS to "Shortcuts",
        MOUSE to "Touch Mouse",
        RCLICK to "R-Click",
        ENTER to "Enter",
        DRAW_RUNE to "Draw Rune",
        DIFF to "Diff",
        PREVIEW to "Preview",
        COPY to "Copy",
        SHOT to "Shot",
        ZEN to "Zen Mode",
        CLOSE to "Minimize",
    )

    val defaultZenRing: List<String> = listOf(
        CTRL, ESC, TAB, DPAD, SIDEBAR, HISTORY, DIFF, PREVIEW, CLOSE,
    )
}

data class AppSettings(
    val hasCompletedOnboarding: Boolean = false,
    val themeId: String = TerminalThemes.HerdrDark.id,
    val followSystemTheme: Boolean = false,
    val customThemes: List<TerminalTheme> = emptyList(),
    val fontSizeSp: Float = 13.5f,
    val lineHeightScale: Float = 1.18f,
    val enableLigatures: Boolean = true,
    val customFontPath: String = "",
    val cursorStyle: CursorStyle = CursorStyle.BLOCK,
    val homeMode: HomeMode = HomeMode.TERMINAL_FOCUSED,
    val homeSessionsAsList: Boolean = false,
    val homeCombineSessions: Boolean = false,
    val showWebServersOnHome: Boolean = true,
    val showInboxOnHome: Boolean = true,
    val arrowControlStyle: ArrowControlStyle = ArrowControlStyle.DPAD,
    val toolbarGlassEffect: Boolean = true,
    val toolbarItems: List<String> = ToolbarActionIds.defaultToolbar,
    val zenRingItems: List<String> = ToolbarActionIds.defaultZenRing,
    val dictationMode: DictationMode = DictationMode.CHAT,
    val zenModeEnabled: Boolean = false,
    val swipePaneGestures: Boolean = true,
    val pinchZoomFont: Boolean = true,
    val volumeDownDrawsRune: Boolean = false,
    val observeOnlyByDefault: Boolean = false,
    val keepScreenAwake: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val showAccessoryToolbar: Boolean = true,
    val showAgentsOnlySidebar: Boolean = false,
    val expandThinkingByDefault: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val appIconId: String = "classic",
    val languageCode: String = "system",
    val whisperLanguage: String = "auto",
    val whisperModelPath: String = "",
    val shortcuts: List<TerminalShortcut> = KeyEncoder.defaultShortcuts,
    val gestureRunes: List<GestureRune> = RuneStrokeRecognizer.defaultRunes,
    val dictationReplacements: List<DictationReplacement> = DictationEngine.defaultReplacements,
    val transcriptions: List<TranscriptionRecord> = emptyList(),
)

class AppSettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val THEME_ID = stringPreferencesKey("theme_id")
        val FOLLOW_SYSTEM_THEME = booleanPreferencesKey("follow_system_theme")
        val CUSTOM_THEMES = stringPreferencesKey("custom_themes_json")
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_scale")
        val LIGATURES = booleanPreferencesKey("enable_ligatures")
        val CUSTOM_FONT = stringPreferencesKey("custom_font_path")
        val CURSOR_STYLE = stringPreferencesKey("cursor_style")
        val HOME_MODE = stringPreferencesKey("home_mode")
        val HOME_SESSIONS_LIST = booleanPreferencesKey("home_sessions_list")
        val HOME_COMBINE_SESSIONS = booleanPreferencesKey("home_combine_sessions")
        val SHOW_WEB_SERVERS = booleanPreferencesKey("show_web_servers_on_home")
        val SHOW_INBOX_HOME = booleanPreferencesKey("show_inbox_on_home")
        val ARROW_STYLE = stringPreferencesKey("arrow_control_style")
        val TOOLBAR_GLASS = booleanPreferencesKey("toolbar_glass")
        val TOOLBAR_ITEMS = stringPreferencesKey("toolbar_items_json")
        val ZEN_RING_ITEMS = stringPreferencesKey("zen_ring_items_json")
        val DICTATION_MODE = stringPreferencesKey("dictation_mode")
        val ZEN_MODE = booleanPreferencesKey("zen_mode")
        val SWIPE_GESTURES = booleanPreferencesKey("swipe_gestures")
        val PINCH_ZOOM = booleanPreferencesKey("pinch_zoom")
        val VOL_DOWN_RUNE = booleanPreferencesKey("vol_down_rune")
        val OBSERVE_DEFAULT = booleanPreferencesKey("observe_default")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val SHOW_TOOLBAR = booleanPreferencesKey("show_toolbar")
        val AGENTS_ONLY = booleanPreferencesKey("agents_only")
        val EXPAND_THINKING = booleanPreferencesKey("expand_thinking")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val APP_ICON = stringPreferencesKey("app_icon_id")
        val LANGUAGE = stringPreferencesKey("language_code")
        val WHISPER_LANG = stringPreferencesKey("whisper_lang")
        val WHISPER_MODEL = stringPreferencesKey("whisper_model_path")
        val SHORTCUTS_JSON = stringPreferencesKey("shortcuts_json")
        val RUNES_JSON = stringPreferencesKey("gesture_runes_json")
        val REPLACEMENTS_JSON = stringPreferencesKey("replacements_json")
        val TRANSCRIPTIONS_JSON = stringPreferencesKey("transcriptions_json")
    }

    private fun decode(prefs: androidx.datastore.preferences.core.Preferences): AppSettings {
        val shortcuts = prefs[Keys.SHORTCUTS_JSON]?.let {
            runCatching { json.decodeFromString<List<TerminalShortcut>>(it) }.getOrNull()
        } ?: KeyEncoder.defaultShortcuts
        val runes = prefs[Keys.RUNES_JSON]?.let {
            runCatching { json.decodeFromString<List<GestureRune>>(it) }.getOrNull()
        } ?: RuneStrokeRecognizer.defaultRunes
        val customThemes = prefs[Keys.CUSTOM_THEMES]?.let {
            runCatching { json.decodeFromString<List<TerminalTheme>>(it) }.getOrNull()
        } ?: emptyList()
        val replacements = prefs[Keys.REPLACEMENTS_JSON]?.let {
            runCatching { json.decodeFromString<List<DictationReplacement>>(it) }.getOrNull()
        } ?: DictationEngine.defaultReplacements
        val transcriptions = prefs[Keys.TRANSCRIPTIONS_JSON]?.let {
            runCatching { json.decodeFromString<List<TranscriptionRecord>>(it) }.getOrNull()
        } ?: emptyList()
        val toolbarItems = prefs[Keys.TOOLBAR_ITEMS]?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()?.takeIf { l -> l.isNotEmpty() }
        } ?: ToolbarActionIds.defaultToolbar
        val zenRingItems = prefs[Keys.ZEN_RING_ITEMS]?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()?.takeIf { l -> l.isNotEmpty() }
        } ?: ToolbarActionIds.defaultZenRing

        return AppSettings(
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            themeId = prefs[Keys.THEME_ID] ?: TerminalThemes.HerdrDark.id,
            followSystemTheme = prefs[Keys.FOLLOW_SYSTEM_THEME] ?: false,
            customThemes = customThemes,
            fontSizeSp = (prefs[Keys.FONT_SIZE] ?: 13.5f).coerceIn(7f, 24f),
            lineHeightScale = (prefs[Keys.LINE_HEIGHT] ?: 1.18f).coerceIn(0.9f, 1.6f),
            enableLigatures = prefs[Keys.LIGATURES] ?: true,
            customFontPath = prefs[Keys.CUSTOM_FONT].orEmpty(),
            cursorStyle = prefs[Keys.CURSOR_STYLE]?.let {
                runCatching { CursorStyle.valueOf(it) }.getOrNull()
            } ?: CursorStyle.BLOCK,
            homeMode = prefs[Keys.HOME_MODE]?.let {
                runCatching { HomeMode.valueOf(it) }.getOrNull()
            } ?: HomeMode.TERMINAL_FOCUSED,
            homeSessionsAsList = prefs[Keys.HOME_SESSIONS_LIST] ?: false,
            homeCombineSessions = prefs[Keys.HOME_COMBINE_SESSIONS] ?: false,
            showWebServersOnHome = prefs[Keys.SHOW_WEB_SERVERS] ?: true,
            showInboxOnHome = prefs[Keys.SHOW_INBOX_HOME] ?: true,
            arrowControlStyle = prefs[Keys.ARROW_STYLE]?.let {
                runCatching { ArrowControlStyle.valueOf(it) }.getOrNull()
            } ?: ArrowControlStyle.DPAD,
            toolbarGlassEffect = prefs[Keys.TOOLBAR_GLASS] ?: true,
            toolbarItems = toolbarItems,
            zenRingItems = zenRingItems,
            dictationMode = prefs[Keys.DICTATION_MODE]?.let {
                runCatching { DictationMode.valueOf(it) }.getOrNull()
            } ?: DictationMode.CHAT,
            zenModeEnabled = prefs[Keys.ZEN_MODE] ?: false,
            swipePaneGestures = prefs[Keys.SWIPE_GESTURES] ?: true,
            pinchZoomFont = prefs[Keys.PINCH_ZOOM] ?: true,
            volumeDownDrawsRune = prefs[Keys.VOL_DOWN_RUNE] ?: false,
            observeOnlyByDefault = prefs[Keys.OBSERVE_DEFAULT] ?: false,
            keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
            autoReconnectEnabled = prefs[Keys.AUTO_RECONNECT] ?: true,
            showAccessoryToolbar = prefs[Keys.SHOW_TOOLBAR] ?: true,
            showAgentsOnlySidebar = prefs[Keys.AGENTS_ONLY] ?: false,
            expandThinkingByDefault = prefs[Keys.EXPAND_THINKING] ?: false,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            appIconId = prefs[Keys.APP_ICON] ?: "classic",
            languageCode = prefs[Keys.LANGUAGE] ?: "system",
            whisperLanguage = prefs[Keys.WHISPER_LANG] ?: "auto",
            whisperModelPath = prefs[Keys.WHISPER_MODEL].orEmpty(),
            shortcuts = shortcuts,
            gestureRunes = runes,
            dictationReplacements = replacements,
            transcriptions = transcriptions,
        )
    }

    val settingsFlow: Flow<AppSettings> = context.hcSettingsDataStore.data.map(::decode)

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.hcSettingsDataStore.edit { prefs ->
            val next = transform(decode(prefs))
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = next.hasCompletedOnboarding
            prefs[Keys.THEME_ID] = next.themeId
            prefs[Keys.FOLLOW_SYSTEM_THEME] = next.followSystemTheme
            prefs[Keys.CUSTOM_THEMES] = json.encodeToString(next.customThemes)
            prefs[Keys.FONT_SIZE] = next.fontSizeSp.coerceIn(7f, 24f)
            prefs[Keys.LINE_HEIGHT] = next.lineHeightScale.coerceIn(0.9f, 1.6f)
            prefs[Keys.LIGATURES] = next.enableLigatures
            prefs[Keys.CUSTOM_FONT] = next.customFontPath
            prefs[Keys.CURSOR_STYLE] = next.cursorStyle.name
            prefs[Keys.HOME_MODE] = next.homeMode.name
            prefs[Keys.HOME_SESSIONS_LIST] = next.homeSessionsAsList
            prefs[Keys.HOME_COMBINE_SESSIONS] = next.homeCombineSessions
            prefs[Keys.SHOW_WEB_SERVERS] = next.showWebServersOnHome
            prefs[Keys.SHOW_INBOX_HOME] = next.showInboxOnHome
            prefs[Keys.ARROW_STYLE] = next.arrowControlStyle.name
            prefs[Keys.TOOLBAR_GLASS] = next.toolbarGlassEffect
            prefs[Keys.TOOLBAR_ITEMS] = json.encodeToString(next.toolbarItems)
            prefs[Keys.ZEN_RING_ITEMS] = json.encodeToString(next.zenRingItems)
            prefs[Keys.DICTATION_MODE] = next.dictationMode.name
            prefs[Keys.ZEN_MODE] = next.zenModeEnabled
            prefs[Keys.SWIPE_GESTURES] = next.swipePaneGestures
            prefs[Keys.PINCH_ZOOM] = next.pinchZoomFont
            prefs[Keys.VOL_DOWN_RUNE] = next.volumeDownDrawsRune
            prefs[Keys.OBSERVE_DEFAULT] = next.observeOnlyByDefault
            prefs[Keys.KEEP_AWAKE] = next.keepScreenAwake
            prefs[Keys.AUTO_RECONNECT] = next.autoReconnectEnabled
            prefs[Keys.SHOW_TOOLBAR] = next.showAccessoryToolbar
            prefs[Keys.AGENTS_ONLY] = next.showAgentsOnlySidebar
            prefs[Keys.EXPAND_THINKING] = next.expandThinkingByDefault
            prefs[Keys.BIOMETRIC_LOCK] = next.biometricLockEnabled
            prefs[Keys.APP_ICON] = next.appIconId
            prefs[Keys.LANGUAGE] = next.languageCode
            prefs[Keys.WHISPER_LANG] = next.whisperLanguage
            prefs[Keys.WHISPER_MODEL] = next.whisperModelPath
            prefs[Keys.SHORTCUTS_JSON] = json.encodeToString(next.shortcuts)
            prefs[Keys.RUNES_JSON] = json.encodeToString(next.gestureRunes)
            prefs[Keys.REPLACEMENTS_JSON] = json.encodeToString(next.dictationReplacements)
            prefs[Keys.TRANSCRIPTIONS_JSON] = json.encodeToString(next.transcriptions.take(50))
        }
    }
}
