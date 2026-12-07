package dev.herdr.core.herdr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Parses real Claude Code (`~/.claude/projects/<slug>/<id>.jsonl`) and Codex
 * (`~/.codex/sessions/<date>/<id>.jsonl`) JSONL transcripts fetched from the remote host
 * into structured [AgentChatSession] objects including thinking blocks, tool steps,
 * token/context percentage, and active subagent pulse timelines.
 */
object JsonlSessionReader {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Shell snippet executed via `herdr-core` `machine.exec` or SSH exec to locate
     * and tail the most recent Claude Code or Codex JSONL session log for [cwd].
     */
    fun buildLocateLatestJsonlCommand(cwd: String): String {
        val slug = cwd.trim().replace('/', '-').replace('_', '-')
            .replace(Regex("[^A-Za-z0-9._-]"), "")
        return """
            f=""
            if [ -n "$slug" ] && [ -d "${'$'}HOME/.claude/projects/$slug" ]; then
              f=$(ls -t "${'$'}HOME/.claude/projects/$slug"/*.jsonl 2>/dev/null | head -n 1)
            fi
            if [ -z "${'$'}f" ] && [ -d "${'$'}HOME/.claude/projects" ]; then
              f=$(find "${'$'}HOME/.claude/projects" -maxdepth 2 -name '*.jsonl' -printf '%T@ %p\n' 2>/dev/null | sort -rn | head -n 1 | cut -d' ' -f2-)
            fi
            if [ -z "${'$'}f" ] && [ -d "${'$'}HOME/.codex/sessions" ]; then
              f=$(find "${'$'}HOME/.codex/sessions" -name '*.jsonl' -printf '%T@ %p\n' 2>/dev/null | sort -rn | head -n 1 | cut -d' ' -f2-)
            fi
            if [ -n "${'$'}f" ] && [ -f "${'$'}f" ]; then
              tail -n 160 "${'$'}f"
            fi
        """.trimIndent()
    }

    fun parseJsonlTranscript(
        address: String,
        jsonl: String,
        agentApp: String = "claude-code",
        existing: AgentChatSession? = null,
    ): AgentChatSession? {
        if (jsonl.isBlank()) return null
        val messages = mutableListOf<ChatMessage>()
        val subagents = mutableListOf<SubagentActivity>()
        var modelName = existing?.modelName ?: "claude-sonnet-4-6"
        var lastInputTokens = 0
        var counter = 0

        jsonl.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || !line.startsWith("{")) return@forEach
            val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEach

            val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val msgObj = (obj["message"] as? JsonObject) ?: obj
            val roleStr = msgObj["role"]?.jsonPrimitive?.contentOrNull ?: type
            msgObj["model"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { modelName = it }

            val usage = msgObj["usage"] as? JsonObject
            val inTok = usage?.get("input_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val cacheRead = usage?.get("cache_read_input_tokens")?.jsonPrimitive?.intOrNull ?: 0
            if (inTok + cacheRead > 0) lastInputTokens = inTok + cacheRead

            val contentEl = msgObj["content"] ?: obj["text"] ?: return@forEach
            val textBuf = StringBuilder()
            val thinkingBuf = StringBuilder()
            val tools = mutableListOf<ToolStep>()

            when (contentEl) {
                is JsonArray -> {
                    contentEl.forEach { blockEl ->
                        val block = blockEl as? JsonObject ?: return@forEach
                        when (block["type"]?.jsonPrimitive?.contentOrNull) {
                            "text", "output_text", "input_text" -> {
                                block["text"]?.jsonPrimitive?.contentOrNull?.let { textBuf.appendLine(it) }
                            }
                            "thinking" -> {
                                block["thinking"]?.jsonPrimitive?.contentOrNull?.let { thinkingBuf.appendLine(it) }
                            }
                            "tool_use", "function_call" -> {
                                val tName = block["name"]?.jsonPrimitive?.contentOrNull ?: "Tool"
                                val inputSummary = (block["input"] ?: block["arguments"])?.toString()?.take(120).orEmpty()
                                val tId = block["id"]?.jsonPrimitive?.contentOrNull ?: "t-${counter++}"
                                tools += ToolStep(id = tId, toolName = tName, summary = inputSummary)
                                if (tName.equals("Agent", true) || tName.equals("Task", true)) {
                                    subagents += SubagentActivity(
                                        id = tId,
                                        label = inputSummary.take(48).ifBlank { "subagent" },
                                        status = "running",
                                        updatedAtMs = System.currentTimeMillis(),
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    contentEl.jsonPrimitive.contentOrNull?.let { textBuf.append(it) }
                }
            }

            val body = textBuf.toString().trim()
            val thinking = thinkingBuf.toString().trim().takeIf { it.isNotEmpty() }
            if (body.isEmpty() && thinking == null && tools.isEmpty()) return@forEach

            val role = when (roleStr.lowercase()) {
                "user" -> ChatRole.USER
                "assistant" -> ChatRole.ASSISTANT
                "system" -> ChatRole.SYSTEM
                else -> return@forEach
            }

            messages += ChatMessage(
                id = obj["uuid"]?.jsonPrimitive?.contentOrNull ?: "$address-jsonl-${counter++}",
                role = role,
                text = body,
                thinking = thinking,
                toolSteps = tools,
                timestampMs = obj["timestamp"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
            )
        }

        if (messages.isEmpty()) return null
        val ctxPercent = if (lastInputTokens > 0) ((lastInputTokens * 100) / 200_000).coerceIn(1, 100) else existing?.contextUsagePercent

        return AgentChatSession(
            terminalAddress = address,
            agentApp = agentApp,
            modelName = modelName,
            permissionMode = existing?.permissionMode ?: PermissionMode.ASK,
            messages = messages.takeLast(80),
            pendingApproval = existing?.pendingApproval,
            contextUsagePercent = ctxPercent,
            subagents = subagents.takeLast(6),
        )
    }
}
