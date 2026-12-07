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

data class AppSettings(
    val themeId: String = TerminalThemes.HerdrDark.id,
    val customThemes: List<TerminalTheme> = emptyList(),
    val fontSizeSp: Float = 13.5f,
    val lineHeightScale: Float = 1.18f,
    val enableLigatures: Boolean = true,
    val customFontPath: String = "",
    val cursorStyle: CursorStyle = CursorStyle.BLOCK,
    val zenModeEnabled: Boolean = false,
    val swipePaneGestures: Boolean = true,
    val pinchZoomFont: Boolean = true,
    val volumeDownDrawsRune: Boolean = false,
    val observeOnlyByDefault: Boolean = false,
    val keepScreenAwake: Boolean = true,
    val showAccessoryToolbar: Boolean = true,
    val showAgentsOnlySidebar: Boolean = false,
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
        val THEME_ID = stringPreferencesKey("theme_id")
        val CUSTOM_THEMES = stringPreferencesKey("custom_themes_json")
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_scale")
        val LIGATURES = booleanPreferencesKey("enable_ligatures")
        val CUSTOM_FONT = stringPreferencesKey("custom_font_path")
        val CURSOR_STYLE = stringPreferencesKey("cursor_style")
        val ZEN_MODE = booleanPreferencesKey("zen_mode")
        val SWIPE_GESTURES = booleanPreferencesKey("swipe_gestures")
        val PINCH_ZOOM = booleanPreferencesKey("pinch_zoom")
        val VOL_DOWN_RUNE = booleanPreferencesKey("vol_down_rune")
        val OBSERVE_DEFAULT = booleanPreferencesKey("observe_default")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val SHOW_TOOLBAR = booleanPreferencesKey("show_toolbar")
        val AGENTS_ONLY = booleanPreferencesKey("agents_only")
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

        return AppSettings(
            themeId = prefs[Keys.THEME_ID] ?: TerminalThemes.HerdrDark.id,
            customThemes = customThemes,
            fontSizeSp = (prefs[Keys.FONT_SIZE] ?: 13.5f).coerceIn(7f, 24f),
            lineHeightScale = (prefs[Keys.LINE_HEIGHT] ?: 1.18f).coerceIn(0.9f, 1.6f),
            enableLigatures = prefs[Keys.LIGATURES] ?: true,
            customFontPath = prefs[Keys.CUSTOM_FONT].orEmpty(),
            cursorStyle = prefs[Keys.CURSOR_STYLE]?.let {
                runCatching { CursorStyle.valueOf(it) }.getOrNull()
            } ?: CursorStyle.BLOCK,
            zenModeEnabled = prefs[Keys.ZEN_MODE] ?: false,
            swipePaneGestures = prefs[Keys.SWIPE_GESTURES] ?: true,
            pinchZoomFont = prefs[Keys.PINCH_ZOOM] ?: true,
            volumeDownDrawsRune = prefs[Keys.VOL_DOWN_RUNE] ?: false,
            observeOnlyByDefault = prefs[Keys.OBSERVE_DEFAULT] ?: false,
            keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
            showAccessoryToolbar = prefs[Keys.SHOW_TOOLBAR] ?: true,
            showAgentsOnlySidebar = prefs[Keys.AGENTS_ONLY] ?: false,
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
            prefs[Keys.THEME_ID] = next.themeId
            prefs[Keys.CUSTOM_THEMES] = json.encodeToString(next.customThemes)
            prefs[Keys.FONT_SIZE] = next.fontSizeSp.coerceIn(7f, 24f)
            prefs[Keys.LINE_HEIGHT] = next.lineHeightScale.coerceIn(0.9f, 1.6f)
            prefs[Keys.LIGATURES] = next.enableLigatures
            prefs[Keys.CUSTOM_FONT] = next.customFontPath
            prefs[Keys.CURSOR_STYLE] = next.cursorStyle.name
            prefs[Keys.ZEN_MODE] = next.zenModeEnabled
            prefs[Keys.SWIPE_GESTURES] = next.swipePaneGestures
            prefs[Keys.PINCH_ZOOM] = next.pinchZoomFont
            prefs[Keys.VOL_DOWN_RUNE] = next.volumeDownDrawsRune
            prefs[Keys.OBSERVE_DEFAULT] = next.observeOnlyByDefault
            prefs[Keys.KEEP_AWAKE] = next.keepScreenAwake
            prefs[Keys.SHOW_TOOLBAR] = next.showAccessoryToolbar
            prefs[Keys.AGENTS_ONLY] = next.showAgentsOnlySidebar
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
