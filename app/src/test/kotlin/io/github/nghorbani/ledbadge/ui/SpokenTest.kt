package io.github.nghorbani.ledbadge.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTest {
    @Test
    fun shortcodesAreReadAsTheirNames() {
        assertEquals("TALK NERDY TO ME heart", spoken("TALK NERDY TO ME :heart:"))
        assertEquals("beer mug and duck quack", spoken(":beer_mug: and :duck_quack:"))
        assertEquals("A heart B", spoken("A:heart:B"))
    }

    @Test
    fun textThatOnlyLooksLikeAShortcodeStays() {
        assertEquals("TIME: 10:30", spoken("TIME: 10:30"))
        assertEquals(":Heart:", spoken(":Heart:"))
    }
}
