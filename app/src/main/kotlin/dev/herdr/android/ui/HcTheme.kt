package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.R
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.TerminalThemes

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

/**
 * Global chrome palette derived dynamically from the active [TerminalTheme].
 * Keeps a clean two-tier separation between [appBg] (recessed app chrome) and
 * [terminalBg] (elevated terminal surface), plus theme-derived header action accents.
 */
data class HcChromePalette(
    val isLight: Boolean,
    val appBg: Color,
    val terminalBg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val fg: Color,
    val mutedFg: Color,
    val subtleFg: Color,
    val accent: Color,
    val onAccent: Color,
    val minimizeYellow: Color,
    val sidebarGreen: Color,
    val diffOrange: Color,
    val previewBlue: Color,
    val dangerRed: Color,
) {
    companion object {
        fun fromTheme(theme: TerminalTheme): HcChromePalette {
            val terminalBg = Color(theme.background)
            val appBg = Color(theme.chromeBackground())
            val surface = Color(theme.surface)
            val fg = Color(theme.foreground)
            val accent = Color(theme.accent)
            val red = Color(theme.ansi.getOrElse(1) { 0xFFF7768E })
            val green = Color(theme.ansi.getOrElse(2) { 0xFF9ECE6A })
            val yellow = Color(theme.ansi.getOrElse(3) { 0xFFE0AF68 })
            val blue = Color(theme.ansi.getOrElse(4) { 0xFF7AA2F7 })
            val diffOrange = lerp(red, yellow, 0.52f)
            val surfaceElevated = if (theme.isLight) {
                lerp(surface, Color.White, 0.55f)
            } else {
                lerp(surface, Color.White, 0.06f)
            }
            return HcChromePalette(
                isLight = theme.isLight,
                appBg = appBg,
                terminalBg = terminalBg,
                surface = surface,
                surfaceElevated = surfaceElevated,
                border = fg.copy(alpha = if (theme.isLight) 0.12f else 0.11f),
                fg = fg,
                mutedFg = fg.copy(alpha = 0.68f),
                subtleFg = fg.copy(alpha = 0.45f),
                accent = accent,
                onAccent = if (theme.isLight) Color.White else Color(0xFF0C0E14),
                minimizeYellow = yellow,
                sidebarGreen = green,
                diffOrange = diffOrange,
                previewBlue = blue,
                dangerRed = red,
            )
        }
    }
}

val LocalHcPalette = staticCompositionLocalOf {
    HcChromePalette.fromTheme(TerminalThemes.HerdrDark)
}

private val HcTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.15).sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
)

@Composable
fun HcAppTheme(
    terminalTheme: TerminalTheme,
    content: @Composable () -> Unit,
) {
    val palette = HcChromePalette.fromTheme(terminalTheme)

    val scheme = if (terminalTheme.isLight) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.sidebarGreen,
            background = palette.appBg,
            onBackground = palette.fg,
            surface = palette.surface,
            onSurface = palette.fg,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.mutedFg,
            outline = palette.border,
            error = palette.dangerRed,
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.sidebarGreen,
            background = palette.appBg,
            onBackground = palette.fg,
            surface = palette.surface,
            onSurface = palette.fg,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.mutedFg,
            outline = palette.border,
            error = palette.dangerRed,
        )
    }

    CompositionLocalProvider(LocalHcPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = HcTypography,
            content = content,
        )
    }
}

/**
 * Signature themed round header action button (Minimize yellow, Sidebar green,
 * Diff orange, Web Preview blue) with optional compact count badge.
 */
@Composable
fun RoundHeaderAction(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    filled: Boolean = false,
    badgeCount: Int = 0,
    size: Dp = 32.dp,
    onClick: () -> Unit,
) {
    val palette = LocalHcPalette.current
    val bg = if (filled) tint else tint.copy(alpha = if (palette.isLight) 0.16f else 0.19f)
    val iconTint = if (filled) {
        if (palette.isLight) Color.White else Color(0xFF0E1015)
    } else tint
    val borderColor = if (filled) tint else tint.copy(alpha = 0.42f)

    Box(contentAlignment = Alignment.TopEnd) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bg,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.size(size),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(tint),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badgeCount > 9) "9+" else badgeCount.toString(),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0E1015),
                )
            }
        }
    }
}

/**
 * Circular context-window stamina ring used on Inbox rows, Home session cards, and Chat header.
 */
@Composable
fun StaminaRing(
    usedPercent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    strokeWidth: Dp = 2.6.dp,
) {
    val palette = LocalHcPalette.current
    val clamped = usedPercent.coerceIn(0, 100)
    val ringColor = when {
        clamped >= 80 -> StatusColors.Blocked
        clamped >= 55 -> StatusColors.Working
        else -> palette.sidebarGreen
    }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val sw = strokeWidth.toPx()
            drawArc(
                color = palette.fg.copy(alpha = 0.14f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * (clamped / 100f),
                useCenter = false,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun InsetCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalHcPalette.current
    val shape = RoundedCornerShape(14.dp)
    val border = BorderStroke(0.85.dp, borderColor ?: palette.border)
    val bg = containerColor ?: palette.surface
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = bg,
            border = border,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            shape = shape,
            color = bg,
            border = border,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun SectionLabel(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.7.sp,
            color = palette.mutedFg,
        )
        trailing?.invoke()
    }
}

@Composable
fun CompactBadge(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.16f),
        border = BorderStroke(0.75.dp, tint.copy(alpha = 0.35f)),
        modifier = modifier,
    ) {
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
