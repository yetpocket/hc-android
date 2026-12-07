package dev.herdr.android.security

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import dev.herdr.android.R
import dev.herdr.core.terminal.TerminalTheme
import dev.herdr.core.terminal.VtEmulator
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the current terminal [VtEmulator.ScreenSnapshot] into a high-DPI PNG image
 * and launches Android's share sheet via [FileProvider].
 */
object TerminalScreenshotExporter {

    fun captureAndShare(
        context: Context,
        snapshot: VtEmulator.ScreenSnapshot,
        theme: TerminalTheme,
        customFontPath: String? = null,
    ): Result<File> = runCatching {
        val typeface = customFontPath?.takeIf { File(it).exists() }?.let {
            runCatching { Typeface.createFromFile(it) }.getOrNull()
        } ?: ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular) ?: Typeface.MONOSPACE

        val textSize = 28f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
        }
        val cellW = paint.measureText("M").coerceAtLeast(14f)
        val fm = paint.fontMetrics
        val cellH = (fm.descent - fm.ascent) * 1.2f
        val pad = 28f

        val bmpW = (snapshot.cols * cellW + pad * 2).toInt().coerceIn(320, 4096)
        val bmpH = (snapshot.rows * cellH + pad * 2).toInt().coerceIn(200, 4096)
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(theme.background.toInt())

        val bgPaint = Paint()
        for (r in snapshot.visibleRows.indices) {
            val row = snapshot.visibleRows[r]
            val yTop = pad + r * cellH
            val yBase = yTop - fm.ascent
            for (c in row.cells.indices) {
                val cell = row.cells[c]
                if ((cell.style and VtEmulator.STYLE_WIDE_TAIL) != 0) continue
                val span = if ((cell.style and VtEmulator.STYLE_WIDE_LEAD) != 0) 2 else 1
                val x = pad + c * cellW
                var fg = theme.resolveColor(cell.fg, true).toInt()
                var bg = theme.resolveColor(cell.bg, false).toInt()
                if ((cell.style and VtEmulator.STYLE_INVERSE) != 0) {
                    val t = fg; fg = bg; bg = t
                }
                if (bg != theme.background.toInt()) {
                    bgPaint.color = bg
                    canvas.drawRect(x, yTop, x + cellW * span, yTop + cellH, bgPaint)
                }
                if (cell.codePoint != ' '.code && cell.codePoint != 0) {
                    paint.color = fg
                    paint.isFakeBoldText = (cell.style and VtEmulator.STYLE_BOLD) != 0
                    paint.isUnderlineText = (cell.style and VtEmulator.STYLE_UNDERLINE) != 0 || cell.hyperlink != null
                    canvas.drawText(String(Character.toChars(cell.codePoint)), x, yBase, paint)
                }
            }
        }

        val dir = File(context.cacheDir, "screenshots").apply { mkdirs() }
        val file = File(dir, "herdr-terminal-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Terminal Screenshot").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        file
    }
}
