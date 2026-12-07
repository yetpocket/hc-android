package dev.herdr.core.terminal

import kotlinx.serialization.Serializable

/**
 * Curated global themes for Herdr Android driving both the terminal palette and
 * surrounding app chrome (Herdr Dark, Herdr Light, Dracula, Nord, Solarized,
 * Gruvbox, Catppuccin, Tokyo Night, GitHub Light, and Rosé Pine Dawn).
 */
@Serializable
data class TerminalTheme(
    val id: String,
    val name: String,
    val isLight: Boolean,
    val background: Long,
    val foreground: Long,
    val cursor: Long,
    val selection: Long,
    val surface: Long,
    val accent: Long,
    val ansi: List<Long>, // 16 ANSI colors (0..15)
) {
    /**
     * Recessed outer app background sitting one subtle elevation step away from
     * [background] so the terminal viewport reads as a distinct elevated surface.
     */
    fun chromeBackground(): Long {
        val r = ((background ushr 16) and 0xFF).toInt()
        val g = ((background ushr 8) and 0xFF).toInt()
        val b = (background and 0xFF).toInt()
        val delta = if (isLight) -11 else -9
        val nr = (r + delta).coerceIn(0, 255)
        val ng = (g + delta).coerceIn(0, 255)
        val nb = (b + delta).coerceIn(0, 255)
        return 0xFF000000L or ((nr.toLong() shl 16) or (ng.toLong() shl 8) or nb.toLong())
    }

    fun resolveColor(encoded: Int, isForeground: Boolean): Long {
        if (encoded == COLOR_DEFAULT) return if (isForeground) foreground else background
        val tag = (encoded ushr 24) and 0xFF
        return when (tag) {
            TAG_INDEXED -> resolveAnsi256(encoded and 0xFF)
            TAG_RGB -> 0xFF000000L or (encoded.toLong() and 0xFFFFFFL)
            else -> if (isForeground) foreground else background
        }
    }

    fun resolveAnsi256(index: Int): Long {
        val idx = index and 0xFF
        if (idx < 16) return ansi[idx]
        if (idx < 232) {
            val c = idx - 16
            var r = (c / 36)
            var g = (c / 6) % 6
            var b = c % 6
            // Invert light-theme 256-color brightness ramp so htop/btop/Neovim stay legible
            if (isLight && r == g && g == b) {
                r = 5 - r; g = 5 - g; b = 5 - b
            }
            val rv = if (r == 0) 0 else 55 + r * 40
            val gv = if (g == 0) 0 else 55 + g * 40
            val bv = if (b == 0) 0 else 55 + b * 40
            return 0xFF000000L or ((rv.toLong() shl 16) or (gv.toLong() shl 8) or bv.toLong())
        }
        val grayIdx = if (isLight) 23 - (idx - 232) else (idx - 232)
        val gray = 8 + grayIdx * 10
        return 0xFF000000L or ((gray.toLong() shl 16) or (gray.toLong() shl 8) or gray.toLong())
    }

    companion object {
        const val COLOR_DEFAULT: Int = 0
        const val TAG_INDEXED: Int = 1
        const val TAG_RGB: Int = 2

        fun encodeIndexed(index: Int): Int = (TAG_INDEXED shl 24) or (index and 0xFF)
        fun encodeRgb(r: Int, g: Int, b: Int): Int =
            (TAG_RGB shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}

object TerminalThemes {
    val HerdrDark = TerminalTheme(
        id = "herdr-dark",
        name = "Herdr Dark",
        isLight = false,
        background = 0xFF111318,
        foreground = 0xFFE6EAF2,
        cursor = 0xFF7AA2F7,
        selection = 0x553B5998,
        surface = 0xFF1A1D26,
        accent = 0xFF7AA2F7,
        ansi = listOf(
            0xFF1D202B, 0xFFF7768E, 0xFF9ECE6A, 0xFFE0AF68,
            0xFF7AA2F7, 0xFFBB9AF7, 0xFF7DCFFF, 0xFFC0CAF5,
            0xFF565F89, 0xFFFF899D, 0xFFB9F27C, 0xFFFFC777,
            0xFF8DB0FF, 0xFFCBA6F7, 0xFFA4DAFF, 0xFFFFFFFF,
        ),
    )

    val HerdrPaperLight = TerminalTheme(
        id = "herdr-paper",
        name = "Herdr Paper Light",
        isLight = true,
        background = 0xFFF7F4EC,
        foreground = 0xFF2B2823,
        cursor = 0xFFD06A3E,
        selection = 0x44D06A3E,
        surface = 0xFFEDE8DC,
        accent = 0xFFC85A2B,
        ansi = listOf(
            0xFF2B2823, 0xFFC13B3B, 0xFF3E7C46, 0xFFB3761F,
            0xFF2E63A6, 0xFF7E49A1, 0xFF247A82, 0xFFD9D2C5,
            0xFF756E64, 0xFFD94A4A, 0xFF4C9556, 0xFFCC8A29,
            0xFF3E7BC9, 0xFF965BBF, 0xFF2F949E, 0xFFFAF8F3,
        ),
    )

    val CatppuccinMocha = TerminalTheme(
        id = "catppuccin-mocha",
        name = "Catppuccin Mocha",
        isLight = false,
        background = 0xFF1E1E2E,
        foreground = 0xFFCDD6F4,
        cursor = 0xFFF5E0DC,
        selection = 0x55585B70,
        surface = 0xFF181825,
        accent = 0xFFCBA6F7,
        ansi = listOf(
            0xFF45475A, 0xFFF38BA8, 0xFFA6E3A1, 0xFFF9E2AF,
            0xFF89B4FA, 0xFFF5C2E7, 0xFF94E2D5, 0xFFBAC2DE,
            0xFF585B70, 0xFFF38BA8, 0xFFA6E3A1, 0xFFF9E2AF,
            0xFF89B4FA, 0xFFF5C2E7, 0xFF94E2D5, 0xFFA6ADC8,
        ),
    )

    val CatppuccinLatte = TerminalTheme(
        id = "catppuccin-latte",
        name = "Catppuccin Latte",
        isLight = true,
        background = 0xFFEFF1F5,
        foreground = 0xFF4C4F69,
        cursor = 0xFFDC8A78,
        selection = 0x44ACB0BE,
        surface = 0xFFE6E9EF,
        accent = 0xFF8839EF,
        ansi = listOf(
            0xFF5C5F77, 0xFFD20F39, 0xFF40A02B, 0xFFDF8E1D,
            0xFF1E66F5, 0xFFEA76CB, 0xFF179299, 0xFFACB0BE,
            0xFF6C6F85, 0xFFD20F39, 0xFF40A02B, 0xFFDF8E1D,
            0xFF1E66F5, 0xFFEA76CB, 0xFF179299, 0xFFBCC0CC,
        ),
    )

    val TokyoNight = TerminalTheme(
        id = "tokyo-night",
        name = "Tokyo Night",
        isLight = false,
        background = 0xFF1A1B26,
        foreground = 0xFFA9B1D6,
        cursor = 0xFFC0CAF5,
        selection = 0x5533467C,
        surface = 0xFF16161E,
        accent = 0xFF7AA2F7,
        ansi = listOf(
            0xFF15161E, 0xFFF7768E, 0xFF9ECE6A, 0xFFE0AF68,
            0xFF7AA2F7, 0xFFBB9AF7, 0xFF7DCFFF, 0xFFA9B1D6,
            0xFF414868, 0xFFF7768E, 0xFF9ECE6A, 0xFFE0AF68,
            0xFF7AA2F7, 0xFFBB9AF7, 0xFF7DCFFF, 0xFFC0CAF5,
        ),
    )

    val Dracula = TerminalTheme(
        id = "dracula",
        name = "Dracula",
        isLight = false,
        background = 0xFF282A36,
        foreground = 0xFFF8F8F2,
        cursor = 0xFFF8F8F2,
        selection = 0x5544475A,
        surface = 0xFF21222C,
        accent = 0xFFBD93F9,
        ansi = listOf(
            0xFF21222C, 0xFFFF5555, 0xFF50FA7B, 0xFFF1FA8C,
            0xFFBD93F9, 0xFFFF79C6, 0xFF8BE9FD, 0xFFF8F8F2,
            0xFF6272A4, 0xFFFF6E6E, 0xFF69FF94, 0xFFFFFFA5,
            0xFFD6ACFF, 0xFFFF92DF, 0xFFA4FFFF, 0xFFFFFFFF,
        ),
    )

    val GruvboxDark = TerminalTheme(
        id = "gruvbox",
        name = "Gruvbox Dark",
        isLight = false,
        background = 0xFF282828,
        foreground = 0xFFEBDBB2,
        cursor = 0xFFFE8019,
        selection = 0x55504945,
        surface = 0xFF1D2021,
        accent = 0xFFFE8019,
        ansi = listOf(
            0xFF282828, 0xFFCC241D, 0xFF98971A, 0xFFD79921,
            0xFF458588, 0xFFB16286, 0xFF689D6A, 0xFFA89984,
            0xFF928374, 0xFFFB4934, 0xFFB8BB26, 0xFFFABD2F,
            0xFF83A598, 0xFFD3869B, 0xFF8EC07C, 0xFFEBDBB2,
        ),
    )

    val Nord = TerminalTheme(
        id = "nord",
        name = "Nord",
        isLight = false,
        background = 0xFF2E3440,
        foreground = 0xFFD8DEE9,
        cursor = 0xFF88C0D0,
        selection = 0x554C566A,
        surface = 0xFF272C36,
        accent = 0xFF88C0D0,
        ansi = listOf(
            0xFF3B4252, 0xFFBF616A, 0xFFA3BE8C, 0xFFEBCB8B,
            0xFF81A1C1, 0xFFB48EAD, 0xFF88C0D0, 0xFFE5E9F0,
            0xFF4C566A, 0xFFBF616A, 0xFFA3BE8C, 0xFFEBCB8B,
            0xFF81A1C1, 0xFFB48EAD, 0xFF8FBCBB, 0xFFECEFF4,
        ),
    )

    val SolarizedDark = TerminalTheme(
        id = "solarized-dark",
        name = "Solarized Dark",
        isLight = false,
        background = 0xFF002B36,
        foreground = 0xFF839496,
        cursor = 0xFF93A1A1,
        selection = 0x55073642,
        surface = 0xFF073642,
        accent = 0xFF268BD2,
        ansi = listOf(
            0xFF073642, 0xFFDC322F, 0xFF859900, 0xFFB58900,
            0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
            0xFF002B36, 0xFFCB4B16, 0xFF586E75, 0xFF657B83,
            0xFF839496, 0xFF6C71C4, 0xFF93A1A1, 0xFFFDF6E3,
        ),
    )

    val SolarizedLight = TerminalTheme(
        id = "solarized-light",
        name = "Solarized Light",
        isLight = true,
        background = 0xFFFDF6E3,
        foreground = 0xFF657B83,
        cursor = 0xFF586E75,
        selection = 0x44EEE8D5,
        surface = 0xFFEEE8D5,
        accent = 0xFF268BD2,
        ansi = listOf(
            0xFF073642, 0xFFDC322F, 0xFF859900, 0xFFB58900,
            0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
            0xFF002B36, 0xFFCB4B16, 0xFF586E75, 0xFF657B83,
            0xFF839496, 0xFF6C71C4, 0xFF93A1A1, 0xFFFDF6E3,
        ),
    )

    val GitHubLight = TerminalTheme(
        id = "github-light",
        name = "GitHub Light",
        isLight = true,
        background = 0xFFFFFFFF,
        foreground = 0xFF24292F,
        cursor = 0xFF0969DA,
        selection = 0x440969DA,
        surface = 0xFFF6F8FA,
        accent = 0xFF0969DA,
        ansi = listOf(
            0xFF24292F, 0xFFCF222E, 0xFF1A7F37, 0xFF9A6700,
            0xFF0969DA, 0xFF8250DF, 0xFF1B7C83, 0xFF6E7781,
            0xFF57606A, 0xFFA40E26, 0xFF116329, 0xFF633C01,
            0xFF218BFF, 0xFFA475F9, 0xFF3192AA, 0xFF8C959F,
        ),
    )

    val RosePineDawn = TerminalTheme(
        id = "rose-pine-dawn",
        name = "Rosé Pine Dawn",
        isLight = true,
        background = 0xFFFAF4ED,
        foreground = 0xFF575279,
        cursor = 0xFFD7827E,
        selection = 0x44DFDAD9,
        surface = 0xFFFFFAF3,
        accent = 0xFF907AA9,
        ansi = listOf(
            0xFFF2E9E1, 0xFFB4637A, 0xFF286983, 0xFFEA9D34,
            0xFF56949F, 0xFF907AA9, 0xFFD7827E, 0xFF575279,
            0xFF9893A5, 0xFFB4637A, 0xFF286983, 0xFFEA9D34,
            0xFF56949F, 0xFF907AA9, 0xFFD7827E, 0xFF575279,
        ),
    )

    val all: List<TerminalTheme> = listOf(
        HerdrDark,
        Dracula,
        Nord,
        SolarizedDark,
        GruvboxDark,
        CatppuccinMocha,
        HerdrPaperLight,
        SolarizedLight,
        CatppuccinLatte,
        GitHubLight,
        RosePineDawn,
    )

    fun byId(id: String, customThemes: List<TerminalTheme> = emptyList()): TerminalTheme =
        (all + listOf(TokyoNight) + customThemes).firstOrNull { it.id == id } ?: HerdrDark

    fun parseThemeJson(rawJson: String): TerminalTheme? = runCatching {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val theme = json.decodeFromString(TerminalTheme.serializer(), rawJson.trim())
        if (theme.ansi.size >= 16) theme else null
    }.getOrNull()

    fun exportThemeJson(theme: TerminalTheme): String {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        return json.encodeToString(TerminalTheme.serializer(), theme)
    }
}
