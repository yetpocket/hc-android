package dev.herdr.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VtConformanceTest {

    @Test
    fun altScreenDecscDecrcAndScrollRegions() {
        val vt = VtEmulator(cols = 20, rows = 5)
        vt.feedText("primary-line\u001B7") // save cursor
        vt.feedText("\u001B[?1049h") // enter alt screen
        assertTrue(vt.snapshot().isAltScreen)
        vt.feedText("alt-only")
        assertEquals("alt-only", vt.snapshot().visibleRows[0].asText())

        vt.feedText("\u001B[?1049l") // exit alt screen
        assertFalse(vt.snapshot().isAltScreen)
        assertEquals("primary-line", vt.snapshot().visibleRows[0].asText())

        // Scroll region rows 2..4 (1-based)
        vt.reset()
        vt.feedText("header\r\nrow2\r\nrow3\r\nrow4\r\nfooter")
        vt.feedText("\u001B[2;4r\u001B[4;1H\nnew-row4")
        val snap = vt.snapshot()
        assertEquals("header", snap.visibleRows[0].asText())
        assertEquals("row3", snap.visibleRows[1].asText())
        assertEquals("row4", snap.visibleRows[2].asText())
        assertEquals("new-row4", snap.visibleRows[3].asText())
        assertEquals("footer", snap.visibleRows[4].asText())
    }

    @Test
    fun utf8MultiByteSplitAcrossSingleByteChunksAndOsc52Clipboard() {
        var copied = ""
        var cwd = ""
        val vt = VtEmulator(cols = 30, rows = 4)
        vt.callbacks = VtEmulator.Callbacks(
            onClipboardCopy = { copied = it },
            onCwdChanged = { cwd = it },
        )

        val utf8Bytes = "你好🚀Herdr".toByteArray(Charsets.UTF_8)
        for (b in utf8Bytes) {
            vt.feed(byteArrayOf(b))
        }
        assertEquals("你好🚀Herdr", vt.snapshot().visibleRows[0].asText())

        val b64 = java.util.Base64.getEncoder().encodeToString("copied-secret-free".toByteArray())
        vt.feedText("\u001B]52;c;$b64\u0007")
        vt.feedText("\u001B]7;file://box/srv/work/hc-android\u0007")
        assertEquals("copied-secret-free", copied)
        assertEquals("/srv/work/hc-android", cwd)
    }

    @Test
    fun allThemesResolveAnsi256AndRgbAndKeyEncoderCoversAllKeys() {
        assertEquals(11, TerminalThemes.all.size)
        for (theme in TerminalThemes.all) {
            assertEquals(16, theme.ansi.size)
            assertEquals(theme.foreground, theme.resolveColor(TerminalTheme.COLOR_DEFAULT, true))
            assertEquals(theme.background, theme.resolveColor(TerminalTheme.COLOR_DEFAULT, false))
            assertEquals(0xFF123456L, theme.resolveColor(TerminalTheme.encodeRgb(0x12, 0x34, 0x56), true))
            // Grayscale ramp 232..255
            assertTrue(theme.resolveAnsi256(240) != 0L)
        }

        // KeyEncoder checks
        assertEquals("\u001BOA", KeyEncoder.encodeSpecialKey(SpecialKey.UP, appCursor = true).decodeToString())
        assertEquals("\u001B[A", KeyEncoder.encodeSpecialKey(SpecialKey.UP, appCursor = false).decodeToString())
        assertEquals("\u001B[1;5C", KeyEncoder.encodeSpecialKey(SpecialKey.RIGHT, ctrl = true).decodeToString())
        assertEquals("\u001BOP", KeyEncoder.encodeSpecialKey(SpecialKey.F1).decodeToString())
        assertEquals("\u001B[<64;5;3M", KeyEncoder.encodeSgrMouse(MouseButton.WHEEL_UP, 4, 2, true).decodeToString())
    }

    @Test
    fun allBuiltInGestureRunesRecognizeCleanly() {
        for (rune in RuneStrokeRecognizer.defaultRunes) {
            val match = RuneStrokeRecognizer.recognize(rune.points)
            assertNotNull("Expected match for rune ${rune.name}", match)
            assertEquals(rune.id, match!!.rune.id)
            assertTrue(match.score > 0.9)
        }
    }
}
