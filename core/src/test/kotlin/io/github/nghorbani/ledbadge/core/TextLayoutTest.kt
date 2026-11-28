package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How typed text becomes glyphs, sprites, badge emoji and phone-font fallbacks. */
class TextLayoutTest {
    private val assets = BadgeAssets.load()

    /** Records what it was asked to draw; letters come back 2 px wide, emoji 4 px. */
    private class FakeRasterizer : GlyphRasterizer {
        val calls = mutableListOf<Pair<String, Boolean>>()
        override fun rasterize(cluster: String, emoji: Boolean): Bitmap1 {
            calls += cluster to emoji
            return Bitmap1(if (emoji) 4 else 2)
        }
    }

    private val fake = FakeRasterizer()
    private val layout = TextLayout(assets, fake)

    private fun kinds(text: String) = layout.layout(text).items.map {
        when (it) {
            is LaidItem.Glyph -> "g:${it.text}"
            is LaidItem.Sprite -> "s:${it.name}"
            is LaidItem.Emoji -> "e:${it.sprite}"
            is LaidItem.Fallback -> "f:${it.text}"
        }
    }

    private fun glyphWidth(ch: String) = assets.glyphs.getValue(ch).width

    @Test
    fun lettersSitOnePixelApart() {
        val laid = layout.layout("AB")
        assertEquals(listOf("g:A", "g:B"), kinds("AB"))
        assertEquals(glyphWidth("A") + 1 + glyphWidth("B"), laid.width)
        assertEquals(laid.width, layout.render(laid).width)
    }

    @Test
    fun aWordAndASpriteAreFiveColumnsApart() {
        val laid = layout.layout("A :mug:")
        assertEquals(listOf("g:A", "g: ", "s:mug"), kinds("A :mug:"))
        assertEquals(glyphWidth("A") + 1 + 3 + 1 + assets.sprites.getValue("mug").width, laid.width)
    }

    @Test
    fun shortcodesMatchOnlyKnownLowercaseNames() {
        assertEquals("TIME: 10:30".map { "g:$it" }, kinds("TIME: 10:30"))
        assertEquals(":Mug:".map { "g:$it" }, kinds(":Mug:"))
        val unknown = layout.layout("hi :nosuchsprite: there")
        assertTrue(unknown.items.none { it is LaidItem.Sprite })
        assertEquals(listOf(UnknownShortcode(3, 17, "nosuchsprite")), unknown.unknownShortcodes)
        assertEquals(listOf("s:mug", "s:mug"), kinds(":mug::mug:"))
    }

    @Test
    fun emojiUseTheirBadgeDrawing() {
        assertEquals(listOf("e:mug"), kinds("\uD83C\uDF7A"))
        assertEquals(listOf("e:mug"), kinds("\uD83C\uDF7A\uFE0F"))
        assertEquals(listOf("e:heart"), kinds("\u2764\uFE0F"))
        assertEquals(listOf("e:fire"), kinds("\uD83D\uDD25"))
    }

    @Test
    fun skinTonesAndSelectorsStayInOneCluster() {
        assertEquals(listOf("e:thumbs_up"), kinds("\uD83D\uDC4D\uD83C\uDFFD"))
        assertEquals(listOf("e:wave"), kinds("\uD83D\uDC4B\uD83C\uDFFF\uFE0F"))
    }

    @Test
    fun zwjSequencesFallBackToTheirFirstEmoji() {
        // heart on fire: no drawing of its own, so the heart it starts with
        assertEquals(listOf("e:heart"), kinds("\u2764\uFE0F\u200D\uD83D\uDD25"))
    }

    @Test
    fun unknownEmojiClustersGoToThePhoneFontOnce() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(listOf("f:$family"), kinds(family))
        assertEquals(listOf(family to true), fake.calls)
    }

    @Test
    fun flagsPairRegionalIndicators() {
        val de = "\uD83C\uDDE9\uD83C\uDDEA"
        val fr = "\uD83C\uDDEB\uD83C\uDDF7"
        assertEquals(listOf("f:$de", "f:$fr"), kinds(de + fr))
        assertTrue(fake.calls.all { it.second })
    }

    @Test
    fun ideographsAboveTheBasicPlaneAreLettersNotEmoji() {
        val ideograph = "𠮷" // U+20BB7
        val melting = "🫠" // U+1FAE0, an emoji without a badge drawing
        assertEquals(listOf("f:$ideograph", "f:$melting"), kinds(ideograph + melting))
        assertEquals(listOf(ideograph to false, melting to true), fake.calls)
    }

    @Test
    fun keycapsStayWhole() {
        val one = "1\uFE0F\u20E3"
        assertEquals(listOf("f:$one"), kinds(one))
        assertEquals(listOf(one to true), fake.calls)
    }

    @Test
    fun accentsAreComposedFirst() {
        assertEquals(listOf("g:\u00E4"), kinds("a\u0308"))
        assertEquals(listOf("f:\u00E9"), kinds("e\u0301"))
        assertEquals(listOf("\u00E9" to false), fake.calls)
        assertEquals(listOf("f:q\u0308"), kinds("q\u0308"))
    }

    @Test
    fun phoneQuotesAndSpacesUseTheFont() {
        assertEquals(listOf("g:I", "g:\u2019", "g:M"), kinds("I\u2019M"))
        assertEquals(listOf("g:A", "g: ", "g:B"), kinds("A\u00A0B"))
        assertEquals(listOf("g:1", "g: ", "g:0"), kinds("1\u20070"))
        assertEquals(listOf("g:A", "g: ", "g:B"), kinds("A\u202FB"))
    }

    @Test
    fun lowercaseKeepsItsCase() {
        assertEquals(listOf("g:p", "g:a", "g:r", "g:t", "g:y"), kinds("party"))
    }

    @Test
    fun withoutARasterizerAMissingCharacterIsABox() {
        val plain = TextLayout(assets, GlyphRasterizer.NONE)
        val laid = plain.layout("\u00E9")
        assertEquals(1, laid.items.size)
        assertEquals(5, laid.width)
        assertTrue(laid.items.single() is LaidItem.Fallback)
    }

    @Test
    fun itemsKnowWhereTheyAreInTheText() {
        val laid = layout.layout("x\uD83C\uDF7Ay :mug:")
        assertEquals(listOf(0 to 1, 1 to 3, 3 to 4, 4 to 5, 5 to 10), laid.items.map { it.start to it.end })
    }

    @Test
    fun emptyTextIsZeroWide() {
        val laid = layout.layout("")
        assertEquals(0, laid.width)
        assertEquals(0, layout.render(laid).width)
    }
}
