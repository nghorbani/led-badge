package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.Bitmap1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryContentsTest {
    @Test
    fun theLibraryListsBadgeEmojisThenOtherBuiltInsThenOwnSprites() {
        val builtIn = BadgeAssets.load()
        val dot = Bitmap1.fromRows(listOf("#"))
        val contents = LibraryContents.of(builtIn.withOwnSprites(mapOf("my_dot" to dot, "my_star" to dot)), builtIn.sprites.keys)

        assertTrue(contents.badgeEmojis.isNotEmpty())
        assertTrue(contents.badgeEmojis.all { it.emoji != null && it.name in builtIn.sprites })
        assertTrue(contents.builtIns.all { it.emoji == null && it.name in builtIn.sprites })
        assertEquals(builtIn.sprites.keys, (contents.badgeEmojis + contents.builtIns).map { it.name }.toSet())
        assertEquals(listOf("my_dot", "my_star"), contents.own.map { it.name })
        assertEquals(dot, contents.own.first().bitmap)
    }

    @Test
    fun withNoOwnSpritesTheOwnSectionIsEmpty() {
        val builtIn = BadgeAssets.load()
        assertTrue(LibraryContents.of(builtIn, builtIn.sprites.keys).own.isEmpty())
    }
}
