package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.LaidItem
import io.github.nghorbani.ledbadge.core.LaidText
import java.text.Normalizer

/**
 * What the editor marks in one message: characters the phone font draws ([fallbacks]) and
 * `:name:` shortcodes that name no drawing ([unknown]). [text] is the message as typed, so the
 * hints apply only while the field still holds exactly it. The ranges index the layout's
 * normalised text, which replaces each kind of space with a plain one in place; they index [text]
 * too when [aligned], that is when the text was already NFC. Otherwise the hints are named but
 * not marked in the field.
 */
data class MessageHints(val text: String, val fallbacks: List<Mark>, val unknown: List<Mark>, val aligned: Boolean) {
    /** Characters [start] until [end] (exclusive): the character itself, or the shortcode's name. */
    data class Mark(val start: Int, val end: Int, val text: String)

    val isEmpty: Boolean get() = fallbacks.isEmpty() && unknown.isEmpty()

    companion object {
        /** The hints for [typed], laid out as [laid]. */
        fun of(typed: String, laid: LaidText) = MessageHints(
            text = typed,
            fallbacks = laid.items.filterIsInstance<LaidItem.Fallback>().map { Mark(it.start, it.end, it.text) },
            unknown = laid.unknownShortcodes.map { Mark(it.start, it.end, it.name) },
            aligned = Normalizer.isNormalized(typed, Normalizer.Form.NFC),
        )

        /** One entry per message of a text bank, in order; none for an animation bank. */
        fun of(bank: Bank, renderer: BankRenderer): List<MessageHints> =
            if (bank.mode == BankMode.ANIMATION) emptyList() else bank.messages.map { of(it, renderer.laid(it)) }
    }
}
