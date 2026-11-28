package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Bank layout rules, the badge's memory limits and the buffer around them. */
class CompilerTest {
    private val assets = BadgeAssets.load()
    private val renderer = BankRenderer(TextLayout(assets, GlyphRasterizer.NONE))
    private val compiler = ProjectCompiler(renderer)
    private val now = LocalDateTime.of(2026, 11, 28, 22, 30, 5)

    private fun frame(lit: Int = -1) = Frame(List(11) { y -> String(CharArray(48) { x -> if (x == lit && y == 5) '#' else '.' }) })
    private fun text(mode: Int, vararg messages: String) = Bank(mode = mode, messages = messages.toList())
    private fun anim(frames: Int) = Bank(mode = BankMode.ANIMATION, frames = List(frames) { frame(it % 48) })
    private fun project(vararg banks: Bank) = Project(name = "t", banks = banks.toList() + List(8 - banks.size) { Bank() })

    private fun width(text: String) = TextLayout(assets, GlyphRasterizer.NONE).layout(text).width

    @Test
    fun scrollJoinsMessagesWithEighteenBlankColumns() {
        val bitmap = renderer.render(text(BankMode.SCROLL_LEFT, "HI", "YO"))!!
        assertEquals(width("HI") + 18 + width("YO"), bitmap.width)
    }

    @Test
    fun singleMessageEffectsCentreTheFirstMessageInOneFrame() {
        for (mode in listOf(BankMode.STILL, BankMode.DROP, BankMode.CURTAIN, BankMode.LASER)) {
            val bitmap = renderer.render(text(mode, "HI", "NOT SENT"))!!
            assertEquals(48, bitmap.width)
            val first = bitmap.rows().map { it.indexOf('#') }.filter { it >= 0 }.min()
            assertEquals((48 - width("HI")) / 2, first)
        }
    }

    @Test
    fun aSingleMessageWiderThanAFrameIsSentAsItIs() {
        val wide = "WIDER THAN ONE FRAME"
        assertEquals(width(wide), renderer.render(text(BankMode.LASER, wide))!!.width)
    }

    @Test
    fun animationUsesFramesAndIgnoresMessages() {
        val bank = anim(3).copy(messages = listOf("IGNORED"))
        assertEquals(144, renderer.render(bank)!!.width)
        assertEquals(0, renderer.render(Bank(mode = BankMode.ANIMATION, messages = listOf("X")))!!.width)
    }

    @Test
    fun everyFrameTakesFortyEightColumnsWhateverItsRows() {
        // 44-column rows (a frame from a bad file) are padded; 50-column rows are cut
        val narrow = Frame(List(11) { y -> if (y == 5) "#" + ".".repeat(43) else ".".repeat(44) })
        val wide = Frame(List(11) { ".".repeat(50) })
        val bitmap = renderer.render(Bank(mode = BankMode.ANIMATION, frames = listOf(narrow, narrow, wide)))!!
        assertEquals(144, bitmap.width)
        assertTrue(bitmap[0, 5] && bitmap[48, 5])
        assertEquals(144, renderer.measure(Bank(mode = BankMode.ANIMATION, frames = listOf(narrow, narrow, wide))))
    }

    @Test
    fun anUnknownModeIsRefusedNotDrawnAsStill() {
        val bank = text(99, "HI")
        assertThrows(IllegalArgumentException::class.java) { renderer.measure(bank) }
        assertThrows(IllegalArgumentException::class.java) { renderer.render(bank) }
    }

    @Test
    fun aProjectNeedsExactlyEightBanks() {
        assertThrows(IllegalArgumentException::class.java) {
            compiler.compile(Project(name = "t", banks = listOf(Bank())), now)
        }
    }

    @Test
    fun aBitmapCannotHaveANegativeWidth() {
        assertThrows(IllegalArgumentException::class.java) { Bitmap1(-1) }
    }

    @Test
    fun anEmptyBankIsZeroWide() {
        assertEquals(0, renderer.render(Bank())!!.width)
        assertEquals(0, renderer.render(text(BankMode.STILL))!!.width)
    }

    @Test
    fun aBankOverTheBadgeMemoryIsMeasuredButNotDrawn() {
        val long = "W".repeat(1000)
        val bank = text(BankMode.SCROLL_LEFT, long)
        assertTrue(renderer.measure(bank) > Budget.MAX_BANK_PX)
        assertNull(renderer.render(bank))
        val compiled = compiler.compile(project(bank), now)
        assertTrue(compiled is Compiled.TooLarge)
        assertTrue(compiled.budget.overBy > 0)
    }

    @Test
    fun aFrameCountBeyondIntWidthIsTooLargeNotACrash() {
        val frame = frame(0)
        val frames = object : AbstractList<Frame>() {
            override val size = 50_000_000
            override fun get(index: Int) = frame
        }
        val bank = Bank(mode = BankMode.ANIMATION, frames = frames)
        assertTrue(renderer.measure(bank) > Budget.MAX_BANK_PX)
        assertNull(renderer.render(bank))
        val compiled = compiler.compile(project(bank), now)
        assertTrue(compiled is Compiled.TooLarge)
        assertTrue(compiled.budget.overBy > 0)
    }

    @Test
    fun exactlyFullBadgeSendsAndOneMoreColumnDoesNot() {
        // 123 frames are 738 byte-columns, the whole badge
        val full = compiler.compile(project(anim(123)), now)
        assertTrue(full is Compiled.Ready)
        assertEquals(738, full.budget.totalByteColumns)
        assertEquals(8192, (full as Compiled.Ready).buffer.size)
        // 122 + 1 frames are 738 byte-columns; "I" adds one more
        val over = compiler.compile(project(anim(122), anim(1), text(BankMode.SCROLL_LEFT, "I")), now)
        assertEquals(739, over.budget.totalByteColumns)
        assertTrue(over is Compiled.TooLarge)
        assertEquals(1, over.budget.overBy)
    }

    @Test
    fun framesPerBankAreCounted() {
        val budget = compiler.compile(project(anim(124)), now).budget
        assertEquals(124, budget.frames[0])
        assertEquals(listOf(0), budget.banksOverFrames)
        assertTrue(compiler.compile(project(anim(123)), now).budget.banksOverFrames.isEmpty())
    }

    @Test
    fun theBufferIsPaddedToWholeBlocks() {
        val compiled = compiler.compile(project(text(BankMode.SCROLL_LEFT, "HI")), now) as Compiled.Ready
        assertEquals(0, compiled.buffer.size % 64)
        assertEquals(128, compiled.buffer.size)
    }

    @Test
    fun theHeaderCarriesBankSettings() {
        val bank = text(BankMode.LASER, "X").copy(speed = 7, blink = true, border = true)
        val buffer = (compiler.compile(project(Bank(), bank).copy(brightness = 25), now) as Compiled.Ready).buffer
        assertEquals(0x40, buffer[5].toInt())
        assertEquals(0b10, buffer[6].toInt())
        assertEquals(0b10, buffer[7].toInt())
        assertEquals(16 * 6 + 8, buffer[9].toInt())
        assertEquals(6, buffer[19].toInt())
    }

    @Test
    fun theContentKeyIgnoresTheDate() {
        val p = project(text(BankMode.SCROLL_LEFT, "HI"))
        val a = compiler.compile(p, now) as Compiled.Ready
        val b = compiler.compile(p, now.plusDays(3).plusSeconds(7)) as Compiled.Ready
        assertNotEquals(a.buffer.toList(), b.buffer.toList())
        assertEquals(a.contentKey, b.contentKey)
        val c = compiler.compile(p.copy(brightness = 75), now) as Compiled.Ready
        assertNotEquals(a.contentKey, c.contentKey)
    }

    @Test
    fun encoderPutsTheLeftmostPixelInTheHighBit() {
        val b = Bitmap1(9)
        b[0, 0] = true
        b[8, 10] = true
        val bytes = Encoder.encode(b)
        assertEquals(22, bytes.size)
        assertArrayEquals(byteArrayOf(0x80.toByte()), bytes.copyOfRange(0, 1))
        assertEquals(0x80.toByte(), bytes[11 + 10])
    }

    @Test
    fun projectJsonRoundTripsAndIgnoresUnknownFields() {
        val preset = BadgeAssets.preset("A")
        assertEquals(preset, ProjectJson.decode(ProjectJson.encode(preset)))
        val extra = """{"version":1,"name":"x","brightness":75,"later":true,"banks":[{"mode":4,"messages":["HI"],"what":1}]}"""
        val p = ProjectJson.decode(extra)
        assertEquals(75, p.brightness)
        assertEquals(listOf("HI"), p.banks[0].messages)
        assertEquals(4, p.banks[0].speed)
    }
}
