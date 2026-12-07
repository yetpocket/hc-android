package dev.herdr.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.herdr.android.state.ToolbarActionIds
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class ZenRingAction(
    val id: String,
    val label: String,
    val icon: ImageVector?,
    val textGlyph: String? = null,
    val tint: Color,
)

/**
 * Radial Zen Ring Overlay for full-screen Zen Mode:
 * Invoked via double-tap-and-hold or the top Zen handle; displays a ring of quick
 * terminal, sidebar, diff, preview, dictation, chat, keyboard, and minimize actions.
 */
@Composable
fun ZenRingOverlay(
    actionIds: List<String>,
    onAction: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHcPalette.current
    val ringItems = remember(actionIds, palette) {
        val base = (actionIds + listOf("dictation", "chat", "keyboard")).distinct().take(10)
        base.map { id ->
            when (id) {
                ToolbarActionIds.CTRL -> ZenRingAction(id, "Ctrl", null, "Ctrl", palette.accent)
                ToolbarActionIds.ESC -> ZenRingAction(id, "Esc", null, "Esc", palette.fg)
                ToolbarActionIds.TAB -> ZenRingAction(id, "Tab", null, "Tab", palette.fg)
                ToolbarActionIds.DPAD -> ZenRingAction(id, "D-Pad", HcIcons.Dpad, null, palette.fg)
                ToolbarActionIds.SIDEBAR -> ZenRingAction(id, "Sidebar", HcIcons.Sidebar, null, palette.sidebarGreen)
                ToolbarActionIds.HISTORY -> ZenRingAction(id, "History", HcIcons.History, null, palette.fg)
                ToolbarActionIds.DIFF -> ZenRingAction(id, "Diff", HcIcons.Diff, null, palette.diffOrange)
                ToolbarActionIds.PREVIEW -> ZenRingAction(id, "Preview", HcIcons.Globe, null, palette.previewBlue)
                ToolbarActionIds.CLOSE -> ZenRingAction(id, "Minimize", HcIcons.Minimize, null, palette.minimizeYellow)
                "dictation" -> ZenRingAction(id, "Dictate", HcIcons.Mic, null, palette.accent)
                "chat" -> ZenRingAction(id, "Chat View", HcIcons.Sparkles, null, palette.accent)
                "keyboard" -> ZenRingAction(id, "Keyboard", HcIcons.Keyboard, null, palette.fg)
                else -> ZenRingAction(id, id.replaceFirstChar(Char::uppercase), HcIcons.Command, null, palette.fg)
            }
        }
    }

    var hoveredIndex by remember { mutableIntStateOf(-1) }
    val ringRadiusDp = 118.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .pointerInput(ringItems) {
                detectTapGestures(onTap = { onDismiss() })
            }
            .pointerInput(ringItems) {
                detectDragGestures(
                    onDrag = { change, _ ->
                        change.consume()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        val dist = hypot(dx, dy)
                        if (dist > 45f && dist < 440f && ringItems.isNotEmpty()) {
                            var angle = atan2(dy, dx) + (PI / 2.0)
                            if (angle < 0) angle += 2.0 * PI
                            val sector = (2.0 * PI) / ringItems.size
                            hoveredIndex = (((angle + sector / 2.0) / sector).toInt()) % ringItems.size
                        } else {
                            hoveredIndex = -1
                        }
                    },
                    onDragEnd = {
                        if (hoveredIndex in ringItems.indices) {
                            onAction(ringItems[hoveredIndex].id)
                        }
                        onDismiss()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // Outer subtle ring track
        Surface(
            shape = CircleShape,
            color = palette.surface.copy(alpha = 0.25f),
            border = BorderStroke(1.dp, palette.fg.copy(alpha = 0.14f)),
            modifier = Modifier.size(ringRadiusDp * 2 + 56.dp),
        ) {}

        // Center Hub Indicator
        Surface(
            onClick = onDismiss,
            shape = CircleShape,
            color = palette.surface.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
            modifier = Modifier.size(86.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(8.dp),
            ) {
                Text(
                    text = ringItems.getOrNull(hoveredIndex)?.label ?: "Zen Ring",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hoveredIndex >= 0) palette.accent else palette.fg,
                )
                Text(
                    text = if (hoveredIndex >= 0) "Release" else "Tap / Drag",
                    fontSize = 9.5.sp,
                    color = palette.mutedFg,
                )
            }
        }

        // Radial Action Medallions
        ringItems.forEachIndexed { idx, item ->
            val angleRad = (2.0 * PI * idx / ringItems.size) - (PI / 2.0)
            val isHovered = idx == hoveredIndex
            val btnSize = if (isHovered) 54.dp else 46.dp
            Surface(
                onClick = { onAction(item.id); onDismiss() },
                shape = CircleShape,
                color = if (isHovered) item.tint else palette.surface.copy(alpha = 0.96f),
                border = BorderStroke(
                    width = if (isHovered) 2.dp else 1.dp,
                    color = if (isHovered) item.tint else item.tint.copy(alpha = 0.5f),
                ),
                modifier = Modifier
                    .offset {
                        val rPx = ringRadiusDp.toPx()
                        IntOffset((cos(angleRad) * rPx).roundToInt(), (sin(angleRad) * rPx).roundToInt())
                    }
                    .size(btnSize),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val contentTint = if (isHovered) Color(0xFF0E1015) else item.tint
                    if (item.icon != null) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = contentTint,
                            modifier = Modifier.size(19.dp),
                        )
                    } else {
                        Text(
                            text = item.textGlyph ?: item.label,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = contentTint,
                        )
                    }
                }
            }
        }

        // Bottom hint pill
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surface.copy(alpha = 0.92f),
            border = BorderStroke(0.85.dp, palette.border),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(HcIcons.Eye, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                Text(
                    text = "Tap any medallion or drag & release · Tap outside to dismiss",
                    fontSize = 11.sp,
                    color = palette.mutedFg,
                )
            }
        }
    }
}
