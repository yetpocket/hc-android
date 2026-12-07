package dev.herdr.core.herdr

/**
 * Structured Chat View model aligned with `herdr-app` (hcapp) Chat Mode
 * (thinking collapse, tool/bash step groups, inline Approve/Deny bar,
 * bottom permission mode switcher, and model picker).
 */
enum class ChatRole { USER, ASSISTANT, TOOL, SYSTEM }

enum class PermissionMode(val label: String, val cliHint: String) {
    ASK("Ask", "Default: ask before edits & commands"),
    AUTO_ACCEPT("Auto", "Auto-accept file edits"),
    PLAN("Plan", "Read-only plan mode"),
}

data class ToolStep(
    val id: String,
    val toolName: String,
    val summary: String,
    val output: String = "",
    val isRunning: Boolean = false,
    val isError: Boolean = false,
)

data class ApprovalPrompt(
    val id: String,
    val title: String,
    val commandOrDetail: String,
    val approvePayload: String = "y\r",
    val denyPayload: String = "n\r",
)

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val thinking: String? = null,
    val toolSteps: List<ToolStep> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
    val attachments: List<String> = emptyList(),
)

data class SubagentActivity(
    val id: String,
    val label: String,
    val status: String = "running",
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class AgentChatSession(
    val terminalAddress: String,
    val agentApp: String = "claude-code",
    val modelName: String = "claude-sonnet-4-6",
    val permissionMode: PermissionMode = PermissionMode.ASK,
    val messages: List<ChatMessage> = emptyList(),
    val pendingApproval: ApprovalPrompt? = null,
    val contextUsagePercent: Int? = null,
    val subagents: List<SubagentActivity> = emptyList(),
)

/**
 * Heuristically extracts structured chat messages, tool calls, and approval prompts
 * from live terminal screen text when viewing a coding agent in Chat Mode.
 */
object ChatSessionParser {

    private val approvalRegex = Regex(
        """(?i)(allow|approve|proceed|confirm|do you want to|run this command|accept edits).*\?\s*(\[y/n\]|\(y/n\)|1\.\s*yes|yes\s*/\s*no)?"""
    )
    private val toolLineRegex = Regex("""^[⏺●▸►]\s*(Bash|Read|Edit|Write|Grep|Glob|WebFetch|Search|Agent|Tool)\s*\((.*)\)\s*$""")
    private val promptLineRegex = Regex("""^[>❯›]\s+(.+)$""")

    fun parseFromTerminalSnapshot(
        address: String,
        lines: List<String>,
        agentApp: String = "claude-code",
        existing: AgentChatSession? = null,
    ): AgentChatSession {
        val cleanLines = lines.map { it.trimEnd() }.dropLastWhile { it.isBlank() }
        val messages = mutableListOf<ChatMessage>()
        val pendingTools = mutableListOf<ToolStep>()
        val assistantBuf = StringBuilder()
        var approval: ApprovalPrompt? = null
        var msgCounter = 0

        fun flushAssistant() {
            val body = assistantBuf.toString().trim()
            if (body.isNotEmpty() || pendingTools.isNotEmpty()) {
                messages += ChatMessage(
                    id = "$address-m-${msgCounter++}",
                    role = ChatRole.ASSISTANT,
                    text = body,
                    toolSteps = pendingTools.toList(),
                )
                assistantBuf.clear()
                pendingTools.clear()
            }
        }

        for (i in cleanLines.indices) {
            val line = cleanLines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (assistantBuf.isNotEmpty()) assistantBuf.append('\n')
                continue
            }
            val promptMatch = promptLineRegex.matchEntire(trimmed)
            if (promptMatch != null) {
                flushAssistant()
                messages += ChatMessage(
                    id = "$address-m-${msgCounter++}",
                    role = ChatRole.USER,
                    text = promptMatch.groupValues[1].trim(),
                )
                continue
            }
            val toolMatch = toolLineRegex.matchEntire(trimmed)
            if (toolMatch != null) {
                val toolName = toolMatch.groupValues[1]
                val arg = toolMatch.groupValues[2]
                pendingTools += ToolStep(
                    id = "$address-t-${pendingTools.size}",
                    toolName = toolName,
                    summary = arg,
                )
                continue
            }
            if (i >= cleanLines.size - 8 && approvalRegex.containsMatchIn(trimmed)) {
                approval = ApprovalPrompt(
                    id = "$address-approval-$i",
                    title = "Agent needs approval",
                    commandOrDetail = trimmed,
                )
            }
            assistantBuf.appendLine(line)
        }
        flushAssistant()

        return AgentChatSession(
            terminalAddress = address,
            agentApp = agentApp,
            modelName = existing?.modelName ?: defaultModelFor(agentApp),
            permissionMode = existing?.permissionMode ?: PermissionMode.ASK,
            messages = messages,
            pendingApproval = approval,
            contextUsagePercent = existing?.contextUsagePercent,
        )
    }

    fun formatAllAsTranscript(session: AgentChatSession): String = buildString {
        session.messages.forEach { msg ->
            appendLine("[${msg.role.name}]")
            if (!msg.thinking.isNullOrBlank()) {
                appendLine("<thinking>${msg.thinking}</thinking>")
            }
            msg.toolSteps.forEach { step ->
                appendLine("  * ${step.toolName}(${step.summary})")
            }
            if (msg.text.isNotBlank()) {
                appendLine(msg.text)
            }
            appendLine()
        }
    }.trim()

    private fun defaultModelFor(agentApp: String): String = when {
        agentApp.contains("codex", ignoreCase = true) -> "gpt-5-codex"
        agentApp.contains("opencode", ignoreCase = true) -> "claude-sonnet-4-6"
        else -> "claude-sonnet-4-6"
    }
}
