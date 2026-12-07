package dev.herdr.core.terminal

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unistroke gesture rune recognizer ($1 recognizer algorithm) for Draw-Rune overlay.
 * Supports built-in runes (Z=Zoom, S=Split, C=Ctrl+C, L=Clear, M=Voice Mic, V=Paste)
 * as well as user-recorded custom gesture strokes mapped to any terminal sequence or action.
 */
@Serializable
data class StrokePoint(val x: Float, val y: Float)

@Serializable
data class GestureRune(
    val id: String,
    val name: String,
    val actionLabel: String,
    val actionKey: String, // "zoom" | "split_h" | "ctrl_c" | "clear" | "mic" | "paste" | "seq:<bytes>"
    val points: List<StrokePoint>,
)

object RuneStrokeRecognizer {
    private const val SAMPLE_COUNT = 32
    private const val SQUARE_SIZE = 250.0

    data class MatchResult(
        val rune: GestureRune,
        val score: Double, // 0.0..1.0 (higher is better)
    )

    val defaultRunes: List<GestureRune> = listOf(
        GestureRune(
            id = "rune-z",
            name = "Z",
            actionLabel = "Zoom Pane",
            actionKey = "zoom",
            points = listOf(StrokePoint(0f, 0f), StrokePoint(100f, 0f), StrokePoint(0f, 100f), StrokePoint(100f, 100f)),
        ),
        GestureRune(
            id = "rune-c",
            name = "C",
            actionLabel = "Send Ctrl+C",
            actionKey = "ctrl_c",
            points = listOf(StrokePoint(100f, 0f), StrokePoint(20f, 10f), StrokePoint(0f, 50f), StrokePoint(20f, 90f), StrokePoint(100f, 100f)),
        ),
        GestureRune(
            id = "rune-l",
            name = "L",
            actionLabel = "Clear Screen (^L)",
            actionKey = "clear",
            points = listOf(StrokePoint(0f, 0f), StrokePoint(0f, 100f), StrokePoint(100f, 100f)),
        ),
        GestureRune(
            id = "rune-s",
            name = "S",
            actionLabel = "Split Pane",
            actionKey = "split_h",
            points = listOf(
                StrokePoint(100f, 0f), StrokePoint(20f, 0f), StrokePoint(0f, 30f),
                StrokePoint(50f, 50f), StrokePoint(100f, 70f), StrokePoint(80f, 100f), StrokePoint(0f, 100f),
            ),
        ),
        GestureRune(
            id = "rune-v",
            name = "V",
            actionLabel = "Paste Clipboard",
            actionKey = "paste",
            points = listOf(StrokePoint(0f, 0f), StrokePoint(50f, 100f), StrokePoint(100f, 0f)),
        ),
        GestureRune(
            id = "rune-m",
            name = "M",
            actionLabel = "Voice Dictation",
            actionKey = "mic",
            points = listOf(StrokePoint(0f, 100f), StrokePoint(0f, 0f), StrokePoint(50f, 60f), StrokePoint(100f, 0f), StrokePoint(100f, 100f)),
        ),
    )

    fun recognize(
        rawPoints: List<StrokePoint>,
        templates: List<GestureRune> = defaultRunes,
        minScore: Double = 0.58,
    ): MatchResult? {
        if (rawPoints.size < 4 || templates.isEmpty()) return null
        val candidate = normalize(rawPoints)
        var best: GestureRune? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (tmpl in templates) {
            if (tmpl.points.size < 2) continue
            val normTmpl = normalize(tmpl.points)
            val d = pathDistance(candidate, normTmpl)
            if (d < bestDist) {
                bestDist = d
                best = tmpl
            }
        }
        val winner = best ?: return null
        val halfDiag = 0.5 * sqrt(SQUARE_SIZE * SQUARE_SIZE + SQUARE_SIZE * SQUARE_SIZE)
        val score = (1.0 - (bestDist / halfDiag)).coerceIn(0.0, 1.0)
        return if (score >= minScore) MatchResult(winner, score) else null
    }

    internal fun normalize(points: List<StrokePoint>): List<StrokePoint> {
        val resampled = resample(points, SAMPLE_COUNT)
        val scaled = scaleToSquare(resampled, SQUARE_SIZE)
        return translateToOrigin(scaled)
    }

    private fun resample(input: List<StrokePoint>, n: Int): List<StrokePoint> {
        val pts = input.toMutableList()
        val totalLen = pathLength(pts)
        if (totalLen < 1e-4) return List(n) { pts.first() }
        val interval = totalLen / (n - 1)
        var accum = 0.0
        val out = mutableListOf(pts.first())
        var i = 1
        while (i < pts.size) {
            val d = dist(pts[i - 1], pts[i])
            if (accum + d >= interval && d > 1e-6) {
                val t = ((interval - accum) / d).toFloat()
                val nx = pts[i - 1].x + t * (pts[i].x - pts[i - 1].x)
                val ny = pts[i - 1].y + t * (pts[i].y - pts[i - 1].y)
                val q = StrokePoint(nx, ny)
                out += q
                pts.add(i, q)
                accum = 0.0
            } else {
                accum += d
            }
            i++
        }
        while (out.size < n) out += pts.last()
        return out.take(n)
    }

    private fun scaleToSquare(pts: List<StrokePoint>, size: Double): List<StrokePoint> {
        val minX = pts.minOf { it.x }
        val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }
        val maxY = pts.maxOf { it.y }
        val w = (maxX - minX).coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        val scale = (size / maxOf(w, h)).toFloat()
        return pts.map { StrokePoint((it.x - minX) * scale, (it.y - minY) * scale) }
    }

    private fun translateToOrigin(pts: List<StrokePoint>): List<StrokePoint> {
        val cx = pts.map { it.x }.average().toFloat()
        val cy = pts.map { it.y }.average().toFloat()
        return pts.map { StrokePoint(it.x - cx, it.y - cy) }
    }

    private fun pathLength(pts: List<StrokePoint>): Double {
        var sum = 0.0
        for (i in 1 until pts.size) sum += dist(pts[i - 1], pts[i])
        return sum
    }

    private fun pathDistance(a: List<StrokePoint>, b: List<StrokePoint>): Double {
        val n = minOf(a.size, b.size)
        if (n == 0) return Double.POSITIVE_INFINITY
        var sum = 0.0
        for (i in 0 until n) sum += dist(a[i], b[i])
        return sum / n
    }

    private fun dist(a: StrokePoint, b: StrokePoint): Double =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}
