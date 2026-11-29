package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelCanvasTest {
    private fun canvas(vararg rows: String) = PixelCanvas(Bitmap1.fromRows(rows.toList() + List(11 - rows.size) { ".".repeat(rows[0].length) }))

    private fun PixelCanvas.top(n: Int = 2) = image.rows().take(n)

    @Test
    fun aNewCanvasIsDarkAndHasNothingToUndo() {
        val blank = PixelCanvas()
        assertEquals(PixelCanvas.NEW_WIDTH, blank.image.width)
        assertTrue(blank.image.rows().all { row -> row.all { it == '.' } })
        assertFalse(blank.canUndo)
        assertFalse(blank.canRedo)
    }

    @Test
    fun aStrokeLightsAndDarkensCellsAndUndoesAsOneStep() {
        val start = canvas("....", "....")
        val drawn = start.begin().paint(0, 0, true).paint(1, 0, true).paint(1, 1, true).paint(1, 0, false)
        assertEquals(listOf("#...", ".#.."), drawn.top())
        assertTrue(drawn.canUndo)
        val undone = drawn.undo()
        assertEquals(listOf("....", "...."), undone.top())
        assertTrue(undone.canRedo)
        assertEquals(listOf("#...", ".#.."), undone.redo().top())
    }

    @Test
    fun aFastStrokeLightsEveryCellBetweenTwoTouches() {
        val start = canvas("......", "......", "......")
        assertEquals(listOf("#####.", "......"), start.begin().line(0, 0, 4, 0, true).top())
        assertEquals(listOf("#.....", ".##...", "...##."), start.begin().line(0, 0, 4, 2, true).top(3)) // no gaps
        assertEquals(listOf("#.....", "#.....", "#....."), start.begin().line(0, 2, 0, 0, true).top(3))
        // A line that runs off the grid lights what is on it.
        assertEquals(listOf("....##"), start.begin().line(4, 0, 9, 0, true).top(1))
    }

    @Test
    fun paintingOutsideTheGridOrWithoutAChangeKeepsTheCanvas() {
        val start = canvas("#...").begin()
        assertSame(start, start.paint(-1, 0, true))
        assertSame(start, start.paint(4, 0, true))
        assertSame(start, start.paint(0, 11, true))
        assertSame(start, start.paint(0, 0, true)) // already lit
    }

    @Test
    fun theToolsShiftMirrorAndInvertAndEachUndoes() {
        val start = canvas("##..", "#...")
        assertEquals(listOf(".##.", ".#.."), start.shift(dx = 1, dy = 0).top())
        assertEquals(listOf("#...", "...."), start.shift(dx = -1, dy = 0).top()) // lights off the edge are lost
        assertEquals(listOf("....", "##.."), start.shift(dx = 0, dy = 1).top())
        assertEquals(listOf("..##", "...#"), start.mirror().top())
        assertEquals(listOf("..##", ".###"), start.invert().top())
        assertEquals(listOf("##..", "#..."), start.invert().undo().top())
    }

    @Test
    fun theWidthGrowsAndShrinksOnTheRightWithinItsLimits() {
        val start = canvas("#..#")
        assertEquals(listOf("#..#."), start.widen().top(1))
        assertEquals(listOf("#.."), start.narrow().top(1))
        assertEquals(4, start.narrow().undo().image.width)
        val one = PixelCanvas(Bitmap1(1))
        assertSame(one, one.narrow())
        val widest = PixelCanvas(Bitmap1(SpriteRules.MAX_WIDTH))
        assertSame(widest, widest.widen())
    }

    @Test
    fun clearDarkensEverythingAndANewEditDropsTheRedo() {
        val start = canvas("##..")
        val cleared = start.clear()
        assertEquals(listOf("...."), cleared.top(1))
        val undone = cleared.undo()
        assertTrue(undone.canRedo)
        assertFalse(undone.invert().canRedo)
    }

    @Test
    fun aToolThatChangesNothingAddsNoUndoStep() {
        val blank = canvas("....")
        assertSame(blank, blank.clear())
        assertSame(blank, blank.shift(dx = 1, dy = 0))
        assertSame(blank, blank.mirror())
        assertFalse(blank.clear().canUndo)
        assertTrue(blank.invert().canUndo)
    }

    @Test
    fun theHistoryKeepsTheLastStepsOnly() {
        var canvas = canvas("....")
        repeat(PixelCanvas.HISTORY + 5) { canvas = canvas.invert() }
        var undos = 0
        while (canvas.canUndo) {
            canvas = canvas.undo()
            undos++
        }
        assertEquals(PixelCanvas.HISTORY, undos)
    }

    @Test
    fun theImageHandedOutIsACopy() {
        val canvas = canvas("#...")
        canvas.image[1, 0] = true
        assertEquals(listOf("#..."), canvas.top(1))
    }
}
