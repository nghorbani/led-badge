package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.Bitmap1
import org.junit.Assert.assertEquals
import org.junit.Test

class LedPreviewTest {
    @Test
    fun aPausedScrollThatHasNotRunShowsTheStripFromItsStart() {
        val strip = Bitmap1(100)
        val scroll = PreviewMotion.Scroll(columnsPerSecond = 10.0)
        assertEquals(0, shownStart(strip, scroll, elapsedMs = 0, playing = false))
        // Running, or paused after it ran, it shows where the scroll is.
        assertEquals(visibleStart(strip, scroll, 0), shownStart(strip, scroll, elapsedMs = 0, playing = true))
        assertEquals(visibleStart(strip, scroll, 2_500), shownStart(strip, scroll, elapsedMs = 2_500, playing = false))
        val frames = PreviewMotion.Frames(framesPerSecond = 2.0)
        assertEquals(visibleStart(Bitmap1(96), frames, 0), shownStart(Bitmap1(96), frames, elapsedMs = 0, playing = false))
    }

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

    @Test
    fun aThumbnailShowsWhatThePreviewShowsFirst() {
        assertEquals(0, thumbnailStart(width = 200, columns = 30, mode = BankMode.SCROLL_LEFT)) // the strip's start
        assertEquals(9, thumbnailStart(width = 96, columns = 30, mode = BankMode.ANIMATION)) // the middle of frame 1
        assertEquals(9, thumbnailStart(width = 48, columns = 30, mode = BankMode.LASER)) // the middle of the frame
        assertEquals(0, thumbnailStart(width = 90, columns = 30, mode = BankMode.STILL)) // wider than a frame: its start
    }
}
