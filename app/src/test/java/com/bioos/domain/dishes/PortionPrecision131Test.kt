package com.bioos.domain.dishes

import com.bioos.domain.products.Nutrients100
import org.junit.Assert.*
import org.junit.Test

class PortionPrecision131Test {
    private fun dish(kcal: Double, fat: Double) = with(DishFixtures) {
        PortionCalc.storedFrom(ok(draft(ing("A", 100.0, Nutrients100(kcal, 2.8, fat, 20.8)), portions = 2)), "A")
    }

    @Test fun halfPortionKeepsPrecisionUntilFinalRounding() {
        val entry = (PortionCalc.byPortions(dish(100.8, 0.8), 1.0, null) as PortionResult.Ok).entry
        assertEquals(50, entry.kcal)
        assertEquals(0, entry.fatG)
        assertEquals(1, entry.proteinG)
        assertEquals(10, entry.carbsG)
    }

    @Test fun gramPortionHasTheSameBoundary() {
        val entry = (PortionCalc.byGrams(dish(100.8, 0.8), 50.0, null) as PortionResult.Ok).entry
        assertEquals(0, entry.fatG)
        assertEquals(50, entry.kcal)
    }

    @Test fun exactHalfRoundsUp() {
        val entry = (PortionCalc.byGrams(dish(101.0, 1.0), 50.0, null) as PortionResult.Ok).entry
        assertEquals(1, entry.fatG)
        assertEquals(51, entry.kcal)
    }
}
