package io.github.nghorbani.ledbadge.usb

/** The one USB connection to the badge's HID interface that a send needs. */
interface BadgeConnection {
    /** True when the HID interface has an interrupt (or bulk) OUT endpoint. */
    val hasOutEndpoint: Boolean

    /** Writes one block to the OUT endpoint; returns the bytes written, negative on failure. */
    fun writeToEndpoint(block: ByteArray, timeoutMs: Int): Int

    /** Sends one block as HID SET_REPORT (output report 0) on the control endpoint. */
    fun writeSetReport(block: ByteArray, timeoutMs: Int): Int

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
 * [ensureActive] runs before each block and may throw to cancel the transfer.
 */
object BadgeWriter {
    const val TIMEOUT_MS = 1000

    fun write(
        blocks: List<ByteArray>,
        connection: BadgeConnection,
        isUnplugged: () -> Boolean = { false },
        ensureActive: () -> Unit = {},
        onProgress: (sent: Int, total: Int) -> Unit = { _, _ -> },
    ): WriteOutcome {
        try {
            val viaSetReport = !connection.hasOutEndpoint
            blocks.forEachIndexed { index, block ->
                ensureActive()
                if (isUnplugged()) return WriteOutcome.Unplugged
                val written = try {
                    if (viaSetReport) {
                        connection.writeSetReport(block, TIMEOUT_MS)
                    } else {
                        connection.writeToEndpoint(block, TIMEOUT_MS)
                    }
                } catch (e: RuntimeException) {
                    // Some USB stacks throw instead of returning a negative count; same outcome.
                    -1
                }
                if (written != block.size) {
                    return if (isUnplugged()) WriteOutcome.Unplugged else WriteOutcome.Failed(index + 1, blocks.size)
                }
                onProgress(index + 1, blocks.size)
            }
            return WriteOutcome.Done(blocks.size, viaSetReport)
        } finally {
            connection.close()
        }
    }
}
