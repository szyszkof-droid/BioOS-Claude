package com.bioos.ui.dishes

import com.bioos.domain.dishes.DishCard
import org.junit.Assert.*
import org.junit.Test

class PortionDialogStateTest {
    private val dish = DishCard(
        id = 7L, name = "Potrawka", ingredientsSummary = "", weightG = 500, kcal = 610,
        proteinG = 32, portions = 2, prepMinutes = 30, steps = emptyList(), notes = "",
        tags = emptyList(), origin = "own", favorite = false, lastUsedAtMs = null,
        hasIngredients = true, estimateConfirmed = true
    )
    private val dialogs = PortionDialogState()

    private fun reopen(card: DishCard) {
        dialogs.open(dish)
        val dismissed = requireNotNull(dialogs.current)
        assertTrue(dialogs.finish(dismissed))
        dialogs.open(card)
        val fresh = requireNotNull(dialogs.current)

        assertFalse(dialogs.finish(dismissed))
        assertSame(fresh, dialogs.current)
        assertSame(card, fresh.card)
        assertTrue(dialogs.finish(fresh))
        assertNull(dialogs.current)
    }

    @Test fun delayedClickWithTheSameCard() = reopen(dish)
    @Test fun delayedClickWithReloadedCard() = reopen(dish.copy())
    @Test fun delayedClickAfterChangingDish() = reopen(dish.copy(id = 9L, name = "Zupa"))

    @Test fun doubleClickDoesNotPreventIndependentSaves() {
        var saves = 0
        repeat(3) {
            dialogs.open(dish)
            val submit = requireNotNull(dialogs.current)
            repeat(2) { if (dialogs.finish(submit)) saves++ }
        }
        assertEquals(3, saves)
        assertNull(dialogs.current)
    }

    @Test fun openingAnotherDialogInvalidatesAnUndeliveredCancel() {
        dialogs.open(dish)
        val original = requireNotNull(dialogs.current)
        dialogs.open(dish)
        assertFalse(dialogs.finish(original))
        assertNotNull(dialogs.current)
    }
}
