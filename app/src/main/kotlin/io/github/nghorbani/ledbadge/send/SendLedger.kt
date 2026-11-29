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
 * after every block went through, so edits made during the send stay "changes not sent". A failed
 * or partial send clears the record.
 */
class SendLedger(private val store: LastSentStore, private val clock: () -> Long = System::currentTimeMillis) {
    /** The content of one send, fixed when it starts. */
    class Ticket internal constructor(val contentKey: String)

    private var lastFailed = false

    fun begin(ready: Compiled.Ready) = Ticket(ready.contentKey)

    fun succeeded(ticket: Ticket) {
        store.write(LastSent(ticket.contentKey, clock()))
        lastFailed = false
    }

    fun failed() {
        store.write(null)
        lastFailed = true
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
