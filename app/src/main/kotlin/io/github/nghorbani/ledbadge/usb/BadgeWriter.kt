package io.github.nghorbani.ledbadge.usb

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    /** Reads one report from the IN endpoint into [buffer]; returns its length, negative on timeout or failure. */
    fun readFromEndpoint(buffer: ByteArray, timeoutMs: Int): Int

    /** Releases the interface and closes the connection. */
    fun close()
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
                if (connection.hasInEndpoint) {
                    // Held before it starts, so the cleanup below stops it even if start() throws.
                    val started = ReplyReader(connection, trace)
                    reader = started
                    started.start()
                } else {
                    trace.note("The badge has no IN endpoint, so no replies were read")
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
            // The connection never closes under a running read: a reader that does not stop in
            // time closes it itself once its read returns.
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
        if (!isUnplugged()) trace.note("Badge still attached $waitMs ms after the failure")
    }

    private const val DETACH_WAIT_MS = 1500L
    private const val DETACH_POLL_MS = 20L
}

/**
 * Keeps one read pending on the IN endpoint while blocks go out, the way the laptop's HID driver
 * polls it, and records whatever the badge sends back.
 */
class ReplyReader(
    private val connection: BadgeConnection,
    private val trace: SendTrace,
    private val stopWaitMs: Long = STOP_WAIT_MS,
    newThread: (Runnable) -> Thread = { Thread(it, "badge-replies").apply { isDaemon = true } },
) {
    @Volatile
    private var running = true
    private val reading = CountDownLatch(1)
    private val lock = Any()
    private var exited = false // guarded by lock
    private var closeOnExit = false // guarded by lock
    private val thread = newThread(Runnable(::readUntilStopped))

    /** Returns once the reader is about to issue its first read, so no block goes out unread. */
    fun start() {
        thread.start()
        if (!reading.await(START_WAIT_MS, TimeUnit.MILLISECONDS)) {
            trace.note("The reply reader did not start within $START_WAIT_MS ms")
        }
    }

    /**
     * Stops reading. Returns true when the caller may close the connection now, false when the
     * reader is still inside a read after [stopWaitMs]: it then closes the connection itself once
     * that read returns. An interrupt ends the wait early and stays set for the caller.
     */
    fun stop(): Boolean {
        running = false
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

    private fun readUntilStopped() {
        try {
            val buffer = ByteArray(REPORT_SIZE)
            reading.countDown()
            while (running) {
                val read = try {
                    connection.readFromEndpoint(buffer, READ_TIMEOUT_MS)
                } catch (e: RuntimeException) {
                    -1
                }
                if (read > 0) {
                    trace.reply(buffer.copyOf(read))
                } else {
                    // Usually a timeout with nothing to read; a short rest keeps a failing stack from spinning.
                    Thread.sleep(IDLE_MS)
                }
            }
        } catch (e: Exception) {
            trace.note("The reply reader stopped: ${e.javaClass.simpleName}")
        } finally {
            synchronized(lock) {
                exited = true
                if (closeOnExit) connection.close()
            }
        }
    }

    private companion object {
        const val REPORT_SIZE = 64
        const val READ_TIMEOUT_MS = 50
        const val IDLE_MS = 2L
        const val START_WAIT_MS = 1000L
        const val STOP_WAIT_MS = 1000L
    }
}
