package io.github.nghorbani.ledbadge.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import kotlin.math.ceil

/** Turns pixels drawn at [scale] times the LED size into lit LEDs. */
object LedThreshold {
    /**
     * [pixels] is a [width] x [height] ARGB image in which every LED is a [scale] x [scale] block.
     * An LED is lit when at least half of its block is ink: opaque enough and not dark, so the dark
     * strokes inside a colour emoji (eyes, a mouth) stay unlit and the shape still reads. The top
     * LED row lands on display row [top]; rows below the badge are cut, and so are empty columns at
     * both ends. Null when nothing is lit.
     */
    fun toLeds(pixels: IntArray, width: Int, height: Int, scale: Int, top: Int): Bitmap1? {
        val cols = width / scale
        val rows = height / scale
        val lit = Array(rows) { r -> BooleanArray(cols) { c -> inkCount(pixels, width, c * scale, r * scale, scale) * 2 >= scale * scale } }
        val used = (0 until cols).filter { c -> lit.any { it[c] } }
        if (used.isEmpty()) return null
        val first = used.first()
        val out = Bitmap1(used.last() - first + 1)
        for (r in 0 until rows) {
            val y = top + r
            if (y !in 0 until Bitmap1.HEIGHT) continue
            for (c in first..used.last()) if (lit[r][c]) out[c - first, y] = true
        }
        return out
    }

    private fun inkCount(pixels: IntArray, width: Int, x0: Int, y0: Int, scale: Int): Int {
        var n = 0
        for (y in y0 until y0 + scale) for (x in x0 until x0 + scale) if (isInk(pixels[y * width + x])) n++
        return n
    }

    private fun isInk(argb: Int): Boolean {
        val alpha = argb ushr 24
        val luminance = 0.299 * (argb shr 16 and 0xFF) + 0.587 * (argb shr 8 and 0xFF) + 0.114 * (argb and 0xFF)
        return alpha >= 128 && luminance >= 90
    }
}

/**
 * Draws a character the badge font and the emoji drawings lack with the phone's own font: letters
 * on rows 1 to 9, emoji on all 11 rows. The result may look rough, and the editor says so.
 */
class PaintGlyphRasterizer : GlyphRasterizer {
    override fun rasterize(cluster: String, emoji: Boolean): Bitmap1? {
        val leds = if (emoji) Bitmap1.HEIGHT else LETTER_ROWS
        val height = leds * SCALE
        // A new Paint per call: the layout draws on more than one thread.
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = height.toFloat()
        }
        // Size the font so its full height (ascent to descent) fills the rows.
        val unscaled = paint.fontMetrics
        paint.textSize = paint.textSize * height / (unscaled.descent - unscaled.ascent)
        // A cluster wider than the limit is drawn smaller until it fits, never cut off.
        val measured = paint.measureText(cluster)
        if (measured > MAX_LEDS_WIDE * SCALE) paint.textSize = paint.textSize * MAX_LEDS_WIDE * SCALE / measured
        val width = ceil(paint.measureText(cluster)).toInt().coerceIn(1, MAX_LEDS_WIDE * SCALE)
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).drawText(cluster, 0f, -paint.fontMetrics.ascent, paint)
        val pixels = IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
        bitmap.recycle()
        return LedThreshold.toLeds(pixels, width, height, SCALE, top = if (emoji) 0 else 1)
    }

    private companion object {
        const val SCALE = 4
        const val LETTER_ROWS = 9
        const val MAX_LEDS_WIDE = 32
    }
}
