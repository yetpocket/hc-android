package dev.herdr.core.terminal

import kotlinx.serialization.Serializable

/**
 * Voice dictation post-processor for Herdr Android:
 * - Case-insensitive whole-word replacement rules applied in order
 *   (e.g., "herder" -> "herdr" while leaving "herderd" untouched).
 * - Maintains transcription history for quick re-send.
 */
@Serializable
data class DictationReplacement(
    val id: String,
    val spoken: String,
    val replacement: String,
    val enabled: Boolean = true,
)

@Serializable
data class TranscriptionRecord(
    val id: String,
    val rawText: String,
    val finalText: String,
    val timestampMs: Long,
    val targetTerminal: String? = null,
)

object DictationEngine {

    val defaultReplacements: List<DictationReplacement> = listOf(
        DictationReplacement("r1", "herder", "herdr"),
        DictationReplacement("r2", "header core", "herdr-core"),
        DictationReplacement("r3", "t-mux", "tmux"),
        DictationReplacement("r4", "tea mux", "tmux"),
        DictationReplacement("r5", "clod", "Claude"),
        DictationReplacement("r6", "code x", "Codex"),
        DictationReplacement("r7", "get status", "git status"),
        DictationReplacement("r8", "get diff", "git diff"),
        DictationReplacement("r9", "mosh", "mosh"),
    )

    /**
     * Applies enabled rules in order using case-insensitive whole-word matching.
     */
    fun applyReplacements(input: String, rules: List<DictationReplacement>): String {
        var result = input.trim()
        for (rule in rules) {
            if (!rule.enabled || rule.spoken.isBlank()) continue
            val escaped = Regex.escape(rule.spoken.trim())
            val regex = Regex("""(?i)(?<![A-Za-z0-9_])$escaped(?![A-Za-z0-9_])""")
            result = regex.replace(result) { rule.replacement }
        }
        return result
    }
}
