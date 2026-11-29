package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SpriteLibraryTest {
    private val dir: File = Files.createTempDirectory("library").toFile()
    private val file = File(dir, "library.json")
    private val star = Bitmap1.fromRows(listOf("..#..", ".###.", "#####"), top = 4, width = 5)

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun library() = SpriteLibrary(file, builtIn = setOf("mug"))

    @Test
    fun aNewLibraryIsEmpty() = runBlocking {
        assertEquals(emptyMap<String, Bitmap1>(), library().load())
    }

    @Test
    fun anAddedSpriteIsThereTheNextTimeTheAppStarts() = runBlocking {
        assertNull(library().add("star", star))
        assertEquals(mapOf("star" to star), library().load())
        assertNull(library().add("dot", Bitmap1.fromRows(listOf("#"))))
        assertEquals(listOf("star", "dot"), library().load().keys.toList())
    }

    @Test
    fun aNameInUseOrAgainstTheRulesSavesNothing() = runBlocking {
        val lib = library()
        lib.add("star", star)
        assertEquals(SpriteNameProblem.TAKEN, lib.add("mug", star))
        assertEquals(SpriteNameProblem.TAKEN, lib.add("star", Bitmap1.fromRows(listOf("#"))))
        assertEquals(SpriteNameProblem.CHARACTERS, lib.add("Star!", star))
        assertEquals(mapOf("star" to star), lib.load())
    }

    @Test
    fun aSpriteOutsideTheWidthRulesIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { library().add("wide", Bitmap1(257)) } }
    }

    @Test
    fun aDamagedFileLoadsEmptyAndIsKeptAsideBeforeTheNextSave() = runBlocking {
        file.writeText("{ not a library")
        val lib = library()
        assertEquals(emptyMap<String, Bitmap1>(), lib.load())
        assertNull(lib.add("star", star))
        assertEquals(mapOf("star" to star), lib.load())
        assertEquals("{ not a library", File(dir, "library.broken.json").readText())
    }

    @Test
    fun aFailedWriteKeepsTheLastGoodLibrary() = runBlocking {
        val lib = library()
        lib.add("star", star)
        dir.setWritable(false)
        try {
            if (dir.canWrite()) return@runBlocking // the platform ignores the flag; nothing to check here
            assertThrows(Exception::class.java) { runBlocking { lib.add("dot", Bitmap1.fromRows(listOf("#"))) } }
        } finally {
            dir.setWritable(true)
        }
        assertTrue(file.isFile)
        assertEquals(mapOf("star" to star), lib.load())
    }
}
