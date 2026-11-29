package io.github.nghorbani.ledbadge.ui

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.R
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.BankMode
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
 * Which columns the preview shows: [visibleStart] while it runs or after it ran. A scrolling strip
 * that is paused before it ran (with "Remove animations" on, or after an edit while paused) would
 * sit just off the right edge, so it shows from its start instead.
 */
fun shownStart(strip: Bitmap1, motion: PreviewMotion, elapsedMs: Long, playing: Boolean): Int =
    if (!playing && elapsedMs == 0L && motion is PreviewMotion.Scroll) 0 else visibleStart(strip, motion, elapsedMs)

/**
 * The first of [columns] columns a bank row's still thumbnail of a [width] wide bank in [mode] shows,
 * as the preview first shows it: a scrolling strip from its start, the middle of an animation's first
 * frame, a still message in the middle of its frame or, wider than a frame, from its start.
 */
fun thumbnailStart(width: Int, columns: Int, mode: Int): Int = when {
    mode in BankMode.SCROLL -> 0
    mode == BankMode.ANIMATION -> (BadgeLimits.FRAME_WIDTH - columns) / 2
    width <= BadgeLimits.FRAME_WIDTH -> (width - columns) / 2
    else -> 0
}

/**
 * The large LED preview of one bank on a dark panel, whatever the app's theme. The strip is kept
 * at one pixel per light, and only the 44 visible columns are drawn each frame. A moving bank runs
 * while [playing]; its position survives a rotation and starts over when the content changes.
 */
@Composable
fun LedPreview(strip: Bitmap1?, motion: PreviewMotion, description: String, playing: Boolean, modifier: Modifier = Modifier) {
    val moving = strip != null && motion != PreviewMotion.Still
    // The saved position belongs to this content: restored after a rotation, or when the open bank's
    // row comes back into the list, it holds only if the strip and its motion are still the same.
    var elapsed by rememberSaveable(strip, motion, key = "preview ${strip?.hashCode()} $motion") { mutableLongStateOf(0L) }
    if (moving && playing) {
        LaunchedEffect(strip, motion) {
            // A pause keeps the time shown, so Play goes on from there.
            val start = withFrameNanos { it } - elapsed * 1_000_000
            while (true) withFrameNanos { elapsed = (it - start) / 1_000_000 }
        }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(VISIBLE_COLUMNS / 11f * 0.9f)
            .background(PANEL, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag(PREVIEW)
            .semantics { contentDescription = description },
    ) {
        val pitch = minOf(size.width / VISIBLE_COLUMNS, size.height / Bitmap1.HEIGHT)
        val radius = pitch * 0.38f
        val left = (size.width - pitch * VISIBLE_COLUMNS) / 2
        val top = (size.height - pitch * Bitmap1.HEIGHT) / 2
        val first = strip?.let { shownStart(it, motion, elapsed, playing) } ?: 0
        for (y in 0 until Bitmap1.HEIGHT) {
            for (c in 0 until VISIBLE_COLUMNS) {
                val x = first + c
                val lit = strip != null && x in 0 until strip.width && strip[x, y]
                drawCircle(if (lit) LED_ON else LED_OFF, radius, Offset(left + pitch * (c + 0.5f), top + pitch * (y + 0.5f)))
            }
        }
    }
}

/** The large preview, for tests. */
internal const val PREVIEW = "preview"

/** Play and pause for the large preview; it sits beside the panel, so it never covers a light. */
@Composable
fun PreviewPlayButton(playing: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (playing) R.string.preview_pause else R.string.preview_play)
    Box(
        Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PlayPause(playing) }
}

/** The phone's "Remove animations" (animator duration scale 0), read anew each time it is called. */
@Composable
fun systemReducedMotion(): () -> Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f } }
}

/** Two bars while it plays (tap to pause), a triangle while paused (tap to play). */
@Composable
private fun PlayPause(playing: Boolean) {
    Canvas(Modifier.size(28.dp).background(PANEL.copy(alpha = 0.85f), CircleShape)) {
        val mark = Color.White.copy(alpha = 0.8f)
        val s = size.minDimension
        if (playing) {
            drawRect(mark, Offset(s * 0.34f, s * 0.3f), Size(s * 0.11f, s * 0.4f))
            drawRect(mark, Offset(s * 0.55f, s * 0.3f), Size(s * 0.11f, s * 0.4f))
        } else {
            val triangle = Path().apply {
                moveTo(s * 0.38f, s * 0.28f)
                lineTo(s * 0.72f, s * 0.5f)
                lineTo(s * 0.38f, s * 0.72f)
                close()
            }
            drawPath(triangle, mark)
        }
    }
}

/** The lights' panel: near black in both themes. */
internal val PANEL = Color(0xFF111111)
/** A lit LED, as `preview.py` draws it; the emoji bar's drawings use it too. */
internal val LED_ON = Color(255, 45, 25)
internal val LED_OFF = Color(255 / 7, 45 / 7, 25 / 7)
