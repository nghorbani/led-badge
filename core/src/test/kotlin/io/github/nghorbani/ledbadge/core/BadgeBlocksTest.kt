package io.github.nghorbani.ledbadge.core

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BadgeBlocksTest {
    private val fixtures = File(System.getProperty("fixtures.dir"))

    private fun golden(set: String) = File(fixtures, "golden/$set/badge.bin").readBytes()

    @Test
    fun goldenSetsSplitIntoWholeBlocksInOrder() {
        for ((set, count) in listOf("A" to 109, "B" to 111)) {
            val buffer = golden(set)
            val blocks = BadgeBlocks.split(buffer)
            assertEquals(set, count, blocks.size)
            blocks.forEach { assertEquals(BadgeProtocol.BLOCK_SIZE, it.size) }
            assertArrayEquals(set, buffer, blocks.reduce { acc, b -> acc + b })
        }
    }

    @Test
    fun largestBufferIsAccepted() {
        val buffer = ByteArray(BadgeProtocol.MAX_BYTES).also { BadgeProtocol.MAGIC.copyInto(it) }
        assertEquals(128, BadgeBlocks.split(buffer).size)
    }

    @Test
    fun bufferOverTheLimitIsRefused() {
        val buffer = ByteArray(BadgeProtocol.MAX_BYTES + 64).also { BadgeProtocol.MAGIC.copyInto(it) }
        assertThrows(IllegalArgumentException::class.java) { BadgeBlocks.split(buffer) }
    }

    @Test
    fun bufferNotMadeOfWholeBlocksIsRefused() {
        val buffer = ByteArray(100).also { BadgeProtocol.MAGIC.copyInto(it) }
        assertThrows(IllegalArgumentException::class.java) { BadgeBlocks.split(buffer) }
    }

    @Test
    fun bufferWithoutTheMagicIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { BadgeBlocks.split(ByteArray(64)) }
        assertThrows(IllegalArgumentException::class.java) { BadgeBlocks.split(ByteArray(0)) }
    }
}
