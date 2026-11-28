package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.Project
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
}
