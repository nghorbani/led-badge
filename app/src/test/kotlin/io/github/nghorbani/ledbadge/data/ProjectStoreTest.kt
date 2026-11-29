package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectJson
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProjectStoreTest {
    private val dir: File = Files.createTempDirectory("projects").toFile()
    private val store = ProjectStore(dir)

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun project(name: String, message: String = "HI") =
        Project(name = name, banks = listOf(Bank(messages = listOf(message))) + List(7) { Bank() })

    @Test
    fun presetsAreCopiedOnFirstStartOnly() = runTest {
        val first = store.ensurePresets(listOf(project("Party A"), project("Party B")))
        assertEquals(listOf("Party A", "Party B"), store.list().map { it.name })
        assertEquals(2, first.size)
        store.save(first[0], project("Party A", "EDITED"), revision = 1)
        assertTrue(store.ensurePresets(listOf(project("Party A"), project("Party B"))).isEmpty())
        assertEquals("EDITED", store.load(first[0])!!.banks[0].messages[0])
    }

    @Test
    fun savedProjectsLoadBack() = runTest {
        val id = store.create(project("Mine"))
        assertEquals(project("Mine"), store.load(id))
        assertNull(store.load("missing"))
    }

    @Test
    fun anOlderRevisionNeverOverwritesANewerOne() = runTest {
        val id = store.create(project("P"))
        assertTrue(store.save(id, project("P", "NEW"), revision = 5))
        assertFalse(store.save(id, project("P", "OLD"), revision = 4))
        assertEquals("NEW", store.load(id)!!.banks[0].messages[0])
    }

    @Test
    fun overlappingSavesLeaveTheNewestRevision() = runTest {
        val id = store.create(project("P"))
        (1..40).map { r -> async { store.save(id, project("P", "R$r"), revision = r.toLong()) } }.awaitAll()
        assertEquals("R40", store.load(id)!!.banks[0].messages[0])
        assertEquals(listOf("$id.json"), dir.list()!!.filter { !it.startsWith("index") }.sorted())
    }

    @Test
    fun aFailedWriteKeepsTheLastGoodFile() {
        val file = File(dir, "x.json")
        AtomicFiles.write(file, "good".toByteArray())
        try {
            AtomicFiles.write(file) { out ->
                out.write("half".toByteArray())
                throw IOException("disk full")
            }
            fail("the write should have thrown")
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
        }
        assertEquals("good", file.readText())
        assertEquals(listOf("x.json"), dir.list()!!.toList())
    }

    @Test
    fun aDamagedFileIsSkippedNotFatal() = runTest {
        val id = store.create(project("Good"))
        File(dir, "broken.json").writeText("{ not json")
        assertEquals(listOf(id), store.list().map { it.id })
        assertNull(store.load("broken"))
    }

    @Test
    fun deletingRemovesTheFile() = runTest {
        val id = store.create(project("Gone"))
        store.delete(id)
        assertTrue(store.list().isEmpty())
        assertNull(store.load(id))
    }

    @Test
    fun deletingTwiceOrAnIdNeverCreatedDoesNothing() = runTest {
        val keep = store.create(project("Keep"))
        val id = store.create(project("Once"))
        store.delete(id)
        store.delete(id)
        store.delete("never-created")
        assertEquals(listOf(keep), store.list().map { it.id })
    }

    @Test
    fun deleteIgnoresTheRevisionOnRecord() = runTest {
        val id = store.create(project("P"))
        assertTrue(store.save(id, project("P", "NEW"), revision = 99))
        store.delete(id)
        assertTrue(store.list().isEmpty())
        assertFalse(File(dir, "$id.json").exists())
    }

    @Test
    fun aDeleteThatFailsThrowsAndKeepsTheProject() = runTest {
        val id = store.create(project("Stuck"))
        assertTrue(store.save(id, project("Stuck", "NEW"), revision = 5))
        val file = File(dir, "$id.json")
        val saved = file.readBytes()
        // Something the system will not delete in the file's place: a folder with a file in it.
        file.delete()
        val child = File(file, "child").apply { parentFile!!.mkdirs(); writeText("x") }
        try {
            store.delete(id)
            fail("the delete should have thrown")
        } catch (e: IOException) {
            // expected
        }
        child.delete()
        file.delete()
        file.writeBytes(saved)
        assertEquals(listOf(id), store.list().map { it.id })
        assertFalse(store.save(id, project("Stuck", "OLD"), revision = 4))
        assertEquals("NEW", store.load(id)!!.banks[0].messages[0])
    }

    @Test
    fun aSaveOfAProjectThatIsNotThereIsRefused() = runTest {
        assertFalse(store.save("unknown", project("X"), revision = 1))
        assertFalse(File(dir, "unknown.json").exists())
        val id = store.create(project("Gone"))
        store.delete(id)
        assertFalse(store.save(id, project("Back"), revision = 1))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun anInterruptedPresetCopyDoesNotDuplicateThePresets() = runTest {
        // The first run wrote preset 1 and stopped before the index was written.
        File(dir, "preset-1.json").writeText(ProjectJson.encode(project("Party A")))
        val ids = store.ensurePresets(listOf(project("Party A"), project("Party B")))
        assertEquals(listOf("preset-1", "preset-2"), ids)
        assertEquals(listOf("Party A", "Party B"), store.list().map { it.name })
        assertTrue(store.ensurePresets(listOf(project("Party A"), project("Party B"))).isEmpty())
        assertEquals(2, store.list().size)
    }

    @Test
    fun aProjectThatBreaksTheRulesIsSkipped() = runTest {
        val id = store.create(project("Good"))
        File(dir, "nobanks.json").writeText("""{"name": "Broken", "banks": []}""")
        File(dir, "badbanks.json").writeText("""{"name": "Broken", "banks": "oops"}""")
        val good = project("Mode")
        File(dir, "badmode.json").writeText(ProjectJson.encode(good.copy(banks = listOf(good.banks[0].copy(mode = 9)) + good.banks.drop(1))))
        assertEquals(listOf(id), store.list().map { it.id })
        assertNull(store.load("nobanks"))
        assertNull(store.load("badmode"))
    }

    @Test
    fun aProjectThatBreaksTheRulesIsNotWritten() = runTest {
        val id = store.create(project("Kept"))
        try {
            store.save(id, project("Kept").copy(brightness = 60), revision = 1)
            fail("the save should have thrown")
        } catch (e: IllegalArgumentException) {
            // expected: reading would skip such a project, so the last good file stays
        }
        assertEquals(project("Kept"), store.load(id))
        try {
            store.create(project("Bad").copy(banks = emptyList()))
            fail("the create should have thrown")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        assertEquals(listOf(id), store.list().map { it.id })
    }

    @Test
    fun leftoverTempFilesAreRemoved() = runTest {
        val id = store.create(project("P"))
        File(dir, ".$id.json.12345.tmp").writeText("half")
        assertEquals(listOf(id), store.list().map { it.id })
        assertEquals(listOf("$id.json", "index.txt"), dir.list()!!.sorted())
    }

    @Test
    fun anIdThatIsNotAPlainNameIsRefused() = runTest {
        val root = Files.createTempDirectory("traversal").toFile()
        try {
            val inside = File(root, "projects").apply { mkdirs() }
            val outside = File(root, "x.json").apply { writeText(ProjectJson.encode(project("OUTSIDE"))) }
            val sentinel = outside.readText()
            val store = ProjectStore(inside)
            assertFalse(store.save("../x", project("X"), revision = 1))
            assertNull(store.load("../x"))
            store.delete("../x")
            assertEquals(sentinel, outside.readText())
            assertEquals(emptyList<String>(), inside.list()!!.toList())
        } finally {
            root.deleteRecursively()
        }
    }
}
