package io.github.nghorbani.ledbadge.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Bitmap1
import kotlin.math.roundToInt

/** The heart the launcher icon shows too, 7 lights wide. */
private val HEART = listOf(".##.##.", "#######", "#######", ".#####.", "..###..", "...#...")

/** The badge's case, darker than the lights' panel so the two read apart. */
private val CASE = Color(0xFF1A1512)

/**
 * The badge as a small picture: its case with a lit heart and the button on the top edge. With
 * [highlightButton] the button takes the accent colour (the step after a send); with [cable] an
 * OTG cable leaves the right end (the send bar before the badge is plugged in). Decorative: the
 * text next to it says the same.
 */
@Composable
fun BadgeDrawing(modifier: Modifier = Modifier, highlightButton: Boolean = false, cable: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    val wire = MaterialTheme.colorScheme.outline
    Canvas(modifier) {
        val buttonHeight = size.height * 0.12f
        val top = buttonHeight
        val caseHeight = size.height - top
        val caseWidth = if (cable) size.width * 0.72f else size.width
        if (cable) {
            val y = top + caseHeight / 2
            val plug = caseHeight * 0.3f
            drawLine(wire, Offset(caseWidth, y), Offset(size.width - plug, y), strokeWidth = caseHeight * 0.1f, cap = StrokeCap.Round)
            drawRoundRect(wire, Offset(size.width - plug, y - plug / 2), Size(plug, plug), CornerRadius(plug * 0.2f))
        }
        // The button sits behind the case's top edge, so only its upper half shows.
        val buttonWidth = caseWidth * 0.12f
        val buttonLeft = caseWidth * 0.76f
        if (highlightButton) drawCircle(accent.copy(alpha = 0.3f), buttonWidth, Offset(buttonLeft + buttonWidth / 2, top))
        drawRoundRect(
            if (highlightButton) accent else CASE,
            Offset(buttonLeft, 0f),
            Size(buttonWidth, buttonHeight * 2),
            CornerRadius(buttonHeight * 0.6f),
        )
        drawRoundRect(CASE, Offset(0f, top), Size(caseWidth, caseHeight), CornerRadius(caseHeight * 0.18f))
        // Half the badge's lights in each direction: enough to read as the badge at this size.
        val cols = 22
        val rows = HEART.size
        val pad = caseHeight * 0.16f
        val pitch = minOf((caseWidth - 2 * pad) / cols, (caseHeight - 2 * pad) / rows)
        val left = (caseWidth - pitch * cols) / 2
        val y0 = top + (caseHeight - pitch * rows) / 2
        val heartLeft = (cols - HEART[0].length) / 2
        for (r in 0 until rows) for (c in 0 until cols) {
            val lit = HEART[r].getOrNull(c - heartLeft) == '#'
            drawCircle(if (lit) LED_ON else LED_OFF, pitch * 0.36f, Offset(left + pitch * (c + 0.5f), y0 + pitch * (r + 0.5f)))
        }
    }
}

/**
 * A still thumbnail of a bank: [columns] columns of [bitmap] as lights on the dark panel, from the
 * start of a scrolling strip, or from the middle of the first frame when [centred]. Decorative:
 * the row around it says what the bank holds.
 */
@Composable
fun LedThumbnail(bitmap: Bitmap1?, columns: Int, centred: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.background(PANEL, RoundedCornerShape(6.dp)).padding(3.dp)) {
        val pitch = minOf(size.width / columns, size.height / Bitmap1.HEIGHT)
        val left = (size.width - pitch * columns) / 2
        val top = (size.height - pitch * Bitmap1.HEIGHT) / 2
        val start = if (centred && bitmap != null) (minOf(bitmap.width, BadgeLimits.FRAME_WIDTH) - columns) / 2 else 0
        for (y in 0 until Bitmap1.HEIGHT) for (c in 0 until columns) {
            val x = start + c
            val lit = bitmap != null && x in 0 until bitmap.width && bitmap[x, y]
            drawCircle(if (lit) LED_ON else LED_OFF, pitch * 0.38f, Offset(left + pitch * (c + 0.5f), top + pitch * (y + 0.5f)))
        }
    }
}

/**
 * Progress as a row of the badge's lights on its dark panel: [fraction] of them lit, or, while
 * the length is not known yet ([fraction] null), one light running along the row.
 */
@Composable
fun LedDotBar(fraction: Float?, modifier: Modifier = Modifier) {
    val running = if (fraction == null) {
        val transition = rememberInfiniteTransition(label = "lights")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = LinearEasing)), label = "light").value
    } else {
        0f
    }
    Canvas(modifier.fillMaxWidth().height(20.dp).background(PANEL, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        val pitch = size.height
        val count = (size.width / pitch).toInt().coerceAtLeast(1)
        val left = (size.width - pitch * count) / 2
        val lit = fraction?.let { (it.coerceIn(0f, 1f) * count).roundToInt() }
        val runner = (running * count).toInt().coerceAtMost(count - 1)
        for (i in 0 until count) {
            val on = if (lit != null) i < lit else i == runner
            drawCircle(if (on) LED_ON else LED_OFF, pitch * 0.36f, Offset(left + pitch * (i + 0.5f), size.height / 2))
        }
    }
}
