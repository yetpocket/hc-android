package dev.herdr.core.terminal

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.Base64
import kotlin.math.max
import kotlin.math.min

/**
 * Full-featured terminal emulator backed by native `libghostty.so` (Ghostty VT C API) on Android
 * with an automatic pure-Kotlin VT100/VT220/xterm-256/TrueColor fallback on JVM hosts.
 *
 * Supports:
 * - Native `libghostty.so` VT state machine, reflow on resize, scrollback, TrueColor, graphemes
 * - Kitty Graphics Protocol (`APC G...`) & Sixel (`DCS ... q`) inline image decoding & placement
 * - OSC 0/1/2 (title), OSC 7 (cwd), OSC 8 (hyperlinks), OSC 52 (clipboard), OSC 7501 (Herdr status)
 * - Scrollback, CJK/Emoji double-width chars, word selection, URL probing
 */
class VtEmulator(
    cols: Int = 80,
    rows: Int = 24,
    private val maxScrollback: Int = 4000,
) : Closeable {

    companion object {
        const val STYLE_BOLD: Int = 1 shl 0
        const val STYLE_DIM: Int = 1 shl 1
        const val STYLE_ITALIC: Int = 1 shl 2
        const val STYLE_UNDERLINE: Int = 1 shl 3
        const val STYLE_BLINK: Int = 1 shl 4
        const val STYLE_INVERSE: Int = 1 shl 5
        const val STYLE_HIDDEN: Int = 1 shl 6
        const val STYLE_STRIKE: Int = 1 shl 7
        const val STYLE_WIDE_LEAD: Int = 1 shl 8
        const val STYLE_WIDE_TAIL: Int = 1 shl 9

        private val urlRegex = Regex("""https?://[^\s<>()\[\]"'`]+""")
    }

    data class Cell(
        val codePoint: Int = ' '.code,
        val fg: Int = TerminalTheme.COLOR_DEFAULT,
        val bg: Int = TerminalTheme.COLOR_DEFAULT,
        val style: Int = 0,
        val hyperlink: String? = null,
    )

    data class InlineImage(
        val id: String,
        val col: Int,
        val row: Int,
        val colsSpan: Int,
        val rowsSpan: Int,
        val pngBytes: ByteArray? = null,
        val rgbaPixels: IntArray? = null,
        val pixelWidth: Int = 0,
        val pixelHeight: Int = 0,
    )

    data class RowSnapshot(
        val cells: Array<Cell>,
        val wrapped: Boolean = false,
    ) {
        fun asText(): String = buildString(cells.size) {
            for (c in cells) {
                if ((c.style and STYLE_WIDE_TAIL) != 0) continue
                appendCodePoint(if (c.codePoint == 0) ' '.code else c.codePoint)
            }
        }.trimEnd()
    }

    data class ScreenSnapshot(
        val cols: Int,
        val rows: Int,
        val cursorCol: Int,
        val cursorRow: Int,
        val cursorVisible: Boolean,
        val title: String,
        val cwd: String,
        val isAltScreen: Boolean,
        val mouseTracking: Boolean,
        val bracketedPaste: Boolean,
        val appCursorKeys: Boolean,
        val scrollbackCount: Int,
        val visibleRows: List<RowSnapshot>,
        val images: List<InlineImage> = emptyList(),
        val usingNativeGhostty: Boolean = false,
        val generation: Long,
    )

    data class Callbacks(
        val onTitleChanged: ((String) -> Unit)? = null,
        val onCwdChanged: ((String) -> Unit)? = null,
        val onHerdrStatus: ((state: String, app: String?) -> Unit)? = null,
        val onClipboardCopy: ((String) -> Unit)? = null,
        val onBell: (() -> Unit)? = null,
        val onReply: ((ByteArray) -> Unit)? = null,
    )

    var callbacks: Callbacks = Callbacks()

    private class MutableRow(size: Int) {
        var cells: Array<Cell> = Array(size) { Cell() }
        var wrapped: Boolean = false

        fun clear(bg: Int = TerminalTheme.COLOR_DEFAULT) {
            cells.fill(Cell(bg = bg))
            wrapped = false
        }

        fun resize(newCols: Int) {
            if (cells.size == newCols) return
            cells = Array(newCols) { idx -> if (idx < cells.size) cells[idx] else Cell() }
        }

        fun toSnapshot(): RowSnapshot = RowSnapshot(cells.copyOf(), wrapped)
    }

    private enum class ParseState { GROUND, ESC, CSI, OSC, OSC_ESC, ESC_INTERMEDIATE, DCS, DCS_ESC, APC, APC_ESC }

    private val lock = Any()

    var cols: Int = cols.coerceAtLeast(10)
        private set
    var rows: Int = rows.coerceAtLeast(4)
        private set

    // Native libghostty.so handle (non-zero on Android ARM64 when libghostty.so is loaded)
    private var nativeHandle: Long = if (GhosttyNativeBridge.isAvailable) {
        runCatching { GhosttyNativeBridge.nativeCreate(this.cols, this.rows) }.getOrDefault(0L)
    } else 0L

    val isUsingNativeGhostty: Boolean get() = nativeHandle != 0L

    // Reusable JNI snapshot buffers
    private var jniCodepoints = IntArray(this.cols * this.rows)
    private var jniFg = IntArray(this.cols * this.rows)
    private var jniBg = IntArray(this.cols * this.rows)
    private var jniStyle = IntArray(this.cols * this.rows)
    private val jniMeta = IntArray(8)

    // Pure Kotlin fallback / side-channel state (also decodes Kitty & Sixel inline images + OSC 8 hyperlinks)
    private var primaryGrid: Array<MutableRow> = Array(this.rows) { MutableRow(this.cols) }
    private var altGrid: Array<MutableRow> = Array(this.rows) { MutableRow(this.cols) }
    private var isAltScreen: Boolean = false
    private val scrollback = ArrayDeque<RowSnapshot>()
    private val inlineImages = ArrayDeque<InlineImage>()

    private var cursorCol: Int = 0
    private var cursorRow: Int = 0
    private var wrapPending: Boolean = false
    private var savedCol: Int = 0
    private var savedRow: Int = 0
    private var savedAltCol: Int = 0
    private var savedAltRow: Int = 0

    private var scrollTop: Int = 0
    private var scrollBottom: Int = this.rows - 1

    private var curFg: Int = TerminalTheme.COLOR_DEFAULT
    private var curBg: Int = TerminalTheme.COLOR_DEFAULT
    private var curStyle: Int = 0
    private var curHyperlink: String? = null

    private var cursorVisible: Boolean = true
    private var autoWrap: Boolean = true
    private var originMode: Boolean = false
    private var appCursorKeys: Boolean = false
    private var bracketedPaste: Boolean = false
    private var mouseTracking: Boolean = false
    private var focusReporting: Boolean = false

    private var title: String = ""
    private var cwd: String = ""
    private var generation: Long = 0L

    private var parseState: ParseState = ParseState.GROUND
    private val csiBuf = StringBuilder(32)
    private val oscBuf = StringBuilder(128)
    private val dcsBuf = StringBuilder(256)
    private val apcBuf = StringBuilder(256)
    private val kittyChunkAccumulator = HashMap<String, ByteArrayOutputStream>()
    private var utf8Needed: Int = 0
    private var utf8CodePoint: Int = 0

    private val grid: Array<MutableRow> get() = if (isAltScreen) altGrid else primaryGrid

    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        synchronized(lock) {
            if (nativeHandle != 0L && length > 0) {
                GhosttyNativeBridge.nativeWrite(nativeHandle, bytes, offset, length)
                GhosttyNativeBridge.nativePollProgramStatus(nativeHandle)?.let { payload ->
                    dispatchHerdrStatusPayload(payload)
                }
            }
            for (i in offset until (offset + length)) {
                processByte(bytes[i].toInt() and 0xFF)
            }
            generation++
        }
    }

    fun feedText(text: String) {
        feed(text.toByteArray(Charsets.UTF_8))
    }

    fun resize(newCols: Int, newRows: Int, cellWidthPx: Int = 16, cellHeightPx: Int = 32) {
        synchronized(lock) {
            val c = newCols.coerceAtLeast(10)
            val r = newRows.coerceAtLeast(4)
            if (c == cols && r == rows) return
            if (nativeHandle != 0L) {
                GhosttyNativeBridge.nativeResize(nativeHandle, c, r, cellWidthPx, cellHeightPx)
            }
            primaryGrid = resizeGrid(primaryGrid, c, r)
            altGrid = resizeGrid(altGrid, c, r)
            cols = c
            rows = r
            scrollTop = 0
            scrollBottom = rows - 1
            cursorCol = cursorCol.coerceIn(0, cols - 1)
            cursorRow = cursorRow.coerceIn(0, rows - 1)
            wrapPending = false
            generation++
        }
    }

    fun scrollNativeViewport(deltaRows: Int) {
        synchronized(lock) {
            if (nativeHandle != 0L) {
                GhosttyNativeBridge.nativeScrollDelta(nativeHandle, deltaRows)
                generation++
            }
        }
    }

    fun scrollNativeBottom() {
        synchronized(lock) {
            if (nativeHandle != 0L) {
                GhosttyNativeBridge.nativeScrollBottom(nativeHandle)
                generation++
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            if (nativeHandle != 0L) {
                GhosttyNativeBridge.nativeReset(nativeHandle)
            }
            primaryGrid = Array(rows) { MutableRow(cols) }
            altGrid = Array(rows) { MutableRow(cols) }
            scrollback.clear()
            inlineImages.clear()
            kittyChunkAccumulator.clear()
            isAltScreen = false
            cursorCol = 0
            cursorRow = 0
            wrapPending = false
            scrollTop = 0
            scrollBottom = rows - 1
            curFg = TerminalTheme.COLOR_DEFAULT
            curBg = TerminalTheme.COLOR_DEFAULT
            curStyle = 0
            curHyperlink = null
            cursorVisible = true
            autoWrap = true
            appCursorKeys = false
            bracketedPaste = false
            mouseTracking = false
            parseState = ParseState.GROUND
            generation++
        }
    }

    fun snapshot(scrollOffsetLines: Int = 0): ScreenSnapshot = synchronized(lock) {
        if (nativeHandle != 0L && scrollOffsetLines == 0) {
            val needed = cols * rows
            if (jniCodepoints.size < needed) {
                jniCodepoints = IntArray(needed)
                jniFg = IntArray(needed)
                jniBg = IntArray(needed)
                jniStyle = IntArray(needed)
            }
            val ok = GhosttyNativeBridge.nativeSnapshot(
                nativeHandle,
                jniCodepoints,
                jniFg,
                jniBg,
                jniStyle,
                jniMeta,
            )
            if (ok) {
                val nCols = jniMeta[0].coerceAtLeast(1)
                val nRows = jniMeta[1].coerceAtLeast(1)
                val outRows = ArrayList<RowSnapshot>(nRows)
                for (r in 0 until nRows) {
                    val fallbackRow = if (r < grid.size) grid[r] else null
                    val cells = Array(nCols) { c ->
                        val idx = r * nCols + c
                        val link = if (fallbackRow != null && c < fallbackRow.cells.size) fallbackRow.cells[c].hyperlink else null
                        Cell(
                            codePoint = jniCodepoints[idx],
                            fg = jniFg[idx],
                            bg = jniBg[idx],
                            style = jniStyle[idx],
                            hyperlink = link,
                        )
                    }
                    outRows += RowSnapshot(cells)
                }
                val nativeTitle = GhosttyNativeBridge.nativeGetTitle(nativeHandle).ifEmpty { title }
                val nativePwd = GhosttyNativeBridge.nativeGetPwd(nativeHandle).ifEmpty { cwd }
                return ScreenSnapshot(
                    cols = nCols,
                    rows = nRows,
                    cursorCol = jniMeta[2],
                    cursorRow = jniMeta[3],
                    cursorVisible = jniMeta[4] != 0,
                    title = nativeTitle,
                    cwd = nativePwd,
                    isAltScreen = jniMeta[5] != 0,
                    mouseTracking = jniMeta[6] != 0,
                    bracketedPaste = bracketedPaste,
                    appCursorKeys = appCursorKeys,
                    scrollbackCount = max(jniMeta[7], scrollback.size),
                    visibleRows = outRows,
                    images = inlineImages.toList(),
                    usingNativeGhostty = true,
                    generation = generation,
                )
            }
        }

        val maxOffset = if (isAltScreen) 0 else scrollback.size
        val offset = scrollOffsetLines.coerceIn(0, maxOffset)
        val outRows = ArrayList<RowSnapshot>(rows)
        if (offset == 0 || isAltScreen) {
            for (r in 0 until rows) outRows += grid[r].toSnapshot()
        } else {
            val totalScrollback = scrollback.size
            val startIndex = totalScrollback - offset
            for (i in 0 until rows) {
                val idx = startIndex + i
                if (idx < totalScrollback) {
                    outRows += scrollback[idx]
                } else {
                    val gridRow = idx - totalScrollback
                    if (gridRow in 0 until rows) outRows += primaryGrid[gridRow].toSnapshot()
                }
            }
        }
        ScreenSnapshot(
            cols = cols,
            rows = rows,
            cursorCol = cursorCol,
            cursorRow = if (offset == 0) cursorRow else -1,
            cursorVisible = cursorVisible && offset == 0,
            title = title,
            cwd = cwd,
            isAltScreen = isAltScreen,
            mouseTracking = mouseTracking,
            bracketedPaste = bracketedPaste,
            appCursorKeys = appCursorKeys,
            scrollbackCount = if (isAltScreen) 0 else scrollback.size,
            visibleRows = outRows,
            images = inlineImages.toList(),
            usingNativeGhostty = nativeHandle != 0L,
            generation = generation,
        )
    }

    fun extractAllText(includeScrollback: Boolean = true): String = synchronized(lock) {
        val sb = StringBuilder()
        if (includeScrollback && !isAltScreen) {
            for (row in scrollback) sb.appendLine(row.asText())
        }
        for (r in 0 until rows) sb.appendLine(grid[r].toSnapshot().asText())
        sb.toString().trimEnd()
    }

    fun screenLines(): List<String> = synchronized(lock) {
        (0 until rows).map { grid[it].toSnapshot().asText() }
    }

    fun urlAt(col: Int, row: Int, scrollOffsetLines: Int = 0): String? = synchronized(lock) {
        val snap = snapshot(scrollOffsetLines)
        if (row !in snap.visibleRows.indices) return null
        val rowSnap = snap.visibleRows[row]
        if (col in rowSnap.cells.indices) {
            rowSnap.cells[col].hyperlink?.let { return it }
        }
        val text = rowSnap.asText()
        for (match in urlRegex.findAll(text)) {
            if (col in match.range) return match.value
        }
        null
    }

    fun selectWordAt(col: Int, row: Int, scrollOffsetLines: Int = 0): String? = synchronized(lock) {
        val snap = snapshot(scrollOffsetLines)
        if (row !in snap.visibleRows.indices) return null
        val text = snap.visibleRows[row].asText()
        if (col !in text.indices || text[col].isWhitespace()) return null
        var start = col
        var end = col
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        while (end + 1 < text.length && !text[end + 1].isWhitespace()) end++
        text.substring(start, end + 1)
    }

    override fun close() {
        synchronized(lock) {
            if (nativeHandle != 0L) {
                GhosttyNativeBridge.nativeDestroy(nativeHandle)
                nativeHandle = 0L
            }
        }
    }

    // ---- VT Parser (fallback + Kitty Graphics / Sixel / OSC side-channel) --

    private fun processByte(b: Int) {
        if (utf8Needed > 0) {
            if ((b and 0xC0) == 0x80) {
                utf8CodePoint = (utf8CodePoint shl 6) or (b and 0x3F)
                utf8Needed--
                if (utf8Needed == 0) processCodePoint(utf8CodePoint)
                return
            } else {
                utf8Needed = 0
                processCodePoint(0xFFFD)
            }
        }
        when {
            b < 0x80 -> processCodePoint(b)
            (b and 0xE0) == 0xC0 -> { utf8CodePoint = b and 0x1F; utf8Needed = 1 }
            (b and 0xF0) == 0xE0 -> { utf8CodePoint = b and 0x0F; utf8Needed = 2 }
            (b and 0xF8) == 0xF0 -> { utf8CodePoint = b and 0x07; utf8Needed = 3 }
            else -> processCodePoint(0xFFFD)
        }
    }

    private fun processCodePoint(cp: Int) {
        when (parseState) {
            ParseState.GROUND -> handleGround(cp)
            ParseState.ESC -> handleEsc(cp)
            ParseState.ESC_INTERMEDIATE -> if (cp in 0x30..0x7E) parseState = ParseState.GROUND
            ParseState.CSI -> handleCsi(cp)
            ParseState.OSC -> handleOsc(cp)
            ParseState.OSC_ESC -> {
                if (cp == '\\'.code) {
                    dispatchOsc(oscBuf.toString())
                    oscBuf.clear()
                    parseState = ParseState.GROUND
                } else {
                    oscBuf.append('\u001B').appendCodePoint(cp)
                    parseState = ParseState.OSC
                }
            }
            ParseState.DCS -> {
                if (cp == 0x1B) parseState = ParseState.DCS_ESC
                else if (cp == 0x07) {
                    dispatchDcs(dcsBuf.toString())
                    dcsBuf.clear()
                    parseState = ParseState.GROUND
                } else if (dcsBuf.length < 512_000) {
                    dcsBuf.appendCodePoint(cp)
                }
            }
            ParseState.DCS_ESC -> {
                if (cp == '\\'.code) {
                    dispatchDcs(dcsBuf.toString())
                    dcsBuf.clear()
                    parseState = ParseState.GROUND
                } else {
                    dcsBuf.clear()
                    parseState = ParseState.GROUND
                }
            }
            ParseState.APC -> {
                if (cp == 0x1B) parseState = ParseState.APC_ESC
                else if (cp == 0x07) {
                    dispatchApc(apcBuf.toString())
                    apcBuf.clear()
                    parseState = ParseState.GROUND
                } else if (apcBuf.length < 1_048_576) {
                    apcBuf.appendCodePoint(cp)
                }
            }
            ParseState.APC_ESC -> {
                if (cp == '\\'.code) {
                    dispatchApc(apcBuf.toString())
                    apcBuf.clear()
                    parseState = ParseState.GROUND
                } else {
                    apcBuf.clear()
                    parseState = ParseState.GROUND
                }
            }
        }
    }

    private fun handleGround(cp: Int) {
        when (cp) {
            0x00 -> return
            0x07 -> callbacks.onBell?.invoke()
            0x08 -> { wrapPending = false; if (cursorCol > 0) cursorCol-- }
            0x09 -> { wrapPending = false; cursorCol = min(cols - 1, ((cursorCol / 8) + 1) * 8) }
            0x0A, 0x0B, 0x0C -> lineFeed()
            0x0D -> { wrapPending = false; cursorCol = 0 }
            0x0E, 0x0F -> return
            0x18, 0x1A -> parseState = ParseState.GROUND
            0x1B -> parseState = ParseState.ESC
            0x7F -> return
            else -> if (cp >= 0x20) putPrintable(cp)
        }
    }

    private fun handleEsc(cp: Int) {
        when (cp) {
            '['.code -> { csiBuf.clear(); parseState = ParseState.CSI }
            ']'.code -> { oscBuf.clear(); parseState = ParseState.OSC }
            'P'.code -> { dcsBuf.clear(); parseState = ParseState.DCS }
            '_'.code -> { apcBuf.clear(); parseState = ParseState.APC }
            '7'.code -> { savedCol = cursorCol; savedRow = cursorRow; parseState = ParseState.GROUND }
            '8'.code -> {
                cursorCol = savedCol.coerceIn(0, cols - 1)
                cursorRow = savedRow.coerceIn(0, rows - 1)
                wrapPending = false
                parseState = ParseState.GROUND
            }
            'D'.code -> { lineFeed(); parseState = ParseState.GROUND }
            'E'.code -> { cursorCol = 0; lineFeed(); parseState = ParseState.GROUND }
            'M'.code -> { reverseIndex(); parseState = ParseState.GROUND }
            'c'.code -> { reset(); parseState = ParseState.GROUND }
            '('.code, ')'.code, '*'.code, '+'.code, '#'.code -> parseState = ParseState.ESC_INTERMEDIATE
            else -> parseState = ParseState.GROUND
        }
    }

    private fun handleCsi(cp: Int) {
        if (cp in 0x40..0x7E) {
            dispatchCsi(csiBuf.toString(), cp.toChar())
            csiBuf.clear()
            parseState = ParseState.GROUND
        } else if (cp == 0x1B) {
            csiBuf.clear()
            parseState = ParseState.ESC
        } else if (cp in 0x20..0x3F) {
            if (csiBuf.length < 128) csiBuf.append(cp.toChar())
        }
    }

    private fun handleOsc(cp: Int) {
        when (cp) {
            0x07 -> {
                dispatchOsc(oscBuf.toString())
                oscBuf.clear()
                parseState = ParseState.GROUND
            }
            0x1B -> parseState = ParseState.OSC_ESC
            else -> if (oscBuf.length < 4096) oscBuf.appendCodePoint(cp)
        }
    }

    /**
     * Decodes Kitty Graphics Protocol (`ESC _ G <k=v,...>;<base64> ESC \`) PNG/RGBA image placements.
     */
    private fun dispatchApc(raw: String) {
        if (!raw.startsWith("G")) return
        val body = raw.drop(1)
        val semi = body.indexOf(';')
        val header = if (semi >= 0) body.substring(0, semi) else body
        val b64 = if (semi >= 0) body.substring(semi + 1) else ""
        val kv = header.split(',').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0) part.substring(0, eq) to part.substring(eq + 1) else null
        }.toMap()

        val action = kv["a"] ?: "t"
        if (action == "d") {
            inlineImages.clear()
            return
        }
        val id = kv["i"] ?: "kitty-${inlineImages.size + 1}"
        val more = kv["m"] == "1"
        val format = kv["f"]?.toIntOrNull() ?: 32 // 100=PNG, 32=RGBA, 24=RGB
        val decodedChunk = if (b64.isNotEmpty()) runCatching { Base64.getDecoder().decode(b64) }.getOrNull() else null

        val acc = kittyChunkAccumulator.getOrPut(id) { ByteArrayOutputStream() }
        if (decodedChunk != null) acc.write(decodedChunk)
        if (more) return

        val payload = kittyChunkAccumulator.remove(id)?.toByteArray() ?: return
        if (payload.isEmpty()) return

        val spanCols = kv["c"]?.toIntOrNull()?.coerceIn(1, cols) ?: min(24, cols - cursorCol)
        val spanRows = kv["r"]?.toIntOrNull()?.coerceIn(1, rows) ?: 6
        val placement = if (format == 100) {
            InlineImage(id = id, col = cursorCol, row = cursorRow, colsSpan = spanCols, rowsSpan = spanRows, pngBytes = payload)
        } else {
            val w = kv["s"]?.toIntOrNull() ?: 1
            val h = kv["v"]?.toIntOrNull() ?: 1
            val pixels = decodeRawRgbOrRgba(payload, w, h, hasAlpha = (format == 32))
            InlineImage(id = id, col = cursorCol, row = cursorRow, colsSpan = spanCols, rowsSpan = spanRows, rgbaPixels = pixels, pixelWidth = w, pixelHeight = h)
        }
        if (inlineImages.size >= 16) inlineImages.removeFirst()
        inlineImages.addLast(placement)
    }

    /**
     * Decodes Sixel (`ESC P ... q <sixel-data> ESC \`) graphics into an RGBA inline image placement.
     */
    private fun dispatchDcs(raw: String) {
        val qIdx = raw.indexOf('q')
        if (qIdx < 0) return
        val data = raw.substring(qIdx + 1)
        if (data.isEmpty()) return
        val img = decodeSixel(data, cursorCol, cursorRow, cols, rows) ?: return
        if (inlineImages.size >= 16) inlineImages.removeFirst()
        inlineImages.addLast(img)
    }

    private fun decodeRawRgbOrRgba(bytes: ByteArray, w: Int, h: Int, hasAlpha: Boolean): IntArray {
        val stride = if (hasAlpha) 4 else 3
        val count = (w * h).coerceAtMost(bytes.size / stride)
        return IntArray(count) { i ->
            val off = i * stride
            val r = bytes[off].toInt() and 0xFF
            val g = bytes[off + 1].toInt() and 0xFF
            val b = bytes[off + 2].toInt() and 0xFF
            val a = if (hasAlpha) bytes[off + 3].toInt() and 0xFF else 0xFF
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun decodeSixel(data: String, col: Int, row: Int, maxCols: Int, maxRows: Int): InlineImage? {
        val palette = HashMap<Int, Int>().apply {
            put(0, 0xFF000000.toInt())
            put(1, 0xFF3366CC.toInt())
            put(2, 0xFFCC3333.toInt())
            put(3, 0xFF33CC33.toInt())
        }
        var curColor = 0xFF7AA2F7.toInt()
        var x = 0
        var y = 0
        var maxX = 0
        val pixels = HashMap<Long, Int>()

        var i = 0
        while (i < data.length) {
            val ch = data[i++]
            when (ch) {
                '$' -> x = 0
                '-' -> { x = 0; y += 6 }
                '#' -> {
                    val start = i
                    while (i < data.length && (data[i].isDigit() || data[i] == ';')) i++
                    val parts = data.substring(start, i).split(';').mapNotNull { it.toIntOrNull() }
                    if (parts.isNotEmpty()) {
                        val reg = parts[0]
                        if (parts.size >= 5 && parts[1] == 2) {
                            val r = (parts[2] * 255 / 100).coerceIn(0, 255)
                            val g = (parts[3] * 255 / 100).coerceIn(0, 255)
                            val b = (parts[4] * 255 / 100).coerceIn(0, 255)
                            palette[reg] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                        curColor = palette[reg] ?: curColor
                    }
                }
                '!' -> {
                    var rep = 0
                    while (i < data.length && data[i].isDigit()) {
                        rep = rep * 10 + (data[i++].code - '0'.code)
                    }
                    if (i < data.length) {
                        val bits = data[i++].code - 63
                        if (bits in 0..63) {
                            repeat(rep.coerceIn(1, 2048)) {
                                for (bit in 0 until 6) {
                                    if ((bits and (1 shl bit)) != 0) {
                                        pixels[((y + bit).toLong() shl 16) or x.toLong()] = curColor
                                    }
                                }
                                x++
                                if (x > maxX) maxX = x
                            }
                        }
                    }
                }
                else -> {
                    val bits = ch.code - 63
                    if (bits in 0..63) {
                        for (bit in 0 until 6) {
                            if ((bits and (1 shl bit)) != 0) {
                                pixels[((y + bit).toLong() shl 16) or x.toLong()] = curColor
                            }
                        }
                        x++
                        if (x > maxX) maxX = x
                    }
                }
            }
        }
        val width = maxX.coerceIn(1, 1024)
        val height = (y + 6).coerceIn(1, 1024)
        if (pixels.isEmpty()) return null
        val arr = IntArray(width * height)
        for ((k, c) in pixels) {
            val py = (k ushr 16).toInt()
            val px = (k and 0xFFFF).toInt()
            if (px in 0 until width && py in 0 until height) {
                arr[py * width + px] = c
            }
        }
        return InlineImage(
            id = "sixel-${inlineImages.size + 1}",
            col = col,
            row = row,
            colsSpan = ((width + 9) / 10).coerceIn(2, maxCols),
            rowsSpan = ((height + 19) / 20).coerceIn(1, maxRows),
            rgbaPixels = arr,
            pixelWidth = width,
            pixelHeight = height,
        )
    }

    private fun dispatchOsc(raw: String) {
        val sep = raw.indexOf(';')
        if (sep < 0) return
        val code = raw.substring(0, sep).toIntOrNull() ?: return
        val payload = raw.substring(sep + 1)
        when (code) {
            0, 1, 2 -> {
                title = payload
                callbacks.onTitleChanged?.invoke(payload)
            }
            7 -> {
                val path = payload.removePrefix("file://").let { p ->
                    val slash = p.indexOf('/')
                    if (slash >= 0) p.substring(slash) else p
                }
                cwd = path
                callbacks.onCwdChanged?.invoke(path)
            }
            8 -> {
                val semi = payload.indexOf(';')
                val url = if (semi >= 0) payload.substring(semi + 1) else ""
                curHyperlink = url.takeIf { it.isNotEmpty() }
            }
            52 -> {
                val semi = payload.indexOf(';')
                if (semi >= 0) {
                    val b64 = payload.substring(semi + 1)
                    if (b64 != "?") {
                        runCatching {
                            callbacks.onClipboardCopy?.invoke(Base64.getDecoder().decode(b64).decodeToString())
                        }
                    }
                }
            }
            7501 -> dispatchHerdrStatusPayload(payload)
        }
    }

    private fun dispatchHerdrStatusPayload(payload: String) {
        val trimmed = payload.trim()
        if (trimmed.startsWith("{")) {
            val stateMatch = Regex(""""state"\s*:\s*"([^"]+)"""").find(trimmed)
            val appMatch = Regex(""""app"\s*:\s*"([^"]+)"""").find(trimmed)
            stateMatch?.groupValues?.get(1)?.let { st ->
                callbacks.onHerdrStatus?.invoke(st, appMatch?.groupValues?.get(1))
            }
        } else if (trimmed.isNotEmpty()) {
            callbacks.onHerdrStatus?.invoke(trimmed, null)
        }
    }

    private fun dispatchCsi(rawParams: String, finalChar: Char) {
        val isPrivate = rawParams.startsWith("?")
        val isSecondary = rawParams.startsWith(">")
        val cleaned = if (isPrivate || isSecondary) rawParams.drop(1) else rawParams
        val params = if (cleaned.isEmpty()) emptyList() else cleaned.split(';').map { it.toIntOrNull() ?: 0 }
        fun p(index: Int, default: Int): Int = params.getOrNull(index)?.takeIf { it != 0 } ?: default
        fun pZero(index: Int, default: Int = 0): Int = params.getOrNull(index) ?: default

        if (isPrivate) {
            when (finalChar) {
                'h' -> params.forEach { setDecMode(it, true) }
                'l' -> params.forEach { setDecMode(it, false) }
            }
            return
        }

        when (finalChar) {
            'A' -> { wrapPending = false; cursorRow = max(scrollTop, cursorRow - p(0, 1)) }
            'B', 'e' -> { wrapPending = false; cursorRow = min(scrollBottom, cursorRow + p(0, 1)) }
            'C', 'a' -> { wrapPending = false; cursorCol = min(cols - 1, cursorCol + p(0, 1)) }
            'D' -> { wrapPending = false; cursorCol = max(0, cursorCol - p(0, 1)) }
            'E' -> { wrapPending = false; cursorRow = min(scrollBottom, cursorRow + p(0, 1)); cursorCol = 0 }
            'F' -> { wrapPending = false; cursorRow = max(scrollTop, cursorRow - p(0, 1)); cursorCol = 0 }
            'G', '`' -> { wrapPending = false; cursorCol = (p(0, 1) - 1).coerceIn(0, cols - 1) }
            'H', 'f' -> {
                wrapPending = false
                val targetRow = (p(0, 1) - 1) + if (originMode) scrollTop else 0
                val targetCol = p(1, 1) - 1
                cursorRow = targetRow.coerceIn(0, rows - 1)
                cursorCol = targetCol.coerceIn(0, cols - 1)
            }
            'd' -> { wrapPending = false; cursorRow = (p(0, 1) - 1).coerceIn(0, rows - 1) }
            'J' -> eraseDisplay(pZero(0, 0))
            'K' -> eraseLine(pZero(0, 0))
            'L' -> insertLines(p(0, 1))
            'M' -> deleteLines(p(0, 1))
            'P' -> deleteChars(p(0, 1))
            '@' -> insertChars(p(0, 1))
            'X' -> eraseChars(p(0, 1))
            'S' -> scrollUp(p(0, 1))
            'T' -> scrollDown(p(0, 1))
            'r' -> {
                val top = (p(0, 1) - 1).coerceIn(0, rows - 1)
                val bottom = (p(1, rows) - 1).coerceIn(top, rows - 1)
                scrollTop = top
                scrollBottom = bottom
                cursorRow = if (originMode) scrollTop else 0
                cursorCol = 0
                wrapPending = false
            }
            's' -> { savedCol = cursorCol; savedRow = cursorRow }
            'u' -> {
                cursorCol = savedCol.coerceIn(0, cols - 1)
                cursorRow = savedRow.coerceIn(0, rows - 1)
                wrapPending = false
            }
            'm' -> applySgr(if (params.isEmpty()) listOf(0) else params)
            'n' -> {
                if (pZero(0) == 6) callbacks.onReply?.invoke("\u001B[${cursorRow + 1};${cursorCol + 1}R".toByteArray())
                else if (pZero(0) == 5) callbacks.onReply?.invoke("\u001B[0n".toByteArray())
            }
            'c' -> if (!isSecondary) callbacks.onReply?.invoke("\u001B[?62;c".toByteArray())
        }
    }

    private fun setDecMode(mode: Int, enabled: Boolean) {
        when (mode) {
            1 -> appCursorKeys = enabled
            6 -> { originMode = enabled; cursorRow = if (enabled) scrollTop else 0; cursorCol = 0 }
            7 -> autoWrap = enabled
            25 -> cursorVisible = enabled
            47, 1047 -> switchAltScreen(enabled, saveCursor = false)
            1049 -> switchAltScreen(enabled, saveCursor = true)
            1000, 1002, 1003, 1006 -> mouseTracking = enabled
            1004 -> focusReporting = enabled
            2004 -> bracketedPaste = enabled
        }
    }

    private fun switchAltScreen(enter: Boolean, saveCursor: Boolean) {
        if (enter == isAltScreen) return
        if (enter) {
            if (saveCursor) { savedAltCol = cursorCol; savedAltRow = cursorRow }
            isAltScreen = true
            altGrid.forEach { it.clear() }
            cursorCol = 0; cursorRow = 0; scrollTop = 0; scrollBottom = rows - 1; wrapPending = false
        } else {
            isAltScreen = false; scrollTop = 0; scrollBottom = rows - 1
            if (saveCursor) {
                cursorCol = savedAltCol.coerceIn(0, cols - 1)
                cursorRow = savedAltRow.coerceIn(0, rows - 1)
            }
            wrapPending = false
        }
    }

    private fun applySgr(params: List<Int>) {
        var i = 0
        while (i < params.size) {
            when (val code = params[i]) {
                0 -> { curFg = TerminalTheme.COLOR_DEFAULT; curBg = TerminalTheme.COLOR_DEFAULT; curStyle = 0 }
                1 -> curStyle = curStyle or STYLE_BOLD
                2 -> curStyle = curStyle or STYLE_DIM
                3 -> curStyle = curStyle or STYLE_ITALIC
                4 -> curStyle = curStyle or STYLE_UNDERLINE
                5 -> curStyle = curStyle or STYLE_BLINK
                7 -> curStyle = curStyle or STYLE_INVERSE
                8 -> curStyle = curStyle or STYLE_HIDDEN
                9 -> curStyle = curStyle or STYLE_STRIKE
                21, 22 -> curStyle = curStyle and (STYLE_BOLD or STYLE_DIM).inv()
                23 -> curStyle = curStyle and STYLE_ITALIC.inv()
                24 -> curStyle = curStyle and STYLE_UNDERLINE.inv()
                25 -> curStyle = curStyle and STYLE_BLINK.inv()
                27 -> curStyle = curStyle and STYLE_INVERSE.inv()
                28 -> curStyle = curStyle and STYLE_HIDDEN.inv()
                29 -> curStyle = curStyle and STYLE_STRIKE.inv()
                in 30..37 -> curFg = TerminalTheme.encodeIndexed(code - 30)
                38 -> {
                    val mode = params.getOrNull(i + 1)
                    if (mode == 5 && i + 2 < params.size) { curFg = TerminalTheme.encodeIndexed(params[i + 2]); i += 2 }
                    else if (mode == 2 && i + 4 < params.size) { curFg = TerminalTheme.encodeRgb(params[i + 2], params[i + 3], params[i + 4]); i += 4 }
                }
                39 -> curFg = TerminalTheme.COLOR_DEFAULT
                in 40..47 -> curBg = TerminalTheme.encodeIndexed(code - 40)
                48 -> {
                    val mode = params.getOrNull(i + 1)
                    if (mode == 5 && i + 2 < params.size) { curBg = TerminalTheme.encodeIndexed(params[i + 2]); i += 2 }
                    else if (mode == 2 && i + 4 < params.size) { curBg = TerminalTheme.encodeRgb(params[i + 2], params[i + 3], params[i + 4]); i += 4 }
                }
                49 -> curBg = TerminalTheme.COLOR_DEFAULT
                in 90..97 -> curFg = TerminalTheme.encodeIndexed(code - 90 + 8)
                in 100..107 -> curBg = TerminalTheme.encodeIndexed(code - 100 + 8)
            }
            i++
        }
    }

    private fun putPrintable(cp: Int) {
        val width = charWidth(cp)
        if (width == 0) return
        if (wrapPending) {
            if (autoWrap) { grid[cursorRow].wrapped = true; cursorCol = 0; lineFeed() }
            wrapPending = false
        }
        if (width == 2 && cursorCol == cols - 1) {
            if (autoWrap) {
                grid[cursorRow].cells[cursorCol] = Cell(bg = curBg)
                grid[cursorRow].wrapped = true
                cursorCol = 0
                lineFeed()
            } else cursorCol = cols - 2
        }
        val rowCells = grid[cursorRow].cells
        rowCells[cursorCol] = Cell(
            codePoint = cp, fg = curFg, bg = curBg,
            style = curStyle or (if (width == 2) STYLE_WIDE_LEAD else 0),
            hyperlink = curHyperlink,
        )
        if (width == 2 && cursorCol + 1 < cols) {
            rowCells[cursorCol + 1] = Cell(
                codePoint = 0, fg = curFg, bg = curBg,
                style = curStyle or STYLE_WIDE_TAIL, hyperlink = curHyperlink,
            )
        }
        if (cursorCol + width >= cols) { cursorCol = cols - 1; wrapPending = true } else cursorCol += width
    }

    private fun lineFeed() {
        wrapPending = false
        if (cursorRow == scrollBottom) scrollUp(1) else if (cursorRow < rows - 1) cursorRow++
    }

    private fun reverseIndex() {
        wrapPending = false
        if (cursorRow == scrollTop) scrollDown(1) else if (cursorRow > 0) cursorRow--
    }

    private fun scrollUp(count: Int) {
        val g = grid
        repeat(count.coerceAtLeast(1)) {
            if (!isAltScreen && scrollTop == 0 && scrollBottom == rows - 1) {
                if (scrollback.size >= maxScrollback) scrollback.removeFirst()
                scrollback.addLast(g[0].toSnapshot())
            }
            for (r in scrollTop until scrollBottom) g[r] = g[r + 1]
            g[scrollBottom] = MutableRow(cols).apply { clear(curBg) }
        }
    }

    private fun scrollDown(count: Int) {
        val g = grid
        repeat(count.coerceAtLeast(1)) {
            for (r in scrollBottom downTo scrollTop + 1) g[r] = g[r - 1]
            g[scrollTop] = MutableRow(cols).apply { clear(curBg) }
        }
    }

    private fun eraseDisplay(mode: Int) {
        val g = grid
        when (mode) {
            0 -> { eraseLine(0); for (r in (cursorRow + 1) until rows) g[r].clear(curBg) }
            1 -> { for (r in 0 until cursorRow) g[r].clear(curBg); eraseLine(1) }
            2, 3 -> { if (mode == 3 && !isAltScreen) scrollback.clear(); for (r in 0 until rows) g[r].clear(curBg) }
        }
    }

    private fun eraseLine(mode: Int) {
        val cells = grid[cursorRow].cells
        val blank = Cell(bg = curBg)
        when (mode) {
            0 -> for (c in cursorCol until cols) cells[c] = blank
            1 -> for (c in 0..cursorCol) cells[c] = blank
            2 -> cells.fill(blank)
        }
    }

    private fun insertLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val saved = scrollTop; scrollTop = cursorRow; scrollDown(count); scrollTop = saved
    }

    private fun deleteLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val saved = scrollTop; scrollTop = cursorRow; scrollUp(count); scrollTop = saved
    }

    private fun insertChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        for (c in (cols - 1) downTo (cursorCol + n)) cells[c] = cells[c - n]
        val blank = Cell(bg = curBg)
        for (c in cursorCol until (cursorCol + n)) cells[c] = blank
    }

    private fun deleteChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        for (c in cursorCol until (cols - n)) cells[c] = cells[c + n]
        val blank = Cell(bg = curBg)
        for (c in (cols - n) until cols) cells[c] = blank
    }

    private fun eraseChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        val blank = Cell(bg = curBg)
        for (c in cursorCol until (cursorCol + n)) cells[c] = blank
    }

    private fun resizeGrid(old: Array<MutableRow>, newCols: Int, newRows: Int): Array<MutableRow> =
        Array(newRows) { r -> if (r < old.size) old[r].apply { resize(newCols) } else MutableRow(newCols) }

    private fun charWidth(cp: Int): Int {
        if (cp == 0 || cp < 0x20 || (cp in 0x7F..0x9F)) return 0
        if (cp in 0x0300..0x036F || cp in 0xFE00..0xFE0F || cp == 0x200D) return 0
        val wide = cp >= 0x1100 && (
            cp <= 0x115F || cp == 0x2329 || cp == 0x232A ||
                cp in 0x2E80..0xA4CF && cp != 0x303F ||
                cp in 0xAC00..0xD7A3 || cp in 0xF900..0xFAFF ||
                cp in 0xFE10..0xFE19 || cp in 0xFE30..0xFE6F ||
                cp in 0xFF00..0xFF60 || cp in 0xFFE0..0xFFE6 ||
                cp in 0x1F300..0x1FAFF || cp in 0x20000..0x3FFFD
            )
        return if (wide) 2 else 1
    }
}
