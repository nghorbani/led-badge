package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectSink
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.send.ContentState
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.update.HttpReply
import io.github.nghorbani.ledbadge.update.Offer
import io.github.nghorbani.ledbadge.update.Releases
import io.github.nghorbani.ledbadge.update.UpdateChecker
import io.github.nghorbani.ledbadge.update.UpdateSchedule
import io.github.nghorbani.ledbadge.update.UpdateStateStore
import io.github.nghorbani.ledbadge.usb.SendError
import io.github.nghorbani.ledbadge.usb.SendResult
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    private class MemorySession(
        override var projectId: String? = null,
        override var bank: Int = 0,
        override var tipDismissed: Boolean = false,
    ) : StudioSession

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

    /** Saves through [store] after failing [failures] times. */
    private class FlakySink(val store: ProjectStore, var failures: Int) : ProjectSink {
        override suspend fun save(id: String, project: Project, revision: Long): Boolean {
            if (failures > 0) {
                failures--
                throw IOException("disk full")
            }
            return store.save(id, project, revision)
        }
    }

    /** Runs compiles only when the test calls [release], so one can still be running when a switch lands. */
    private class HeldDispatcher : CoroutineDispatcher() {
        private val held = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            held += block
        }

        fun release() {
            while (held.isNotEmpty()) held.removeFirst().run()
        }
    }

    /** Saves through [store] once [gate] opens, so a switch can be caught while it saves. */
    private class GatedSink(val store: ProjectStore) : ProjectSink {
        val gate = CompletableDeferred<Unit>()

        override suspend fun save(id: String, project: Project, revision: Long): Boolean {
            gate.await()
            return store.save(id, project, revision)
        }
    }

    private fun TestScope.model(
        session: StudioSession = MemorySession(),
        badge: FakeBadge = FakeBadge(),
        lastSent: MemoryLastSent = MemoryLastSent(),
        store: ProjectStore = ProjectStore(dir),
        sink: ProjectSink = store,
        sender: BadgeSender = badge,
        ledger: SendLedger = SendLedger(lastSent, clock = { 1000 }),
        updates: UpdateChecker? = null,
        scope: CoroutineScope = backgroundScope,
        compileDispatcher: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
        compilers: () -> ProjectCompiler = { compiler },
        renderers: () -> BankRenderer = { renderer },
    ) = StudioModel(
        scope = scope,
        store = store,
        sink = sink,
        presets = { presets },
        compiler = compilers,
        renderer = renderers,
        ledger = ledger,
        sender = sender,
        connected = { badge.connected },
        session = session,
        updates = updates,
        clock = { LocalDateTime.of(2026, 11, 29, 10, 0) },
        compileDispatcher = compileDispatcher,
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

    @Test
    fun aSendRightAfterAnEditWaitsForThatEditsCompile() = runTest {
        val badge = FakeBadge()
        val studio = model(badge = badge)
        studio.open()
        runCurrent()
        studio.setMessage(0, "JUST TYPED")
        studio.send() // the compile of "JUST TYPED" has not run yet: the press waits for it
        assertTrue(badge.sent.isEmpty())
        runCurrent()
        assertEquals(1, badge.sent.size)
        assertTrue(badge.sent[0].contentEquals((studio.state.value.compiled as Compiled.Ready).buffer))
        assertTrue(studio.state.value.sheet is SendSheet.Sending)
    }

    @Test
    fun aSendWaitingForItsCompileIsDroppedWhenAnotherProjectOpens() = runTest {
        val badge = FakeBadge()
        val compiles = HeldDispatcher()
        val studio = model(badge = badge, compileDispatcher = compiles)

        fun landCompiles() {
            runCurrent()
            compiles.release()
            runCurrent()
        }
        studio.open()
        landCompiles()
        studio.setMessage(0, "JUST TYPED")
        studio.send() // waits for the compile of "JUST TYPED"
        val other = studio.state.value.projects[1].id
        studio.switchTo(other) // opens before that compile lands
        landCompiles()
        assertEquals(other, studio.state.value.projectId)
        assertTrue(studio.state.value.compiled is Compiled.Ready)
        assertTrue(badge.sent.isEmpty()) // the press was for the other project
        assertNull(studio.state.value.sheet)
    }

    @Test
    fun aSendStartedWhileASwitchSavesKeepsItsProjectOpen() = runTest {
        val store = ProjectStore(dir)
        val sink = GatedSink(store)
        val badge = FakeBadge()
        val studio = model(store = store, sink = sink, badge = badge)
        studio.open()
        runCurrent()
        val first = studio.state.value.projectId!!
        studio.setMessage(0, "SLOW SAVE")
        runCurrent()
        val switching = launch { studio.switchTo(studio.state.value.projects[1].id) }
        runCurrent() // the switch now waits for the save
        studio.send()
        runCurrent()
        sink.gate.complete(Unit)
        switching.join()
        assertEquals(first, studio.state.value.projectId)
        assertTrue(studio.state.value.sheet is SendSheet.Sending)
        badge.gate.complete(Unit)
        runCurrent()
        assertEquals(SendSheet.Sent, studio.state.value.sheet)
    }

    @Test
    fun aSendStartedWhileANewProjectIsMadeKeepsItsProjectOpen() = runTest {
        val store = ProjectStore(dir)
        val sink = GatedSink(store)
        val badge = FakeBadge()
        val studio = model(store = store, sink = sink, badge = badge)
        studio.open()
        runCurrent()
        val first = studio.state.value.projectId!!
        studio.setMessage(0, "SLOW SAVE")
        runCurrent()
        val making = launch { studio.newFromPreset(1) }
        runCurrent()
        studio.send()
        runCurrent()
        sink.gate.complete(Unit)
        making.join()
        assertEquals(first, studio.state.value.projectId)
        assertTrue(studio.state.value.sheet is SendSheet.Sending)
        assertEquals(3, studio.state.value.projects.size) // the new project is there to pick later
    }

    @Test
    fun aFinishedSheetGoesAwayWhenAnotherProjectOpensAndNoSwitchWhileSending() = runTest {
        val badge = FakeBadge().apply { result = SendResult.Error(SendError.NotFound) }
        val studio = model(badge = badge)
        studio.open()
        runCurrent()
        val first = studio.state.value.projectId!!
        val other = studio.state.value.projects[1].id
        studio.send()
        runCurrent()
        studio.switchTo(other) // refused while the send runs
        assertEquals(first, studio.state.value.projectId)
        badge.gate.complete(Unit)
        runCurrent()
        assertTrue(studio.state.value.sheet is SendSheet.Failed)
        studio.switchTo(other)
        assertEquals(other, studio.state.value.projectId)
        assertNull(studio.state.value.sheet)
    }

    @Test
    fun anEffectFromTheSheetChangesTheOpenBankAndIsSaved() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        val before = (studio.state.value.compiled as Compiled.Ready).contentKey
        studio.applyEffect(Effect(mode = BankMode.LASER, speed = 7, blink = true, border = true))
        runCurrent()
        val bank = studio.state.value.project!!.banks[0]
        assertEquals(Effect(BankMode.LASER, 7, true, true), Effects.of(bank))
        assertTrue((studio.state.value.compiled as Compiled.Ready).contentKey != before)
        studio.flush()
        assertEquals(BankMode.LASER, ProjectStore(dir).load(studio.state.value.projectId!!)!!.banks[0].mode)
    }

    @Test
    fun backToScrollUsesTheDirectionTheBankLastScrolled() = runTest {
        val studio = model()
        studio.open()
        val effect = Effects.of(studio.state.value.project!!.banks[0])
        studio.applyEffect(effect.copy(mode = BankMode.SCROLL_UP))
        studio.applyEffect(effect.copy(mode = BankMode.LASER))
        studio.backToScroll()
        assertEquals(BankMode.SCROLL_UP, studio.state.value.project!!.banks[0].mode)
        studio.selectBank(4) // Party A's laser bank: it never scrolled here
        studio.backToScroll()
        assertEquals(BankMode.SCROLL_LEFT, studio.state.value.project!!.banks[4].mode)
    }

    @Test
    fun aMovedBankKeepsTheSelectionAndItsScrollDirection() = runTest {
        val studio = model()
        studio.open()
        val banks = studio.state.value.project!!.banks
        studio.selectBank(2)
        val effect = Effects.of(banks[2])
        studio.applyEffect(effect.copy(mode = BankMode.SCROLL_DOWN))
        studio.applyEffect(effect.copy(mode = BankMode.STILL))
        studio.moveBank(from = 2, to = 5)
        val moved = studio.state.value.project!!.banks
        assertEquals(5, studio.state.value.bank)
        assertEquals(banks[2].messages, moved[5].messages)
        assertEquals(banks[3], moved[2])
        studio.backToScroll()
        assertEquals(BankMode.SCROLL_DOWN, studio.state.value.project!!.banks[5].mode)
        studio.moveBank(from = 0, to = 1) // another bank moves past: the selection stays on its bank
        assertEquals(5, studio.state.value.bank)
        studio.flush()
        assertEquals(banks[2].messages, ProjectStore(dir).load(studio.state.value.projectId!!)!!.banks[5].messages)
    }

    @Test
    fun aDuplicateGoesIntoTheNextEmptyBankOrIsRefused() = runTest {
        val studio = model()
        studio.open()
        assertFalse(studio.duplicateBank(0)) // Party A uses all eight banks
        studio.clearBank(2)
        assertTrue(studio.duplicateBank(0))
        val banks = studio.state.value.project!!.banks
        assertEquals(banks[0], banks[2])
    }

    @Test
    fun aClearedBankComesBackWithUndoUntilTheNextEdit() = runTest {
        val studio = model()
        studio.open()
        val before = studio.state.value.project!!.banks[1]
        studio.clearBank(1)
        assertEquals(1, studio.state.value.cleared)
        assertTrue(Banks.isEmpty(studio.state.value.project!!.banks[1]))
        studio.undoClear()
        assertEquals(before, studio.state.value.project!!.banks[1])
        assertNull(studio.state.value.cleared)
        studio.clearBank(1)
        studio.setMessage(0, "SOMETHING ELSE")
        assertNull(studio.state.value.cleared)
        studio.undoClear() // too late: nothing comes back
        assertTrue(Banks.isEmpty(studio.state.value.project!!.banks[1]))
    }

    @Test
    fun aDuplicateTakesTheScrollDirectionOfTheBankItCopies() = runTest {
        val studio = model()
        studio.open()
        val first = Effects.of(studio.state.value.project!!.banks[0])
        studio.applyEffect(first.copy(mode = BankMode.SCROLL_UP))
        studio.applyEffect(first.copy(mode = BankMode.LASER))
        studio.selectBank(2)
        val third = Effects.of(studio.state.value.project!!.banks[2])
        studio.applyEffect(third.copy(mode = BankMode.SCROLL_DOWN))
        studio.applyEffect(third.copy(mode = BankMode.STILL))
        studio.clearBank(2)
        assertTrue(studio.duplicateBank(0)) // into bank 3, the first empty one after bank 1
        studio.selectBank(2)
        studio.backToScroll()
        assertEquals(BankMode.SCROLL_UP, studio.state.value.project!!.banks[2].mode)
    }

    @Test
    fun theFirstStartTipShowsUntilItIsClosed() = runTest {
        val session = MemorySession()
        val studio = model(session = session)
        studio.open()
        assertTrue(studio.state.value.tip)
        studio.dismissTip()
        assertFalse(studio.state.value.tip)
        assertTrue(session.tipDismissed)
        val again = model(session = session)
        again.open()
        assertFalse(again.state.value.tip)
    }

    @Test
    fun aSuccessfulSendClosesTheTipAndAFailedOneKeepsIt() = runTest {
        val badge = FakeBadge()
        badge.result = SendResult.Error(SendError.NotFound)
        val studio = model(badge = badge)
        studio.open()
        runCurrent()
        studio.send()
        badge.gate.complete(Unit)
        runCurrent()
        assertTrue(studio.state.value.sheet is SendSheet.Failed)
        assertTrue(studio.state.value.tip)
        val second = FakeBadge()
        val again = model(badge = second)
        again.open()
        runCurrent()
        again.send()
        second.gate.complete(Unit)
        runCurrent()
        assertEquals(SendSheet.Sent, again.state.value.sheet)
        assertFalse(again.state.value.tip)
    }

    @Test
    fun hintsMarkPhoneFontCharactersAndUnknownShortcodesOfTheOpenBank() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        studio.setMessage(1, "A語 :nosuch: :mug:")
        runCurrent()
        val hints = studio.state.value.hints
        assertEquals(studio.state.value.project!!.banks[0].messages.size, hints.size)
        assertEquals("A語 :nosuch: :mug:", hints[1].text)
        assertEquals(listOf(MessageHints.Mark(1, 2, "語")), hints[1].fallbacks)
        assertEquals(listOf(MessageHints.Mark(3, 11, "nosuch")), hints[1].unknown)
        assertTrue(hints[0].isEmpty)
        studio.selectBank(1)
        assertEquals(emptyList<MessageHints>(), studio.state.value.hints) // none from the bank before
        runCurrent()
        assertEquals(studio.state.value.project!!.banks[1].messages.size, studio.state.value.hints.size)
    }

    @Test
    fun hintsKeepTheMessageAsTypedAndMarkOnlyWhenOffsetsMatch() {
        val renderer = BankRenderer(TextLayout(BadgeAssets.load(), GlyphRasterizer.NONE))
        // A newline and a no-break space become plain spaces in the layout, one for one.
        val spaced = MessageHints.of("HI\n\u8A9E\u00A0:nosuch:", renderer.laid("HI\n\u8A9E\u00A0:nosuch:"))
        assertEquals("HI\n\u8A9E\u00A0:nosuch:", spaced.text)
        assertTrue(spaced.aligned)
        assertEquals(listOf(MessageHints.Mark(3, 4, "\u8A9E")), spaced.fallbacks)
        assertEquals(listOf(MessageHints.Mark(5, 13, "nosuch")), spaced.unknown)
        // A decomposed accent is composed by the layout, so its offsets no longer match the field.
        val decomposed = MessageHints.of("e\u0301 \u8A9E", renderer.laid("e\u0301 \u8A9E"))
        assertEquals("e\u0301 \u8A9E", decomposed.text)
        assertFalse(decomposed.aligned)
        // The composed accent is named too: the badge font has no \u00E9.
        assertEquals(listOf("\u00E9", "\u8A9E"), decomposed.fallbacks.map { it.text })
    }

    @Test
    fun aMessageGetsItsOwnEffectInItsPlaceAndItsBankOpens() = runTest {
        val session = MemorySession()
        val studio = model(session = session)
        studio.open()
        runCurrent()
        studio.clearBank(6)
        studio.clearBank(7)
        studio.applyEffect(Effect(BankMode.SCROLL_RIGHT, speed = 3, blink = false, border = false))
        val before = studio.state.value.project!!
        val laser = Effect(BankMode.LASER, speed = 5, blink = true, border = false)
        assertTrue(studio.setMessageEffect(1, laser))
        val s = studio.state.value
        assertEquals(1, s.bank)
        assertEquals(1, session.bank)
        val banks = s.project!!.banks
        assertEquals(listOf(before.banks[0].messages[1]), banks[1].messages)
        assertEquals(laser, Effects.of(banks[1]))
        assertEquals(before.banks[0].messages.take(1), banks[0].messages)
        assertEquals(before.banks[0].messages.drop(2), banks[2].messages)
        assertEquals(Effects.of(before.banks[0]), Effects.of(banks[2]))
        assertEquals(before.banks[1], banks[3])
        // "Back to scroll" on the message's bank scrolls the way its old bank did.
        studio.backToScroll()
        assertEquals(BankMode.SCROLL_RIGHT, studio.state.value.project!!.banks[1].mode)
    }

    @Test
    fun aMessageKeepsItsBankWhenItsEffectIsUnchangedOrThereIsNoRoom() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        val before = studio.state.value.project!!
        assertTrue(studio.setMessageEffect(1, Effects.of(before.banks[0])))
        assertEquals(before, studio.state.value.project)
        assertFalse(studio.setMessageEffect(1, Effect(BankMode.LASER, speed = 5, blink = false, border = false)))
        assertEquals(before, studio.state.value.project)
        assertEquals(0, studio.state.value.bank)
    }

    @Test
    fun aHiddenMessageGetsItsOwnBankEvenWithTheEffectItsBankHas() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        studio.clearBank(7)
        val laser = Effect(BankMode.LASER, speed = 5, blink = false, border = false)
        studio.applyEffect(laser) // message 2 on is kept but not shown
        val before = studio.state.value.project!!
        assertTrue(studio.setMessageEffect(1, laser))
        val banks = studio.state.value.project!!.banks
        assertEquals(1, studio.state.value.bank)
        assertEquals(listOf(before.banks[0].messages[1]), banks[1].messages)
        assertEquals(laser, Effects.of(banks[1]))
        assertEquals(before.banks[0].messages.size - 1, banks[0].messages.size)
    }

    @Test
    fun aSpriteDrawnLaterLightsUpWhereItsShortcodeWasTyped() = runTest {
        var drawing = renderer
        val studio = model(compilers = { ProjectCompiler(drawing) }, renderers = { drawing })
        studio.open()
        runCurrent()
        studio.setMessage(0, "HI :my_dot:")
        runCurrent()
        assertEquals(listOf("my_dot"), studio.state.value.hints[0].unknown.map { it.text })
        drawing = BankRenderer(
            TextLayout(BadgeAssets.load().withOwnSprites(mapOf("my_dot" to Bitmap1.fromRows(listOf("#")))), GlyphRasterizer.NONE),
        )
        studio.redraw()
        runCurrent()
        val s = studio.state.value
        assertTrue(s.hints[0].unknown.isEmpty())
        val bank = s.project!!.banks[0]
        assertEquals(drawing.render(bank), s.preview)
        assertEquals(drawing.render(bank), s.thumbnails[0]) // the bank did not change, its picture did
    }

    @Test
    fun aSendWaitingForItsCompileStillGoesOutAfterARedraw() = runTest {
        var drawing = renderer
        val badge = FakeBadge()
        val studio = model(badge = badge, compilers = { ProjectCompiler(drawing) }, renderers = { drawing })
        studio.open()
        runCurrent()
        studio.setMessage(0, "HI :my_dot:")
        studio.send() // waits for the compile of the edit
        drawing = BankRenderer(
            TextLayout(BadgeAssets.load().withOwnSprites(mapOf("my_dot" to Bitmap1.fromRows(listOf("#")))), GlyphRasterizer.NONE),
        )
        studio.redraw() // a sprite was saved meanwhile: the compile starts over
        assertTrue(badge.sent.isEmpty())
        runCurrent()
        assertEquals(1, badge.sent.size)
        assertTrue(badge.sent[0].contentEquals((studio.state.value.compiled as Compiled.Ready).buffer))
        assertTrue(studio.state.value.hints[0].unknown.isEmpty()) // what went out has the new sprite
    }

    @Test
    fun aRedrawBeforeAProjectIsOpenDoesNothing() = runTest {
        val studio = model()
        studio.redraw()
        runCurrent()
        assertEquals(null, studio.state.value.project)
        assertEquals(null, studio.state.value.compiled)
    }

    @Test
    fun everyBankHasAStillThumbnailThatFollowsItsEdits() = runTest {
        val studio = model()
        studio.open()
        runCurrent()
        val banks = studio.state.value.project!!.banks
        val first = studio.state.value.thumbnails
        assertEquals(banks.map { renderer.render(it) }, first)
        studio.setMessage(0, "HI")
        runCurrent()
        assertEquals(renderer.render(studio.state.value.project!!.banks[0]), studio.state.value.thumbnails[0])
        // An unchanged bank keeps the picture it had; only the edited one is drawn again.
        assertSame(first[3], studio.state.value.thumbnails[3])
    }

    @Test
    fun typingDoesNotRewriteTheSavedBankEachTime() = runTest {
        var bankWrites = 0
        val session = object : StudioSession {
            override var projectId: String? = null
            override var tipDismissed = false
            override var bank: Int = 0
                set(value) {
                    bankWrites++
                    field = value
                }
        }
        val studio = model(session = session)
        studio.open()
        val before = bankWrites
        studio.setMessage(0, "H")
        studio.setMessage(0, "HI")
        studio.setMessage(0, "HI!")
        assertEquals(before, bankWrites)
        studio.moveBank(from = 0, to = 1)
        assertEquals(1, session.bank)
    }

    @Test
    fun actionsOutsideTheBadgesRangesChangeNothing() = runTest {
        val studio = model()
        studio.open()
        val before = studio.state.value.project!!
        studio.applyEffect(Effect(mode = 9, speed = 4, blink = false, border = false))
        studio.applyEffect(Effect(mode = BankMode.LASER, speed = 9, blink = false, border = false))
        studio.applyEffect(Effect(mode = BankMode.LASER, speed = 0, blink = false, border = false))
        studio.moveBank(from = -1, to = 2)
        studio.moveBank(from = 3, to = 8)
        studio.moveBank(from = 3, to = 3)
        assertFalse(studio.duplicateBank(-1))
        assertFalse(studio.duplicateBank(8))
        studio.setBrightness(0)
        assertEquals(before, studio.state.value.project)
        assertEquals(0, studio.state.value.bank)
    }

    @Test
    fun brightnessTakesTheBadgesFourSteps() = runTest {
        val studio = model()
        studio.open()
        studio.setBrightness(100)
        assertEquals(100, studio.state.value.project!!.brightness)
        studio.setBrightness(60)
        assertEquals(100, studio.state.value.project!!.brightness)
    }

    @Test
    fun addingAndRemovingMessagesEditsTheOpenBank() = runTest {
        val studio = model()
        studio.open()
        val before = studio.state.value.project!!.banks[0].messages
        studio.addMessage()
        assertEquals(before + "", studio.state.value.project!!.banks[0].messages)
        studio.removeMessage(0)
        assertEquals(before.drop(1) + "", studio.state.value.project!!.banks[0].messages)
        studio.flush()
        assertEquals(before.drop(1) + "", ProjectStore(dir).load(studio.state.value.projectId!!)!!.banks[0].messages)
    }

    @Test
    fun aNewProjectFromAPresetOpensAfterTheEditIsSaved() = runTest {
        val studio = model()
        studio.open()
        val first = studio.state.value.projectId!!
        studio.selectBank(2)
        studio.setMessage(0, "KEEP ME")
        studio.newFromPreset(1)
        val s = studio.state.value
        assertEquals(3, s.projects.size)
        assertTrue(s.projectId != first)
        assertEquals(0, s.bank)
        assertEquals("Party B", s.project!!.name)
        assertEquals("KEEP ME", ProjectStore(dir).load(first)!!.banks[2].messages[0])
    }

    @Test
    fun aProjectThatCannotBeCreatedLeavesTheOpenOneAndShowsTheWarning() = runTest {
        val studio = model()
        studio.open()
        val first = studio.state.value.projectId!!
        dir.deleteRecursively()
        dir.writeText("not a folder") // nothing can be written in it now
        studio.newFromPreset(0)
        assertEquals(first, studio.state.value.projectId)
        assertTrue(studio.state.value.saveFailed)
    }

    @Test
    fun theSaveWarningGoesAwayOnceASaveWorksAgain() = runTest {
        val store = ProjectStore(dir)
        val studio = model(store = store, sink = FlakySink(store, failures = 1))
        studio.open()
        studio.setMessage(0, "FIRST TRY")
        studio.flush()
        assertTrue(studio.state.value.saveFailed)
        studio.flush()
        assertFalse(studio.state.value.saveFailed)
        assertEquals("FIRST TRY", store.load(studio.state.value.projectId!!)!!.banks[0].messages[0])
    }

    @Test
    fun aProjectWhoseEditCannotBeSavedStaysOpen() = runTest {
        val store = ProjectStore(dir)
        val studio = model(store = store, sink = FlakySink(store, failures = Int.MAX_VALUE))
        studio.open()
        val first = studio.state.value.projectId!!
        studio.setMessage(0, "UNSAVED")
        studio.switchTo(studio.state.value.projects[1].id)
        assertEquals(first, studio.state.value.projectId)
        studio.switchTo(first) // the open project: nothing reloads over the pending edit
        assertEquals("UNSAVED", studio.state.value.project!!.banks[0].messages[0])
        assertTrue(studio.state.value.saveFailed)
    }

    @Test
    fun anUpdateCheckPutsTheOfferInTheState() = runTest {
        val body = """{"tag_name":"v9.9.9","assets":[{"name":"BadgeStudio-9.9.9.apk"}]}"""
        val checker = UpdateChecker(
            source = { HttpReply(200, emptyMap(), body) },
            state = object : UpdateStateStore {
                var schedule = UpdateSchedule(null)
                override fun read() = schedule
                override fun write(schedule: UpdateSchedule) {
                    this.schedule = schedule
                }
            },
            installed = "0.2.0",
            scope = backgroundScope,
        )
        val studio = model(updates = checker)
        studio.open()
        studio.checkForUpdate()
        runCurrent()
        assertEquals(Offer("9.9.9", Releases.PAGE + "v9.9.9"), studio.state.value.offer)
    }

    @Test
    fun aSendThatThrowsShowsAFailureAndClearsTheRecord() = runTest {
        val lastSent = MemoryLastSent(LastSent("old", 1))
        val throwing = BadgeSender { _, _ -> throw IllegalStateException("broken") }
        val studio = model(sender = throwing, lastSent = lastSent)
        studio.open()
        runCurrent()
        studio.send()
        runCurrent()
        assertTrue(studio.state.value.sheet is SendSheet.Failed)
        assertEquals(ContentState.LastSendFailed, studio.state.value.bar?.content)
        assertNull(lastSent.value)
    }

    @Test
    fun aSendCutShortByTheScreenClosingCountsAsFailed() = runTest {
        val lastSent = MemoryLastSent()
        val ledger = SendLedger(lastSent, clock = { 1000 })
        val screen = CoroutineScope(backgroundScope.coroutineContext + Job())
        val studio = model(lastSent = lastSent, ledger = ledger, scope = screen)
        studio.open()
        runCurrent()
        studio.send()
        runCurrent()
        val compiled = studio.state.value.compiled!!
        screen.cancel() // the screen went away mid-transfer
        runCurrent()
        assertNull(lastSent.value)
        assertEquals(ContentState.LastSendFailed, ledger.bar(connected = true, compiled = compiled).content)
    }
}
