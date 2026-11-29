package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.Bitmap1
import org.junit.Assert.assertEquals
import org.junit.Test

class LedPreviewTest {
    @Test
    fun aScrollingStripEntersFromTheRightAndStartsAgain() {
        val strip = Bitmap1(100)
        val scroll = PreviewMotion.Scroll(columnsPerSecond = 10.0)
        assertEquals(-44, visibleStart(strip, scroll, elapsedMs = 0))
        assertEquals(-34, visibleStart(strip, scroll, elapsedMs = 1000))
        assertEquals(99, visibleStart(strip, scroll, elapsedMs = 14_300)) // last column at the left edge
        assertEquals(-44, visibleStart(strip, scroll, elapsedMs = 14_400)) // 144 columns later: again
    }

    @Test
    fun framesStepInTurnAndShowTheMiddle44Columns() {
        val strip = Bitmap1(3 * 48)
        val frames = PreviewMotion.Frames(framesPerSecond = 2.0)
        assertEquals(2, visibleStart(strip, frames, elapsedMs = 0))
        assertEquals(50, visibleStart(strip, frames, elapsedMs = 500))
        assertEquals(98, visibleStart(strip, frames, elapsedMs = 1000))
        assertEquals(2, visibleStart(strip, frames, elapsedMs = 1500))
    }

    @Test
    fun aStillFrameShowsItsMiddleAndWideContentItsStart() {
        assertEquals(2, visibleStart(Bitmap1(48), PreviewMotion.Still, elapsedMs = 9999))
        assertEquals(0, visibleStart(Bitmap1(90), PreviewMotion.Still, elapsedMs = 9999))
    }
}
