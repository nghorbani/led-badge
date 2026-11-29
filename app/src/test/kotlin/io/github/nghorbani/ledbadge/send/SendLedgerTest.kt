package io.github.nghorbani.ledbadge.send

import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendLedgerTest {
    private val compiler = ProjectCompiler(BankRenderer(TextLayout(BadgeAssets.load(), GlyphRasterizer.NONE)))
    private val partyA = BadgeAssets.preset("A")

    private class MemoryStore(var value: LastSent? = null) : LastSentStore {
        override fun read() = value
        override fun write(value: LastSent?) {
            this.value = value
        }
    }

    private fun compile(project: Project, minute: Int = 0) = compiler.compile(project, LocalDateTime.of(2026, 11, 28, 22, minute))

    private fun edited(project: Project) = project.copy(banks = listOf(project.banks[0].copy(messages = listOf("NEW JOKE"))) + project.banks.drop(1))

    @Test
    fun nothingSentYetMeansChangesNotSent() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        val bar = ledger.bar(connected = true, compiled = compile(partyA))
        assertEquals(ContentState.ChangesNotSent, bar.content)
        assertTrue(bar.canSend)
    }

    @Test
    fun aSentProjectStaysUpToDateWhatEverTheTime() {
        val store = MemoryStore()
        val ledger = SendLedger(store, clock = { 1000 })
        val ticket = ledger.begin(compile(partyA, minute = 1) as Compiled.Ready)
        ledger.succeeded(ticket)
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(connected = true, compiled = compile(partyA, minute = 41)).content)
        assertEquals(ContentState.UpToDate(at = 1000), SendLedger(store, clock = { 2000 }).bar(true, compile(partyA)).content)
    }

    @Test
    fun anyContentOrSettingChangeCountsAsChanged() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        ledger.succeeded(ledger.begin(compile(partyA) as Compiled.Ready))
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(edited(partyA))).content)
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(partyA.copy(brightness = 100))).content)
        val blinking = partyA.copy(banks = listOf(partyA.banks[0].copy(blink = true)) + partyA.banks.drop(1))
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(blinking)).content)
    }

    @Test
    fun anEditDuringTheSendStaysChangesNotSent() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        val ticket = ledger.begin(compile(partyA) as Compiled.Ready)
        val duringSend = compile(edited(partyA))
        ledger.succeeded(ticket)
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, duringSend).content)
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aFailedOrPartialSendClearsTheRecord() {
        val store = MemoryStore()
        val ledger = SendLedger(store, clock = { 1000 })
        ledger.succeeded(ledger.begin(compile(partyA) as Compiled.Ready))
        ledger.failed(ledger.begin(compile(partyA) as Compiled.Ready))
        assertNull(store.value)
        assertEquals(ContentState.LastSendFailed, ledger.bar(true, compile(partyA)).content)
        ledger.succeeded(ledger.begin(compile(partyA) as Compiled.Ready))
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aSendThatNeverReportsBackLeavesNoUpToDateRecord() {
        val store = MemoryStore()
        val first = SendLedger(store, clock = { 1000 })
        first.succeeded(first.begin(compile(partyA) as Compiled.Ready))
        // The next send starts and the app dies before the transfer ends.
        SendLedger(store, clock = { 2000 }).begin(compile(partyA) as Compiled.Ready)
        assertEquals(ContentState.ChangesNotSent, SendLedger(store, clock = { 3000 }).bar(true, compile(partyA)).content)
    }

    @Test
    fun aLateResultOfAnOlderSendIsIgnored() {
        val store = MemoryStore()
        val ledger = SendLedger(store, clock = { 1000 })
        val older = ledger.begin(compile(edited(partyA)) as Compiled.Ready)
        val newer = ledger.begin(compile(partyA) as Compiled.Ready)
        ledger.succeeded(newer)
        ledger.failed(older)
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(true, compile(partyA)).content)
        ledger.succeeded(older)
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(edited(partyA))).content)
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aSecondResultOfTheSameSendIsIgnored() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        val ticket = ledger.begin(compile(partyA) as Compiled.Ready)
        ledger.succeeded(ticket)
        ledger.failed(ticket)
        assertEquals(ContentState.UpToDate(at = 1000), ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aSendFromTheUsbTestLeavesNothingUpToDate() {
        val store = MemoryStore()
        val ledger = SendLedger(store, clock = { 1000 })
        ledger.succeeded(ledger.begin(compile(partyA) as Compiled.Ready))
        ledger.forget()
        assertNull(store.value)
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aSendRunningWhenTheUsbTestWroteTheBadgeCountsForNothing() {
        val store = MemoryStore()
        val ledger = SendLedger(store, clock = { 1000 })
        val running = ledger.begin(compile(partyA) as Compiled.Ready)
        ledger.forget()
        ledger.succeeded(running)
        assertNull(store.value)
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun aFailureBeforeTheUsbTestIsNoLongerShown() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        ledger.failed(ledger.begin(compile(partyA) as Compiled.Ready))
        ledger.forget()
        assertEquals(ContentState.ChangesNotSent, ledger.bar(true, compile(partyA)).content)
    }

    @Test
    fun noBadgeMeansNoSendButTheContentStateStays() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        ledger.succeeded(ledger.begin(compile(partyA) as Compiled.Ready))
        val bar = ledger.bar(connected = false, compiled = compile(partyA))
        assertFalse(bar.canSend)
        assertEquals(ContentState.UpToDate(at = 1000), bar.content)
    }

    @Test
    fun aProjectOverTheLimitCannotBeSent() {
        val long = "W".repeat(1000)
        val huge = partyA.copy(banks = partyA.banks.map { it.copy(mode = 0, messages = listOf(long)) })
        val bar = SendLedger(MemoryStore(), clock = { 1000 }).bar(connected = true, compiled = compile(huge))
        val content = bar.content as ContentState.TooLarge
        assertTrue(content.overByColumns > 0)
        assertFalse(bar.canSend)
    }

    @Test
    fun whileSendingTheBarShowsProgressAndRefusesASecondSend() {
        val ledger = SendLedger(MemoryStore(), clock = { 1000 })
        val bar = ledger.bar(connected = true, compiled = compile(partyA), progress = 3 to 110)
        assertEquals(ContentState.Sending(3, 110), bar.content)
        assertFalse(bar.canSend)
    }
}
