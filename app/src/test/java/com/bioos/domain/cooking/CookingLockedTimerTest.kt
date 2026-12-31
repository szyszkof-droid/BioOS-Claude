package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import org.junit.Assert.*
import org.junit.Test

class CookingLockedTimerTest {
    private fun checkHint(locked: Boolean, count: Int) {
        val controller = CookingController(RecipeSnapshot("Próba", 2, emptyList(), listOf("Gotuj"))) { 0L }
        repeat(count) { controller.handle(CookingCommand.StartTimer(4.0 + it)) }
        val original = controller.timers
        val hint = controller.timerChoiceMessage(locked)
        assertFalse(hint, hint.contains("sterowanie głosem"))
        if (count == 0) {
            assertTrue(hint, hint.contains("Nie ma aktywnych"))
            assertFalse(hint, hint.contains("Wyłącz"))
            assertFalse(hint, hint.contains("Odblokuj"))
        } else {
            val unlock = hint.indexOf("Odblokuj przyciski")
            val cancel = hint.indexOf("„Wyłącz”")
            assertTrue(hint, cancel >= 0)
            if (locked) assertTrue(hint, unlock in 0 until cancel)
            else assertEquals(hint, -1, unlock)
        }
        assertEquals(original, controller.timers)
    }

    @Test fun noTimersLocked() = checkHint(true, 0)
    @Test fun oneLocked() = checkHint(true, 1)
    @Test fun twoLocked() = checkHint(true, 2)
    @Test fun noTimersUnlocked() = checkHint(false, 0)
    @Test fun oneUnlocked() = checkHint(false, 1)
    @Test fun twoUnlocked() = checkHint(false, 2)
}
