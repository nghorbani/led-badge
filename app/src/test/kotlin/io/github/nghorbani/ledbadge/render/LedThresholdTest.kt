package io.github.nghorbani.ledbadge.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LedThresholdTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val clear = 0x00000000
    private val yellow = 0xFFFFD700.toInt()

    /** An image of [leds] (one string per LED row, '#' white, 'k' black, 'y' yellow, '.' clear) drawn at [scale]. */
    private fun image(leds: List<String>, scale: Int): Triple<IntArray, Int, Int> {
        val w = leds[0].length * scale
        val h = leds.size * scale
        val px = IntArray(w * h) { i ->
            when (leds[i / w / scale][i % w / scale]) {
                '#' -> white
                'k' -> black
                'y' -> yellow
                else -> clear
            }
        }
        return Triple(px, w, h)
    }

    @Test
    fun brightOpaqueBlocksLightTheirLedAndTheEmptyColumnsAroundAreDropped() {
        val (px, w, h) = image(listOf("..#..", ".#.#.", "..#.."), scale = 4)
        val leds = LedThreshold.toLeds(px, w, h, scale = 4, top = 2)!!
        assertEquals(3, leds.width)
        val rows = leds.rows()
        assertEquals(".#.", rows[2])
        assertEquals("#.#", rows[3])
        assertEquals(".#.", rows[4])
        assertEquals("...", rows[0])
    }

    @Test
    fun darkStrokesInsideAColourShapeStayUnlit() {
        val (px, w, h) = image(listOf("yyy", "yky", "yyy"), scale = 2)
        assertEquals(listOf("###", "#.#", "###"), LedThreshold.toLeds(px, w, h, scale = 2, top = 0)!!.rows().take(3))
    }

    @Test
    fun aBlockLessThanHalfCoveredStaysUnlit() {
        // 4x4 block with 7 of 16 pixels white: under half.
        val px = IntArray(16) { if (it < 7) white else clear }
        assertNull(LedThreshold.toLeds(px, 4, 4, scale = 4, top = 0))
        val half = IntArray(16) { if (it < 8) white else clear }
        assertEquals(1, LedThreshold.toLeds(half, 4, 4, scale = 4, top = 0)!!.width)
    }

    @Test
    fun nothingDrawnIsNull() {
        assertNull(LedThreshold.toLeds(IntArray(64) { clear }, 8, 8, scale = 4, top = 0))
    }

    @Test
    fun rowsBelowTheBadgeAreCut() {
        val (px, w, h) = image(List(13) { "#" }, scale = 1)
        val rows = LedThreshold.toLeds(px, w, h, scale = 1, top = 0)!!.rows()
        assertEquals(11, rows.size)
        assertEquals(List(11) { "#" }, rows)
    }
}
