package io.github.nghorbani.ledbadge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.DeviceFacts

/** The badge's visible window: 44 columns of 11 lights. */
private const val VISIBLE_COLUMNS = DeviceFacts.VISIBLE_COLUMNS

/** How a preview moves: a strip scrolling through, frames in turn, or one still frame. */
sealed interface PreviewMotion {
    data class Scroll(val columnsPerSecond: Double) : PreviewMotion

    data class Frames(val framesPerSecond: Double) : PreviewMotion

    data object Still : PreviewMotion
}

/** Which 44 columns of [strip] the badge shows at [elapsedMs] for [motion]. */
fun visibleStart(strip: Bitmap1, motion: PreviewMotion, elapsedMs: Long): Int {
    val centred = (BadgeLimits.FRAME_WIDTH - VISIBLE_COLUMNS) / 2
    return when (motion) {
        // The strip enters from the right edge and leaves at the left, then starts again.
        is PreviewMotion.Scroll -> {
            val cycle = strip.width + VISIBLE_COLUMNS
            ((elapsedMs * motion.columnsPerSecond / 1000).toLong() % cycle).toInt() - VISIBLE_COLUMNS
        }
        is PreviewMotion.Frames -> {
            val frames = (strip.width / BadgeLimits.FRAME_WIDTH).coerceAtLeast(1)
            ((elapsedMs * motion.framesPerSecond / 1000).toLong() % frames).toInt() * BadgeLimits.FRAME_WIDTH + centred
        }
        PreviewMotion.Still -> if (strip.width <= BadgeLimits.FRAME_WIDTH) centred else 0
    }
}

/**
 * The large LED preview of one bank on a dark panel, whatever the app's theme. The strip is kept
 * at one pixel per light, and only the 44 visible columns are drawn each frame.
 */
@Composable
fun LedPreview(strip: Bitmap1?, motion: PreviewMotion, description: String, modifier: Modifier = Modifier) {
    var elapsed by remember(strip, motion) { mutableLongStateOf(0L) }
    if (strip != null && motion != PreviewMotion.Still) {
        LaunchedEffect(strip, motion) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { elapsed = (it - start) / 1_000_000 }
        }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(VISIBLE_COLUMNS / 11f * 0.9f)
            .background(PANEL, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .semantics { contentDescription = description },
    ) {
        val pitch = minOf(size.width / VISIBLE_COLUMNS, size.height / Bitmap1.HEIGHT)
        val radius = pitch * 0.38f
        val left = (size.width - pitch * VISIBLE_COLUMNS) / 2
        val top = (size.height - pitch * Bitmap1.HEIGHT) / 2
        val first = strip?.let { visibleStart(it, motion, elapsed) } ?: 0
        for (y in 0 until Bitmap1.HEIGHT) {
            for (c in 0 until VISIBLE_COLUMNS) {
                val x = first + c
                val lit = strip != null && x in 0 until strip.width && strip[x, y]
                drawCircle(if (lit) LED_ON else LED_OFF, radius, Offset(left + pitch * (c + 0.5f), top + pitch * (y + 0.5f)))
            }
        }
    }
}

private val PANEL = Color(0xFF111111)
/** A lit LED, as `preview.py` draws it; the emoji bar's drawings use it too. */
internal val LED_ON = Color(255, 45, 25)
private val LED_OFF = Color(255 / 7, 45 / 7, 25 / 7)
