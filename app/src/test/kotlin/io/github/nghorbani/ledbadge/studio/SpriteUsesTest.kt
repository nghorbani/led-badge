package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class SpriteUsesTest {
    private val dir: File = Files.createTempDirectory("uses").toFile()

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun project(name: String, vararg messages: String) =
        Project(name = name, banks = List(BadgeLimits.BANKS) { if (it == 2) Bank(messages = messages.toList()) else Bank() })

    @Test
    fun theUseCountIsTheNumberOfProjectsThatShowTheSprite() = runBlocking {
        val store = ProjectStore(dir)
        store.create(project("one", "HI :star: :star:"))
        store.create(project("two", "no star here", "but :star: here"))
        store.create(project("three", ":star_2: and :stars:"))
        val layout = TextLayout(BadgeAssets.load().withOwnSprites(mapOf("star" to Bitmap1.fromRows(listOf("#")))), GlyphRasterizer.NONE)

        assertEquals(2, countSpriteUses(store, layout, "star"))
        assertEquals(0, countSpriteUses(store, layout, "moon"))
    }

    @Test
    fun theOpenProjectCountsAsItIsOnScreenNotAsItWasLastSaved() = runBlocking {
        // Its latest edit may not be on disk: the save is pending, or it failed.
        val store = ProjectStore(dir)
        val one = store.create(project("one", "no sprite yet"))
        store.create(project("two", "nothing"))
        val three = store.create(project("three", "HI :star:"))
        val layout = TextLayout(BadgeAssets.load(), GlyphRasterizer.NONE)

        assertEquals(2, countSpriteUses(store, layout, "star", open = one to project("one", "now :star:")))
        assertEquals(0, countSpriteUses(store, layout, "star", open = three to project("three", "gone")))
    }
}
