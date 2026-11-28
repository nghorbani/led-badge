package io.github.nghorbani.ledbadge.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeWriterTest {
    /** Records every write; `failAt` makes that 1-based block come back short. */
    private class FakeConnection(
        override val hasOutEndpoint: Boolean,
        private val failAt: Int? = null,
        private val throwAt: Int? = null,
    ) : BadgeConnection {
        val endpointWrites = mutableListOf<ByteArray>()
        val setReportWrites = mutableListOf<ByteArray>()
        var closed = 0

        private fun write(log: MutableList<ByteArray>, block: ByteArray): Int {
            log += block
            if (log.size == throwAt) error("usb stack exploded")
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
    fun shortWriteAfterUnplugIsReportedAsUnplugged() {
        val conn = FakeConnection(hasOutEndpoint = true, failAt = 2)
        var unplugged = false
        val outcome = BadgeWriter.write(blocks, conn, isUnplugged = { unplugged }) { sent, _ ->
            if (sent == 1) unplugged = true
        }
        assertEquals(WriteOutcome.Unplugged, outcome)
        assertEquals(1, conn.closed)
    }

    @Test
    fun connectionIsClosedEvenWhenTheUsbStackThrows() {
        val conn = FakeConnection(hasOutEndpoint = true, throwAt = 2)
        runCatching { BadgeWriter.write(blocks, conn) }
        assertEquals(1, conn.closed)
    }
}
