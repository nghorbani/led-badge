package io.github.nghorbani.ledbadge.render

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaintGlyphRasterizerTest {
    private val rasterizer = PaintGlyphRasterizer()

    @Test
    fun aLetterTheFontLacksLandsOnRows1To9() {
        val rows = rasterizer.rasterize("Ж", emoji = false)!!.rows()
        assertTrue(rows[0].all { it == '.' })
        assertTrue(rows[10].all { it == '.' })
        assertTrue(rows.subList(1, 10).any { '#' in it })
        assertTrue(rows[0].length in 3..12)
    }

    @Test
    fun anEmojiFillsTheBadgeHeightAndStaysNarrow() {
        val bitmap = rasterizer.rasterize("🦄", emoji = true)!!
        assertTrue(bitmap.width in 4..32)
        assertTrue(bitmap.rows().sumOf { row -> row.count { it == '#' } } > 10)
    }

    @Test
    fun aClusterWiderThanTheLimitIsShrunkNotCut() {
        // Full blocks stay solid when drawn small; one block fills all 9 letter rows.
        val one = rasterizer.rasterize("█", emoji = false)!!.rows().count { '#' in it }
        val wide = rasterizer.rasterize("█".repeat(12), emoji = false)!!
        assertTrue(wide.width <= 32)
        // Cut at 32 columns, the blocks would keep their full height; shrunk to fit, they are shorter.
        assertTrue(wide.rows().count { '#' in it } < one)
    }

    @Test
    fun aCharacterWithNothingToDrawIsNull() {
        assertNull(rasterizer.rasterize(" ", emoji = false))
    }
}
