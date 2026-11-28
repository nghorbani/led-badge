package io.github.nghorbani.ledbadge.usb

/** The one USB connection to the badge's HID interface that a send needs. */
interface BadgeConnection {
    /** True when the HID interface has an interrupt (or bulk) OUT endpoint. */
    val hasOutEndpoint: Boolean

    /** True when the HID interface has an interrupt (or bulk) IN endpoint. */
    val hasInEndpoint: Boolean

    /** Writes one block to the OUT endpoint; returns the bytes written, negative on failure. */
    fun writeToEndpoint(block: ByteArray, timeoutMs: Int): Int

    /** Sends one block as HID SET_REPORT (output report 0) on the control endpoint. */
    fun writeSetReport(block: ByteArray, timeoutMs: Int): Int

    /**
     * Queues one asynchronous read on the IN endpoint and returns at once; the read stays pending
     * until the badge sends a report or the read is cancelled. False if it could not be queued.
     */
    fun queueRead(): Boolean

    /** Waits up to [timeoutMs] for the queued read; on [ReadResult.Timeout] it stays queued. */
    fun awaitRead(timeoutMs: Long): ReadResult

    /** Cancels the queued read, if any; a thread waiting for it gets it back. */
    fun cancelRead()

    /** Releases the queued read, the interface and the connection. */
    fun close()
}

sealed interface ReadResult {
    /** The queued read finished with these bytes (none when it was cancelled). */
    class Reply(val bytes: ByteArray) : ReadResult

    data object Timeout : ReadResult

    data object Failed : ReadResult
}

sealed interface WriteOutcome {
    data class Done(val blocks: Int, val viaSetReport: Boolean) : WriteOutcome

    /** [block] is 1-based: the block that did not go through. */
    data class Failed(val block: Int, val total: Int) : WriteOutcome

    data object Unplugged : WriteOutcome
}

/**
 * Writes the 64-byte blocks in order. Each block is the raw report data: unlike hidapi on the
 * laptop, no report-ID byte goes in front. The connection is closed in every case.
 * [ensureActive] runs before each block and may throw to cancel the transfer. Every block goes
 * into [trace] with its timing; [SendTrace.options] decide the pause and whether replies are read.
 */
object BadgeWriter {
    const val TIMEOUT_MS = 1000

    fun write(
        blocks: List<ByteArray>,
        connection: BadgeConnection,
        trace: SendTrace = SendTrace(SendOptions()),
        isUnplugged: () -> Boolean = { false },
        ensureActive: () -> Unit = {},
        sleep: (Long) -> Unit = Thread::sleep,
        onProgress: (sent: Int, total: Int) -> Unit = { _, _ -> },
    ): WriteOutcome {
        val options = trace.options
        var reader: ReplyReader? = null
        try {
            if (options.readReplies) {
                if (!connection.hasInEndpoint) {
                    trace.note("The badge has no IN endpoint, so no replies were read")
                } else {
                    val starting = ReplyReader(connection, trace)
                    if (starting.start()) {
                        reader = starting
                    } else {
                        trace.note("Couldn't queue a read on the badge's IN endpoint, so no replies were read")
                    }
                }
            }
            val viaSetReport = !connection.hasOutEndpoint
            blocks.forEachIndexed { index, block ->
                if (options.pauseMs > 0) sleep(options.pauseMs)
                ensureActive()
                if (isUnplugged()) return WriteOutcome.Unplugged
                val startMs = trace.now()
                var error: String? = null
                val written = try {
                    if (viaSetReport) {
                        connection.writeSetReport(block, TIMEOUT_MS)
                    } else {
                        connection.writeToEndpoint(block, TIMEOUT_MS)
                    }
                } catch (e: RuntimeException) {
                    // Some USB stacks throw instead of returning a negative count; same outcome.
                    error = e.javaClass.simpleName
                    -1
                }
                val ok = written == block.size
                trace.block(index + 1, written, ok, startMs, trace.now() - startMs, error)
                if (!ok) {
                    return if (isUnplugged()) WriteOutcome.Unplugged else WriteOutcome.Failed(index + 1, blocks.size)
                }
                onProgress(index + 1, blocks.size)
            }
            return WriteOutcome.Done(blocks.size, viaSetReport)
        } finally {
            // The connection never closes under a running wait: a reader that does not stop in
            // time closes it itself once its wait returns.
            if (reader?.stop() != false) connection.close()
        }
    }

    /**
     * After a failed block, waits up to [waitMs] for the badge to drop off the bus, so the log
     * tells a badge that restarted from one that stopped answering. [ensureActive] runs before
     * each poll, so closing the screen ends the wait.
     */
    fun awaitDetach(
        isUnplugged: () -> Boolean,
        trace: SendTrace,
        ensureActive: () -> Unit = {},
        sleep: (Long) -> Unit = Thread::sleep,
        waitMs: Long = DETACH_WAIT_MS,
    ) {
        val deadline = trace.now() + waitMs
        while (!isUnplugged() && trace.now() < deadline) {
            ensureActive()
            sleep(DETACH_POLL_MS)
        }
        if (!isUnplugged()) trace.note("Badge still attached at ${trace.now()} ms")
    }

    private const val DETACH_WAIT_MS = 1500L
    private const val DETACH_POLL_MS = 20L
}

/**
 * Keeps a read queued on the IN endpoint for the whole transfer, the way the laptop's HID driver
 * does, and records what the badge sends back. Without that read the badge restarted at block 3.
 */
class ReplyReader(
    private val connection: BadgeConnection,
    private val trace: SendTrace,
    private val stopWaitMs: Long = STOP_WAIT_MS,
    newThread: (Runnable) -> Thread = { Thread(it, "badge-replies").apply { isDaemon = true } },
) {
    @Volatile
    private var running = true
    private val lock = Any()
    private var exited = false // guarded by lock
    private var closeOnExit = false // guarded by lock
    private val thread = newThread(Runnable(::collectUntilStopped))

    /**
     * Queues the first read on the caller's thread, so a read is pending before any block goes
     * out, then starts the thread that collects replies and queues the next read. Returns false,
     * and starts nothing, when the first read cannot be queued.
     */
    fun start(): Boolean {
        if (!connection.queueRead()) return false
        thread.start()
        return true
    }

    /**
     * Cancels the queued read and stops the thread. Returns true when the caller may close the
     * connection now, false when the thread is still inside a wait after [stopWaitMs]: it then
     * closes the connection itself once that wait returns. An interrupt ends the wait early and
     * stays set for the caller.
     */
    fun stop(): Boolean {
        running = false
        connection.cancelRead()
        try {
            thread.join(stopWaitMs)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        synchronized(lock) {
            // A thread that never started, or has passed its exit, no longer touches the connection.
            if (exited || !thread.isAlive) return true
            closeOnExit = true
            return false
        }
    }

    private var failedReads = 0 // only touched by the reader thread

    private fun collectUntilStopped() {
        try {
            while (running) {
                val result = try {
                    connection.awaitRead(WAIT_MS)
                } catch (e: RuntimeException) {
                    ReadResult.Failed
                }
                when (result) {
                    ReadResult.Timeout -> Unit // the read stays queued
                    is ReadResult.Reply -> {
                        if (result.bytes.isNotEmpty()) {
                            trace.reply(result.bytes)
                        } else {
                            // An empty completion carries nothing; a short rest keeps a stream of them from spinning.
                            Thread.sleep(IDLE_MS)
                        }
                        if (running && !queueNext()) return
                    }
                    ReadResult.Failed -> {
                        if (running && failedReads++ == 0) trace.note("A read on the badge's IN endpoint failed")
                        // A short rest keeps a failing stack from spinning.
                        Thread.sleep(IDLE_MS)
                        if (running && !queueNext()) return
                    }
                }
            }
            // stop() cancelled the queued read. Collect it once, so a reply that arrived just
            // before the stop still reaches the log.
            val last = try {
                connection.awaitRead(WAIT_MS)
            } catch (e: RuntimeException) {
                ReadResult.Failed
            }
            if (last is ReadResult.Reply && last.bytes.isNotEmpty()) trace.reply(last.bytes)
        } catch (e: Exception) {
            trace.note("The reply reader stopped: ${e.javaClass.simpleName}")
        } finally {
            if (failedReads > 1) trace.note("$failedReads reads on the badge's IN endpoint failed")
            synchronized(lock) {
                exited = true
                if (closeOnExit) connection.close()
            }
        }
    }

    private fun queueNext(): Boolean {
        val queued = connection.queueRead()
        if (!queued) trace.note("Couldn't queue the next read on the badge's IN endpoint")
        return queued
    }

    private companion object {
        const val WAIT_MS = 50L
        const val IDLE_MS = 2L
        const val STOP_WAIT_MS = 1000L
    }
}
