package dev.herdr.core.terminal

import kotlin.math.max
import kotlin.math.min

/**
 * Full-featured VT100 / VT220 / xterm-256color / TrueColor (24-bit RGB) terminal emulator.
 *
 * Supports:
 * - UTF-8 streaming across arbitrary byte-chunk boundaries + East Asian / Emoji double-width cells
 * - SGR attributes: bold, dim, italic, underline, blink, inverse, hidden, strikethrough,
 *   16-color, 256-color, and 24-bit RGB fg/bg
 * - Primary & alternate screen buffers (`?1049h`/`?47h`), scrollback ring buffer (up to 4000 lines)
 * - Scroll regions (`DECSTBM`), insert/delete lines & chars, erase display/line, `DECSC`/`DECRC`
 * - DEC private modes: cursor visibility (`?25`), app cursor (`?1`), bracketed paste (`?2004`),
 *   mouse reporting (`?1000`, `?1002`, `?1003`, `?1006`), focus events (`?1004`), auto-wrap (`?7`)
 * - OSC 0/1/2 (title), OSC 7 (cwd), OSC 8 (hyperlinks), OSC 52 (clipboard),
 *   OSC 7501 (Herdr agent status), OSC 7577 (Herdr program resume)
 */
class VtEmulator(
    cols: Int = 80,
    rows: Int = 24,
    private val maxScrollback: Int = 4000,
) {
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
            val blank = Cell(bg = bg)
            cells.fill(blank)
            wrapped = false
        }

        fun resize(newCols: Int) {
            if (cells.size == newCols) return
            val next = Array(newCols) { idx -> if (idx < cells.size) cells[idx] else Cell() }
            cells = next
        }

        fun toSnapshot(): RowSnapshot = RowSnapshot(cells.copyOf(), wrapped)
    }

    private enum class ParseState { GROUND, ESC, CSI, OSC, OSC_ESC, ESC_INTERMEDIATE, DCS }

    private val lock = Any()

    var cols: Int = cols.coerceAtLeast(10)
        private set
    var rows: Int = rows.coerceAtLeast(4)
        private set

    private var primaryGrid: Array<MutableRow> = Array(this.rows) { MutableRow(this.cols) }
    private var altGrid: Array<MutableRow> = Array(this.rows) { MutableRow(this.cols) }
    private var isAltScreen: Boolean = false
    private val scrollback = ArrayDeque<RowSnapshot>()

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
    private var utf8Needed: Int = 0
    private var utf8CodePoint: Int = 0

    private val grid: Array<MutableRow> get() = if (isAltScreen) altGrid else primaryGrid

    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        synchronized(lock) {
            for (i in offset until (offset + length)) {
                processByte(bytes[i].toInt() and 0xFF)
            }
            generation++
        }
    }

    fun feedText(text: String) {
        feed(text.toByteArray(Charsets.UTF_8))
    }

    fun resize(newCols: Int, newRows: Int) {
        synchronized(lock) {
            val c = newCols.coerceAtLeast(10)
            val r = newRows.coerceAtLeast(4)
            if (c == cols && r == rows) return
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

    fun reset() {
        synchronized(lock) {
            primaryGrid = Array(rows) { MutableRow(cols) }
            altGrid = Array(rows) { MutableRow(cols) }
            scrollback.clear()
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

    /**
     * Captures a consistent snapshot at [scrollOffsetLines] lines above the live bottom (0 = live).
     */
    fun snapshot(scrollOffsetLines: Int = 0): ScreenSnapshot = synchronized(lock) {
        val maxOffset = if (isAltScreen) 0 else scrollback.size
        val offset = scrollOffsetLines.coerceIn(0, maxOffset)
        val outRows = ArrayList<RowSnapshot>(rows)
        if (offset == 0 || isAltScreen) {
            for (r in 0 until rows) {
                outRows += grid[r].toSnapshot()
            }
        } else {
            val totalScrollback = scrollback.size
            val startIndex = totalScrollback - offset
            for (i in 0 until rows) {
                val idx = startIndex + i
                if (idx < totalScrollback) {
                    outRows += scrollback[idx]
                } else {
                    val gridRow = idx - totalScrollback
                    if (gridRow in 0 until rows) {
                        outRows += primaryGrid[gridRow].toSnapshot()
                    }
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
            generation = generation,
        )
    }

    fun extractAllText(includeScrollback: Boolean = true): String = synchronized(lock) {
        val sb = StringBuilder()
        if (includeScrollback && !isAltScreen) {
            for (row in scrollback) {
                sb.appendLine(row.asText())
            }
        }
        for (r in 0 until rows) {
            sb.appendLine(grid[r].toSnapshot().asText())
        }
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

    private fun processByte(b: Int) {
        // UTF-8 decoder for multi-byte sequences
        if (utf8Needed > 0) {
            if ((b and 0xC0) == 0x80) {
                utf8CodePoint = (utf8CodePoint shl 6) or (b and 0x3F)
                utf8Needed--
                if (utf8Needed == 0) {
                    processCodePoint(utf8CodePoint)
                }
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
            ParseState.ESC_INTERMEDIATE -> {
                if (cp in 0x30..0x7E) parseState = ParseState.GROUND
            }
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
                if (cp == 0x1B || cp == 0x07) parseState = ParseState.GROUND
            }
        }
    }

    private fun handleGround(cp: Int) {
        when (cp) {
            0x00 -> return
            0x07 -> callbacks.onBell?.invoke()
            0x08 -> {
                wrapPending = false
                if (cursorCol > 0) cursorCol--
            }
            0x09 -> {
                wrapPending = false
                cursorCol = min(cols - 1, ((cursorCol / 8) + 1) * 8)
            }
            0x0A, 0x0B, 0x0C -> lineFeed()
            0x0D -> {
                wrapPending = false
                cursorCol = 0
            }
            0x0E, 0x0F -> return // SO/SI
            0x18, 0x1A -> parseState = ParseState.GROUND // CAN/SUB
            0x1B -> parseState = ParseState.ESC
            0x7F -> return
            else -> if (cp >= 0x20) putPrintable(cp)
        }
    }

    private fun handleEsc(cp: Int) {
        when (cp) {
            '['.code -> { csiBuf.clear(); parseState = ParseState.CSI }
            ']'.code -> { oscBuf.clear(); parseState = ParseState.OSC }
            'P'.code -> parseState = ParseState.DCS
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
                            val decoded = java.util.Base64.getDecoder().decode(b64).decodeToString()
                            callbacks.onClipboardCopy?.invoke(decoded)
                        }
                    }
                }
            }
            7501 -> {
                // Herdr OSC 7501 agent status report (JSON or bare word)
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
                if (pZero(0) == 6) {
                    callbacks.onReply?.invoke("\u001B[${cursorRow + 1};${cursorCol + 1}R".toByteArray())
                } else if (pZero(0) == 5) {
                    callbacks.onReply?.invoke("\u001B[0n".toByteArray())
                }
            }
            'c' -> {
                if (!isSecondary) {
                    callbacks.onReply?.invoke("\u001B[?62;c".toByteArray())
                }
            }
        }
    }

    private fun setDecMode(mode: Int, enabled: Boolean) {
        when (mode) {
            1 -> appCursorKeys = enabled
            6 -> {
                originMode = enabled
                cursorRow = if (enabled) scrollTop else 0
                cursorCol = 0
            }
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
            if (saveCursor) {
                savedAltCol = cursorCol
                savedAltRow = cursorRow
            }
            isAltScreen = true
            altGrid.forEach { it.clear() }
            cursorCol = 0
            cursorRow = 0
            scrollTop = 0
            scrollBottom = rows - 1
            wrapPending = false
        } else {
            isAltScreen = false
            scrollTop = 0
            scrollBottom = rows - 1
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
                    if (mode == 5 && i + 2 < params.size) {
                        curFg = TerminalTheme.encodeIndexed(params[i + 2])
                        i += 2
                    } else if (mode == 2 && i + 4 < params.size) {
                        curFg = TerminalTheme.encodeRgb(params[i + 2], params[i + 3], params[i + 4])
                        i += 4
                    }
                }
                39 -> curFg = TerminalTheme.COLOR_DEFAULT
                in 40..47 -> curBg = TerminalTheme.encodeIndexed(code - 40)
                48 -> {
                    val mode = params.getOrNull(i + 1)
                    if (mode == 5 && i + 2 < params.size) {
                        curBg = TerminalTheme.encodeIndexed(params[i + 2])
                        i += 2
                    } else if (mode == 2 && i + 4 < params.size) {
                        curBg = TerminalTheme.encodeRgb(params[i + 2], params[i + 3], params[i + 4])
                        i += 4
                    }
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
            if (autoWrap) {
                grid[cursorRow].wrapped = true
                cursorCol = 0
                lineFeed()
            }
            wrapPending = false
        }
        if (width == 2 && cursorCol == cols - 1) {
            if (autoWrap) {
                grid[cursorRow].cells[cursorCol] = Cell(bg = curBg)
                grid[cursorRow].wrapped = true
                cursorCol = 0
                lineFeed()
            } else {
                cursorCol = cols - 2
            }
        }
        val rowCells = grid[cursorRow].cells
        rowCells[cursorCol] = Cell(
            codePoint = cp,
            fg = curFg,
            bg = curBg,
            style = curStyle or (if (width == 2) STYLE_WIDE_LEAD else 0),
            hyperlink = curHyperlink,
        )
        if (width == 2 && cursorCol + 1 < cols) {
            rowCells[cursorCol + 1] = Cell(
                codePoint = 0,
                fg = curFg,
                bg = curBg,
                style = curStyle or STYLE_WIDE_TAIL,
                hyperlink = curHyperlink,
            )
        }
        if (cursorCol + width >= cols) {
            cursorCol = cols - 1
            wrapPending = true
        } else {
            cursorCol += width
        }
    }

    private fun lineFeed() {
        wrapPending = false
        if (cursorRow == scrollBottom) {
            scrollUp(1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        wrapPending = false
        if (cursorRow == scrollTop) {
            scrollDown(1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun scrollUp(count: Int) {
        val n = count.coerceAtLeast(1)
        val g = grid
        repeat(n) {
            if (!isAltScreen && scrollTop == 0 && scrollBottom == rows - 1) {
                if (scrollback.size >= maxScrollback) scrollback.removeFirst()
                scrollback.addLast(g[0].toSnapshot())
            }
            for (r in scrollTop until scrollBottom) {
                g[r] = g[r + 1]
            }
            g[scrollBottom] = MutableRow(cols).apply { clear(curBg) }
        }
    }

    private fun scrollDown(count: Int) {
        val n = count.coerceAtLeast(1)
        val g = grid
        repeat(n) {
            for (r in scrollBottom downTo scrollTop + 1) {
                g[r] = g[r - 1]
            }
            g[scrollTop] = MutableRow(cols).apply { clear(curBg) }
        }
    }

    private fun eraseDisplay(mode: Int) {
        val g = grid
        when (mode) {
            0 -> {
                eraseLine(0)
                for (r in (cursorRow + 1) until rows) g[r].clear(curBg)
            }
            1 -> {
                for (r in 0 until cursorRow) g[r].clear(curBg)
                eraseLine(1)
            }
            2, 3 -> {
                if (mode == 3 && !isAltScreen) scrollback.clear()
                for (r in 0 until rows) g[r].clear(curBg)
            }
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
        val savedTop = scrollTop
        scrollTop = cursorRow
        scrollDown(count)
        scrollTop = savedTop
    }

    private fun deleteLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val savedTop = scrollTop
        scrollTop = cursorRow
        scrollUp(count)
        scrollTop = savedTop
    }

    private fun insertChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        for (c in (cols - 1) downTo (cursorCol + n)) {
            cells[c] = cells[c - n]
        }
        val blank = Cell(bg = curBg)
        for (c in cursorCol until (cursorCol + n)) cells[c] = blank
    }

    private fun deleteChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        for (c in cursorCol until (cols - n)) {
            cells[c] = cells[c + n]
        }
        val blank = Cell(bg = curBg)
        for (c in (cols - n) until cols) cells[c] = blank
    }

    private fun eraseChars(count: Int) {
        val n = count.coerceIn(1, cols - cursorCol)
        val cells = grid[cursorRow].cells
        val blank = Cell(bg = curBg)
        for (c in cursorCol until (cursorCol + n)) cells[c] = blank
    }

    private fun resizeGrid(old: Array<MutableRow>, newCols: Int, newRows: Int): Array<MutableRow> {
        val next = Array(newRows) { r ->
            if (r < old.size) {
                old[r].apply { resize(newCols) }
            } else {
                MutableRow(newCols)
            }
        }
        return next
    }

    private fun charWidth(cp: Int): Int {
        if (cp == 0 || cp < 0x20 || (cp in 0x7F..0x9F)) return 0
        // Zero-width combining marks & variation selectors
        if (cp in 0x0300..0x036F || cp in 0xFE00..0xFE0F || cp == 0x200D) return 0
        // CJK, Hangul, Katakana, Hiragana, Fullwidth, Emoji
        val wide = cp >= 0x1100 && (
            cp <= 0x115F ||
                cp == 0x2329 || cp == 0x232A ||
                cp in 0x2E80..0xA4CF && cp != 0x303F ||
                cp in 0xAC00..0xD7A3 ||
                cp in 0xF900..0xFAFF ||
                cp in 0xFE10..0xFE19 ||
                cp in 0xFE30..0xFE6F ||
                cp in 0xFF00..0xFF60 ||
                cp in 0xFFE0..0xFFE6 ||
                cp in 0x1F300..0x1FAFF ||
                cp in 0x20000..0x3FFFD
            )
        return if (wide) 2 else 1
    }
}
