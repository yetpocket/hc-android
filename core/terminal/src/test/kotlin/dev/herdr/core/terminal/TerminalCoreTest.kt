package dev.herdr.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalCoreTest {

    @Test
    fun vtEmulatorHandlesColorsAltScreenWideCharsAndOsc() {
        var reportedTitle = ""
        var reportedStatus = ""
        var reportedApp: String? = null

        val vt = VtEmulator(cols = 40, rows = 6)
        vt.callbacks = VtEmulator.Callbacks(
            onTitleChanged = { reportedTitle = it },
            onHerdrStatus = { st, app -> reportedStatus = st; reportedApp = app },
        )

        vt.feedText("\u001B]2;herdr-build\u0007")
        vt.feedText("\u001B]7501;{\"state\":\"working\",\"app\":\"claude-code\"}\u0007")
        vt.feedText("\u001B[1;38;2;255;128;64mHello 中文\u001B[0m\r\n")
        vt.feedText("\u001B]8;;https://herdr.dev\u0007HerdrLink\u001B]8;;\u0007")

        assertEquals("herdr-build", reportedTitle)
        assertEquals("working", reportedStatus)
        assertEquals("claude-code", reportedApp)

        val snap = vt.snapshot()
        assertEquals("Hello 中文", snap.visibleRows[0].asText())
        assertEquals(TerminalTheme.encodeRgb(255, 128, 64), snap.visibleRows[0].cells[0].fg)
        assertTrue((snap.visibleRows[0].cells[0].style and VtEmulator.STYLE_BOLD) != 0)
        // '中' is wide: lead at col 6, tail at col 7
        assertTrue((snap.visibleRows[0].cells[6].style and VtEmulator.STYLE_WIDE_LEAD) != 0)
        assertTrue((snap.visibleRows[0].cells[7].style and VtEmulator.STYLE_WIDE_TAIL) != 0)
        assertEquals("https://herdr.dev", vt.urlAt(2, 1))
        assertEquals("HerdrLink", vt.selectWordAt(3, 1))
    }

    @Test
    fun scrollbackPreservesOverflowLines() {
        val vt = VtEmulator(cols = 20, rows = 4, maxScrollback = 100)
        for (i in 1..10) {
            vt.feedText("line-$i\r\n")
        }
        val live = vt.snapshot(0)
        assertTrue(live.scrollbackCount >= 6)
        val scrolled = vt.snapshot(scrollOffsetLines = 6)
        assertEquals("line-2", scrolled.visibleRows[0].asText())
    }

    @Test
    fun keyEncoderEncodesModifiersAndMouse() {
        assertEquals("\u0003", KeyEncoder.encodeText("c", ctrl = true).decodeToString())
        assertEquals("\u001B[Z", KeyEncoder.encodeSpecialKey(SpecialKey.SHIFT_TAB).decodeToString())
        assertEquals("\u001B[<2;10;5M", KeyEncoder.encodeSgrMouse(MouseButton.RIGHT, 9, 4, true).decodeToString())
        assertEquals("\u001B[200~abc\u001B[201~", KeyEncoder.encodePaste("abc", true).decodeToString())
    }

    @Test
    fun dictationWholeWordReplacementRespectsWordBoundaries() {
        val out = DictationEngine.applyReplacements(
            "Open Herder and check herderd with t-mux and clod",
            DictationEngine.defaultReplacements,
        )
        assertEquals("Open herdr and check herderd with tmux and Claude", out)
    }
}
