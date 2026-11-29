package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.data.ProjectInfo

/** What the Effects sheet edits; applied to the bank only on "Done". */
data class Effect(val mode: Int, val speed: Int, val blink: Boolean, val border: Boolean)

/** Which rate the speed control shows: columns, frames or the effect's own pace. */
enum class SpeedKind { SCROLL, FRAMES, EFFECT }

object Effects {
    fun of(bank: Bank) = Effect(bank.mode, bank.speed, bank.blink, bank.border)

    /** Switching a bank with several messages to a one-message effect asks what to show first. */
    fun asksFirst(bank: Bank, mode: Int): Boolean =
        BankMode.isSingleMessage(mode) && !BankMode.isSingleMessage(bank.mode) && bank.messages.size >= 2

    /** A bank keeps both its messages and its frames whatever the effect; only the mode changes. */
    fun apply(bank: Bank, effect: Effect): Bank =
        bank.copy(mode = effect.mode, speed = effect.speed, blink = effect.blink, border = effect.border)

    /** Messages kept but not shown (indexes): all but the first under a one-message effect. */
    fun hiddenMessages(bank: Bank): List<Int> =
        if (BankMode.isSingleMessage(bank.mode)) (1 until bank.messages.size).toList() else emptyList()

    fun speedKind(mode: Int) = when {
        mode in BankMode.SCROLL -> SpeedKind.SCROLL
        mode == BankMode.ANIMATION -> SpeedKind.FRAMES
        else -> SpeedKind.EFFECT
    }
}

/** The last scroll direction of each bank in this session, for "Back to scroll". */
class ScrollMemory {
    private val directions = HashMap<Int, Int>()

    fun remember(bank: Int, mode: Int) {
        if (mode in BankMode.SCROLL) directions[bank] = mode
    }

    fun scrollFor(bank: Int): Int = directions[bank] ?: BankMode.SCROLL_LEFT

    /** After [Banks.duplicate]: the copy scrolls back the way its source does. */
    fun copy(from: Int, to: Int) {
        val direction = directions[from]
        if (direction == null) directions.remove(to) else directions[to] = direction
    }

    /** After [Banks.move]: each remembered direction stays with its bank. */
    fun move(from: Int, to: Int) {
        val moved = directions.mapKeys { (bank, _) -> Banks.selectionAfterMove(bank, from, to) }
        directions.clear()
        directions.putAll(moved)
    }
}

object Banks {
    fun isEmpty(bank: Bank) = bank.messages.all { it.isEmpty() } && bank.frames.isEmpty()

    fun move(project: Project, from: Int, to: Int): Project {
        val banks = project.banks.toMutableList()
        banks.add(to, banks.removeAt(from))
        return project.copy(banks = banks)
    }

    /** Where the selected bank is after [move]: it follows its own content. */
    fun selectionAfterMove(selected: Int, from: Int, to: Int): Int = when {
        selected == from -> to
        from < selected && selected <= to -> selected - 1
        to <= selected && selected < from -> selected + 1
        else -> selected
    }

    /** Copies bank [index] into the next empty bank after it; null when every bank is in use. */
    fun duplicate(project: Project, index: Int): Pair<Project, Int>? {
        val slot = (1 until BadgeLimits.BANKS).map { (index + it) % BadgeLimits.BANKS }
            .firstOrNull { isEmpty(project.banks[it]) } ?: return null
        val banks = project.banks.toMutableList().also { it[slot] = project.banks[index] }
        return project.copy(banks = banks) to slot
    }

    /** Empties the bank's messages and frames; its effect settings stay. */
    fun clear(project: Project, index: Int): Project {
        val banks = project.banks.toMutableList()
        banks[index] = banks[index].copy(messages = emptyList(), frames = emptyList())
        return project.copy(banks = banks)
    }
}

object Messages {
    const val MAX_CODE_POINTS = BadgeLimits.MESSAGE_CODE_POINTS

    fun set(bank: Bank, index: Int, text: String): Bank =
        bank.copy(messages = bank.messages.toMutableList().also { it[index] = cap(text) })

    fun add(bank: Bank, text: String = ""): Bank = bank.copy(messages = bank.messages + cap(text))

    fun remove(bank: Bank, index: Int): Bank = bank.copy(messages = bank.messages.filterIndexed { i, _ -> i != index })

    /** [text] cut to [MAX_CODE_POINTS] code points, so a surrogate pair is never split. */
    private fun cap(text: String): String =
        if (text.codePointCount(0, text.length) > MAX_CODE_POINTS) text.substring(0, text.offsetByCodePoints(0, MAX_CODE_POINTS)) else text
}

object Restore {
    /** The project and bank to open: the saved ones if they still exist, else the first project's bank 1. */
    fun pick(projects: List<ProjectInfo>, savedId: String?, savedBank: Int): Pair<String, Int>? {
        val saved = projects.firstOrNull { it.id == savedId }
        return when {
            saved != null && savedBank in 0 until BadgeLimits.BANKS -> saved.id to savedBank
            saved != null -> saved.id to 0
            else -> projects.firstOrNull()?.let { it.id to 0 }
        }
    }
}
