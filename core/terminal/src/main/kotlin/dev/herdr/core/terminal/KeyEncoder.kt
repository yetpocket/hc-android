package dev.herdr.core.terminal

import kotlinx.serialization.Serializable

/**
 * VT/xterm key & mouse encoder + built-in Herdr / tmux / Claude Code / Codex shortcuts & Runes.
 */
enum class SpecialKey {
    ESCAPE, TAB, SHIFT_TAB, ENTER, BACKSPACE, DELETE,
    UP, DOWN, LEFT, RIGHT,
    HOME, END, PAGE_UP, PAGE_DOWN, INSERT,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
}

enum class MouseButton(val sgrCode: Int) {
    LEFT(0), MIDDLE(1), RIGHT(2),
    WHEEL_UP(64), WHEEL_DOWN(65),
}

enum class ShortcutCategory(val title: String) {
    HERDR("Herdr"),
    TMUX("tmux"),
    CLAUDE("Claude Code"),
    CODEX("Codex"),
    CTRL("Control"),
    RUNES("Runes / Snippets"),
}

@Serializable
data class TerminalShortcut(
    val id: String,
    val label: String,
    val description: String,
    val category: String,
    val sequence: String,
    val showOnToolbar: Boolean = false,
)

object KeyEncoder {

    fun encodeSpecialKey(
        key: SpecialKey,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        appCursor: Boolean = false,
    ): ByteArray {
        val mod = modifierParam(shift, alt, ctrl)
        val seq = when (key) {
            SpecialKey.ESCAPE -> "\u001B"
            SpecialKey.TAB -> if (shift) "\u001B[Z" else "\t"
            SpecialKey.SHIFT_TAB -> "\u001B[Z"
            SpecialKey.ENTER -> if (alt) "\u001B\r" else "\r"
            SpecialKey.BACKSPACE -> if (alt) "\u001B\u007F" else "\u007F"
            SpecialKey.DELETE -> if (mod > 1) "\u001B[3;${mod}~" else "\u001B[3~"
            SpecialKey.UP -> encodeArrow('A', mod, appCursor)
            SpecialKey.DOWN -> encodeArrow('B', mod, appCursor)
            SpecialKey.RIGHT -> encodeArrow('C', mod, appCursor)
            SpecialKey.LEFT -> encodeArrow('D', mod, appCursor)
            SpecialKey.HOME -> if (mod > 1) "\u001B[1;${mod}H" else if (appCursor) "\u001BOH" else "\u001B[H"
            SpecialKey.END -> if (mod > 1) "\u001B[1;${mod}F" else if (appCursor) "\u001BOF" else "\u001B[F"
            SpecialKey.PAGE_UP -> if (mod > 1) "\u001B[5;${mod}~" else "\u001B[5~"
            SpecialKey.PAGE_DOWN -> if (mod > 1) "\u001B[6;${mod}~" else "\u001B[6~"
            SpecialKey.INSERT -> if (mod > 1) "\u001B[2;${mod}~" else "\u001B[2~"
            SpecialKey.F1 -> "\u001BOP"
            SpecialKey.F2 -> "\u001BOQ"
            SpecialKey.F3 -> "\u001BOR"
            SpecialKey.F4 -> "\u001BOS"
            SpecialKey.F5 -> "\u001B[15~"
            SpecialKey.F6 -> "\u001B[17~"
            SpecialKey.F7 -> "\u001B[18~"
            SpecialKey.F8 -> "\u001B[19~"
            SpecialKey.F9 -> "\u001B[20~"
            SpecialKey.F10 -> "\u001B[21~"
            SpecialKey.F11 -> "\u001B[23~"
            SpecialKey.F12 -> "\u001B[24~"
        }
        return seq.toByteArray(Charsets.UTF_8)
    }

    fun encodeText(
        text: String,
        ctrl: Boolean = false,
        alt: Boolean = false,
    ): ByteArray {
        if (text.isEmpty()) return ByteArray(0)
        if (!ctrl && !alt) return text.toByteArray(Charsets.UTF_8)
        val out = StringBuilder()
        for (ch in text) {
            if (alt) out.append('\u001B')
            if (ctrl) {
                val lower = ch.lowercaseChar()
                val mapped = when {
                    lower in 'a'..'z' -> (lower.code - 'a'.code + 1).toChar()
                    ch == '@' || ch == ' ' -> '\u0000'
                    ch == '[' -> '\u001B'
                    ch == '\\' -> '\u001C'
                    ch == ']' -> '\u001D'
                    ch == '^' -> '\u001E'
                    ch == '_' -> '\u001F'
                    else -> ch
                }
                out.append(mapped)
            } else {
                out.append(ch)
            }
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    fun encodePaste(text: String, bracketedPaste: Boolean): ByteArray {
        val payload = if (bracketedPaste) "\u001B[200~$text\u001B[201~" else text
        return payload.toByteArray(Charsets.UTF_8)
    }

    /**
     * SGR 1006 mouse encoding (col/row are 0-based; wire format is 1-based).
     */
    fun encodeSgrMouse(
        button: MouseButton,
        col0: Int,
        row0: Int,
        pressed: Boolean,
    ): ByteArray {
        val col1 = (col0 + 1).coerceAtLeast(1)
        val row1 = (row0 + 1).coerceAtLeast(1)
        val suffix = if (pressed || button == MouseButton.WHEEL_UP || button == MouseButton.WHEEL_DOWN) 'M' else 'm'
        return "\u001B[<${button.sgrCode};$col1;$row1$suffix".toByteArray(Charsets.UTF_8)
    }

    private fun encodeArrow(code: Char, mod: Int, appCursor: Boolean): String = when {
        mod > 1 -> "\u001B[1;$mod$code"
        appCursor -> "\u001BO$code"
        else -> "\u001B[$code"
    }

    private fun modifierParam(shift: Boolean, alt: Boolean, ctrl: Boolean): Int {
        var mask = 0
        if (shift) mask = mask or 1
        if (alt) mask = mask or 2
        if (ctrl) mask = mask or 4
        return mask + 1
    }

    val defaultShortcuts: List<TerminalShortcut> = listOf(
        // Herdr
        TerminalShortcut("herdr-palette", "Palette", "Open Herdr command palette (^P)", ShortcutCategory.HERDR.name, "\u0010", true),
        TerminalShortcut("herdr-sidebar", "Sidebar", "Toggle Herdr sidebar (^B)", ShortcutCategory.HERDR.name, "\u0002"),
        TerminalShortcut("herdr-zoom", "Zoom Pane", "Toggle pane zoom (prefix + z)", ShortcutCategory.HERDR.name, "\u0002z"),
        TerminalShortcut("herdr-split-v", "Split Right", "Split pane horizontally", ShortcutCategory.HERDR.name, "\u0002%"),
        TerminalShortcut("herdr-split-h", "Split Down", "Split pane vertically", ShortcutCategory.HERDR.name, "\u0002\""),
        // tmux
        TerminalShortcut("tmux-prefix", "C-b", "tmux default prefix key", ShortcutCategory.TMUX.name, "\u0002"),
        TerminalShortcut("tmux-next", "Next Win", "tmux next window (C-b n)", ShortcutCategory.TMUX.name, "\u0002n"),
        TerminalShortcut("tmux-prev", "Prev Win", "tmux previous window (C-b p)", ShortcutCategory.TMUX.name, "\u0002p"),
        TerminalShortcut("tmux-detach", "Detach", "tmux detach session (C-b d)", ShortcutCategory.TMUX.name, "\u0002d"),
        TerminalShortcut("tmux-copy", "Copy Mode", "tmux scroll/copy mode (C-b [)", ShortcutCategory.TMUX.name, "\u0002["),
        // Claude Code
        TerminalShortcut("claude-mode", "⇧Tab", "Switch Claude Code permission mode", ShortcutCategory.CLAUDE.name, "\u001B[Z", true),
        TerminalShortcut("claude-compact", "/compact", "Compact Claude conversation context", ShortcutCategory.CLAUDE.name, "/compact\r"),
        TerminalShortcut("claude-clear", "/clear", "Clear Claude conversation", ShortcutCategory.CLAUDE.name, "/clear\r"),
        TerminalShortcut("claude-approve", "Approve (y)", "Approve pending agent tool call", ShortcutCategory.CLAUDE.name, "y\r"),
        TerminalShortcut("claude-deny", "Deny (n)", "Deny pending agent tool call", ShortcutCategory.CLAUDE.name, "n\r"),
        // Codex
        TerminalShortcut("codex-diff", "/diff", "Inspect Codex git diff", ShortcutCategory.CODEX.name, "/diff\r"),
        TerminalShortcut("codex-status", "/status", "Show Codex session status", ShortcutCategory.CODEX.name, "/status\r"),
        // Control
        TerminalShortcut("ctrl-c", "^C", "Interrupt process (SIGINT)", ShortcutCategory.CTRL.name, "\u0003", true),
        TerminalShortcut("ctrl-d", "^D", "End of input (EOF)", ShortcutCategory.CTRL.name, "\u0004"),
        TerminalShortcut("ctrl-z", "^Z", "Suspend process (SIGTSTP)", ShortcutCategory.CTRL.name, "\u001A"),
        TerminalShortcut("ctrl-l", "^L", "Clear / redraw screen", ShortcutCategory.CTRL.name, "\u000C"),
        TerminalShortcut("ctrl-r", "^R", "Reverse shell history search", ShortcutCategory.CTRL.name, "\u0012"),
        // Runes / Snippets
        TerminalShortcut("rune-git-status", "git status", "Check working tree status", ShortcutCategory.RUNES.name, "git status -sb\r"),
        TerminalShortcut("rune-git-diff", "git diff", "Show unstaged diff stat", ShortcutCategory.RUNES.name, "git diff --stat\r"),
        TerminalShortcut("rune-hc-ls", "hc ls", "List live herdr-core terminals", ShortcutCategory.RUNES.name, "hc ls\r"),
    )
}
