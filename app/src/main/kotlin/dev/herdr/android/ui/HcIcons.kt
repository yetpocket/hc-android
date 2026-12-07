package dev.herdr.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Crisp, uniform 24dp minimalist vector icon library (1.8dp rounded strokes)
 * designed for Herdr Android's terminal, chat, inbox, diff, and settings chrome.
 */
object HcIcons {

    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.85f,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        )
    }.build()

    val Minimize: ImageVector by lazy {
        strokeIcon("Minimize") {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val Sidebar: ImageVector by lazy {
        strokeIcon("Sidebar") {
            moveTo(4.5f, 5f)
            horizontalLineTo(19.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 21f, 6.5f)
            verticalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19.5f, 19f)
            horizontalLineTo(4.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3f, 17.5f)
            verticalLineTo(6.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4.5f, 5f)
            close()
            moveTo(9.2f, 5f)
            verticalLineTo(19f)
        }
    }

    val Diff: ImageVector by lazy {
        strokeIcon("Diff") {
            moveTo(12f, 4.5f)
            verticalLineTo(11.5f)
            moveTo(8.5f, 8f)
            horizontalLineTo(15.5f)
            moveTo(8.5f, 16.5f)
            horizontalLineTo(15.5f)
        }
    }

    val Globe: ImageVector by lazy {
        strokeIcon("Globe") {
            moveTo(12f, 3f)
            arcTo(9f, 9f, 0f, true, false, 12f, 21f)
            arcTo(9f, 9f, 0f, true, false, 12f, 3f)
            moveTo(3.5f, 12f)
            horizontalLineTo(20.5f)
            moveTo(12f, 3f)
            curveTo(14.6f, 5.7f, 16f, 8.8f, 16f, 12f)
            curveTo(16f, 15.2f, 14.6f, 18.3f, 12f, 21f)
            curveTo(9.4f, 18.3f, 8f, 15.2f, 8f, 12f)
            curveTo(8f, 8.8f, 9.4f, 5.7f, 12f, 3f)
        }
    }

    val Terminal: ImageVector by lazy {
        strokeIcon("Terminal") {
            moveTo(4.5f, 7f)
            lineTo(9.5f, 12f)
            lineTo(4.5f, 17f)
            moveTo(11.5f, 17f)
            horizontalLineTo(19.5f)
        }
    }

    val Sparkles: ImageVector by lazy {
        strokeIcon("Sparkles") {
            moveTo(12f, 3f)
            lineTo(14.1f, 9.3f)
            lineTo(20.5f, 11.4f)
            lineTo(14.1f, 13.5f)
            lineTo(12f, 19.8f)
            lineTo(9.9f, 13.5f)
            lineTo(3.5f, 11.4f)
            lineTo(9.9f, 9.3f)
            close()
        }
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            moveTo(3.5f, 11f)
            lineTo(12f, 4f)
            lineTo(20.5f, 11f)
            moveTo(5.5f, 9.8f)
            verticalLineTo(19f)
            arcTo(1f, 1f, 0f, false, false, 6.5f, 20f)
            horizontalLineTo(17.5f)
            arcTo(1f, 1f, 0f, false, false, 18.5f, 19f)
            verticalLineTo(9.8f)
        }
    }

    val Inbox: ImageVector by lazy {
        strokeIcon("Inbox") {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            lineTo(21f, 14f)
            verticalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19.5f, 19.5f)
            horizontalLineTo(4.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3f, 18f)
            verticalLineTo(14f)
            close()
            moveTo(3.2f, 14f)
            horizontalLineTo(8.5f)
            lineTo(10f, 16.5f)
            horizontalLineTo(14f)
            lineTo(15.5f, 14f)
            horizontalLineTo(20.8f)
        }
    }

    val Chart: ImageVector by lazy {
        strokeIcon("Chart") {
            moveTo(5f, 19f)
            verticalLineTo(12f)
            moveTo(10f, 19f)
            verticalLineTo(7f)
            moveTo(15f, 19f)
            verticalLineTo(10f)
            moveTo(20f, 19f)
            verticalLineTo(5f)
        }
    }

    val Server: ImageVector by lazy {
        strokeIcon("Server") {
            moveTo(4.5f, 4.5f)
            horizontalLineTo(19.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 21f, 6f)
            verticalLineTo(9.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19.5f, 11f)
            horizontalLineTo(4.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3f, 9.5f)
            verticalLineTo(6f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4.5f, 4.5f)
            close()
            moveTo(4.5f, 13.5f)
            horizontalLineTo(19.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 21f, 15f)
            verticalLineTo(18.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19.5f, 20f)
            horizontalLineTo(4.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3f, 18.5f)
            verticalLineTo(15f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4.5f, 13.5f)
            close()
            moveTo(7f, 7.75f)
            horizontalLineTo(7.1f)
            moveTo(7f, 16.75f)
            horizontalLineTo(7.1f)
        }
    }

    val Key: ImageVector by lazy {
        strokeIcon("Key") {
            moveTo(8.5f, 15.5f)
            arcTo(4.5f, 4.5f, 0f, true, false, 8.5f, 6.5f)
            arcTo(4.5f, 4.5f, 0f, true, false, 8.5f, 15.5f)
            moveTo(12.2f, 11f)
            horizontalLineTo(21f)
            moveTo(18f, 11f)
            verticalLineTo(14.2f)
            moveTo(20.5f, 11f)
            verticalLineTo(13.5f)
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            // Crisp hexagonal nut + center ring (distinct from Sun)
            moveTo(12f, 3.2f)
            lineTo(19.6f, 7.6f)
            verticalLineTo(16.4f)
            lineTo(12f, 20.8f)
            lineTo(4.4f, 16.4f)
            verticalLineTo(7.6f)
            close()
            moveTo(12f, 8.8f)
            arcTo(3.2f, 3.2f, 0f, true, false, 12f, 15.2f)
            arcTo(3.2f, 3.2f, 0f, true, false, 12f, 8.8f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(5f, 12.5f)
            lineTo(9.8f, 17.2f)
            lineTo(19f, 7.5f)
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            moveTo(10.5f, 4f)
            arcTo(6.5f, 6.5f, 0f, true, false, 10.5f, 17f)
            arcTo(6.5f, 6.5f, 0f, true, false, 10.5f, 4f)
            moveTo(15.5f, 15.5f)
            lineTo(20f, 20f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            moveTo(9f, 6f)
            lineTo(15f, 12f)
            lineTo(9f, 18f)
        }
    }

    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft") {
            moveTo(15f, 6f)
            lineTo(9f, 12f)
            lineTo(15f, 18f)
        }
    }

    val ArrowUp: ImageVector by lazy {
        strokeIcon("ArrowUp") {
            moveTo(12f, 19f)
            verticalLineTo(5f)
            moveTo(6.5f, 10.5f)
            lineTo(12f, 5f)
            lineTo(17.5f, 10.5f)
        }
    }

    val ArrowDown: ImageVector by lazy {
        strokeIcon("ArrowDown") {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(6.5f, 13.5f)
            lineTo(12f, 19f)
            lineTo(17.5f, 13.5f)
        }
    }

    val ArrowLeft: ImageVector by lazy {
        strokeIcon("ArrowLeft") {
            moveTo(19f, 12f)
            horizontalLineTo(5f)
            moveTo(10.5f, 6.5f)
            lineTo(5f, 12f)
            lineTo(10.5f, 17.5f)
        }
    }

    val ArrowRight: ImageVector by lazy {
        strokeIcon("ArrowRight") {
            moveTo(5f, 12f)
            horizontalLineTo(19f)
            moveTo(13.5f, 6.5f)
            lineTo(19f, 12f)
            lineTo(13.5f, 17.5f)
        }
    }

    val Keyboard: ImageVector by lazy {
        strokeIcon("Keyboard") {
            moveTo(3.5f, 6.5f)
            horizontalLineTo(20.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 22f, 8f)
            verticalLineTo(16f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20.5f, 17.5f)
            horizontalLineTo(3.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 2f, 16f)
            verticalLineTo(8f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3.5f, 6.5f)
            close()
            moveTo(6f, 10.5f)
            horizontalLineTo(7f)
            moveTo(10f, 10.5f)
            horizontalLineTo(11f)
            moveTo(14f, 10.5f)
            horizontalLineTo(15f)
            moveTo(18f, 10.5f)
            horizontalLineTo(18.5f)
            moveTo(7.5f, 14.2f)
            horizontalLineTo(16.5f)
        }
    }

    val Mic: ImageVector by lazy {
        strokeIcon("Mic") {
            moveTo(12f, 3.5f)
            arcTo(3f, 3f, 0f, false, true, 15f, 6.5f)
            verticalLineTo(11.5f)
            arcTo(3f, 3f, 0f, false, true, 9f, 11.5f)
            verticalLineTo(6.5f)
            arcTo(3f, 3f, 0f, false, true, 12f, 3.5f)
            close()
            moveTo(6.5f, 11.5f)
            arcTo(5.5f, 5.5f, 0f, false, false, 17.5f, 11.5f)
            moveTo(12f, 17f)
            verticalLineTo(20.5f)
            moveTo(9f, 20.5f)
            horizontalLineTo(15f)
        }
    }

    val ChatBubble: ImageVector by lazy {
        strokeIcon("ChatBubble") {
            moveTo(5.5f, 4.5f)
            horizontalLineTo(18.5f)
            arcTo(2f, 2f, 0f, false, true, 20.5f, 6.5f)
            verticalLineTo(14.5f)
            arcTo(2f, 2f, 0f, false, true, 18.5f, 16.5f)
            horizontalLineTo(9.5f)
            lineTo(5f, 20f)
            verticalLineTo(16.5f)
            horizontalLineTo(5.5f)
            arcTo(2f, 2f, 0f, false, true, 3.5f, 14.5f)
            verticalLineTo(6.5f)
            arcTo(2f, 2f, 0f, false, true, 5.5f, 4.5f)
            close()
        }
    }

    val Clipboard: ImageVector by lazy {
        strokeIcon("Clipboard") {
            moveTo(9f, 4.5f)
            horizontalLineTo(15f)
            verticalLineTo(7f)
            horizontalLineTo(9f)
            close()
            moveTo(9f, 5.5f)
            horizontalLineTo(6.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 5f, 7f)
            verticalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6.5f, 20.5f)
            horizontalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19f, 19f)
            verticalLineTo(7f)
            arcTo(1.5f, 1.5f, 0f, false, false, 17.5f, 5.5f)
            horizontalLineTo(15f)
        }
    }

    val History: ImageVector by lazy {
        strokeIcon("History") {
            moveTo(4.2f, 9f)
            arcTo(8.3f, 8.3f, 0f, true, true, 4.5f, 15.5f)
            moveTo(4f, 4.8f)
            verticalLineTo(9.2f)
            horizontalLineTo(8.4f)
            moveTo(12f, 8f)
            verticalLineTo(12.2f)
            lineTo(15f, 14f)
        }
    }

    val Command: ImageVector by lazy {
        strokeIcon("Command") {
            moveTo(9f, 9f)
            horizontalLineTo(15f)
            verticalLineTo(15f)
            horizontalLineTo(9f)
            close()
            moveTo(9f, 9f)
            verticalLineTo(6.5f)
            arcTo(2.2f, 2.2f, 0f, true, false, 6.8f, 9f)
            close()
            moveTo(15f, 9f)
            verticalLineTo(6.5f)
            arcTo(2.2f, 2.2f, 0f, true, true, 17.2f, 9f)
            close()
            moveTo(9f, 15f)
            verticalLineTo(17.5f)
            arcTo(2.2f, 2.2f, 0f, true, true, 6.8f, 15f)
            close()
            moveTo(15f, 15f)
            verticalLineTo(17.5f)
            arcTo(2.2f, 2.2f, 0f, true, false, 17.2f, 15f)
            close()
        }
    }

    val Mouse: ImageVector by lazy {
        strokeIcon("Mouse") {
            moveTo(7f, 9f)
            arcTo(5f, 5f, 0f, false, true, 17f, 9f)
            verticalLineTo(15f)
            arcTo(5f, 5f, 0f, false, true, 7f, 15f)
            close()
            moveTo(12f, 7.2f)
            verticalLineTo(10.5f)
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            moveTo(3.5f, 7f)
            arcTo(1.5f, 1.5f, 0f, false, true, 5f, 5.5f)
            horizontalLineTo(9.5f)
            lineTo(11.3f, 7.5f)
            horizontalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20.5f, 9f)
            verticalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19f, 19f)
            horizontalLineTo(5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 3.5f, 17.5f)
            close()
        }
    }

    val FileCode: ImageVector by lazy {
        strokeIcon("FileCode") {
            moveTo(6f, 3.5f)
            horizontalLineTo(14f)
            lineTo(18.5f, 8f)
            verticalLineTo(19.5f)
            arcTo(1f, 1f, 0f, false, true, 17.5f, 20.5f)
            horizontalLineTo(6.5f)
            arcTo(1f, 1f, 0f, false, true, 5.5f, 19.5f)
            verticalLineTo(4.5f)
            arcTo(1f, 1f, 0f, false, true, 6.5f, 3.5f)
            close()
            moveTo(14f, 3.5f)
            verticalLineTo(8f)
            horizontalLineTo(18.5f)
        }
    }

    val Upload: ImageVector by lazy {
        strokeIcon("Upload") {
            moveTo(12f, 15f)
            verticalLineTo(5f)
            moveTo(7.5f, 9.5f)
            lineTo(12f, 5f)
            lineTo(16.5f, 9.5f)
            moveTo(4.5f, 16.5f)
            verticalLineTo(18.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6f, 20f)
            horizontalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19.5f, 18.5f)
            verticalLineTo(16.5f)
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            moveTo(9f, 9f)
            horizontalLineTo(19f)
            verticalLineTo(19f)
            horizontalLineTo(9f)
            close()
            moveTo(15f, 9f)
            verticalLineTo(5.5f)
            horizontalLineTo(5.5f)
            verticalLineTo(15f)
            horizontalLineTo(9f)
        }
    }

    val Camera: ImageVector by lazy {
        strokeIcon("Camera") {
            moveTo(4f, 8f)
            horizontalLineTo(7.5f)
            lineTo(9f, 5.5f)
            horizontalLineTo(15f)
            lineTo(16.5f, 8f)
            horizontalLineTo(20f)
            arcTo(1.5f, 1.5f, 0f, false, true, 21.5f, 9.5f)
            verticalLineTo(18f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 19.5f)
            horizontalLineTo(4f)
            arcTo(1.5f, 1.5f, 0f, false, true, 2.5f, 18f)
            verticalLineTo(9.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4f, 8f)
            close()
            moveTo(12f, 10.5f)
            arcTo(3f, 3f, 0f, true, false, 12f, 16.5f)
            arcTo(3f, 3f, 0f, true, false, 12f, 10.5f)
        }
    }

    val Eye: ImageVector by lazy {
        strokeIcon("Eye") {
            moveTo(2.5f, 12f)
            curveTo(5f, 7.5f, 8.4f, 6f, 12f, 6f)
            curveTo(15.6f, 6f, 19f, 7.5f, 21.5f, 12f)
            curveTo(19f, 16.5f, 15.6f, 18f, 12f, 18f)
            curveTo(8.4f, 18f, 5f, 16.5f, 2.5f, 12f)
            close()
            moveTo(12f, 9.5f)
            arcTo(2.5f, 2.5f, 0f, true, false, 12f, 14.5f)
            arcTo(2.5f, 2.5f, 0f, true, false, 12f, 9.5f)
        }
    }

    val SplitH: ImageVector by lazy {
        strokeIcon("SplitH") {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            verticalLineTo(19f)
            horizontalLineTo(4f)
            close()
            moveTo(12f, 5f)
            verticalLineTo(19f)
        }
    }

    val SplitV: ImageVector by lazy {
        strokeIcon("SplitV") {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            verticalLineTo(19f)
            horizontalLineTo(4f)
            close()
            moveTo(4f, 12f)
            horizontalLineTo(20f)
        }
    }

    val Zoom: ImageVector by lazy {
        strokeIcon("Zoom") {
            moveTo(4.5f, 9f)
            verticalLineTo(4.5f)
            horizontalLineTo(9f)
            moveTo(15f, 4.5f)
            horizontalLineTo(19.5f)
            verticalLineTo(9f)
            moveTo(19.5f, 15f)
            verticalLineTo(19.5f)
            horizontalLineTo(15f)
            moveTo(9f, 19.5f)
            horizontalLineTo(4.5f)
            verticalLineTo(15f)
        }
    }

    val QrCode: ImageVector by lazy {
        strokeIcon("QrCode") {
            moveTo(4f, 4f)
            horizontalLineTo(10f)
            verticalLineTo(10f)
            horizontalLineTo(4f)
            close()
            moveTo(14f, 4f)
            horizontalLineTo(20f)
            verticalLineTo(10f)
            horizontalLineTo(14f)
            close()
            moveTo(4f, 14f)
            horizontalLineTo(10f)
            verticalLineTo(20f)
            horizontalLineTo(4f)
            close()
            moveTo(14f, 14f)
            horizontalLineTo(16.5f)
            moveTo(19.5f, 14f)
            verticalLineTo(19.5f)
            horizontalLineTo(14.5f)
        }
    }

    val Wifi: ImageVector by lazy {
        strokeIcon("Wifi") {
            moveTo(3.5f, 9.5f)
            arcTo(12.5f, 12.5f, 0f, false, true, 20.5f, 9.5f)
            moveTo(6.8f, 13f)
            arcTo(7.8f, 7.8f, 0f, false, true, 17.2f, 13f)
            moveTo(10f, 16.3f)
            arcTo(3.2f, 3.2f, 0f, false, true, 14f, 16.3f)
            moveTo(12f, 19.3f)
            horizontalLineTo(12.1f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            moveTo(5.5f, 11f)
            horizontalLineTo(18.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 12.5f)
            verticalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 20.5f)
            horizontalLineTo(5.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4f, 19f)
            verticalLineTo(12.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 5.5f, 11f)
            close()
            moveTo(8f, 11f)
            verticalLineTo(7.8f)
            arcTo(4f, 4f, 0f, false, true, 16f, 7.8f)
            verticalLineTo(11f)
        }
    }

    val Archive: ImageVector by lazy {
        strokeIcon("Archive") {
            moveTo(3.5f, 5f)
            horizontalLineTo(20.5f)
            verticalLineTo(9f)
            horizontalLineTo(3.5f)
            close()
            moveTo(5f, 9f)
            verticalLineTo(18.5f)
            arcTo(1f, 1f, 0f, false, false, 6f, 19.5f)
            horizontalLineTo(18f)
            arcTo(1f, 1f, 0f, false, false, 19f, 18.5f)
            verticalLineTo(9f)
            moveTo(9.5f, 13.5f)
            horizontalLineTo(14.5f)
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            moveTo(19.5f, 12f)
            arcTo(7.5f, 7.5f, 0f, true, true, 17.3f, 6.7f)
            moveTo(19.5f, 4.5f)
            verticalLineTo(8.5f)
            horizontalLineTo(15.5f)
        }
    }

    val Undo: ImageVector by lazy {
        strokeIcon("Undo") {
            moveTo(8f, 7f)
            lineTo(4f, 11f)
            lineTo(8f, 15f)
            moveTo(4.5f, 11f)
            horizontalLineTo(14.5f)
            arcTo(4.5f, 4.5f, 0f, false, true, 14.5f, 20f)
            horizontalLineTo(12f)
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            moveTo(12f, 8f)
            arcTo(4f, 4f, 0f, true, false, 12f, 16f)
            arcTo(4f, 4f, 0f, true, false, 12f, 8f)
            moveTo(12f, 3f)
            verticalLineTo(5f)
            moveTo(12f, 19f)
            verticalLineTo(21f)
            moveTo(3f, 12f)
            horizontalLineTo(5f)
            moveTo(19f, 12f)
            horizontalLineTo(21f)
            moveTo(5.6f, 5.6f)
            lineTo(7f, 7f)
            moveTo(17f, 17f)
            lineTo(18.4f, 18.4f)
            moveTo(18.4f, 5.6f)
            lineTo(17f, 7f)
            moveTo(7f, 17f)
            lineTo(5.6f, 18.4f)
        }
    }

    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            moveTo(4f, 7f)
            horizontalLineTo(20f)
            moveTo(4f, 12f)
            horizontalLineTo(20f)
            moveTo(4f, 17f)
            horizontalLineTo(20f)
            moveTo(9f, 5f)
            verticalLineTo(9f)
            moveTo(15f, 10f)
            verticalLineTo(14f)
            moveTo(10f, 15f)
            verticalLineTo(19f)
        }
    }

    val GridCards: ImageVector by lazy {
        strokeIcon("GridCards") {
            moveTo(4f, 4.5f)
            horizontalLineTo(10.5f)
            verticalLineTo(10.5f)
            horizontalLineTo(4f)
            close()
            moveTo(13.5f, 4.5f)
            horizontalLineTo(20f)
            verticalLineTo(10.5f)
            horizontalLineTo(13.5f)
            close()
            moveTo(4f, 13.5f)
            horizontalLineTo(10.5f)
            verticalLineTo(19.5f)
            horizontalLineTo(4f)
            close()
            moveTo(13.5f, 13.5f)
            horizontalLineTo(20f)
            verticalLineTo(19.5f)
            horizontalLineTo(13.5f)
            close()
        }
    }

    val ListView: ImageVector by lazy {
        strokeIcon("ListView") {
            moveTo(4f, 6.5f)
            horizontalLineTo(20f)
            moveTo(4f, 12f)
            horizontalLineTo(20f)
            moveTo(4f, 17.5f)
            horizontalLineTo(20f)
        }
    }

    val Attach: ImageVector by lazy {
        strokeIcon("Attach") {
            moveTo(18f, 11.2f)
            lineTo(10.6f, 18.6f)
            arcTo(4.2f, 4.2f, 0f, false, true, 4.7f, 12.7f)
            lineTo(13.4f, 4f)
            arcTo(2.8f, 2.8f, 0f, false, true, 17.4f, 8f)
            lineTo(9.1f, 16.3f)
            arcTo(1.4f, 1.4f, 0f, false, true, 7.1f, 14.3f)
            lineTo(14.3f, 7.1f)
        }
    }

    val Cpu: ImageVector by lazy {
        strokeIcon("Cpu") {
            moveTo(7f, 7f)
            horizontalLineTo(17f)
            verticalLineTo(17f)
            horizontalLineTo(7f)
            close()
            moveTo(10f, 3.5f)
            verticalLineTo(7f)
            moveTo(14f, 3.5f)
            verticalLineTo(7f)
            moveTo(10f, 17f)
            verticalLineTo(20.5f)
            moveTo(14f, 17f)
            verticalLineTo(20.5f)
            moveTo(3.5f, 10f)
            horizontalLineTo(7f)
            moveTo(3.5f, 14f)
            horizontalLineTo(7f)
            moveTo(17f, 10f)
            horizontalLineTo(20.5f)
            moveTo(17f, 14f)
            horizontalLineTo(20.5f)
        }
    }

    val Draw: ImageVector by lazy {
        strokeIcon("Draw") {
            moveTo(4f, 20f)
            lineTo(8.5f, 18.8f)
            lineTo(19f, 8.3f)
            lineTo(15.7f, 5f)
            lineTo(5.2f, 15.5f)
            close()
        }
    }

    val Layers: ImageVector by lazy {
        strokeIcon("Layers") {
            moveTo(12f, 4f)
            lineTo(20.5f, 8.5f)
            lineTo(12f, 13f)
            lineTo(3.5f, 8.5f)
            close()
            moveTo(3.5f, 12.5f)
            lineTo(12f, 17f)
            lineTo(20.5f, 12.5f)
            moveTo(3.5f, 16.2f)
            lineTo(12f, 20.5f)
            lineTo(20.5f, 16.2f)
        }
    }

    val Dpad: ImageVector by lazy {
        strokeIcon("Dpad") {
            moveTo(12f, 4.5f)
            verticalLineTo(19.5f)
            moveTo(4.5f, 12f)
            horizontalLineTo(19.5f)
            moveTo(9.5f, 7f)
            lineTo(12f, 4.5f)
            lineTo(14.5f, 7f)
            moveTo(9.5f, 17f)
            lineTo(12f, 19.5f)
            lineTo(14.5f, 17f)
            moveTo(7f, 9.5f)
            lineTo(4.5f, 12f)
            lineTo(7f, 14.5f)
            moveTo(17f, 9.5f)
            lineTo(19.5f, 12f)
            lineTo(17f, 14.5f)
        }
    }

    val Joystick: ImageVector by lazy {
        strokeIcon("Joystick") {
            moveTo(12f, 5f)
            arcTo(7f, 7f, 0f, true, false, 12f, 19f)
            arcTo(7f, 7f, 0f, true, false, 12f, 5f)
            moveTo(12f, 9.2f)
            arcTo(2.8f, 2.8f, 0f, true, false, 12f, 14.8f)
            arcTo(2.8f, 2.8f, 0f, true, false, 12f, 9.2f)
        }
    }

    val GitBranch: ImageVector by lazy {
        strokeIcon("GitBranch") {
            moveTo(7f, 5f)
            arcTo(2f, 2f, 0f, true, false, 7f, 9f)
            arcTo(2f, 2f, 0f, true, false, 7f, 5f)
            moveTo(17f, 6f)
            arcTo(2f, 2f, 0f, true, false, 17f, 10f)
            arcTo(2f, 2f, 0f, true, false, 17f, 6f)
            moveTo(7f, 15f)
            arcTo(2f, 2f, 0f, true, false, 7f, 19f)
            arcTo(2f, 2f, 0f, true, false, 7f, 15f)
            moveTo(7f, 9f)
            verticalLineTo(15f)
            moveTo(17f, 10f)
            curveTo(17f, 13.5f, 13f, 14f, 7f, 15f)
        }
    }

    val Laptop: ImageVector by lazy {
        strokeIcon("Laptop") {
            moveTo(5f, 6f)
            horizontalLineTo(19f)
            verticalLineTo(16f)
            horizontalLineTo(5f)
            close()
            moveTo(2.5f, 18.5f)
            horizontalLineTo(21.5f)
        }
    }

    val Cloud: ImageVector by lazy {
        strokeIcon("Cloud") {
            moveTo(7f, 18f)
            horizontalLineTo(17.5f)
            curveTo(19.7f, 18f, 21f, 16.5f, 21f, 14.6f)
            curveTo(21f, 12.8f, 19.6f, 11.4f, 17.8f, 11.2f)
            curveTo(17.4f, 8.2f, 14.9f, 6f, 12f, 6f)
            curveTo(9.3f, 6f, 7.1f, 7.9f, 6.5f, 10.5f)
            curveTo(4.5f, 10.9f, 3f, 12.6f, 3f, 14.5f)
            curveTo(3f, 16.5f, 4.7f, 18f, 7f, 18f)
        }
    }

    val Database: ImageVector by lazy {
        strokeIcon("Database") {
            moveTo(5f, 7f)
            curveTo(5f, 5.3f, 8.1f, 4f, 12f, 4f)
            curveTo(15.9f, 4f, 19f, 5.3f, 19f, 7f)
            curveTo(19f, 8.7f, 15.9f, 10f, 12f, 10f)
            curveTo(8.1f, 10f, 5f, 8.7f, 5f, 7f)
            moveTo(5f, 7f)
            verticalLineTo(17f)
            curveTo(5f, 18.7f, 8.1f, 20f, 12f, 20f)
            curveTo(15.9f, 20f, 19f, 18.7f, 19f, 17f)
            verticalLineTo(7f)
            moveTo(5f, 12f)
            curveTo(5f, 13.7f, 8.1f, 15f, 12f, 15f)
            curveTo(15.9f, 15f, 19f, 13.7f, 19f, 12f)
        }
    }

    val Bell: ImageVector by lazy {
        strokeIcon("Bell") {
            moveTo(6f, 16f)
            horizontalLineTo(18f)
            lineTo(16.8f, 13.8f)
            verticalLineTo(10f)
            curveTo(16.8f, 7.2f, 14.7f, 5f, 12f, 5f)
            curveTo(9.3f, 5f, 7.2f, 7.2f, 7.2f, 10f)
            verticalLineTo(13.8f)
            close()
            moveTo(10f, 18.5f)
            curveTo(10.5f, 19.6f, 13.5f, 19.6f, 14f, 18.5f)
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            moveTo(12f, 3.5f)
            lineTo(19f, 6.5f)
            verticalLineTo(12f)
            curveTo(19f, 16.2f, 16f, 19.2f, 12f, 20.8f)
            curveTo(8f, 19.2f, 5f, 16.2f, 5f, 12f)
            verticalLineTo(6.5f)
            close()
        }
    }

    val Activity: ImageVector by lazy {
        strokeIcon("Activity") {
            moveTo(3f, 12f)
            horizontalLineTo(7f)
            lineTo(9.5f, 6f)
            lineTo(14.5f, 18f)
            lineTo(17f, 12f)
            horizontalLineTo(21f)
        }
    }

    val MoreVert: ImageVector by lazy {
        strokeIcon("MoreVert") {
            moveTo(12f, 5.5f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 7.1f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 5.5f)
            moveTo(12f, 11.2f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 12.8f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 11.2f)
            moveTo(12f, 16.9f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 18.5f); arcTo(0.8f, 0.8f, 0f, true, false, 12f, 16.9f)
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            moveTo(4f, 20f)
            horizontalLineTo(8f)
            lineTo(18.5f, 9.5f)
            lineTo(14.5f, 5.5f)
            lineTo(4f, 16f)
            close()
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            moveTo(5f, 7f)
            horizontalLineTo(19f)
            moveTo(9f, 7f)
            verticalLineTo(5f)
            horizontalLineTo(15f)
            verticalLineTo(7f)
            moveTo(7f, 7f)
            lineTo(8f, 19f)
            horizontalLineTo(16f)
            lineTo(17f, 7f)
        }
    }

    fun forHostIcon(iconId: String): ImageVector = when (iconId.lowercase()) {
        "terminal" -> Terminal
        "laptop" -> Laptop
        "cloud" -> Cloud
        "cpu" -> Cpu
        "database" -> Database
        "globe" -> Globe
        else -> Server
    }

    val hostIconOptions: List<Pair<String, String>> = listOf(
        "server" to "Server",
        "terminal" to "Terminal",
        "laptop" to "Laptop",
        "cloud" to "Cloud",
        "cpu" to "GPU / Node",
        "database" to "Database",
        "globe" to "Web Host",
    )
}
