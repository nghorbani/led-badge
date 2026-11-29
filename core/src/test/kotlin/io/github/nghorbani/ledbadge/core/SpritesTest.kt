package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SpritesTest {
    private val heart = Bitmap1.fromRows(listOf(".#.#.", "#####", ".###.", "..#.."), top = 3, width = 5)

    @Test
    fun aNewSpriteNeedsAShortcodeNameNobodyUses() {
        val taken = setOf("mug", "cat")
        assertNull(SpriteRules.nameProblem("my_heart2", taken))
        assertEquals(SpriteNameProblem.EMPTY, SpriteRules.nameProblem("", taken))
        assertEquals(SpriteNameProblem.CHARACTERS, SpriteRules.nameProblem("My Heart", taken))
        assertEquals(SpriteNameProblem.CHARACTERS, SpriteRules.nameProblem("herz:", taken))
        assertEquals(SpriteNameProblem.TOO_LONG, SpriteRules.nameProblem("a".repeat(33), taken))
        assertNull(SpriteRules.nameProblem("a".repeat(32), taken))
        assertEquals(SpriteNameProblem.TAKEN, SpriteRules.nameProblem("mug", taken))
    }

    @Test
    fun theLibraryFileKeepsEachSpritesLights() {
        val dot = Bitmap1.fromRows(listOf("#"))
        val text = SpriteLibraryJson.encodeStored(mapOf("heart" to heart.rows(), "dot" to dot.rows()))
        assertEquals(mapOf("heart" to heart, "dot" to dot), SpriteLibraryJson.usable(SpriteLibraryJson.stored(text), builtIn = emptySet()))
    }

    @Test
    fun anEntryThatBreaksTheRulesIsLeftOutAndTheRestLoads() {
        val rows = { width: Int -> List(11) { ".".repeat(width) } }
        val text = """
            {"version": 1, "sprites": {
              "good": {"rows": ${json(rows(3))}},
              "Bad Name": {"rows": ${json(rows(3))}},
              "mug": {"rows": ${json(rows(3))}},
              "empty": {"rows": ${json(rows(0))}},
              "wide": {"rows": ${json(rows(257))}},
              "short": {"rows": ${json(rows(3).take(10))}},
              "ragged": {"rows": ${json(rows(3).dropLast(1) + "....")}},
              "odd": {"rows": ${json(rows(3).dropLast(1) + ".x.")}}
            }}
        """.trimIndent()
        val stored = SpriteLibraryJson.stored(text)
        assertEquals(8, stored.size) // every entry is kept as stored
        assertEquals(setOf("good"), SpriteLibraryJson.usable(stored, builtIn = setOf("mug")).keys)
    }

    @Test
    fun aFileThatIsNotALibraryIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { SpriteLibraryJson.stored("not json") }
    }

    @Test
    fun ownSpritesJoinTheBuiltInsWhichKeepTheirNames() {
        val assets = BadgeAssets.load()
        val builtInMug = assets.sprites.getValue("mug")
        val withOwn = assets.withOwnSprites(mapOf("my_heart" to heart, "mug" to Bitmap1.fromRows(listOf("#"))))
        assertEquals(builtInMug, withOwn.sprites["mug"])
        assertEquals(heart, withOwn.sprites["my_heart"])
        assertEquals(assets.sprites.keys.toList() + "my_heart", withOwn.sprites.keys.toList())
        val laid = TextLayout(withOwn, GlyphRasterizer.NONE).layout("HI :my_heart:")
        assertTrue(laid.items.last() is LaidItem.Sprite)
        assertTrue(laid.unknownShortcodes.isEmpty())
    }

    @Test
    fun theLongestNameTheRulesAllowWorksAsAShortcode() {
        val name = "a".repeat(SpriteRules.MAX_NAME)
        assertNull(SpriteRules.nameProblem(name, emptySet()))
        val laid = TextLayout(BadgeAssets.load().withOwnSprites(mapOf(name to heart)), GlyphRasterizer.NONE).layout("HI :$name:")
        assertTrue(laid.unknownShortcodes.isEmpty())
        assertTrue(laid.items.last() is LaidItem.Sprite)
    }

    private fun json(rows: List<String>) = rows.joinToString(",", "[", "]") { "\"$it\"" }
}
