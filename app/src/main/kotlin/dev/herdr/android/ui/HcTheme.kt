package dev.herdr.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import dev.herdr.android.R
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.terminal.TerminalTheme

val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold, FontStyle.Normal),
    Font(R.font.jetbrains_mono_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.jetbrains_mono_bold_italic, FontWeight.Bold, FontStyle.Italic),
)

object StatusColors {
    val Blocked = Color(0xFFF7768E)
    val Done = Color(0xFF9ECE6A)
    val Working = Color(0xFFE0AF68)
    val Idle = Color(0xFF78829D)

    fun forStatus(status: AgentStatus): Color = when (status) {
        AgentStatus.BLOCKED -> Blocked
        AgentStatus.DONE -> Done
        AgentStatus.WORKING -> Working
        AgentStatus.IDLE -> Idle
        AgentStatus.NONE -> Color.Transparent
    }
}

@Composable
fun HcAppTheme(
    terminalTheme: TerminalTheme,
    content: @Composable () -> Unit,
) {
    val bg = Color(terminalTheme.background)
    val fg = Color(terminalTheme.foreground)
    val surface = Color(terminalTheme.surface)
    val accent = Color(terminalTheme.accent)

    val scheme = if (terminalTheme.isLight) {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = Color(terminalTheme.ansi[2]),
            background = bg,
            onBackground = fg,
            surface = surface,
            onSurface = fg,
            surfaceVariant = Color(terminalTheme.surface).copy(alpha = 0.85f),
            onSurfaceVariant = fg.copy(alpha = 0.72f),
            outline = fg.copy(alpha = 0.18f),
            error = Color(terminalTheme.ansi[1]),
        )
    } else {
        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF0E1015),
            secondary = Color(terminalTheme.ansi[2]),
            background = bg,
            onBackground = fg,
            surface = surface,
            onSurface = fg,
            surfaceVariant = Color(terminalTheme.surface).copy(alpha = 0.92f),
            onSurfaceVariant = fg.copy(alpha = 0.72f),
            outline = fg.copy(alpha = 0.16f),
            error = Color(terminalTheme.ansi[1]),
        )
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = Typography(),
        content = content,
    )
}
