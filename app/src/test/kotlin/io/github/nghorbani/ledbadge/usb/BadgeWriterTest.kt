package io.github.nghorbani.ledbadge.usb

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeWriterTest {
    /**
     * Records every write; `failAt` makes that 1-based block come back short, `throwAt` makes it
     * throw, and `onWrite` runs with the block number before the write returns. Reads return the
     * queued `replies` one by one, then time out.
     */
    private class FakeConnection(
        override val hasOutEndpoint: Boolean,
        override val hasInEndpoint: Boolean = false,
        private val failAt: Int? = null,
        private val throwAt: Int? = null,
        private val onWrite: (block: Int) -> Unit = {},
        replies: List<ByteArray> = emptyList(),
        private val onRead: () -> Unit = {},
    ) : BadgeConnection {
        val endpointWrites = mutableListOf<ByteArray>()
        val setReportWrites = mutableListOf<ByteArray>()
        val replies = ConcurrentLinkedQueue(replies)
        @Volatile var reads = 0
        @Volatile var readsAfterClose = 0
        @Volatile var closed = 0

        private fun write(log: MutableList<ByteArray>, block: ByteArray): Int {
            log += block
            onWrite(log.size)
            if (log.size == throwAt) throw IllegalStateException("usb stack exploded")
            return if (log.size == failAt) -1 else block.size
        }

        override fun writeToEndpoint(block: ByteArray, timeoutMs: Int) = write(endpointWrites, block)
        override fun writeSetReport(block: ByteArray, timeoutMs: Int) = write(setReportWrites, block)

        override fun readFromEndpoint(buffer: ByteArray, timeoutMs: Int): Int {
            reads++
            if (closed > 0) readsAfterClose++
            onRead()
            val reply = replies.poll() ?: run {
                Thread.sleep(1)
                return -1
            }
            reply.copyInto(buffer)
            return reply.size
        }

        override fun close() {
            closed++
        }
    }

    private val blocks = List(5) { i -> ByteArray(64) { i.toByte() } }

    private fun waitUntil(condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        return condition()
    }

    @Test
    fun writesEveryBlockToTheOutEndpointInOrder() {
        val conn = FakeConnection(hasOutEndpoint = true)
        val progress = mutableListOf<Pair<Int, Int>>()
        val outcome = BadgeWriter.write(blocks, conn) { sent, total -> progress += sent to total }
        assertEquals(WriteOutcome.Done(blocks = 5, viaSetReport = false), outcome)
        assertEquals(blocks.map { it.toList() }, conn.endpointWrites.map { it.toList() })
        assertTrue(conn.setReportWrites.isEmpty())
        assertEquals((1..5).map { it to 5 }, progress)
        assertEquals(1, conn.closed)
    }

    @Test
    fun usesSetReportWhenThereIsNoOutEndpoint() {
        val conn = FakeConnection(hasOutEndpoint = false)
        val outcome = BadgeWriter.write(blocks, conn)
        assertEquals(WriteOutcome.Done(blocks = 5, viaSetReport = true), outcome)
        assertEquals(5, conn.setReportWrites.size)
        assertTrue(conn.endpointWrites.isEmpty())
        assertEquals(1, conn.closed)
    }

    @Test
    fun shortWriteStopsAtThatBlock() {
        val conn = FakeConnection(hasOutEndpoint = true, failAt = 3)
        val outcome = BadgeWriter.write(blocks, conn)
        assertEquals(WriteOutcome.Failed(block = 3, total = 5), outcome)
        assertEquals(3, conn.endpointWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun unplugDuringTheWriteIsReportedAsUnplugged() {
        val conn = FakeConnection(hasOutEndpoint = true)
        var checks = 0
        val outcome = BadgeWriter.write(blocks, conn, isUnplugged = { ++checks > 2 })
        assertEquals(WriteOutcome.Unplugged, outcome)
        assertEquals(2, conn.endpointWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun shortWriteWhileTheBadgeIsUnpluggedIsReportedAsUnplugged() {
        var unplugged = false
        // The detach arrives while block 2 is on its way, and that write comes back short.
        val conn = FakeConnection(hasOutEndpoint = true, failAt = 2, onWrite = { if (it == 2) unplugged = true })
        val outcome = BadgeWriter.write(blocks, conn, isUnplugged = { unplugged })
        assertEquals(WriteOutcome.Unplugged, outcome)
        assertEquals(2, conn.endpointWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun cancellingStopsBeforeTheNextBlockAndCloses() {
        val conn = FakeConnection(hasOutEndpoint = true)
        var checks = 0
        val thrown = runCatching {
            BadgeWriter.write(blocks, conn, ensureActive = { if (++checks == 3) throw CancellationException("screen closed") })
        }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertEquals(2, conn.endpointWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun anExceptionFromTheUsbStackFailsThatBlock() {
        val conn = FakeConnection(hasOutEndpoint = true, throwAt = 2)
        val outcome = BadgeWriter.write(blocks, conn)
        assertEquals(WriteOutcome.Failed(block = 2, total = 5), outcome)
        assertEquals(2, conn.endpointWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun noPauseUnlessAsked() {
        val sleeps = mutableListOf<Long>()
        BadgeWriter.write(blocks, FakeConnection(hasOutEndpoint = true), sleep = { sleeps += it })
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun pausesBeforeEveryBlockWhenAsked() {
        val sleeps = mutableListOf<Long>()
        val writes = mutableListOf<String>()
        val conn = FakeConnection(hasOutEndpoint = true, onWrite = { writes += "write $it" })
        val trace = SendTrace(SendOptions(pauseMs = 100))
        BadgeWriter.write(blocks, conn, trace = trace, sleep = { sleeps += it; writes += "pause" })
        assertEquals(List(5) { 100L }, sleeps)
        assertEquals((1..5).flatMap { listOf("pause", "write $it") }, writes)
    }

    @Test
    fun recordsEachBlockWithItsTiming() {
        var now = 0L
        val trace = SendTrace(SendOptions()) { now }
        // Each write takes 2 ms on the fake clock; block 4 comes back short.
        val conn = FakeConnection(hasOutEndpoint = true, failAt = 4, onWrite = { now += 2 })
        BadgeWriter.write(blocks, conn, trace = trace)
        assertEquals(
            listOf(
                BlockEvent(number = 1, result = 64, ok = true, atMs = 0, durationMs = 2),
                BlockEvent(number = 2, result = 64, ok = true, atMs = 2, durationMs = 2),
                BlockEvent(number = 3, result = 64, ok = true, atMs = 4, durationMs = 2),
                BlockEvent(number = 4, result = -1, ok = false, atMs = 6, durationMs = 2),
            ),
            trace.events().filterIsInstance<BlockEvent>(),
        )
    }

    @Test
    fun anExceptionIsRecordedByName() {
        val trace = SendTrace(SendOptions())
        BadgeWriter.write(blocks, FakeConnection(hasOutEndpoint = true, throwAt = 2), trace = trace)
        val failed = trace.events().filterIsInstance<BlockEvent>().last()
        assertEquals(2, failed.number)
        assertEquals("IllegalStateException", failed.error)
    }

    @Test
    fun doesNotReadRepliesWhenTurnedOff() {
        val conn = FakeConnection(hasOutEndpoint = true, hasInEndpoint = true, replies = listOf(byteArrayOf(1)))
        BadgeWriter.write(blocks, conn, trace = SendTrace(SendOptions(readReplies = false)))
        assertEquals(0, conn.reads)
    }

    @Test
    fun readsRepliesByDefaultAndStopsBeforeClosing() {
        val taken = CountDownLatch(1)
        lateinit var conn: FakeConnection
        // Block 5 waits until the reader has picked up the reply, so the test does not race it.
        conn = FakeConnection(
            hasOutEndpoint = true,
            hasInEndpoint = true,
            replies = listOf(byteArrayOf(0x55, 0x66)),
            onWrite = { if (it == 5) taken.await(2, TimeUnit.SECONDS) },
        )
        val probe = Thread { while (conn.replies.isNotEmpty()) Thread.sleep(1); taken.countDown() }.apply { start() }
        // The badge restarts mid-transfer when nobody reads its replies, so a default send reads them.
        val trace = SendTrace(SendOptions())
        val outcome = BadgeWriter.write(blocks, conn, trace = trace)
        probe.join(2000)
        assertEquals(WriteOutcome.Done(blocks = 5, viaSetReport = false), outcome)
        val replies = trace.events().filterIsInstance<ReplyEvent>()
        assertEquals(listOf(listOf<Byte>(0x55, 0x66)), replies.map { it.bytes })
        assertTrue(conn.reads > 0)
        assertEquals(0, conn.readsAfterClose)
        assertEquals(1, conn.closed)
    }

    @Test
    fun saysSoWhenThereIsNoInEndpointToRead() {
        val conn = FakeConnection(hasOutEndpoint = true, hasInEndpoint = false)
        val trace = SendTrace(SendOptions(readReplies = true)) { 0L }
        BadgeWriter.write(blocks, conn, trace = trace)
        assertEquals(0, conn.reads)
        assertTrue(trace.events().contains(NoteEvent(atMs = 0, text = "The badge has no IN endpoint, so no replies were read")))
    }

    @Test
    fun startReturnsOnlyOnceTheReaderIsRunning() {
        val began = AtomicBoolean(false)
        val conn = FakeConnection(hasOutEndpoint = true, hasInEndpoint = true)
        // A slow scheduler: the reader thread only runs 100 ms after start. The first block must
        // still not go out before a read is pending, or the badge restarts as it did on the phone.
        val reader = ReplyReader(conn, SendTrace(SendOptions())) { body ->
            Thread {
                Thread.sleep(100)
                began.set(true)
                body.run()
            }
        }
        reader.start()
        assertTrue(began.get())
        reader.stop()
    }

    @Test
    fun anInterruptedStopKeepsTheFlagAndStillClosesOnce() {
        val conn = FakeConnection(
            hasOutEndpoint = true,
            hasInEndpoint = true,
            onWrite = { if (it == 5) Thread.currentThread().interrupt() },
        )
        val outcome = BadgeWriter.write(blocks, conn)
        assertTrue(Thread.interrupted()) // the interrupt stays set for the caller; this also clears it
        assertEquals(WriteOutcome.Done(blocks = 5, viaSetReport = false), outcome)
        assertTrue(waitUntil { conn.closed == 1 })
        Thread.sleep(20)
        assertEquals(1, conn.closed)
        assertEquals(0, conn.readsAfterClose)
    }

    @Test
    fun anInterruptedStartStillStopsTheReader() {
        val conn = FakeConnection(hasOutEndpoint = true, hasInEndpoint = true)
        Thread.currentThread().interrupt() // the wait for the reader in start() throws at once
        val thrown = runCatching { BadgeWriter.write(blocks, conn) }.exceptionOrNull()
        Thread.interrupted()
        assertTrue(thrown is InterruptedException)
        assertTrue(waitUntil { conn.closed == 1 })
        Thread.sleep(50)
        assertEquals(0, conn.readsAfterClose)
    }

    @Test
    fun aReaderStuckInAReadClosesTheConnectionWhenTheReadReturns() {
        val inRead = CountDownLatch(1)
        val release = CountDownLatch(1)
        val conn = FakeConnection(
            hasOutEndpoint = true,
            hasInEndpoint = true,
            onRead = {
                inRead.countDown()
                release.await(5, TimeUnit.SECONDS)
            },
        )
        val reader = ReplyReader(conn, SendTrace(SendOptions()), stopWaitMs = 50)
        reader.start()
        assertTrue(inRead.await(2, TimeUnit.SECONDS))
        // The read does not return within the stop wait: the caller must not close under it.
        assertEquals(false, reader.stop())
        assertEquals(0, conn.closed)
        release.countDown()
        assertTrue(waitUntil { conn.closed == 1 })
        assertEquals(0, conn.readsAfterClose)
    }

    @Test
    fun unplugWithTheReaderRunningStopsItBeforeClosing() {
        val conn = FakeConnection(hasOutEndpoint = true, hasInEndpoint = true)
        var checks = 0
        val outcome = BadgeWriter.write(blocks, conn, isUnplugged = { ++checks > 2 })
        assertEquals(WriteOutcome.Unplugged, outcome)
        assertEquals(1, conn.closed)
        Thread.sleep(20)
        assertEquals(0, conn.readsAfterClose)
    }

    @Test
    fun shortSetReportWriteStopsAtThatBlock() {
        val conn = FakeConnection(hasOutEndpoint = false, failAt = 3)
        val outcome = BadgeWriter.write(blocks, conn)
        assertEquals(WriteOutcome.Failed(block = 3, total = 5), outcome)
        assertEquals(3, conn.setReportWrites.size)
        assertEquals(1, conn.closed)
    }

    @Test
    fun anExceptionFromSetReportFailsThatBlockAndIsRecordedByName() {
        val trace = SendTrace(SendOptions())
        val outcome = BadgeWriter.write(blocks, FakeConnection(hasOutEndpoint = false, throwAt = 2), trace = trace)
        assertEquals(WriteOutcome.Failed(block = 2, total = 5), outcome)
        assertEquals("IllegalStateException", trace.events().filterIsInstance<BlockEvent>().last().error)
    }

    @Test
    fun notesWhenTheBadgeStaysAttachedAfterAFailure() {
        var now = 0L
        val trace = SendTrace(SendOptions()) { now }
        var polls = 0
        BadgeWriter.awaitDetach(isUnplugged = { false }, trace = trace, sleep = { now += it; polls++ })
        assertEquals(75, polls)
        assertEquals(listOf(NoteEvent(atMs = 1500, text = "Badge still attached 1500 ms after the failure")), trace.events())
    }

    @Test
    fun stopsWaitingOnceTheBadgeDetaches() {
        var now = 0L
        val trace = SendTrace(SendOptions()) { now }
        var polls = 0
        BadgeWriter.awaitDetach(isUnplugged = { polls >= 3 }, trace = trace, sleep = { now += it; polls++ })
        assertEquals(3, polls)
        assertTrue(trace.events().isEmpty())
    }

    @Test
    fun closingTheScreenStopsTheDetachWait() {
        var checks = 0
        var polls = 0
        val thrown = runCatching {
            BadgeWriter.awaitDetach(
                isUnplugged = { false },
                trace = SendTrace(SendOptions()),
                ensureActive = { if (++checks == 2) throw CancellationException("screen closed") },
                sleep = { polls++ },
            )
        }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertEquals(1, polls)
    }
}
