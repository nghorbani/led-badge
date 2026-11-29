package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteLibraryJson
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun savingTheSameSpriteAgainCountsAsSaved() = runBlocking {
        val lib = library()
        assertNull(lib.add("star", star))
        val written = file.readText()
        // A save that went through while a rotation hid its answer is tried again: it is done already.
        assertNull(lib.add("star", star))
        assertEquals(written, file.readText())
        assertEquals(SpriteNameProblem.TAKEN, lib.add("star", Bitmap1.fromRows(listOf("#"))))
        assertEquals(SpriteNameProblem.TAKEN, lib.add("mug", star)) // a built-in name stays taken
    }

    @Test
    fun anEditedSpriteKeepsItsNameAndPlace() = runBlocking {
        val lib = library()
        val dot = Bitmap1.fromRows(listOf("#"))
        lib.add("star", star)
        lib.add("dot", dot)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { lib.replace("star", Bitmap1(257)) } }
        val wider = Bitmap1.fromRows(listOf("#######"))
        assertTrue(lib.replace("star", wider))
        assertEquals(listOf("star", "dot"), lib.load().keys.toList())
        assertEquals(wider, lib.load()["star"])
        // Only an own sprite can be edited: a built-in or a name nobody has is refused and nothing is written.
        val written = file.readText()
        assertFalse(lib.replace("mug", dot))
        assertFalse(lib.replace("moon", dot))
        assertEquals(written, file.readText())
    }

    @Test
    fun aDeletedSpriteIsGoneAndTheOthersStay() = runBlocking {
        val lib = library()
        val dot = Bitmap1.fromRows(listOf("#"))
        lib.add("star", star)
        lib.add("dot", dot)
        assertTrue(lib.delete("star"))
        assertEquals(mapOf("dot" to dot), lib.load())
        assertFalse(lib.delete("star"))
        assertFalse(lib.delete("mug"))
        // The name is free again.
        assertNull(lib.add("star", star))
    }

    @Test
    fun editAndDeleteLeaveAFileThatIsNotALibraryAlone() = runBlocking {
        file.writeText("{ not a library")
        val lib = library()
        assertFalse(lib.replace("star", star))
        assertFalse(lib.delete("star"))
        assertEquals("{ not a library", file.readText())
        assertFalse(File(dir, "library.broken.json").exists())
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
    fun entriesThisVersionCannotUseStayInTheFileWhenASpriteIsAdded() = runBlocking {
        val rows = List(11) { "..." }
        // "mug" is an own sprite that a later built-in shadows; "ragged" has a longer last row.
        file.writeText(SpriteLibraryJson.encodeStored(mapOf("good" to rows, "mug" to rows, "ragged" to rows.dropLast(1) + "....")))
        val lib = library()
        assertEquals(listOf("good"), lib.load().keys.toList())
        assertEquals(SpriteNameProblem.TAKEN, lib.add("ragged", star)) // its name stays its own
        assertNull(lib.add("star", star))
        assertEquals(listOf("good", "star"), lib.load().keys.toList())
        // Nothing was dropped from the file: without the built-in, the shadowed sprite is back.
        assertEquals(listOf("good", "mug", "star"), SpriteLibrary(file, builtIn = emptySet()).load().keys.toList())
        assertTrue(file.readText().contains("\"ragged\""))
    }

    @Test
    fun aSecondDamagedFileDoesNotReplaceTheFirst() = runBlocking {
        val lib = library()
        file.writeText("{ first")
        assertNull(lib.add("star", star))
        file.writeText("{ second")
        assertNull(lib.add("dot", Bitmap1.fromRows(listOf("#"))))
        assertEquals("{ first", File(dir, "library.broken.json").readText())
        assertEquals("{ second", File(dir, "library.broken-2.json").readText())
        assertEquals(mapOf("dot" to Bitmap1.fromRows(listOf("#"))), lib.load())
    }

    @Test
    fun aFileThatCannotBeReadForAMomentIsNeitherLostNorMovedAside() = runBlocking {
        val lib = library()
        lib.add("star", star)
        file.setReadable(false)
        try {
            if (file.canRead()) return@runBlocking // the platform ignores the flag; nothing to check here
            assertEquals(emptyMap<String, Bitmap1>(), lib.load())
            assertThrows(Exception::class.java) { runBlocking { lib.add("dot", Bitmap1.fromRows(listOf("#"))) } }
        } finally {
            file.setReadable(true)
        }
        assertEquals(mapOf("star" to star), lib.load())
        assertFalse(File(dir, "library.broken.json").exists())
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
