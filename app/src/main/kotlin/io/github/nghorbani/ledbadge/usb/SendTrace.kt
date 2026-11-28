package io.github.nghorbani.ledbadge.usb

/** How a send talks to the badge; the USB test screen switches these to find out what it needs. */
data class SendOptions(
    /** Wait this long before each block; 0 sends the blocks back to back. */
    val pauseMs: Long = 0,
    /**
     * Keep a read pending on the IN endpoint during the transfer, as the laptop's HID driver does.
     * Claiming the interface on Android detaches that driver; with nobody reading its replies the
     * badge restarted at block 3 of 109 (Galaxy S25, Android 17), with this read it took all 109.
     */
    val readReplies: Boolean = true,
)

sealed interface TraceEvent {
    /** Milliseconds since the send started. */
    val atMs: Long
}

/** One block write: [result] is what the USB stack returned, [error] the exception it threw, if any. */
data class BlockEvent(
    val number: Int,
    val result: Int,
    val ok: Boolean,
    override val atMs: Long,
    val durationMs: Long,
    val error: String? = null,
) : TraceEvent

data class DetachEvent(override val atMs: Long) : TraceEvent

data class ReplyEvent(override val atMs: Long, val bytes: List<Byte>) : TraceEvent

data class NoteEvent(override val atMs: Long, val text: String) : TraceEvent

/**
 * The timeline of one send, shown on the USB test screen so a screenshot tells where a transfer
 * broke. Detach broadcasts and replies arrive on other threads, so recording is synchronized.
 */
class SendTrace(val options: SendOptions, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val start = clock()
    private val events = mutableListOf<TraceEvent>()
    private var replies = 0

    fun now(): Long = clock() - start

    @Synchronized
    fun block(number: Int, result: Int, ok: Boolean, startMs: Long, durationMs: Long, error: String? = null) {
        events += BlockEvent(number, result, ok, startMs, durationMs, error)
    }

    @Synchronized
    fun detached() {
        events += DetachEvent(now())
    }

    /** Keeps the first [MAX_KEPT_REPLIES] replies and counts the rest, so a flood cannot fill memory. */
    @Synchronized
    fun reply(bytes: ByteArray) {
        if (++replies <= MAX_KEPT_REPLIES) events += ReplyEvent(now(), bytes.toList())
    }

    @Synchronized
    private fun replyCount(): Int = replies

    @Synchronized
    fun note(text: String) {
        events += NoteEvent(now(), text)
    }

    @Synchronized
    fun events(): List<TraceEvent> = events.sortedBy { it.atMs }

    /** Short lines for the screen: runs of good blocks collapse into one line. */
    fun lines(): List<String> {
        val pause = if (options.pauseMs == 0L) "none" else "${options.pauseMs} ms"
        val out = mutableListOf("Pause before each block: $pause. Read replies: ${if (options.readReplies) "on" else "off"}.")
        val okRun = mutableListOf<BlockEvent>()
        val totalReplies = replyCount()
        var shown = 0
        fun flushRun() {
            if (okRun.isNotEmpty()) out += okRunLine(okRun)
            okRun.clear()
        }
        for (event in events()) {
            if (event is BlockEvent && event.ok) {
                okRun += event
                continue
            }
            // A reply past the shown ones is only counted; it must not split a run of good blocks.
            if (event is ReplyEvent && shown >= MAX_REPLY_LINES) continue
            flushRun()
            when (event) {
                is BlockEvent -> out += "Block ${event.number} failed (${event.error ?: "returned ${event.result}"}): " +
                    "started at ${event.atMs} ms, took ${event.durationMs} ms"
                is DetachEvent -> out += "Badge detached at ${event.atMs} ms"
                is ReplyEvent -> {
                    out += replyLine(event)
                    shown++
                }
                is NoteEvent -> out += event.text
            }
        }
        flushRun()
        if (totalReplies > shown) out += "${totalReplies - shown} more replies"
        return out
    }

    private fun okRunLine(run: List<BlockEvent>): String {
        val first = run.first()
        if (run.size == 1) return "Block ${first.number} ok at ${first.atMs} ms, ${first.durationMs} ms"
        val fastest = run.minOf { it.durationMs }
        val slowest = run.maxOf { it.durationMs }
        val each = if (fastest == slowest) "$fastest ms each" else "$fastest to $slowest ms each"
        return "Blocks ${first.number}-${run.last().number} ok from ${first.atMs} ms, $each"
    }

    private fun replyLine(event: ReplyEvent): String {
        val count = event.bytes.size
        val hex = event.bytes.take(REPLY_BYTES_SHOWN).joinToString(" ") { "%02X".format(it.toInt() and 0xff) }
        val more = if (count > REPLY_BYTES_SHOWN) " ..." else ""
        return "Reply at ${event.atMs} ms, $count ${if (count == 1) "byte" else "bytes"}: $hex$more"
    }

    private companion object {
        const val MAX_REPLY_LINES = 10
        const val MAX_KEPT_REPLIES = 50
        const val REPLY_BYTES_SHOWN = 8
    }
}
