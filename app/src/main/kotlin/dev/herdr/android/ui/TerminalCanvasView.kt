package dev.herdr.android.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import dev.herdr.android.R
import dev.herdr.android.state.CursorStyle
import dev.herdr.core.terminal.KeyEncoder
import dev.herdr.core.terminal.MouseButton
import dev.herdr.core.terminal.SpecialKey
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.VtEmulator
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.floor

/**
 * Native Compose Canvas terminal renderer + Android IME / hardware keyboard InputConnection bridge.
 *
 * Supports box drawing, block elements, Kitty/Sixel inline images, OSC 8 links,
 * bundled JetBrains Mono Nerd Font + custom .ttf, pinch-to-zoom font HUD,
 * 1-finger tab swipe, 2-finger pane/space swipe, Touch Mouse & one-shot R-Click,
 * double-tap Zen Ring trigger, word selection, and smooth scrollback dragging.
 */
@Composable
fun TerminalCanvasView(
    emulator: VtEmulator,
    revision: Long,
    theme: TerminalTheme,
    fontSizeSp: Float,
    lineHeightScale: Float,
    enableLigatures: Boolean = true,
    customFontPath: String = "",
    cursorStyle: CursorStyle,
    ctrlArmed: Boolean,
    altArmed: Boolean,
    touchMouseEnabled: Boolean = false,
    rightClickArmed: Boolean,
    zenModeEnabled: Boolean = false,
    pinchZoomEnabled: Boolean,
    swipeTabEnabled: Boolean,
    keyboardToggleSignal: Int = 0,
    onConsumeModifiers: () -> Unit,
    onConsumeRightClick: () -> Unit,
    onSendBytes: (ByteArray) -> Unit,
    onGridResized: (cols: Int, rows: Int) -> Unit,
    onFontSizeChanged: (Float) -> Unit,
    onSwipeTab: (delta: Int) -> Unit,
    onSwipePane: (delta: Int) -> Unit = {},
    onSwipeSpace: (delta: Int) -> Unit = {},
    onOpenZenRing: () -> Unit = {},
    onWordSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val typeface = remember(context, customFontPath) {
        customFontPath.takeIf { it.isNotBlank() && File(it).exists() }?.let {
            runCatching { Typeface.createFromFile(it) }.getOrNull()
        } ?: ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular) ?: Typeface.MONOSPACE
    }
    val boldTypeface = remember(context, customFontPath, typeface) {
        if (customFontPath.isNotBlank() && File(customFontPath).exists()) {
            Typeface.create(typeface, Typeface.BOLD)
        } else {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono_bold) ?: Typeface.create(typeface, Typeface.BOLD)
        }
    }

    val textSizePx = with(density) { fontSizeSp.sp.toPx() }
    val paint = remember(textSizePx, typeface, enableLigatures) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = textSizePx
            isSubpixelText = true
            fontFeatureSettings = if (enableLigatures) "liga,calt" else "liga 0,calt 0"
        }
    }
    val cellWidth = remember(paint, textSizePx) {
        paint.measureText("M").coerceAtLeast(8f)
    }
    val fontMetrics = remember(paint, textSizePx) { paint.fontMetrics }
    val cellHeight = remember(fontMetrics, lineHeightScale) {
        ((fontMetrics.descent - fontMetrics.ascent) * lineHeightScale).coerceAtLeast(14f)
    }
    val baselineOffset = remember(fontMetrics, cellHeight) {
        val rawHeight = fontMetrics.descent - fontMetrics.ascent
        val extra = (cellHeight - rawHeight) / 2f
        -fontMetrics.ascent + extra
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scrollOffset by remember { mutableIntStateOf(0) }
    var scrollAccumPx by remember { mutableFloatStateOf(0f) }
    var inputViewRef by remember { mutableStateOf<TerminalImeHostView?>(null) }
    var showZoomHud by remember { mutableStateOf(false) }

    LaunchedEffect(keyboardToggleSignal) {
        if (keyboardToggleSignal > 0) {
            inputViewRef?.toggleSoftKeyboard()
        }
    }

    LaunchedEffect(showZoomHud, fontSizeSp) {
        if (showZoomHud) {
            delay(1100L)
            showZoomHud = false
        }
    }

    val snapshot = remember(emulator, revision, scrollOffset) {
        emulator.snapshot(scrollOffset)
    }

    LaunchedEffect(viewportSize, cellWidth, cellHeight) {
        if (viewportSize.width > 0 && viewportSize.height > 0) {
            val cols = floor(viewportSize.width / cellWidth).toInt().coerceIn(20, 240)
            val rows = floor(viewportSize.height / cellHeight).toInt().coerceIn(6, 120)
            if (cols != emulator.cols || rows != emulator.rows) {
                onGridResized(cols, rows)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(theme.background))
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .onSizeChanged { viewportSize = it }
    ) {
        AndroidView(
            factory = { ctx ->
                TerminalImeHostView(ctx).also { host ->
                    inputViewRef = host
                }
            },
            update = { host ->
                host.onTextCommitted = { text ->
                    val bytes = KeyEncoder.encodeText(text, ctrl = ctrlArmed, alt = altArmed)
                    onSendBytes(bytes)
                    if (ctrlArmed || altArmed) onConsumeModifiers()
                }
                host.onSpecialKey = { key, shift ->
                    val bytes = KeyEncoder.encodeSpecialKey(
                        key = key,
                        ctrl = ctrlArmed,
                        alt = altArmed,
                        shift = shift,
                        appCursor = snapshot.appCursorKeys,
                    )
                    onSendBytes(bytes)
                    if (ctrlArmed || altArmed) onConsumeModifiers()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cellWidth, cellHeight, rightClickArmed, touchMouseEnabled, zenModeEnabled, snapshot.mouseTracking, scrollOffset) {
                    detectTapGestures(
                        onTap = { pos ->
                            val col = (pos.x / cellWidth).toInt().coerceIn(0, snapshot.cols - 1)
                            val row = (pos.y / cellHeight).toInt().coerceIn(0, snapshot.rows - 1)
                            if (rightClickArmed) {
                                onSendBytes(KeyEncoder.encodeSgrMouse(MouseButton.RIGHT, col, row, true))
                                onSendBytes(KeyEncoder.encodeSgrMouse(MouseButton.RIGHT, col, row, false))
                                onConsumeRightClick()
                                return@detectTapGestures
                            }
                            val url = emulator.urlAt(col, row, scrollOffset)
                            if (url != null) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                return@detectTapGestures
                            }
                            if (snapshot.mouseTracking || touchMouseEnabled) {
                                onSendBytes(KeyEncoder.encodeSgrMouse(MouseButton.LEFT, col, row, true))
                                onSendBytes(KeyEncoder.encodeSgrMouse(MouseButton.LEFT, col, row, false))
                            }
                            inputViewRef?.requestFocusAndShowKeyboard()
                        },
                        onDoubleTap = {
                            if (zenModeEnabled) {
                                onOpenZenRing()
                            } else {
                                inputViewRef?.requestFocusAndShowKeyboard()
                            }
                        },
                        onLongPress = { pos ->
                            val col = (pos.x / cellWidth).toInt().coerceIn(0, snapshot.cols - 1)
                            val row = (pos.y / cellHeight).toInt().coerceIn(0, snapshot.rows - 1)
                            emulator.selectWordAt(col, row, scrollOffset)?.let { word ->
                                onWordSelected(word)
                            }
                        },
                    )
                }
                .pointerInput(pinchZoomEnabled, swipeTabEnabled, fontSizeSp) {
                    var panAccumX = 0f
                    var panAccumY = 0f
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pinchZoomEnabled && abs(zoom - 1f) > 0.04f) {
                            showZoomHud = true
                            onFontSizeChanged((fontSizeSp * zoom).coerceIn(8f, 24f))
                            panAccumX = 0f
                            panAccumY = 0f
                        } else if (swipeTabEnabled) {
                            panAccumX += pan.x
                            panAccumY += pan.y
                            if (abs(panAccumX) > 130f && abs(panAccumX) > abs(panAccumY) * 1.6f) {
                                onSwipePane(if (panAccumX > 0) -1 else 1)
                                panAccumX = 0f
                                panAccumY = 0f
                            } else if (abs(panAccumY) > 130f && abs(panAccumY) > abs(panAccumX) * 1.6f) {
                                onSwipeSpace(if (panAccumY > 0) -1 else 1)
                                panAccumX = 0f
                                panAccumY = 0f
                            }
                        }
                    }
                }
                .pointerInput(cellHeight, swipeTabEnabled, touchMouseEnabled, snapshot.mouseTracking, snapshot.scrollbackCount) {
                    var totalDx = 0f
                    var totalDy = 0f
                    detectDragGestures(
                        onDragStart = { totalDx = 0f; totalDy = 0f; scrollAccumPx = 0f },
                        onDragEnd = {
                            if (swipeTabEnabled && abs(totalDx) > 120f && abs(totalDx) > abs(totalDy) * 1.8f) {
                                onSwipeTab(if (totalDx > 0) -1 else 1)
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDx += dragAmount.x
                            totalDy += dragAmount.y
                            if (abs(dragAmount.y) >= abs(dragAmount.x)) {
                                scrollAccumPx += dragAmount.y
                                val lines = (scrollAccumPx / cellHeight).toInt()
                                if (lines != 0) {
                                    scrollAccumPx -= lines * cellHeight
                                    if ((snapshot.mouseTracking || touchMouseEnabled) && snapshot.isAltScreen) {
                                        val btn = if (lines > 0) MouseButton.WHEEL_UP else MouseButton.WHEEL_DOWN
                                        repeat(abs(lines).coerceAtMost(5)) {
                                            onSendBytes(KeyEncoder.encodeSgrMouse(btn, snapshot.cols / 2, snapshot.rows / 2, true))
                                        }
                                    } else {
                                        scrollOffset = (scrollOffset + lines).coerceIn(0, snapshot.scrollbackCount)
                                    }
                                }
                            }
                        },
                    )
                }
        ) {
            drawTerminalGrid(
                snapshot = snapshot,
                theme = theme,
                paint = paint,
                regularTypeface = typeface,
                boldTypeface = boldTypeface,
                cellWidth = cellWidth,
                cellHeight = cellHeight,
                baselineOffset = baselineOffset,
                cursorStyle = cursorStyle,
            )
        }

        if (scrollOffset > 0) {
            Surface(
                onClick = { scrollOffset = 0 },
                shape = RoundedCornerShape(10.dp),
                color = Color(theme.surface).copy(alpha = 0.94f),
                border = BorderStroke(0.8.dp, Color(theme.accent).copy(alpha = 0.45f)),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            ) {
                Text(
                    text = "↑ $scrollOffset · Live",
                    color = Color(theme.accent),
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        if (showZoomHud) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(theme.surface).copy(alpha = 0.95f),
                border = BorderStroke(0.8.dp, Color(theme.accent).copy(alpha = 0.5f)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Text(
                    text = "${String.format("%.1f", fontSizeSp)} sp",
                    color = Color(theme.accent),
                    fontSize = 14.sp,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }

        if (rightClickArmed) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(theme.accent),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                Text(
                    text = "Right-click armed · Tap terminal",
                    color = Color(theme.background),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        } else if (touchMouseEnabled) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(theme.surface).copy(alpha = 0.9f),
                border = BorderStroke(0.8.dp, Color(theme.accent).copy(alpha = 0.45f)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                Text(
                    text = "Touch Mouse Active",
                    color = Color(theme.accent),
                    fontSize = 10.5.sp,
                    fontFamily = JetBrainsMonoFamily,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private fun DrawScope.drawTerminalGrid(
    snapshot: VtEmulator.ScreenSnapshot,
    theme: TerminalTheme,
    paint: Paint,
    regularTypeface: Typeface,
    boldTypeface: Typeface,
    cellWidth: Float,
    cellHeight: Float,
    baselineOffset: Float,
    cursorStyle: CursorStyle,
) {
    val defaultBg = theme.background
    val canvas = drawContext.canvas.nativeCanvas

    for (r in snapshot.visibleRows.indices) {
        val row = snapshot.visibleRows[r]
        val yTop = r * cellHeight
        val yBase = yTop + baselineOffset

        for (c in row.cells.indices) {
            val cell = row.cells[c]
            if ((cell.style and VtEmulator.STYLE_WIDE_TAIL) != 0) continue

            val span = if ((cell.style and VtEmulator.STYLE_WIDE_LEAD) != 0) 2 else 1
            val x = c * cellWidth
            val inverse = (cell.style and VtEmulator.STYLE_INVERSE) != 0

            var fgArgb = theme.resolveColor(cell.fg, isForeground = true)
            var bgArgb = theme.resolveColor(cell.bg, isForeground = false)
            if (inverse) {
                val tmp = fgArgb
                fgArgb = bgArgb
                bgArgb = tmp
            }

            if (bgArgb != defaultBg) {
                drawRect(
                    color = Color(bgArgb),
                    topLeft = Offset(x, yTop),
                    size = Size(cellWidth * span + 0.5f, cellHeight + 0.5f),
                )
            }

            val cp = cell.codePoint
            if (cp != ' '.code && cp != 0 && (cell.style and VtEmulator.STYLE_HIDDEN) == 0) {
                val alpha = if ((cell.style and VtEmulator.STYLE_DIM) != 0) 0.55f else 1f
                val fgColor = Color(fgArgb).copy(alpha = alpha)

                if (cp in 0x2580..0x259F && drawBlockGlyph(cp, x, yTop, cellWidth, cellHeight, fgColor)) {
                    continue
                }

                paint.color = fgColor.toArgb()
                paint.typeface = if ((cell.style and VtEmulator.STYLE_BOLD) != 0) boldTypeface else regularTypeface
                paint.isUnderlineText = (cell.style and VtEmulator.STYLE_UNDERLINE) != 0 || cell.hyperlink != null
                paint.isStrikeThruText = (cell.style and VtEmulator.STYLE_STRIKE) != 0

                val glyph = String(Character.toChars(cp))
                canvas.drawText(glyph, x, yBase, paint)
            }
        }
    }

    if (snapshot.images.isNotEmpty()) {
        for (img in snapshot.images) {
            val bmp: Bitmap? = when {
                img.pngBytes != null -> runCatching {
                    BitmapFactory.decodeByteArray(img.pngBytes, 0, img.pngBytes!!.size)
                }.getOrNull()
                img.rgbaPixels != null && img.pixelWidth > 0 && img.pixelHeight > 0 -> runCatching {
                    Bitmap.createBitmap(img.rgbaPixels!!, img.pixelWidth, img.pixelHeight, Bitmap.Config.ARGB_8888)
                }.getOrNull()
                else -> null
            }
            if (bmp != null) {
                val left = img.col * cellWidth
                val top = img.row * cellHeight
                val right = left + img.colsSpan * cellWidth
                val bottom = top + img.rowsSpan * cellHeight
                canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), RectF(left, top, right, bottom), null)
                bmp.recycle()
            }
        }
    }

    if (snapshot.cursorVisible && snapshot.cursorRow in 0 until snapshot.rows && snapshot.cursorCol in 0 until snapshot.cols) {
        val cx = snapshot.cursorCol * cellWidth
        val cy = snapshot.cursorRow * cellHeight
        val cursorColor = Color(theme.cursor)
        when (cursorStyle) {
            CursorStyle.BLOCK -> drawRect(cursorColor.copy(alpha = 0.45f), Offset(cx, cy), Size(cellWidth, cellHeight))
            CursorStyle.BAR -> drawRect(cursorColor, Offset(cx, cy), Size(2.5f.dp.toPx(), cellHeight))
            CursorStyle.UNDERLINE -> drawRect(cursorColor, Offset(cx, cy + cellHeight - 2.5f.dp.toPx()), Size(cellWidth, 2.5f.dp.toPx()))
        }
    }
}

private fun DrawScope.drawBlockGlyph(
    cp: Int,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    color: Color,
): Boolean {
    return when (cp) {
        0x2588 -> { drawRect(color, Offset(x, y), Size(w, h)); true }
        0x2584 -> { drawRect(color, Offset(x, y + h / 2f), Size(w, h / 2f)); true }
        0x2580 -> { drawRect(color, Offset(x, y), Size(w, h / 2f)); true }
        0x258C -> { drawRect(color, Offset(x, y), Size(w / 2f, h)); true }
        0x2590 -> { drawRect(color, Offset(x + w / 2f, y), Size(w / 2f, h)); true }
        0x2591 -> { drawRect(color.copy(alpha = color.alpha * 0.25f), Offset(x, y), Size(w, h)); true }
        0x2592 -> { drawRect(color.copy(alpha = color.alpha * 0.50f), Offset(x, y), Size(w, h)); true }
        0x2593 -> { drawRect(color.copy(alpha = color.alpha * 0.75f), Offset(x, y), Size(w, h)); true }
        else -> false
    }
}

class TerminalImeHostView(context: Context) : View(context) {
    var onTextCommitted: ((String) -> Unit)? = null
    var onSpecialKey: ((SpecialKey, Boolean) -> Unit)? = null
    private var imeVisible = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun requestFocusAndShowKeyboard() {
        requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        imeVisible = true
    }

    fun toggleSoftKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        if (imeVisible) {
            imm.hideSoftInputFromWindow(windowToken, 0)
            imeVisible = false
        } else {
            requestFocusAndShowKeyboard()
        }
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) onTextCommitted?.invoke(text.toString())
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength.coerceAtLeast(1)) {
                    onSpecialKey?.invoke(SpecialKey.BACKSPACE, false)
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) return handleKeyDown(event)
                return super.sendKeyEvent(event)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return if (handleKeyDown(event)) true else super.onKeyDown(keyCode, event)
    }

    private fun handleKeyDown(event: KeyEvent): Boolean {
        val shift = event.isShiftPressed
        val mapped = when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> SpecialKey.ENTER
            KeyEvent.KEYCODE_DEL -> SpecialKey.BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> SpecialKey.DELETE
            KeyEvent.KEYCODE_TAB -> if (shift) SpecialKey.SHIFT_TAB else SpecialKey.TAB
            KeyEvent.KEYCODE_ESCAPE -> SpecialKey.ESCAPE
            KeyEvent.KEYCODE_DPAD_UP -> SpecialKey.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> SpecialKey.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> SpecialKey.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> SpecialKey.RIGHT
            KeyEvent.KEYCODE_MOVE_HOME -> SpecialKey.HOME
            KeyEvent.KEYCODE_MOVE_END -> SpecialKey.END
            KeyEvent.KEYCODE_PAGE_UP -> SpecialKey.PAGE_UP
            KeyEvent.KEYCODE_PAGE_DOWN -> SpecialKey.PAGE_DOWN
            else -> null
        }
        if (mapped != null) {
            onSpecialKey?.invoke(mapped, shift)
            return true
        }
        val unicode = event.unicodeChar
        if (unicode != 0) {
            onTextCommitted?.invoke(String(Character.toChars(unicode)))
            return true
        }
        return false
    }
}
