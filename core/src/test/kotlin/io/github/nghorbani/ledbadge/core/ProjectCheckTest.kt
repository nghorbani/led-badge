package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectCheckTest {
    private val good = Project(name = "P")

    private fun withBank3(bank: Bank) = good.copy(banks = good.banks.toMutableList().also { it[2] = bank })

    @Test
    fun aProjectWithinTheRulesHasNoProblem() {
        assertNull(good.firstProblem())
        assertNull(good.copy(brightness = 100).firstProblem())
        assertNull(withBank3(Bank(mode = BankMode.LASER, speed = 8)).firstProblem())
    }

    @Test
    fun theFirstBrokenRuleIsNamed() {
        assertEquals("a project has 8 banks, got 0", good.copy(banks = emptyList()).firstProblem())
        assertEquals("a project has 8 banks, got 9", good.copy(banks = good.banks + Bank()).firstProblem())
        assertEquals("brightness must be 25, 50, 75 or 100 %, got 60", good.copy(brightness = 60).firstProblem())
        assertEquals("bank 3: mode must be 0..8, got 9", withBank3(Bank(mode = 9)).firstProblem())
        assertEquals("bank 3: mode must be 0..8, got -1", withBank3(Bank(mode = -1)).firstProblem())
        assertEquals("bank 3: speed must be 1..8, got 0", withBank3(Bank(speed = 0)).firstProblem())
        assertEquals("bank 3: speed must be 1..8, got 9", withBank3(Bank(speed = 9)).firstProblem())
        assertEquals("a project has 8 banks, got 0", good.copy(brightness = 60, banks = emptyList()).firstProblem())
    }
}
