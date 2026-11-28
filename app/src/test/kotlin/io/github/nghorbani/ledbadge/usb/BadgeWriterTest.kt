package io.github.nghorbani.ledbadge.usb

import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeWriterTest {
    /**
     * Records every write; `failAt` makes that 1-based block come back short, `throwAt` makes it
     * throw, and `onWrite` runs with the block number before the write returns.
     */
    private class FakeConnection(
        override val hasOutEndpoint: Boolean,
        private val failAt: Int? = null,
        private val throwAt: Int? = null,
        private val onWrite: (block: Int) -> Unit = {},
    ) : BadgeConnection {
        val endpointWrites = mutableListOf<ByteArray>()
        val setReportWrites = mutableListOf<ByteArray>()
        var closed = 0

        private fun write(log: MutableList<ByteArray>, block: ByteArray): Int {
            log += block
            onWrite(log.size)
            if (log.size == throwAt) throw IllegalStateException("usb stack exploded")
            return if (log.size == failAt) -1 else block.size
        }

        override fun writeToEndpoint(block: ByteArray, timeoutMs: Int) = write(endpointWrites, block)
        override fun writeSetReport(block: ByteArray, timeoutMs: Int) = write(setReportWrites, block)
        override fun close() {
            closed++
        }
    }

    private val blocks = List(5) { i -> ByteArray(64) { i.toByte() } }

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
}
