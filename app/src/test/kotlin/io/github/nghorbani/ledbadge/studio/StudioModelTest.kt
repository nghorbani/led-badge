package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.send.ContentState
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.usb.SendError
import io.github.nghorbani.ledbadge.usb.SendResult
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioModelTest {
    private val dir: File = Files.createTempDirectory("studio").toFile()
    private val renderer = BankRenderer(TextLayout(BadgeAssets.load(), GlyphRasterizer.NONE))
    private val compiler = ProjectCompiler(renderer)
    private val presets = listOf(BadgeAssets.preset("A"), BadgeAssets.preset("B"))

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private class MemorySession(override var projectId: String? = null, override var bank: Int = 0) : StudioSession

    private class MemoryLastSent(var value: LastSent? = null) : LastSentStore {
        override fun read() = value
        override fun write(value: LastSent?) {
            this.value = value
        }
    }

    /** A badge that reports [blocks] blocks and then answers with [result] once [gate] opens. */
    private class FakeBadge(var connected: Boolean = true, val blocks: Int = 3) : BadgeSender {
        val gate = CompletableDeferred<Unit>()
        var result: SendResult = SendResult.Sent(blocks = 3, viaSetReport = false)
        val sent = mutableListOf<ByteArray>()

        override suspend fun send(buffer: ByteArray, progress: (Int, Int) -> Unit): SendResult {
            sent += buffer
            progress(1, blocks)
            gate.await()
            progress(blocks, blocks)
            return result
        }
    }

    private fun TestScope.model(
        session: StudioSession = MemorySession(),
        badge: FakeBadge = FakeBadge(),
        lastSent: MemoryLastSent = MemoryLastSent(),
        store: ProjectStore = ProjectStore(dir),
    ) = StudioModel(
        scope = backgroundScope,
        store = store,
        presets = { presets },
        compiler = compiler,
        renderer = renderer,
        ledger = SendLedger(lastSent, clock = { 1000 }),
        sender = badge,
        connected = { badge.connected },
        session = session,
        clock = { LocalDateTime.of(2026, 11, 29, 10, 0) },
        compileDispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun theFirstStartCopiesThePresetsAndOpensPartyAOnBank1() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        val s = studio.state.value
        assertEquals(listOf("Party A", "Party B"), s.projects.map { it.name })
        assertEquals(s.projects[0].id, s.projectId)
        assertEquals(0, s.bank)
        assertTrue(s.compiled is Compiled.Ready)
        assertEquals(ContentState.ChangesNotSent, s.bar?.content)
        assertEquals(renderer.render(s.project!!.banks[0]), s.preview)
        studio.selectBank(4)
        runCurrent()
        assertEquals(renderer.render(s.project.banks[4]), studio.state.value.preview)
    }

    @Test
    fun reopeningPicksTheSavedProjectAndBank() = runTest {
        val session = MemorySession()
        model(session = session).open()
        val second = ProjectStore(dir).list()[1].id
        session.projectId = second
        session.bank = 4
        val studio = model(session = session)
        studio.open()
        assertEquals(second, studio.state.value.projectId)
        assertEquals(4, studio.state.value.bank)
    }

    @Test
    fun anEditRecompilesAndIsSaved() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        val before = (studio.state.value.compiled as Compiled.Ready).contentKey
        studio.setMessage(0, "NEW JOKE")
        runCurrent()
        assertEquals("NEW JOKE", studio.state.value.project!!.banks[0].messages[0])
        assertTrue((studio.state.value.compiled as Compiled.Ready).contentKey != before)
        studio.flush()
        val id = studio.state.value.projectId!!
        assertEquals("NEW JOKE", ProjectStore(dir).load(id)!!.banks[0].messages[0])
    }

    @Test
    fun switchingProjectSavesThePendingEditFirst() = runTest {
        val session = MemorySession()
        val studio = model(session = session)
        studio.open()
        val first = studio.state.value.projectId!!
        studio.setMessage(0, "BEFORE THE SWITCH")
        val other = studio.state.value.projects[1].id
        studio.switchTo(other)
        assertEquals(other, studio.state.value.projectId)
        assertEquals(other, session.projectId)
        assertEquals("BEFORE THE SWITCH", ProjectStore(dir).load(first)!!.banks[0].messages[0])
    }

    @Test
    fun aSendShowsProgressThenSuccessAndRecordsIt() = runTest {
        val badge = FakeBadge()
        val lastSent = MemoryLastSent()
        val studio = model(badge = badge, lastSent = lastSent)
        studio.open()
        runCurrent()
        studio.send()
        runCurrent()
        assertEquals(SendSheet.Sending(1, 3), studio.state.value.sheet)
        assertFalse(studio.state.value.bar!!.canSend)
        studio.send() // a second tap while sending does nothing
        badge.gate.complete(Unit)
        runCurrent()
        assertEquals(SendSheet.Sent, studio.state.value.sheet)
        assertEquals(1, badge.sent.size)
        assertEquals(ContentState.UpToDate(at = 1000), studio.state.value.bar?.content)
        assertEquals((studio.state.value.compiled as Compiled.Ready).contentKey, lastSent.value?.contentKey)
    }

    @Test
    fun aFailedSendShowsItsCause() = runTest {
        val badge = FakeBadge().apply { result = SendResult.Error(SendError.Unplugged) }
        val studio = model(badge = badge)
        studio.open()
        runCurrent()
        studio.send()
        badge.gate.complete(Unit)
        runCurrent()
        assertEquals(SendSheet.Failed(SendError.Unplugged.text), studio.state.value.sheet)
        assertEquals(ContentState.LastSendFailed, studio.state.value.bar?.content)
        studio.closeSheet()
        assertEquals(null, studio.state.value.sheet)
    }

    @Test
    fun noBadgeOrTooMuchContentMeansNoSend() = runTest {
        val badge = FakeBadge(connected = false)
        val studio = model(badge = badge)
        studio.open()
        runCurrent()
        studio.send()
        runCurrent()
        assertTrue(badge.sent.isEmpty())
        badge.connected = true
        studio.refreshConnection()
        for (bank in 0 until 8) {
            studio.selectBank(bank)
            studio.setMessage(0, "W".repeat(1000))
        }
        runCurrent()
        assertTrue(studio.state.value.compiled is Compiled.TooLarge)
        studio.send()
        runCurrent()
        assertTrue(badge.sent.isEmpty())
    }
}
