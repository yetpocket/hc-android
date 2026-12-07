package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.ArrowControlStyle
import dev.herdr.android.state.ToolbarActionIds
import dev.herdr.core.terminal.SpecialKey
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class StickyModifierState { OFF, ONE_SHOT, LOCKED }

/**
 * One-handed mobile terminal toolbar with two distinct zones:
 * - Left customizable scrollable strip: Ctrl (tap/double-tap lock/long-press shortcuts),
 *   Esc, Tab (long-press Shift+Tab), interactive D-Pad or press-and-drag Joystick,
 *   Sidebar, Paste (long-press upload), History, Shortcuts, Touch Mouse, R-Click, Zen, etc.
 * - Right always-pinned capsule: Speech-Bubble Dictation, Chat View toggle, and Keyboard toggle
 *   (tap = show/hide keyboard, double-tap = Enter, long-press = Dictation).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccessoryToolbar(
    toolbarItems: List<String>,
    arrowControlStyle: ArrowControlStyle,
    glassEffect: Boolean,
    ctrlState: StickyModifierState,
    altState: StickyModifierState,
    touchMouseEnabled: Boolean,
    rightClickArmed: Boolean,
    zenMode: Boolean,
    isChatMode: Boolean,
    onSpecialKey: (SpecialKey) -> Unit,
    onToggleCtrl: () -> Unit,
    onLockCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onSendSequence: (String) -> Unit,
    onOpenSidebar: () -> Unit,
    onToggleTouchMouse: () -> Unit,
    onArmRightClick: () -> Unit,
    onOpenDictation: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onOpenDrawRune: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenPreview: () -> Unit,
    onPaste: () -> Unit,
    onUploadFile: () -> Unit,
    onCopyScreen: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onToggleChatMode: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onToggleZen: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    var showDpadTray by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (glassEffect) palette.surface.copy(alpha = 0.94f) else palette.surface)
    ) {
        // Expandable Inline D-Pad with Top-Left (^C) and Top-Right (Backspace) corner slots
        if (showDpadTray && arrowControlStyle == ArrowControlStyle.DPAD) {
            DpadCornerTray(
                onSpecialKey = onSpecialKey,
                onInterrupt = { onSendSequence("\u0003") },
                onClose = { showDpadTray = false },
            )
            HorizontalDivider(color = palette.border)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Left customizable scrollable action strip
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val items = toolbarItems.ifEmpty { ToolbarActionIds.defaultToolbar }
                items.forEach { id ->
                    when (id) {
                        ToolbarActionIds.CTRL -> ToolbarPill(
                            label = if (ctrlState == StickyModifierState.LOCKED) "Ctrl●" else "Ctrl",
                            active = ctrlState == StickyModifierState.LOCKED,
                            highlight = ctrlState == StickyModifierState.ONE_SHOT,
                            onClick = onToggleCtrl,
                            onDoubleClick = onLockCtrl,
                            onLongClick = onOpenShortcuts,
                        )
                        ToolbarActionIds.ESC -> ToolbarPill(
                            label = "Esc",
                            onClick = { onSpecialKey(SpecialKey.ESCAPE) },
                        )
                        ToolbarActionIds.TAB -> ToolbarPill(
                            label = "Tab",
                            onClick = { onSpecialKey(SpecialKey.TAB) },
                            onLongClick = { onSpecialKey(SpecialKey.SHIFT_TAB) },
                        )
                        ToolbarActionIds.SHIFT_TAB -> ToolbarPill(
                            label = "⇧Tab",
                            highlight = true,
                            onClick = { onSpecialKey(SpecialKey.SHIFT_TAB) },
                        )
                        ToolbarActionIds.DPAD -> {
                            if (arrowControlStyle == ArrowControlStyle.JOYSTICK) {
                                InlineJoystickCap(onDirection = onSpecialKey)
                            } else {
                                ToolbarIconPill(
                                    icon = HcIcons.Dpad,
                                    contentDescription = "D-Pad",
                                    active = showDpadTray,
                                    onClick = { showDpadTray = !showDpadTray },
                                )
                            }
                        }
                        ToolbarActionIds.SIDEBAR -> ToolbarIconPill(
                            icon = HcIcons.Sidebar,
                            contentDescription = "Sidebar",
                            tint = palette.sidebarGreen,
                            onClick = onOpenSidebar,
                        )
                        ToolbarActionIds.PASTE -> ToolbarIconPill(
                            icon = HcIcons.Clipboard,
                            contentDescription = "Paste",
                            onClick = onPaste,
                            onLongClick = onUploadFile,
                        )
                        ToolbarActionIds.HISTORY -> ToolbarIconPill(
                            icon = HcIcons.History,
                            contentDescription = "History",
                            onClick = onOpenHistory,
                        )
                        ToolbarActionIds.SHORTCUTS -> ToolbarIconPill(
                            icon = HcIcons.Command,
                            contentDescription = "Shortcuts",
                            onClick = onOpenShortcuts,
                        )
                        ToolbarActionIds.MOUSE -> ToolbarIconPill(
                            icon = HcIcons.Mouse,
                            contentDescription = "Touch Mouse",
                            active = touchMouseEnabled,
                            onClick = onToggleTouchMouse,
                        )
                        ToolbarActionIds.RCLICK -> ToolbarPill(
                            label = "R-Clk",
                            active = rightClickArmed,
                            onClick = onArmRightClick,
                        )
                        ToolbarActionIds.ENTER -> ToolbarPill(
                            label = "↵",
                            onClick = { onSpecialKey(SpecialKey.ENTER) },
                        )
                        ToolbarActionIds.DRAW_RUNE -> ToolbarIconPill(
                            icon = HcIcons.Draw,
                            contentDescription = "Draw Rune",
                            onClick = onOpenDrawRune,
                        )
                        ToolbarActionIds.DIFF -> ToolbarIconPill(
                            icon = HcIcons.Diff,
                            contentDescription = "Diff",
                            tint = palette.diffOrange,
                            onClick = onOpenDiff,
                        )
                        ToolbarActionIds.PREVIEW -> ToolbarIconPill(
                            icon = HcIcons.Globe,
                            contentDescription = "Preview",
                            tint = palette.previewBlue,
                            onClick = onOpenPreview,
                        )
                        ToolbarActionIds.COPY -> ToolbarIconPill(
                            icon = HcIcons.Copy,
                            contentDescription = "Copy Screen",
                            onClick = onCopyScreen,
                        )
                        ToolbarActionIds.SHOT -> ToolbarIconPill(
                            icon = HcIcons.Camera,
                            contentDescription = "Screenshot",
                            onClick = onCaptureScreenshot,
                        )
                        ToolbarActionIds.ZEN -> ToolbarIconPill(
                            icon = HcIcons.Eye,
                            contentDescription = "Zen Mode",
                            active = zenMode,
                            onClick = onToggleZen,
                        )
                        ToolbarActionIds.CLOSE -> ToolbarIconPill(
                            icon = HcIcons.Minimize,
                            contentDescription = "Minimize",
                            tint = palette.minimizeYellow,
                            onClick = onMinimize,
                        )
                    }
                }
            }

            // Hairline vertical divider separating scrollable strip from pinned right cluster
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(palette.border)
            )

            // Right always-pinned capsule: Dictation Composer, Chat View, Keyboard Toggle
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = palette.appBg.copy(alpha = 0.85f),
                border = BorderStroke(0.8.dp, palette.border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PinnedCapsuleButton(
                        icon = HcIcons.ChatBubble,
                        contentDescription = "Voice & Dictation Composer",
                        tint = palette.accent,
                        active = false,
                        onClick = onOpenDictation,
                        onLongClick = onOpenDictation,
                    )
                    PinnedCapsuleButton(
                        icon = HcIcons.Sparkles,
                        contentDescription = "Toggle Chat View",
                        tint = palette.accent,
                        active = isChatMode,
                        onClick = onToggleChatMode,
                    )
                    PinnedCapsuleButton(
                        icon = HcIcons.Keyboard,
                        contentDescription = "Toggle Keyboard",
                        tint = palette.fg,
                        active = false,
                        onClick = onToggleKeyboard,
                        onDoubleClick = { onSpecialKey(SpecialKey.ENTER) },
                        onLongClick = onOpenDictation,
                    )
                }
            }
        }
    }
}

@Composable
private fun DpadCornerTray(
    onSpecialKey: (SpecialKey) -> Unit,
    onInterrupt: () -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalHcPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.appBg.copy(alpha = 0.96f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Top-left configurable corner slot: Interrupt (^C)
        ToolbarPill(
            label = "^C",
            highlight = true,
            onClick = onInterrupt,
        )

        // Core D-Pad directional arrows
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolbarIconPill(HcIcons.ArrowLeft, "Left", onClick = { onSpecialKey(SpecialKey.LEFT) })
            ToolbarIconPill(HcIcons.ArrowDown, "Down", onClick = { onSpecialKey(SpecialKey.DOWN) })
            ToolbarIconPill(HcIcons.ArrowUp, "Up", onClick = { onSpecialKey(SpecialKey.UP) })
            ToolbarIconPill(HcIcons.ArrowRight, "Right", onClick = { onSpecialKey(SpecialKey.RIGHT) })
        }

        // Top-right configurable corner slot: Backspace + dismiss
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolbarPill(label = "⌫", onClick = { onSpecialKey(SpecialKey.BACKSPACE) })
            ToolbarIconPill(HcIcons.Close, "Hide D-Pad", onClick = onClose)
        }
    }
}

/**
 * Press-and-drag directional Joystick cap for emulating arrow keys directly on the toolbar.
 */
@Composable
private fun InlineJoystickCap(
    onDirection: (SpecialKey) -> Unit,
) {
    val palette = LocalHcPalette.current
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var lastEmitMs by remember { mutableLongStateOf(0L) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.appBg,
        border = BorderStroke(0.85.dp, palette.accent.copy(alpha = 0.45f)),
        modifier = Modifier
            .width(44.dp)
            .height(34.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { dx = 0f; dy = 0f },
                    onDragCancel = { dx = 0f; dy = 0f },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dx = (dx + dragAmount.x).coerceIn(-18f, 18f)
                        dy = (dy + dragAmount.y).coerceIn(-14f, 14f)
                        val now = System.currentTimeMillis()
                        if (hypot(dx, dy) > 8f && now - lastEmitMs > 110L) {
                            lastEmitMs = now
                            val key = if (abs(dx) >= abs(dy)) {
                                if (dx > 0) SpecialKey.RIGHT else SpecialKey.LEFT
                            } else {
                                if (dy > 0) SpecialKey.DOWN else SpecialKey.UP
                            }
                            onDirection(key)
                        }
                    },
                )
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .offset { IntOffset((dx * 0.45f).roundToInt(), (dy * 0.45f).roundToInt()) }
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.85f))
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolbarPill(
    label: String,
    active: Boolean = false,
    highlight: Boolean = false,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = LocalHcPalette.current
    val bg = when {
        active -> palette.accent
        highlight -> palette.accent.copy(alpha = 0.16f)
        else -> palette.appBg
    }
    val fg = when {
        active -> palette.onAccent
        highlight -> palette.accent
        else -> palette.fg
    }
    val border = if (active || highlight) {
        BorderStroke(0.9.dp, palette.accent.copy(alpha = 0.55f))
    } else {
        BorderStroke(0.8.dp, palette.border)
    }

    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onDoubleClick,
                onLongClick = onLongClick,
            ),
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = Color.Transparent,
            border = border,
            modifier = Modifier.height(34.dp),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 11.5.sp,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = if (active || highlight) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolbarIconPill(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    tint: Color? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = LocalHcPalette.current
    val effectiveTint = tint ?: palette.fg
    val bg = if (active) palette.accent else palette.appBg
    val iconColor = if (active) palette.onAccent else effectiveTint
    val border = if (active) palette.accent else palette.border

    Box(
        modifier = Modifier
            .size(width = 36.dp, height = 34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = Color.Transparent,
            border = BorderStroke(0.8.dp, border),
            modifier = Modifier.size(width = 36.dp, height = 34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription, tint = iconColor, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedCapsuleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    active: Boolean,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = LocalHcPalette.current
    val bg = if (active) tint else Color.Transparent
    val iconTint = if (active) palette.onAccent else tint

    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onDoubleClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = iconTint, modifier = Modifier.size(16.dp))
    }
}
