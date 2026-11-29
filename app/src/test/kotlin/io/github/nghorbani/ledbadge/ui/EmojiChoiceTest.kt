package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.Bitmap1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiChoiceTest {
    @Test
    fun anOwnSpriteJoinsTheBarAfterTheBuiltInsAndTypesItsShortcode() {
        val assets = BadgeAssets.load()
        val dot = Bitmap1.fromRows(listOf("#"))
        val choices = EmojiChoice.all(assets.withOwnSprites(mapOf("my_dot" to dot)))
        assertEquals(EmojiChoice.all(assets), choices.dropLast(1))
        val own = choices.last()
        assertEquals("my_dot", own.name)
        assertNull(own.emoji)
        assertEquals(dot, own.bitmap)
        assertEquals(":my_dot:", own.insert)
    }
}
