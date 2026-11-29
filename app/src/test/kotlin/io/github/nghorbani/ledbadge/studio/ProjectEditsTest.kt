package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.Frame
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.data.ProjectInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectEditsTest {
    private val frame = Frame(List(11) { ".".repeat(48) })
    private val three = Bank(mode = BankMode.SCROLL_LEFT, messages = listOf("ONE", "TWO", "THREE"), frames = listOf(frame))

    private fun project(vararg banks: Bank) = Project(name = "P", banks = banks.toList() + List(8 - banks.size) { Bank() })

    private val laser = Effect(BankMode.LASER, speed = 2, blink = false, border = true)

    @Test
    fun aMessageWithItsOwnEffectSplitsTheBankInPlayOrder() {
        val x = Bank(messages = listOf("X"))
        val p = project(three.copy(speed = 7), x)
        val split = Banks.split(p, bank = 0, message = 1, effect = laser)!!
        val banks = split.project.banks
        assertEquals(three.copy(speed = 7, messages = listOf("ONE")), banks[0]) // the frames stay with the first part
        assertEquals(Bank(mode = BankMode.LASER, speed = 2, border = true, messages = listOf("TWO")), banks[1])
        assertEquals(three.copy(speed = 7, messages = listOf("THREE"), frames = emptyList()), banks[2])
        assertEquals(x, banks[3]) // the next bank moves down; two empty banks made room
        assertEquals(8, banks.size)
        assertEquals(1, split.opened)
        assertEquals(2, split.rest)
        assertEquals(listOf(0, 3, null, null, 4, 5, 6, 7), split.places)
    }

    @Test
    fun theFirstOrLastMessageNeedsOneMoreBank() {
        val first = Banks.split(project(three), bank = 0, message = 0, effect = laser)!!
        assertEquals(listOf("ONE"), first.project.banks[0].messages)
        assertEquals(BankMode.LASER, first.project.banks[0].mode)
        assertEquals(three.copy(messages = listOf("TWO", "THREE")), first.project.banks[1]) // frames kept
        assertEquals(0, first.opened)
        assertEquals(1, first.places[0])
        assertNull(first.rest)

        val last = Banks.split(project(three), bank = 0, message = 2, effect = laser)!!
        assertEquals(three.copy(messages = listOf("ONE", "TWO")), last.project.banks[0])
        assertEquals(listOf("THREE"), last.project.banks[1].messages)
        assertEquals(1, last.opened)
    }

    @Test
    fun aMessageLeftOutByAOneMessageEffectPlaysAfterTheBankItCameFrom() {
        val shown = three.copy(mode = BankMode.LASER)
        val scroll = Effect(BankMode.SCROLL_RIGHT, speed = 4, blink = false, border = false)
        val split = Banks.split(project(shown), bank = 0, message = 1, effect = scroll)!!
        assertEquals(shown.copy(messages = listOf("ONE", "THREE")), split.project.banks[0])
        assertEquals(Bank(mode = BankMode.SCROLL_RIGHT, speed = 4, messages = listOf("TWO")), split.project.banks[1])
        assertEquals(1, split.opened)
    }

    @Test
    fun roomComesFromTheNearestEmptyBanksAfterwardsThenBefore() {
        val filled = Bank(messages = listOf("F"))
        val banks = List(8) { filled }.toMutableList().also { it[2] = Bank(); it[7] = three.copy(messages = listOf("A", "B")) }
        val split = Banks.split(Project(name = "P", banks = banks), bank = 7, message = 0, effect = laser)!!
        assertEquals(listOf("A"), split.project.banks[6].messages)
        assertEquals(listOf("B"), split.project.banks[7].messages)
        assertEquals(listOf(0, 1, null, 2, 3, 4, 5, 7), split.places)
        assertEquals(6, split.opened)
    }

    @Test
    fun aSplitNeedsAnEmptyBankForEachNewPart() {
        assertEquals(2, Banks.roomNeeded(three, 1)) // the message, then the ones after it
        assertEquals(1, Banks.roomNeeded(three, 0))
        assertEquals(1, Banks.roomNeeded(three, 2))
        assertEquals(1, Banks.roomNeeded(three.copy(mode = BankMode.LASER), 2))
    }

    @Test
    fun aMessageThatAlreadyDecidesItsBankOrHasNoRoomDoesNotSplit() {
        // Alone in its bank, or the one message a one-message effect shows: the bank's own sheet applies.
        assertFalse(Effects.sharesBank(three.copy(messages = listOf("ONE")), 0))
        assertFalse(Effects.sharesBank(three.copy(mode = BankMode.LASER), 0))
        assertTrue(Effects.sharesBank(three.copy(mode = BankMode.LASER), 2))
        assertTrue(Effects.sharesBank(three, 0))
        assertFalse(Effects.sharesBank(three.copy(mode = BankMode.ANIMATION), 1))
        assertFalse(Effects.sharesBank(three, 3))
        assertNull(Banks.split(project(three.copy(messages = listOf("ONE"))), bank = 0, message = 0, effect = laser))
        assertNull(Banks.split(project(three.copy(mode = BankMode.ANIMATION)), bank = 0, message = 1, effect = laser))
        // Every bank in use, or one empty bank when the middle message needs two.
        assertNull(Banks.split(Project(name = "P", banks = List(8) { three }), bank = 0, message = 1, effect = laser))
        val oneFree = List(8) { three }.toMutableList().also { it[4] = Bank() }
        assertNull(Banks.split(Project(name = "P", banks = oneFree), bank = 0, message = 1, effect = laser))
        assertEquals(1, Banks.split(Project(name = "P", banks = oneFree), bank = 0, message = 2, effect = laser)!!.opened)
    }

    @Test
    fun rememberedScrollDirectionsFollowTheirBanksThroughASplit() {
        val memory = ScrollMemory()
        memory.remember(1, BankMode.SCROLL_RIGHT)
        memory.remember(2, BankMode.SCROLL_UP)
        memory.remap(listOf(0, 3, null, null, 4, 5, 6, 7))
        assertEquals(BankMode.SCROLL_RIGHT, memory.scrollFor(3))
        assertEquals(BankMode.SCROLL_LEFT, memory.scrollFor(1))
        assertEquals(BankMode.SCROLL_LEFT, memory.scrollFor(2))
    }

    @Test
    fun onlySwitchingSeveralMessagesToAOneMessageEffectAsks() {
        assertTrue(Effects.asksFirst(three, BankMode.LASER))
        assertTrue(Effects.asksFirst(three, BankMode.STILL))
        assertFalse(Effects.asksFirst(three, BankMode.SCROLL_RIGHT))
        assertFalse(Effects.asksFirst(three, BankMode.ANIMATION))
        assertFalse(Effects.asksFirst(three.copy(messages = listOf("ONE")), BankMode.LASER))
        assertFalse(Effects.asksFirst(three.copy(mode = BankMode.STILL), BankMode.LASER))
    }

    @Test
    fun messagesHiddenByAOneMessageEffectAreListedAndKept() {
        val laser = Effects.apply(three, Effect(BankMode.LASER, speed = 5, blink = false, border = false))
        assertEquals(listOf("ONE", "TWO", "THREE"), laser.messages)
        assertEquals(listOf(1, 2), Effects.hiddenMessages(laser))
        assertEquals(emptyList<Int>(), Effects.hiddenMessages(three))
        assertEquals(emptyList<Int>(), Effects.hiddenMessages(laser.copy(mode = BankMode.ANIMATION)))
    }

    @Test
    fun switchingBetweenTextAndAnimationKeepsBothLists() {
        var bank = three
        for (mode in listOf(BankMode.ANIMATION, BankMode.LASER, BankMode.SCROLL_UP, BankMode.ANIMATION, BankMode.DROP, BankMode.SCROLL_LEFT)) {
            bank = Effects.apply(bank, Effect(mode, speed = 3, blink = true, border = true))
            assertEquals(three.messages, bank.messages)
            assertEquals(three.frames, bank.frames)
        }
        assertEquals(3, bank.speed)
        assertTrue(bank.blink && bank.border)
    }

    @Test
    fun backToScrollUsesTheLastScrollDirection() {
        val memory = ScrollMemory()
        memory.remember(bank = 2, mode = BankMode.SCROLL_UP)
        memory.remember(bank = 2, mode = BankMode.LASER)
        assertEquals(BankMode.SCROLL_UP, memory.scrollFor(2))
        assertEquals(BankMode.SCROLL_LEFT, memory.scrollFor(3))
    }

    @Test
    fun scrollDirectionsFollowTheirBankWhenItMoves() {
        val memory = ScrollMemory()
        memory.remember(bank = 2, mode = BankMode.SCROLL_DOWN)
        memory.remember(bank = 5, mode = BankMode.SCROLL_UP)
        memory.move(from = 2, to = 5)
        assertEquals(BankMode.SCROLL_DOWN, memory.scrollFor(5))
        assertEquals(BankMode.SCROLL_UP, memory.scrollFor(4)) // bank 6 moved up a place
        assertEquals(BankMode.SCROLL_LEFT, memory.scrollFor(2))
    }

    @Test
    fun theSpeedLabelFollowsTheEffect() {
        assertEquals(SpeedKind.SCROLL, Effects.speedKind(BankMode.SCROLL_DOWN))
        assertEquals(SpeedKind.FRAMES, Effects.speedKind(BankMode.ANIMATION))
        assertEquals(SpeedKind.EFFECT, Effects.speedKind(BankMode.CURTAIN))
    }

    @Test
    fun movingABankMovesItsContentAndTheSelectionFollows() {
        val p = project(Bank(messages = listOf("A")), Bank(messages = listOf("B")), Bank(messages = listOf("C")))
        val moved = Banks.move(p, from = 0, to = 2)
        assertEquals(listOf("B", "C", "A"), moved.banks.take(3).map { it.messages.single() })
        assertEquals(8, moved.banks.size)
        assertEquals(2, Banks.selectionAfterMove(selected = 0, from = 0, to = 2))
        assertEquals(0, Banks.selectionAfterMove(selected = 1, from = 0, to = 2))
        assertEquals(1, Banks.selectionAfterMove(selected = 1, from = 3, to = 5))
        assertEquals(2, Banks.selectionAfterMove(selected = 1, from = 4, to = 1))
    }

    @Test
    fun duplicatingFillsTheNextEmptyBank() {
        val p = project(Bank(messages = listOf("A")), Bank(messages = listOf("B")))
        val (copy, slot) = Banks.duplicate(p, 0)!!
        assertEquals(2, slot)
        assertEquals(listOf("A"), copy.banks[2].messages)
        val full = Project(name = "F", banks = List(8) { Bank(messages = listOf("X$it")) })
        assertNull(Banks.duplicate(full, 0))
    }

    @Test
    fun clearingEmptiesOneBankAndKeepsItsSettings() {
        val p = project(three.copy(speed = 7, blink = true))
        val cleared = Banks.clear(p, 0).banks[0]
        assertTrue(cleared.messages.isEmpty() && cleared.frames.isEmpty())
        assertEquals(7, cleared.speed)
        assertTrue(Banks.isEmpty(cleared))
        assertFalse(Banks.isEmpty(three))
    }

    @Test
    fun aMessageHoldsAtMost1000CodePoints() {
        val long = "\uD83D\uDE00".repeat(1200)
        val bank = Messages.set(Bank(messages = listOf("")), 0, long)
        assertEquals(1000, bank.messages[0].codePointCount(0, bank.messages[0].length))
        assertEquals(listOf("", "NEW"), Messages.add(Bank(messages = listOf("")), "NEW").messages)
        assertEquals(listOf("B"), Messages.remove(Bank(messages = listOf("A", "B")), 0).messages)
    }

    @Test
    fun anAddedMessageIsCappedLikeAnEditedOne() {
        val long = ("a" + String(Character.toChars(0x1F600))).repeat(600)
        val added = Messages.add(Bank(), long).messages.last()
        assertEquals(1000, added.codePointCount(0, added.length))
        assertEquals(long.substring(0, long.offsetByCodePoints(0, 1000)), added)
    }

    @Test
    fun restoringFallsBackToTheFirstProjectAndAValidBank() {
        val list = listOf(ProjectInfo("a", "Party A"), ProjectInfo("b", "Party B"))
        assertEquals("b" to 3, Restore.pick(list, savedId = "b", savedBank = 3))
        assertEquals("a" to 0, Restore.pick(list, savedId = "gone", savedBank = 3))
        assertEquals("a" to 0, Restore.pick(list, savedId = "a", savedBank = 12))
        assertNull(Restore.pick(emptyList(), savedId = "a", savedBank = 0))
    }
}
