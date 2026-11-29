package io.github.nghorbani.ledbadge.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun release(tag: String, asset: String? = "BadgeStudio-${tag.removePrefix("v")}.apk", url: String? = null) = """
        {"tag_name": "$tag",
         "html_url": "${url ?: "https://github.com/nghorbani/led-badge/releases/tag/$tag"}",
         "draft": false,
         "assets": [${asset?.let { "{\"name\": \"$it\", \"size\": 1}" } ?: ""}]}
    """.trimIndent()

    @Test
    fun versionsCompareAsNumbers() {
        assertTrue(Version.parse("v0.10.0")!! > Version.parse("v0.9.0")!!)
        assertTrue(Version.parse("v1.0.0")!! > Version.parse("v0.99.99")!!)
        assertEquals(Version(0, 1, 4), Version.parse("0.1.4"))
    }

    @Test
    fun onlyPlainThreePartTagsAreAccepted() {
        for (bad in listOf("v1.2", "v1.2.3-beta", "v1.2.3+7", "latest", "v1..3", "", "v1.2.3.4", "va.b.c", "v0.02.0", "v01.2.3", "v1.2.03")) {
            assertNull(bad, Version.parseTag(bad))
        }
        assertEquals(Version(1, 2, 3), Version.parseTag("v1.2.3"))
        assertEquals(Version(0, 10, 0), Version.parseTag("v0.10.0"))
        assertNull(Version.parse("0.01.5"))
    }

    @Test
    fun aNewerReleaseWithItsApkShowsTheRow() {
        val update = Releases.offer(release("v0.2.0"), installed = "0.1.4")!!
        assertEquals("0.2.0", update.version)
        assertEquals("https://github.com/nghorbani/led-badge/releases/tag/v0.2.0", update.url)
    }

    @Test
    fun equalOlderOrMalformedReleasesShowNothing() {
        assertNull(Releases.offer(release("v0.1.4"), installed = "0.1.4"))
        assertNull(Releases.offer(release("v0.1.3"), installed = "0.1.4"))
        assertNull(Releases.offer(release("v0.2"), installed = "0.1.4"))
        assertNull(Releases.offer("not json", installed = "0.1.4"))
        assertNull(Releases.offer("{}", installed = "0.1.4"))
        assertNull(Releases.offer(release("v0.2.0"), installed = "debug"))
    }

    @Test
    fun aReleaseWithoutTheApkShowsNothing() {
        assertNull(Releases.offer(release("v0.2.0", asset = null), installed = "0.1.4"))
        assertNull(Releases.offer(release("v0.2.0", asset = "BadgeStudio-0.1.9.apk"), installed = "0.1.4"))
    }

    @Test
    fun aPageOutsideTheReleasesIsReplacedByTheBuiltOne() {
        val update = Releases.offer(release("v0.2.0", url = "https://example.com/evil"), installed = "0.1.4")!!
        assertEquals("https://github.com/nghorbani/led-badge/releases/tag/v0.2.0", update.url)
        val sneaky = Releases.offer(release("v0.2.0", url = "https://github.com/nghorbani/led-badge/releases/../../other"), installed = "0.1.4")!!
        assertEquals("https://github.com/nghorbani/led-badge/releases/tag/v0.2.0", sneaky.url)
    }

    @Test
    fun aCheckIsDueOncePerDayAndAfterTheClockMovesBack() {
        assertTrue(UpdateSchedule(lastAttempt = null).isDue(now = 5))
        assertFalse(UpdateSchedule(lastAttempt = 1000).isDue(now = 1000 + day - 1))
        assertTrue(UpdateSchedule(lastAttempt = 1000).isDue(now = 1000 + day))
        assertTrue(UpdateSchedule(lastAttempt = 10 * day).isDue(now = day))
    }

    @Test
    fun theServersRetryTimeDefersTheNextCheck() {
        val s = UpdateSchedule(lastAttempt = 0, notBefore = 3 * day)
        assertFalse(s.isDue(now = 2 * day))
        assertTrue(s.isDue(now = 3 * day))
        assertEquals(1000L + 120_000, Releases.retryAt(429, mapOf("retry-after" to "120"), now = 1000))
        assertEquals(1_800_000_000_000L, Releases.retryAt(403, mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "1800000000"), now = 1000))
        assertNull(Releases.retryAt(200, mapOf("retry-after" to "120"), now = 1000))
        assertNull(Releases.retryAt(403, emptyMap(), now = 1000))
    }

    @Test
    fun aRetryTimeThatOverflowsOrRunsBackwardsIsIgnored() {
        val huge = Long.MAX_VALUE.toString()
        assertNull(Releases.retryAt(429, mapOf("retry-after" to huge), now = 1000))
        assertNull(Releases.retryAt(429, mapOf("retry-after" to "-5"), now = 1000))
        assertNull(Releases.retryAt(429, mapOf("retry-after" to "86401"), now = 1000))
        assertEquals(1000L + 86_400_000, Releases.retryAt(429, mapOf("retry-after" to "86400"), now = 1000))
        assertNull(Releases.retryAt(403, mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to huge), now = 1000))
        assertNull(Releases.retryAt(403, mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "-1"), now = 1000))
    }

    private class FakeState(var schedule: UpdateSchedule = UpdateSchedule(null)) : UpdateStateStore {
        override fun read() = schedule
        override fun write(schedule: UpdateSchedule) {
            this.schedule = schedule
        }
    }

    private class FakeSource(open: Boolean = true, val reply: () -> HttpReply) : ReleaseSource {
        var calls = 0
        val gate = CompletableDeferred<Unit>().apply { if (open) complete(Unit) }
        override suspend fun latest(): HttpReply {
            calls++
            gate.await()
            return reply()
        }
    }

    @Test
    fun aCheckRecordsTheAttemptAndReturnsTheOffer() = runTest {
        val state = FakeState()
        val source = FakeSource { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertEquals("0.2.0", checker.checkIfDue()?.version)
        assertEquals(7 * day, state.schedule.lastAttempt)
        assertEquals("0.2.0", checker.checkIfDue()?.version) // not due: the stored offer, no second request
        assertEquals(1, source.calls)
    }

    @Test
    fun aFailedRequestShowsNothingAndWaitsADay() = runTest {
        val state = FakeState()
        val source = FakeSource { throw java.io.IOException("offline") }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertNull(checker.checkIfDue())
        assertEquals(7 * day, state.schedule.lastAttempt)
    }

    @Test
    fun aRateLimitedReplyStoresTheRetryTime() = runTest {
        val state = FakeState()
        val source = FakeSource { HttpReply(429, mapOf("Retry-After" to "3600"), "") }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertNull(checker.checkIfDue())
        assertEquals(7 * day + 3_600_000, state.schedule.notBefore)
    }

    @Test
    fun concurrentTriggersShareOneRequest() = runTest {
        val state = FakeState()
        val source = FakeSource(open = false) { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        val pending = List(3) { async { checker.checkIfDue() } }
        runCurrent()
        source.gate.complete(Unit)
        val results = pending.awaitAll()
        assertEquals(1, source.calls)
        assertEquals(listOf("0.2.0", "0.2.0", "0.2.0"), results.map { it?.version })
    }

    @Test
    fun aCancelledTriggerLeavesTheCheckRunningForTheOthers() = runTest {
        val state = FakeState()
        val source = FakeSource(open = false) { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        val pending = List(3) { async { checker.checkIfDue() } }
        runCurrent()
        pending[0].cancel() // the screen that started the check went away mid-request
        runCurrent()
        source.gate.complete(Unit)
        val results = pending.drop(1).awaitAll()
        assertEquals(listOf("0.2.0", "0.2.0"), results.map { it?.version })
        assertEquals(1, source.calls)
        assertEquals(7 * day, state.schedule.lastAttempt)
    }

    @Test
    fun aCancelledTriggerEndsCancelledWhileTheCheckFinishes() = runTest {
        val state = FakeState()
        val source = FakeSource(open = false) { HttpReply(429, mapOf("Retry-After" to "3600"), "") }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        val trigger = async { checker.checkIfDue() }
        runCurrent()
        trigger.cancel()
        runCurrent()
        assertTrue(trigger.isCancelled)
        assertEquals(7 * day, state.schedule.lastAttempt) // recorded before the request went out
        source.gate.complete(Unit)
        runCurrent()
        assertEquals(7 * day + 3_600_000, state.schedule.notBefore) // the reply still arrived and counted
        assertNull(checker.checkIfDue())
        assertEquals(1, source.calls)
    }

    @Test
    fun triggersCancelledOneAfterAnotherNeverStartASecondRequest() = runTest {
        val state = FakeState()
        val source = FakeSource(open = false) { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        val pending = List(3) { async { checker.checkIfDue() } }
        runCurrent()
        pending[0].cancel()
        runCurrent()
        pending[1].cancel()
        runCurrent()
        source.gate.complete(Unit)
        assertEquals("0.2.0", pending[2].await()?.version)
        assertEquals(1, source.calls)
    }

    @Test
    fun aRetryTimeMoreThanADayAheadIsIgnored() {
        assertTrue(UpdateSchedule(lastAttempt = 0, notBefore = 3 * day).isDue(now = day))
        assertFalse(UpdateSchedule(lastAttempt = day - 1, notBefore = 3 * day).isDue(now = day))
    }

    @Test
    fun aFoundOfferIsShownAgainWithoutASecondRequest() = runTest {
        val state = FakeState()
        val source = FakeSource { HttpReply(200, emptyMap(), release("v0.2.0")) }
        UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day }).checkIfDue()
        // The app starts again an hour later: a new checker over the same stored state.
        val later = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day + 3_600_000 })
        assertEquals("0.2.0", later.checkIfDue()?.version)
        assertEquals(1, source.calls)
    }

    @Test
    fun anOfferFoundAfterTheOnlyTriggerLeftIsStillShown() = runTest {
        val state = FakeState()
        val source = FakeSource(open = false) { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        val trigger = async { checker.checkIfDue() }
        runCurrent()
        trigger.cancel() // the screen went away before the reply came
        source.gate.complete(Unit)
        runCurrent()
        assertEquals("0.2.0", checker.checkIfDue()?.version)
        assertEquals(1, source.calls)
    }

    @Test
    fun aStoredOfferIsHiddenOnceThatVersionIsInstalled() = runTest {
        val state = FakeState(UpdateSchedule(lastAttempt = 7 * day, offer = Offer("0.2.0", Releases.PAGE + "v0.2.0")))
        val source = FakeSource { HttpReply(200, emptyMap(), release("v0.2.0")) }
        val checker = UpdateChecker(source, state, installed = "0.2.0", scope = backgroundScope, clock = { 7 * day + 1 })
        assertNull(checker.checkIfDue())
        assertEquals(0, source.calls)
    }

    @Test
    fun aFailedOrRefusedCheckKeepsTheStoredOffer() = runTest {
        val stored = Offer("0.2.0", Releases.PAGE + "v0.2.0")
        val offline = FakeState(UpdateSchedule(lastAttempt = 0, offer = stored))
        val down = UpdateChecker(FakeSource { throw java.io.IOException("offline") }, offline, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertEquals(stored, down.checkIfDue())
        assertEquals(stored, offline.schedule.offer)
        val limited = FakeState(UpdateSchedule(lastAttempt = 0, offer = stored))
        val refused = UpdateChecker(FakeSource { HttpReply(429, mapOf("Retry-After" to "60"), "") }, limited, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertEquals(stored, refused.checkIfDue())
        assertEquals(stored, limited.schedule.offer)
    }

    @Test
    fun aReleaseThatIsNoLongerNewerClearsTheStoredOffer() = runTest {
        val state = FakeState(UpdateSchedule(lastAttempt = 0, offer = Offer("0.2.0", Releases.PAGE + "v0.2.0")))
        val source = FakeSource { HttpReply(200, emptyMap(), release("v0.1.4")) }
        val checker = UpdateChecker(source, state, installed = "0.1.4", scope = backgroundScope, clock = { 7 * day })
        assertNull(checker.checkIfDue())
        assertNull(state.schedule.offer)
    }
}
