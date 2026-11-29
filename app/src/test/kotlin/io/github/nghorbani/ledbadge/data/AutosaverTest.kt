package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.Project
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutosaverTest {
    private class FakeSink : ProjectSink {
        val saves = mutableListOf<Triple<String, String, Long>>()
        var failNext = false

        override suspend fun save(id: String, project: Project, revision: Long): Boolean {
            if (failNext) {
                failNext = false
                throw IOException("disk full")
            }
            saves += Triple(id, project.banks[0].messages.single(), revision)
            return true
        }

        fun saved() = saves.map { it.first to it.second }
    }

    private val dir: File = Files.createTempDirectory("autosave").toFile()

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun project(message: String) = Project(name = "P", banks = listOf(Bank(messages = listOf(message))) + List(7) { Bank() })

    @Test
    fun editsWithinTheDelayCollapseIntoOneSaveOfTheLatest() = runTest {
        val sink = FakeSink()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("H"))
        advanceTimeBy(200)
        saver.edit("a", project("HI"))
        advanceTimeBy(499)
        runCurrent()
        assertTrue(sink.saves.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("a" to "HI"), sink.saved())
    }

    @Test
    fun flushSavesAtOnceAndNothingIsSavedTwice() = runTest {
        val sink = FakeSink()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("X"))
        saver.flush()
        assertEquals(listOf("a" to "X"), sink.saved())
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, sink.saves.size)
    }

    @Test
    fun editingAnotherProjectSavesThePendingOneFirst() = runTest {
        val sink = FakeSink()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("A"))
        saver.edit("b", project("B"))
        runCurrent()
        assertEquals(listOf("a" to "A"), sink.saved())
        advanceTimeBy(501)
        runCurrent()
        assertEquals("b" to "B", sink.saved().last())
    }

    @Test
    fun laterEditsCarryHigherRevisions() = runTest {
        val sink = FakeSink()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("1"))
        saver.flush()
        saver.edit("a", project("2"))
        saver.flush()
        assertTrue(sink.saves[1].third > sink.saves[0].third)
    }

    @Test
    fun aFailedSaveIsReportedAndTheEditStaysPending() = runTest {
        val sink = FakeSink().apply { failNext = true }
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("X"))
        saver.flush()
        assertEquals(1, errors.size)
        assertTrue(sink.saves.isEmpty())
        saver.flush()
        assertEquals(listOf("a" to "X"), sink.saved())
    }

    @Test
    fun anEditMadeWhileItsProjectIsSavingIsSavedNext() = runTest {
        val saving = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val saved = mutableListOf<String>()
        val sink = ProjectSink { _, project, _ ->
            val text = project.banks[0].messages.single()
            if (text == "FIRST") {
                saving.complete(Unit)
                release.await()
            }
            saved += text
            true
        }
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("FIRST"))
        val flushing = launch { saver.flush() }
        saving.await()
        saver.edit("a", project("SECOND"))
        release.complete(Unit)
        flushing.join()
        saver.flush()
        assertEquals(listOf("FIRST", "SECOND"), saved)
    }

    @Test
    fun flushWithNothingPendingDoesNothing() = runTest {
        val sink = FakeSink()
        Autosaver(backgroundScope, sink, delayMs = 500).flush()
        assertTrue(sink.saves.isEmpty())
    }

    @Test
    fun aNewAutosaverOverTheSameStoreStillSaves() = runTest {
        val store = ProjectStore(dir)
        val id = store.create(project("START"))
        val first = Autosaver(backgroundScope, store)
        repeat(5) { first.edit(id, project("FIRST$it")) }
        first.flush()
        val second = Autosaver(backgroundScope, store)
        second.edit(id, project("SECOND"))
        second.flush()
        assertEquals("SECOND", store.load(id)!!.banks[0].messages.single())
    }

    @Test
    fun aPendingEditOfADeletedProjectIsDropped() = runTest {
        val store = ProjectStore(dir)
        val id = store.create(project("GONE"))
        val saver = Autosaver(backgroundScope, store)
        saver.edit(id, project("LATE"))
        store.delete(id)
        saver.flush()
        assertTrue(store.list().isEmpty())
        assertNull(store.load(id))
        assertEquals(listOf("index.txt"), dir.list()!!.toList())
    }

    @Test
    fun editingAnotherProjectDropsAPendingEditOfADeletedProject() = runTest {
        val store = ProjectStore(dir)
        val gone = store.create(project("GONE"))
        val other = store.create(project("START"))
        val calls = mutableListOf<String>()
        val saver = Autosaver(backgroundScope, ProjectSink { id, p, r -> calls += id; store.save(id, p, r) })
        saver.edit(gone, project("LATE"))
        store.delete(gone)
        saver.edit(other, project("OTHER"))
        runCurrent()
        assertEquals(listOf(gone), calls)
        saver.flush()
        assertEquals(listOf(gone, other), calls)
        assertEquals(listOf(other), store.list().map { it.id })
        assertEquals("OTHER", store.load(other)!!.banks[0].messages.single())
    }

    @Test
    fun aSaveTheTimerStartsIsDroppedWhenRefused() = runTest {
        val calls = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, ProjectSink { id, _, _ -> calls += id; false }, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("STALE"))
        advanceTimeBy(501)
        runCurrent()
        assertEquals(listOf("a"), calls)
        advanceTimeBy(10_000)
        runCurrent()
        saver.flush()
        assertEquals(listOf("a"), calls)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun aSaveTheTimerStartsStaysPendingWhenItFails() = runTest {
        val sink = FakeSink().apply { failNext = true }
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("X"))
        advanceTimeBy(501)
        runCurrent()
        assertEquals(1, errors.size)
        assertTrue(sink.saves.isEmpty())
        saver.flush()
        assertEquals(listOf("a" to "X"), sink.saved())
    }

    @Test
    fun aPendingEditOlderThanTheSavedRevisionIsDropped() = runTest {
        val store = ProjectStore(dir)
        val id = store.create(project("START"))
        val calls = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, ProjectSink { i, p, r -> calls += i; store.save(i, p, r) }, delayMs = 500, onError = { errors += it })
        saver.edit(id, project("OLD"))
        // A newer save of the same project lands first, from another screen's autosaver.
        assertTrue(store.save(id, project("NEW"), Autosaver.nextRevision()))
        saver.flush()
        saver.flush()
        assertEquals(listOf(id), calls)
        assertEquals("NEW", store.load(id)!!.banks[0].messages.single())
        assertTrue(errors.isEmpty())
    }

    @Test
    fun editingAnotherProjectDropsAPendingEditOlderThanTheSavedRevision() = runTest {
        val store = ProjectStore(dir)
        val id = store.create(project("START"))
        val other = store.create(project("START"))
        val calls = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, ProjectSink { i, p, r -> calls += i; store.save(i, p, r) }, delayMs = 500, onError = { errors += it })
        saver.edit(id, project("OLD"))
        assertTrue(store.save(id, project("NEW"), Autosaver.nextRevision()))
        saver.edit(other, project("OTHER"))
        runCurrent()
        assertEquals(listOf(id), calls)
        saver.flush()
        assertEquals(listOf(id, other), calls)
        assertEquals("NEW", store.load(id)!!.banks[0].messages.single())
        assertEquals("OTHER", store.load(other)!!.banks[0].messages.single())
        assertTrue(errors.isEmpty())
    }

    @Test
    fun aRefusedSaveIsDroppedAndNotRetried() = runTest {
        val calls = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, ProjectSink { id, _, _ -> calls += id; false }, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("STALE"))
        saver.flush()
        saver.flush()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(listOf("a"), calls)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun editingAnotherProjectDropsARefusedSaveToo() = runTest {
        val calls = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, ProjectSink { id, _, _ -> calls += id; id != "a" }, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("STALE"))
        saver.edit("b", project("B"))
        runCurrent()
        assertEquals(listOf("a"), calls)
        saver.flush()
        assertEquals(listOf("a", "b"), calls)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun aSaveThatFailsWhenAnotherEditTriggersItStaysPending() = runTest {
        val sink = FakeSink().apply { failNext = true }
        val errors = mutableListOf<Throwable>()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500, onError = { errors += it })
        saver.edit("a", project("A"))
        saver.edit("b", project("B"))
        runCurrent()
        assertEquals(1, errors.size)
        assertTrue(sink.saves.isEmpty())
        saver.flush()
        assertEquals(listOf("a" to "A", "b" to "B"), sink.saved())
    }

    @Test
    fun editsFromTwoThreadsEachLeaveTheirNewest() {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> errors += e })
        val newest = ConcurrentHashMap<String, Pair<Long, String>>()
        val sink = ProjectSink { id, project, revision ->
            newest.merge(id, revision to project.banks[0].messages.single()) { old, new -> if (new.first > old.first) new else old }
            true
        }
        val saver = Autosaver(scope, sink, delayMs = 1, onError = { errors += it })
        val edits = 20_000
        val threads = listOf("a", "b").map { id ->
            thread {
                try {
                    repeat(edits) { saver.edit(id, project("$id$it")) }
                } catch (e: Throwable) {
                    errors += e
                }
            }
        }
        threads.forEach { it.join() }
        runBlocking { saver.flush() }
        scope.cancel()
        assertEquals(emptyList<Throwable>(), errors.toList())
        assertEquals("a${edits - 1}", newest["a"]?.second)
        assertEquals("b${edits - 1}", newest["b"]?.second)
    }
}
