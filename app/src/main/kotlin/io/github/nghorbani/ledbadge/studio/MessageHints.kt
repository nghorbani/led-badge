package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.LaidItem
import io.github.nghorbani.ledbadge.core.LaidText

/**
 * What the editor marks in one message: characters the phone font draws ([fallbacks]) and
 * `:name:` shortcodes that name no drawing ([unknown]). Ranges index [text], the message as the
 * layout normalised it, so they apply only while the field still holds exactly that text.
 */
data class MessageHints(val text: String, val fallbacks: List<Mark>, val unknown: List<Mark>) {
    /** Characters [start] until [end] (exclusive): the character itself, or the shortcode's name. */
    data class Mark(val start: Int, val end: Int, val text: String)

    val isEmpty: Boolean get() = fallbacks.isEmpty() && unknown.isEmpty()

    companion object {
        fun of(laid: LaidText) = MessageHints(
            text = laid.text,
            fallbacks = laid.items.filterIsInstance<LaidItem.Fallback>().map { Mark(it.start, it.end, it.text) },
            unknown = laid.unknownShortcodes.map { Mark(it.start, it.end, it.name) },
        )

        /** One entry per message of a text bank, in order; none for an animation bank. */
        fun of(bank: Bank, renderer: BankRenderer): List<MessageHints> =
            if (bank.mode == BankMode.ANIMATION) emptyList() else bank.messages.map { of(renderer.laid(it)) }
    }
}
