package dev.herdr.core.herdr

/**
 * Parses `git status --porcelain` and `git diff` unified diffs for the native Git Diff Viewer
 * (aligned with Herdr Changes mod).
 */
object DiffParser {

    enum class LineKind { CONTEXT, ADDED, REMOVED, HUNK_HEADER, META }

    data class DiffLine(
        val kind: LineKind,
        val text: String,
        val oldLineNumber: Int? = null,
        val newLineNumber: Int? = null,
    )

    data class DiffHunk(
        val header: String,
        val lines: List<DiffLine>,
    )

    data class FileDiff(
        val path: String,
        val status: String, // M, A, D, R
        val additions: Int,
        val deletions: Int,
        val hunks: List<DiffHunk>,
    )

    private val hunkHeaderRegex = Regex("""^@@\s*-(\d+)(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s*@@(.*)$""")

    fun parseUnifiedDiff(rawDiff: String): List<FileDiff> {
        if (rawDiff.isBlank()) return emptyList()
        val files = mutableListOf<FileDiff>()
        var currentPath: String? = null
        var currentStatus = "M"
        var additions = 0
        var deletions = 0
        val currentHunks = mutableListOf<DiffHunk>()
        var currentHunkHeader: String? = null
        var currentHunkLines = mutableListOf<DiffLine>()
        var oldLine = 0
        var newLine = 0

        fun flushHunk() {
            currentHunkHeader?.let { hdr ->
                currentHunks += DiffHunk(hdr, currentHunkLines.toList())
                currentHunkHeader = null
                currentHunkLines = mutableListOf()
            }
        }

        fun flushFile() {
            flushHunk()
            currentPath?.let { path ->
                files += FileDiff(
                    path = path,
                    status = currentStatus,
                    additions = additions,
                    deletions = deletions,
                    hunks = currentHunks.toList(),
                )
            }
            currentPath = null
            currentStatus = "M"
            additions = 0
            deletions = 0
            currentHunks.clear()
        }

        rawDiff.lineSequence().forEach { line ->
            when {
                line.startsWith("diff --git ") -> {
                    flushFile()
                    val parts = line.removePrefix("diff --git ").split(' ')
                    currentPath = parts.lastOrNull()?.removePrefix("b/") ?: "unknown"
                }
                line.startsWith("new file mode ") -> currentStatus = "A"
                line.startsWith("deleted file mode ") -> currentStatus = "D"
                line.startsWith("rename to ") -> {
                    currentStatus = "R"
                    currentPath = line.removePrefix("rename to ").trim()
                }
                line.startsWith("+++ b/") -> {
                    currentPath = line.removePrefix("+++ b/").trim()
                }
                line.startsWith("@@ ") -> {
                    flushHunk()
                    currentHunkHeader = line
                    val m = hunkHeaderRegex.matchEntire(line)
                    oldLine = m?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    newLine = m?.groupValues?.get(2)?.toIntOrNull() ?: 1
                }
                currentHunkHeader != null -> {
                    when {
                        line.startsWith("+") -> {
                            additions++
                            currentHunkLines += DiffLine(LineKind.ADDED, line.drop(1), null, newLine++)
                        }
                        line.startsWith("-") -> {
                            deletions++
                            currentHunkLines += DiffLine(LineKind.REMOVED, line.drop(1), oldLine++, null)
                        }
                        line.startsWith("\\") -> {
                            currentHunkLines += DiffLine(LineKind.META, line)
                        }
                        else -> {
                            val text = if (line.startsWith(" ")) line.drop(1) else line
                            currentHunkLines += DiffLine(LineKind.CONTEXT, text, oldLine++, newLine++)
                        }
                    }
                }
            }
        }
        flushFile()
        return files
    }
}
