package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.core.terminal.SpecialKey

enum class StickyModifierState { OFF, ONE_SHOT, LOCKED }

/**
 * Scrollable mobile accessory toolbar above the keyboard:
 * - Esc, Tab, ⇧Tab (Claude Code mode switch!), sticky Ctrl & Alt (Off / Once / Locked),
 *   Arrow D-Pad, One-Shot Arm Right-Click (for Herdr/tmux menus), Mic (Voice Dictation),
 *   Shortcuts & Runes, Paste, Upload Photo/File, Copy Screen, Zen Mode.
 */
@Composable
fun AccessoryToolbar(
    ctrlState: StickyModifierState,
    altState: StickyModifierState,
    rightClickArmed: Boolean,
    zenMode: Boolean,
    onSpecialKey: (SpecialKey) -> Unit,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onSendSequence: (String) -> Unit,
    onArmRightClick: () -> Unit,
    onOpenDictation: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onOpenDrawRune: () -> Unit,
    onPaste: () -> Unit,
    onUploadFile: () -> Unit,
    onCopyScreen: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onToggleZen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyCap("Esc") { onSpecialKey(SpecialKey.ESCAPE) }
        KeyCap("Tab") { onSpecialKey(SpecialKey.TAB) }
        KeyCap("⇧Tab", highlight = true) { onSpecialKey(SpecialKey.SHIFT_TAB) }

        ModifierCap(
            label = if (ctrlState == StickyModifierState.LOCKED) "CTRL●" else "Ctrl",
            state = ctrlState,
            onClick = onToggleCtrl,
        )
        ModifierCap(
            label = if (altState == StickyModifierState.LOCKED) "ALT●" else "Alt",
            state = altState,
            onClick = onToggleAlt,
        )

        KeyCap("^C") { onSendSequence("\u0003") }
        KeyCap("←") { onSpecialKey(SpecialKey.LEFT) }
        KeyCap("↓") { onSpecialKey(SpecialKey.DOWN) }
        KeyCap("↑") { onSpecialKey(SpecialKey.UP) }
        KeyCap("→") { onSpecialKey(SpecialKey.RIGHT) }

        KeyCap(
            label = "R-Click",
            active = rightClickArmed,
            onClick = onArmRightClick,
        )
        KeyCap(
            label = "🎙 Mic",
            highlight = true,
            onClick = onOpenDictation,
        )
        KeyCap("Runes") { onOpenShortcuts() }
        KeyCap("Draw") { onOpenDrawRune() }
        KeyCap("Paste") { onPaste() }
        KeyCap("Upload") { onUploadFile() }
        KeyCap("Copy") { onCopyScreen() }
        KeyCap("Shot") { onCaptureScreenshot() }
        KeyCap(
            label = if (zenMode) "Exit Zen" else "Zen",
            active = zenMode,
            onClick = onToggleZen,
        )
    }
}

@Composable
private fun KeyCap(
    label: String,
    active: Boolean = false,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        active -> MaterialTheme.colorScheme.primary
        highlight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.background
    }
    val fg = when {
        active -> MaterialTheme.colorScheme.onPrimary
        highlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = if (active || highlight) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = bg,
        border = border,
        modifier = Modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = if (active || highlight) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ModifierCap(
    label: String,
    state: StickyModifierState,
    onClick: () -> Unit,
) {
    val active = state != StickyModifierState.OFF
    KeyCap(
        label = label,
        active = state == StickyModifierState.LOCKED,
        highlight = state == StickyModifierState.ONE_SHOT,
        onClick = onClick,
    )
}
