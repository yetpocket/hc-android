package dev.herdr.android.state

import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.ApprovalPrompt
import dev.herdr.core.herdr.ChatMessage
import dev.herdr.core.herdr.ChatRole
import dev.herdr.core.herdr.HerdrDocument
import dev.herdr.core.herdr.HerdrWorkspace
import dev.herdr.core.herdr.MachineInfo
import dev.herdr.core.herdr.PermissionMode
import dev.herdr.core.herdr.SpaceState
import dev.herdr.core.herdr.SubagentActivity
import dev.herdr.core.herdr.TabState
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.herdr.ToolStep
import dev.herdr.core.terminal.VtEmulator
import dev.herdr.core.transport.RemoteFileEntry

data class AgentUsageQuota(
    val id: String,
    val provider: String,
    val planLabel: String,
    val sessionUsedPercent: Int,
    val sessionResetLabel: String,
    val weeklyUsedPercent: Int,
    val weeklyResetLabel: String,
    val activeSessions: Int,
    val tokenSummary: String,
)

/**
 * Interactive local Herdr demo workspace so users can immediately explore every
 * Herdr Android capability (multi-machine spaces, worktrees, split panes,
 * live ANSI TrueColor terminals, agent approval flows, Chat mode, Git Diff,
 * File Browser, Command Palette, Voice Dictation, and Zen gestures) before
 * connecting to a remote SSH / herdr-core host.
 */
object DemoWorkspaceEngine {

    data class DemoSeed(
        val workspace: HerdrWorkspace,
        val emulators: Map<String, VtEmulator>,
        val chatSessions: Map<String, AgentChatSession>,
        val sampleDiff: String,
        val sampleFiles: Map<String, List<RemoteFileEntry>>,
        val sampleFileContents: Map<String, String>,
        val sampleUsages: List<AgentUsageQuota> = emptyList(),
        val sampleHistory: List<String> = emptyList(),
    )

    fun createSeed(nowMs: Long = System.currentTimeMillis()): DemoSeed {
        val t1 = TerminalRecord(
            address = "t1",
            state = "live",
            cwd = "/srv/work/hc-android",
            title = "claude · hc-android",
            command = "claude",
            kept = true,
            statusWord = "blocked",
            agentApp = "claude-code",
            statusMs = nowMs - 45_000L,
            turn = 4,
            labels = mapOf(
                "herdr.note.goal" to "Ship Herdr Android framed protocol & terminal",
                "herdr.note.summary" to "Waiting to run Gradle unit tests across 4 modules",
                "herdr.pinned" to "true",
            ),
        )
        val t2 = TerminalRecord(
            address = "t2",
            state = "live",
            cwd = "/srv/work/hc-android",
            title = "zsh · build",
            command = "zsh",
            kept = true,
            statusWord = null,
            statusMs = nowMs - 120_000L,
        )
        val t3 = TerminalRecord(
            address = "t3",
            state = "live",
            cwd = "/srv/work/hc-android-wt-voice",
            title = "codex · voice-dictation",
            command = "codex",
            kept = true,
            statusWord = "working",
            agentApp = "codex",
            statusMs = nowMs - 12_000L,
            turn = 2,
            labels = mapOf(
                "herdr.note.goal" to "Add dictation replacement rules",
                "herdr.note.summary" to "Implementing whole-word matcher for herdr / tmux",
            ),
        )
        val t4 = TerminalRecord(
            address = "prod-gpu/t7",
            state = "live",
            cwd = "/data00/codes/herdr-core",
            title = "claude · herdr-core",
            command = "claude",
            machine = "prod-gpu",
            kept = true,
            statusWord = "done",
            agentApp = "claude-code",
            statusMs = nowMs - 180_000L,
            turn = 6,
            labels = mapOf(
                "herdr.note.goal" to "Verify resize_notifications observer paints",
                "herdr.note.summary" to "All 42 wire framing tests passed on prod-gpu",
            ),
        )
        val t5 = TerminalRecord(
            address = "t9",
            state = "live",
            cwd = "/srv/work/hc-android",
            title = "worker · test-runner",
            command = "claude --worker",
            parent = "t1",
            kept = false,
            statusWord = "idle",
            agentApp = "claude-code",
            statusMs = nowMs - 600_000L,
            turn = 1,
            labels = mapOf(
                "herdr.note.goal" to "Background lint & VT conformance sweep",
                "herdr.seen" to "1",
            ),
        )

        val tab1Root = HerdrDocument.LayoutNode.Split(
            id = "r1",
            axis = HerdrDocument.Axis.ROW,
            children = listOf(
                HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p1", "t1", name = "agent")),
                HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p2", "t2", name = "build")),
            ),
            sizes = listOf(HerdrDocument.PaneSize.Weight(1.2f), HerdrDocument.PaneSize.Weight(1f)),
        )
        val spaceMain = SpaceState(
            id = "sp-main",
            name = "hc-android",
            folder = "/srv/work/hc-android",
            machine = null,
            branch = "main",
            isWorktree = false,
            tabs = listOf(
                TabState("tb-1", "workspace", tab1Root, focusedPaneId = "p1", zoomedPaneId = "p1"),
            ),
            activeTabId = "tb-1",
        )
        val spaceWorktree = SpaceState(
            id = "sp-wt",
            name = "voice-dictation",
            folder = "/srv/work/hc-android-wt-voice",
            machine = null,
            branch = "feat/dictation",
            isWorktree = true,
            tabs = listOf(
                TabState(
                    "tb-2",
                    "codex",
                    HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("p3", "t3", name = "codex")),
                    focusedPaneId = "p3",
                )
            ),
            activeTabId = "tb-2",
        )
        val spaceRemote = SpaceState(
            id = "prod-gpu/sp-core",
            name = "herdr-core",
            folder = "/data00/codes/herdr-core",
            machine = "prod-gpu",
            branch = "main",
            isWorktree = false,
            tabs = listOf(
                TabState(
                    "prod-gpu/tb-core",
                    "wire",
                    HerdrDocument.LayoutNode.Leaf(HerdrDocument.Pane("prod-gpu/p4", "prod-gpu/t7", name = "claude")),
                    focusedPaneId = "prod-gpu/p4",
                )
            ),
            activeTabId = "prod-gpu/tb-core",
        )

        val ws = HerdrWorkspace(
            spaces = listOf(spaceMain, spaceWorktree, spaceRemote),
            activeSpaceId = spaceMain.id,
            terminals = mapOf("t1" to t1, "t2" to t2, "t3" to t3, "prod-gpu/t7" to t4, "t9" to t5),
            machines = listOf(
                MachineInfo("prod-gpu", host = "10.0.0.42", state = "connected", keepsRunningAfterLogout = true),
            ),
        )

        val emulators = mapOf(
            "t1" to VtEmulator(80, 28).apply {
                feedText(
                    "\u001B[1;38;2;122;162;247m╭─ Claude Code · herdr-core/t1 ─────────────────────────╮\u001B[0m\r\n" +
                        "\u001B[38;2;158;206;106m│\u001B[0m \u001B[1mGoal:\u001B[0m Ship Herdr Android framed protocol & terminal  \u001B[38;2;158;206;106m│\u001B[0m\r\n" +
                        "\u001B[1;38;2;122;162;247m╰───────────────────────────────────────────────────────╯\u001B[0m\r\n\r\n" +
                        "\u001B[36m❯\u001B[0m Build hc-android aligned with herdr-app & rich mobile terminal UX\r\n\r\n" +
                        "\u001B[32m●\u001B[0m Read(core/herdr/HerdrProtocol.kt)\r\n" +
                        "\u001B[32m●\u001B[0m Edit(core/terminal/VtEmulator.kt)\r\n" +
                        "\u001B[32m●\u001B[0m Write(core/transport/BonjourSshDiscovery.kt)\r\n\r\n" +
                        "Implemented framed \u001B[1mherdr-core\u001B[0m JSON-RPC, VT220/TrueColor + OSC 7501,\r\n" +
                        "Bonjour _ssh._tcp. scan, SFTP upload, Git Diff, and Voice Dictation.\r\n" +
                        "Docs: \u001B]8;;https://herdr.dev\u0007\u001B[4;34mhttps://herdr.dev\u001B[0m\u001B]8;;\u0007\r\n\r\n" +
                        "\u001B[1;38;2;247;118;142m⚠ Approval required:\u001B[0m\r\n" +
                        "  Run \u001B[33m./scripts/build.sh check\u001B[0m to execute all tests & build debug APK?\r\n" +
                        "Do you want to run this command? [y/n] "
                )
            },
            "t2" to VtEmulator(80, 28).apply {
                feedText(
                    "\u001B[1;32mdev@herdr\u001B[0m:\u001B[1;34m~/codes/hc-android\u001B[0m$ hc status\r\n" +
                        "core:      herdr-core 0.2.0 (gen 1, framed, automatic_input)\r\n" +
                        "terminals: 5 live (1 blocked, 1 working, 1 done, 1 idle)\r\n" +
                        "machines:  this machine, prod-gpu (10.0.0.42)\r\n" +
                        "\u001B[1;32mdev@herdr\u001B[0m:\u001B[1;34m~/codes/hc-android\u001B[0m$ "
                )
            },
            "t3" to VtEmulator(80, 28).apply {
                feedText(
                    "\u001B[1;35m✦ Codex\u001B[0m · worktree \u001B[33mfeat/dictation\u001B[0m\r\n" +
                        "● Running unit tests for DictationEngine whole-word replacements...\r\n" +
                        "  ✓ \"herder\" -> \"herdr\" (preserves \"herderd\")\r\n" +
                        "  ✓ \"t-mux\"  -> \"tmux\"\r\n" +
                        "  ◐ Verifying transcription history persistence...\r\n"
                )
            },
            "prod-gpu/t7" to VtEmulator(80, 28).apply {
                feedText(
                    "\u001B[1;36m[prod-gpu]\u001B[0m cargo test -p herdr-core\r\n" +
                        "\u001B[32mtest result: ok. 42 passed; 0 failed; 0 ignored; finished in 1.18s\u001B[0m\r\n" +
                        "Done: observer resize_notifications & credit window verified.\r\n"
                )
            },
            "t9" to VtEmulator(80, 28).apply {
                feedText(
                    "\u001B[90m[worker t9 · parent t1]\u001B[0m\r\n" +
                        "Checked 18 VT100 conformance sequences + box drawing table.\r\n" +
                        "All checks clean.\r\n"
                )
            },
        )

        val chatSessions = mapOf(
            "t1" to AgentChatSession(
                terminalAddress = "t1",
                agentApp = "claude-code",
                modelName = "claude-sonnet-4-6",
                permissionMode = PermissionMode.ASK,
                contextUsagePercent = 34,
                messages = listOf(
                    ChatMessage(
                        id = "c1",
                        role = ChatRole.USER,
                        text = "Build hc-android aligned with herdr-app with full mobile terminal features (SSH/tmux/Mosh, Diff, SFTP, Web Preview, Voice Dictation, Zen gestures).",
                    ),
                    ChatMessage(
                        id = "c2",
                        role = ChatRole.ASSISTANT,
                        thinking = "Checked herdr-core wire framing (9-byte LE header, channel 0 JSON-RPC, stream credits) and herdr-app shared document sync. Splitting into :core:herdr, :core:terminal, :core:transport, and :app keeps every protocol module pure and testable.",
                        toolSteps = listOf(
                            ToolStep("s1", "Read", "core/herdr/HerdrProtocol.kt", "Verified hello gen 1 + framed channels"),
                            ToolStep("s2", "Edit", "core/terminal/VtEmulator.kt", "Added OSC 7501, OSC 8 links, TrueColor & CJK wide chars"),
                            ToolStep("s3", "Write", "core/transport/BonjourSshDiscovery.kt", "Added NsdManager _ssh._tcp. LAN discovery"),
                        ),
                        text = "All core protocol, terminal, and SSH/SFTP/Bonjour transport modules are ready. Shall I run `./scripts/build.sh check` to run all unit tests and assemble the debug APK?",
                    ),
                ),
                pendingApproval = ApprovalPrompt(
                    id = "ap-t1",
                    title = "Bash command approval",
                    commandOrDetail = "./scripts/build.sh check",
                    approvePayload = "y\r",
                    denyPayload = "n\r",
                ),
                subagents = listOf(
                    SubagentActivity("sub-1", "worker · test-runner (t9)", status = "running", updatedAtMs = nowMs - 8_000L),
                    SubagentActivity("sub-2", "bg · gradle daemon :app", status = "idle", updatedAtMs = nowMs - 30_000L),
                ),
            ),
            "t3" to AgentChatSession(
                terminalAddress = "t3",
                agentApp = "codex",
                modelName = "gpt-5-codex",
                permissionMode = PermissionMode.AUTO_ACCEPT,
                contextUsagePercent = 18,
                messages = listOf(
                    ChatMessage("c3-1", ChatRole.USER, "Add voice dictation word replacements for herdr & tmux."),
                    ChatMessage(
                        id = "c3-2",
                        role = ChatRole.ASSISTANT,
                        toolSteps = listOf(
                            ToolStep("s3-1", "Edit", "core/terminal/DictationEngine.kt", isRunning = true),
                        ),
                        text = "Implemented case-insensitive whole-word regex replacement and running unit tests now…",
                    ),
                ),
            ),
        )

        val sampleDiff = """
            diff --git a/core/herdr/src/main/kotlin/dev/herdr/core/herdr/HerdrProtocol.kt b/core/herdr/src/main/kotlin/dev/herdr/core/herdr/HerdrProtocol.kt
            index 291a8c1..8fe02b4 100644
            --- a/core/herdr/src/main/kotlin/dev/herdr/core/herdr/HerdrProtocol.kt
            +++ b/core/herdr/src/main/kotlin/dev/herdr/core/herdr/HerdrProtocol.kt
            @@ -84,6 +84,9 @@ class HerdrProtocol(
                 val req = buildJsonObject {
                     put("jsonrpc", "2.0")
                     put("id", reqId)
            +        put("method", "hello")
            +        put("params", buildJsonObject {
            +            put("framed", true)
            +            put("generation", GENERATION)
            +        })
                 }
            diff --git a/core/terminal/src/main/kotlin/dev/herdr/core/terminal/DictationEngine.kt b/core/terminal/src/main/kotlin/dev/herdr/core/terminal/DictationEngine.kt
            new file mode 100644
            --- /dev/null
            +++ b/core/terminal/src/main/kotlin/dev/herdr/core/terminal/DictationEngine.kt
            @@ -0,0 +1,6 @@
            +object DictationEngine {
            +    fun applyReplacements(input: String, rules: List<DictationReplacement>): String {
            +        // Whole-word case-insensitive replacement ("herder" -> "herdr")
            +        return rules.fold(input.trim()) { acc, r -> acc }
            +    }
            +}
        """.trimIndent()

        val rootEntries = listOf(
            RemoteFileEntry("core", "/srv/work/hc-android/core", true, 4096, nowMs / 1000, "drwxr-xr-x"),
            RemoteFileEntry("app", "/srv/work/hc-android/app", true, 4096, nowMs / 1000, "drwxr-xr-x"),
            RemoteFileEntry("docs", "/srv/work/hc-android/docs", true, 4096, nowMs / 1000, "drwxr-xr-x"),
            RemoteFileEntry("settings.gradle.kts", "/srv/work/hc-android/settings.gradle.kts", false, 912, nowMs / 1000, "-rw-r--r--"),
            RemoteFileEntry("ARCHITECTURE.md", "/srv/work/hc-android/docs/ARCHITECTURE.md", false, 3240, nowMs / 1000, "-rw-r--r--"),
        )
        val coreEntries = listOf(
            RemoteFileEntry("herdr", "/srv/work/hc-android/core/herdr", true, 4096, nowMs / 1000, "drwxr-xr-x"),
            RemoteFileEntry("terminal", "/srv/work/hc-android/core/terminal", true, 4096, nowMs / 1000, "drwxr-xr-x"),
            RemoteFileEntry("transport", "/srv/work/hc-android/core/transport", true, 4096, nowMs / 1000, "drwxr-xr-x"),
        )
        val contents = mapOf(
            "/srv/work/hc-android/settings.gradle.kts" to "rootProject.name = \"hc-android\"\ninclude(\":core:herdr\", \":core:terminal\", \":core:transport\", \":app\")\n",
            "/srv/work/hc-android/docs/ARCHITECTURE.md" to "# hc-android Architecture\n\nNative Kotlin + Jetpack Compose Android client built for herdr-core and herdr-app.\n",
        )

        val sampleUsages = listOf(
            AgentUsageQuota(
                id = "claude-code",
                provider = "Claude Code",
                planLabel = "Max 20x",
                sessionUsedPercent = 42,
                sessionResetLabel = "Resets in 2h 18m",
                weeklyUsedPercent = 28,
                weeklyResetLabel = "Resets Mon 09:00",
                activeSessions = 2,
                tokenSummary = "184k in · 41k out · 1.2M cache",
            ),
            AgentUsageQuota(
                id = "codex",
                provider = "Codex",
                planLabel = "Pro",
                sessionUsedPercent = 64,
                sessionResetLabel = "Resets in 1h 45m",
                weeklyUsedPercent = 51,
                weeklyResetLabel = "Resets Wed 00:00",
                activeSessions = 1,
                tokenSummary = "92k in · 19k out · 410k cache",
            ),
            AgentUsageQuota(
                id = "opencode",
                provider = "OpenCode",
                planLabel = "API",
                sessionUsedPercent = 14,
                sessionResetLabel = "Rolling 5h window",
                weeklyUsedPercent = 11,
                weeklyResetLabel = "$4.20 / $40.00 cap",
                activeSessions = 0,
                tokenSummary = "28k in · 7k out",
            ),
        )

        val sampleHistory = listOf(
            "./scripts/build.sh check",
            "hc status",
            "hc ls",
            "git status -sb",
            "git diff --stat",
            "cargo test -p herdr-core",
        )

        return DemoSeed(
            workspace = ws,
            emulators = emulators,
            chatSessions = chatSessions,
            sampleDiff = sampleDiff,
            sampleFiles = mapOf(
                "/srv/work/hc-android" to rootEntries,
                "/srv/work/hc-android/core" to coreEntries,
            ),
            sampleFileContents = contents,
            sampleUsages = sampleUsages,
            sampleHistory = sampleHistory,
        )
    }

    /**
     * Simulates local echo and interactive responses when typing in Demo Mode.
     */
    fun handleDemoInput(
        address: String,
        input: String,
        emulator: VtEmulator,
    ): String? {
        val clean = input.replace("\r", "\n")
        if (clean == "\u0003") {
            emulator.feedText("^C\r\n$ ")
            return null
        }
        val trimmed = clean.trim()
        if (clean.endsWith("\n")) {
            emulator.feedText(trimmed + "\r\n")
            return when {
                trimmed.equals("y", true) || trimmed.equals("yes", true) -> {
                    emulator.feedText(
                        "\u001B[32m✓ Approved!\u001B[0m Running ./scripts/build.sh check...\r\n" +
                            "  :core:herdr:test     \u001B[32mPASSED\u001B[0m\r\n" +
                            "  :core:terminal:test  \u001B[32mPASSED\u001B[0m\r\n" +
                            "  :core:transport:test \u001B[32mPASSED\u001B[0m\r\n" +
                            "  :app:assembleDebug   \u001B[32mBUILD SUCCESSFUL\u001B[0m\r\n"
                    )
                    "done"
                }
                trimmed.equals("n", true) || trimmed.equals("no", true) -> {
                    emulator.feedText("\u001B[31m✗ Denied.\u001B[0m Waiting for further instructions.\r\n")
                    "idle"
                }
                trimmed == "ls" -> {
                    emulator.feedText("app  build.gradle.kts  core  docs  gradle  scripts  settings.gradle.kts\r\n$ ")
                    null
                }
                trimmed == "hc ls" -> {
                    emulator.feedText("t1 (blocked, claude-code)  t2 (zsh)  t3 (working, codex)  prod-gpu/t7 (done)\r\n$ ")
                    null
                }
                trimmed == "clear" -> {
                    emulator.feedText("\u001B[2J\u001B[H$ ")
                    null
                }
                trimmed.isNotEmpty() -> {
                    emulator.feedText("Executed `$trimmed` in demo session ($address)\r\n$ ")
                    null
                }
                else -> {
                    emulator.feedText("$ ")
                    null
                }
            }
        } else {
            emulator.feedText(input)
            return null
        }
    }
}
