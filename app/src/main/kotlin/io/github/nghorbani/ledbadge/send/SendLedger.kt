package io.github.nghorbani.ledbadge.send

import io.github.nghorbani.ledbadge.core.Compiled

/** The app's one record of the last complete send: what went out (date bytes ignored) and when. */
data class LastSent(val contentKey: String, val at: Long)

interface LastSentStore {
    fun read(): LastSent?

    fun write(value: LastSent?)
}

/** What the send bar says about the open project. */
sealed interface ContentState {
    data object ChangesNotSent : ContentState

    /** The open project is exactly what the last complete send wrote. */
    data class UpToDate(val at: Long) : ContentState

    data object LastSendFailed : ContentState

    /** Over the badge's memory by [overByColumns] LED columns, or too many frames in some banks (1-based). */
    data class TooLarge(val overByColumns: Int, val banksOverFrames: List<Int>) : ContentState

    data class Sending(val sent: Int, val total: Int) : ContentState
}

data class SendBar(val connected: Boolean, val content: ContentState) {
    val canSend: Boolean
        get() = connected && content !is ContentState.TooLarge && content !is ContentState.Sending
}

/**
 * Tracks what was sent. The badge holds one buffer, so there is one record for the whole app; it
 * never claims to know what the badge shows, since the laptop or another project may have written
 * it since. A send freezes its content key when it starts ([begin]); the record is written only
 * after every block went through, so edits made during the send stay "changes not sent". Starting
 * a send clears the record, so a send cut short by the app dying never leaves the earlier one
 * looking up to date; a failed or partial send leaves it cleared. Only the result of the latest
 * send counts, once: a result for an older ticket, or a second one for the same ticket, is
 * ignored. Called from one thread.
 */
class SendLedger(private val store: LastSentStore, private val clock: () -> Long = System::currentTimeMillis) {
    /** The content of one send, fixed when it starts. */
    class Ticket internal constructor(val contentKey: String)

    private var lastFailed = false
    private var current: Ticket? = null

    fun begin(ready: Compiled.Ready): Ticket {
        store.write(null)
        return Ticket(ready.contentKey).also { current = it }
    }

    fun succeeded(ticket: Ticket) {
        if (!settle(ticket)) return
        store.write(LastSent(ticket.contentKey, clock()))
        lastFailed = false
    }

    fun failed(ticket: Ticket) {
        if (!settle(ticket)) return
        store.write(null)
        lastFailed = true
    }

    /**
     * Another part of the app (the USB test) wrote the badge: nothing is up to date any more, no
     * send of ours is waiting for its result, and no earlier failure is the latest news.
     */
    fun forget() {
        store.write(null)
        current = null
        lastFailed = false
    }

    /** True for the first result of the latest send. */
    private fun settle(ticket: Ticket): Boolean {
        if (ticket !== current) return false
        current = null
        return true
    }

    fun bar(connected: Boolean, compiled: Compiled, progress: Pair<Int, Int>? = null): SendBar {
        val content = if (progress != null) {
            ContentState.Sending(progress.first, progress.second)
        } else {
            when (compiled) {
                is Compiled.TooLarge -> ContentState.TooLarge(
                    overByColumns = compiled.budget.overBy * 8,
                    banksOverFrames = compiled.budget.banksOverFrames.map { it + 1 },
                )
                is Compiled.Ready -> if (lastFailed) {
                    ContentState.LastSendFailed
                } else {
                    store.read()?.takeIf { it.contentKey == compiled.contentKey }?.let { ContentState.UpToDate(it.at) }
                        ?: ContentState.ChangesNotSent
                }
            }
        }
        return SendBar(connected, content)
    }
}
