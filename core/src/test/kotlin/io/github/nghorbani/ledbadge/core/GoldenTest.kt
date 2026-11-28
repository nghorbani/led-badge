package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Presets A and B, rendered and encoded by the core, equal what the Python tools put on the badge. */
class GoldenTest {
    private val assets = BadgeAssets.load()
    private val renderer = BankRenderer(TextLayout(assets, GlyphRasterizer.NONE))
    private val compiler = ProjectCompiler(renderer)

    private fun preset(set: String) = BadgeAssets.preset(set)

    @Test
    fun presetsRenderEveryGoldenBankImage() {
        for (set in listOf("A", "B")) {
            preset(set).banks.forEachIndexed { i, bank ->
                val bitmap = requireNotNull(renderer.render(bank)) { "set $set bank ${i + 1} is over the limit" }
                assertEquals("set $set bank ${i + 1}", Fixtures.goldenRows(set, i + 1), bitmap.rows())
            }
        }
    }

    @Test
    fun presetsEncodeToTheGoldenBuffers() {
        for (set in listOf("A", "B")) {
            val compiled = compiler.compile(preset(set), Fixtures.goldenDate(set))
            assertTrue("set $set", compiled is Compiled.Ready)
            assertArrayEquals("set $set", Fixtures.goldenBuffer(set), (compiled as Compiled.Ready).buffer)
        }
    }

    @Test
    fun presetsUseTheExpectedBadgeSpace() {
        assertEquals(625, compiler.compile(preset("A"), Fixtures.goldenDate("A")).budget.totalByteColumns)
        assertEquals(636, compiler.compile(preset("B"), Fixtures.goldenDate("B")).budget.totalByteColumns)
    }

    @Test
    fun presetsAreNamedAndHaveEightBanks() {
        assertEquals("Party A", preset("A").name)
        assertEquals("Party B", preset("B").name)
        assertEquals(8, preset("A").banks.size)
        assertEquals(50, preset("B").brightness)
    }
}
