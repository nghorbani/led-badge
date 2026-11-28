package io.github.nghorbani.ledbadge.usb

import org.junit.Assert.assertEquals
import org.junit.Test

class SendTraceTest {
    private var now = 5000L
    private fun trace(options: SendOptions = SendOptions(readReplies = false)) = SendTrace(options) { now }

    @Test
    fun timesCountFromTheStartOfTheSend() {
        val trace = trace()
        now += 1004
        trace.detached()
        assertEquals(listOf(DetachEvent(atMs = 1004)), trace.events())
    }

    @Test
    fun okBlocksCollapseIntoOneLineAndTheFailureFollows() {
        val trace = trace()
        trace.block(number = 1, result = 64, ok = true, startMs = 0, durationMs = 2)
        trace.block(number = 2, result = 64, ok = true, startMs = 2, durationMs = 1)
        trace.block(number = 3, result = -1, ok = false, startMs = 3, durationMs = 1000)
        now += 1004
        trace.detached()
        assertEquals(
            listOf(
                "Pause before each block: none. Read replies: off.",
                "Blocks 1-2 ok from 0 ms, 1 to 2 ms each",
                "Block 3 failed (returned -1): started at 3 ms, took 1000 ms",
                "Badge detached at 1004 ms",
            ),
            trace.lines(),
        )
    }

    @Test
    fun aSingleOkBlockAndAnExceptionReadPlainly() {
        val trace = trace(SendOptions(pauseMs = 100, readReplies = true))
        trace.block(number = 1, result = 64, ok = true, startMs = 100, durationMs = 1)
        trace.block(number = 2, result = -1, ok = false, startMs = 201, durationMs = 0, error = "IllegalStateException")
        assertEquals(
            listOf(
                "Pause before each block: 100 ms. Read replies: on.",
                "Block 1 ok at 100 ms, 1 ms",
                "Block 2 failed (IllegalStateException): started at 201 ms, took 0 ms",
            ),
            trace.lines(),
        )
    }

    @Test
    fun keepsOnlyTheRepliesItShowsAndCountsTheRest() {
        // A badge that floods replies for the whole transfer must not fill the phone's memory.
        val trace = trace(SendOptions(readReplies = true))
        repeat(1000) { trace.reply(byteArrayOf(1)) }
        assertEquals(10, trace.events().filterIsInstance<ReplyEvent>().size)
        assertEquals("990 more replies", trace.lines().last())
    }

    @Test
    fun hiddenRepliesDoNotSplitTheRunOfGoodBlocks() {
        val trace = trace(SendOptions(readReplies = true))
        for (i in 1..12) {
            trace.block(number = i, result = 64, ok = true, startMs = i * 10L, durationMs = 1)
            now = 5000L + i * 10L + 5
            trace.reply(byteArrayOf(i.toByte()))
        }
        val lines = trace.lines()
        assertEquals(1 + 10 * 2 + 1 + 1, lines.size)
        assertEquals("Blocks 11-12 ok from 110 ms, 1 ms each", lines[21])
        assertEquals("2 more replies", lines.last())
    }

    @Test
    fun equalDurationsAreWrittenOnce() {
        val trace = trace()
        (1..3).forEach { trace.block(number = it, result = 64, ok = true, startMs = it * 2L, durationMs = 2) }
        assertEquals("Blocks 1-3 ok from 2 ms, 2 ms each", trace.lines()[1])
    }

    @Test
    fun aReplySplitsTheRunOfOkBlocksAndShowsItsFirstBytes() {
        val trace = trace(SendOptions(readReplies = true))
        trace.block(number = 1, result = 64, ok = true, startMs = 0, durationMs = 1)
        now += 3
        trace.reply(byteArrayOf(0x01, 0x7f, -1, 0, 0, 0, 0, 0, 9, 9))
        trace.block(number = 2, result = 64, ok = true, startMs = 4, durationMs = 1)
        trace.block(number = 3, result = 64, ok = true, startMs = 5, durationMs = 1)
        assertEquals(
            listOf(
                "Pause before each block: none. Read replies: on.",
                "Block 1 ok at 0 ms, 1 ms",
                "Reply at 3 ms, 10 bytes: 01 7F FF 00 00 00 00 00 ...",
                "Blocks 2-3 ok from 4 ms, 1 ms each",
            ),
            trace.lines(),
        )
    }

    @Test
    fun replyLinesStopAfterTenAndCountTheRest() {
        val trace = trace(SendOptions(readReplies = true))
        repeat(13) {
            now += 1
            trace.reply(byteArrayOf(it.toByte()))
        }
        val lines = trace.lines()
        assertEquals(1 + 10 + 1, lines.size)
        assertEquals("Reply at 10 ms, 1 byte: 09", lines[10])
        assertEquals("3 more replies", lines.last())
    }

    @Test
    fun notesAppearAsWritten() {
        val trace = trace()
        trace.note("Badge still attached 1500 ms after the failure")
        assertEquals("Badge still attached 1500 ms after the failure", trace.lines().last())
    }
}
