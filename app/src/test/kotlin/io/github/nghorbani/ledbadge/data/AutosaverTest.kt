package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.Project
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
        assertEquals(listOf(Triple("a", "HI", 2L)), sink.saves)
    }

    @Test
    fun flushSavesAtOnceAndNothingIsSavedTwice() = runTest {
        val sink = FakeSink()
        val saver = Autosaver(backgroundScope, sink, delayMs = 500)
        saver.edit("a", project("X"))
        saver.flush()
        assertEquals(listOf(Triple("a", "X", 1L)), sink.saves)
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
        assertEquals(listOf(Triple("a", "A", 1L)), sink.saves)
        advanceTimeBy(501)
        runCurrent()
        assertEquals(Triple("b", "B", 1L), sink.saves.last())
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
        assertEquals(listOf(Triple("a", "X", 1L)), sink.saves)
    }

    @Test
    fun flushWithNothingPendingDoesNothing() = runTest {
        val sink = FakeSink()
        Autosaver(backgroundScope, sink, delayMs = 500).flush()
        assertTrue(sink.saves.isEmpty())
    }
}
