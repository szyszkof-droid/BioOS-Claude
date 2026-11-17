package com.bioos.domain.dishes

import com.bioos.domain.nutrition.EstimateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortionCalcTest {
    private val f = DishFixtures

    private fun stored(portions: Int? = null, cooked: Double? = null, confirmed: Boolean = true) =
        PortionCalc.storedFrom(f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("ryz", 100.0, f.rice, confirmed = confirmed), cooked = cooked, portions = portions)), "Danie")

    private fun ok(r: PortionResult) = (r as PortionResult.Ok).entry
    private fun err(r: PortionResult) = (r as PortionResult.Error).message

    @Test fun `zjadlem 150 g z 200 g - proporcjonalnie 75 procent`() {
        val e = ok(PortionCalc.byGrams(stored(), 150.0, MealType.LUNCH))
        assertEquals(375, e.kcal); assertEquals(14, e.proteinG) // 19 × 0,75 = 14,25
        assertEquals(MealType.LUNCH, e.mealType); assertEquals(150.0, e.grams, 0.0)
        assertTrue(e.description, e.description.startsWith("Danie (150 g z 200 g"))
    }

    @Test fun `cale danie i granica - porcja rowna wadze dania jest dozwolona, wieksza nie`() {
        assertEquals(500, ok(PortionCalc.byGrams(stored(), 200.0, MealType.DINNER)).kcal)
        assertTrue(err(PortionCalc.byGrams(stored(), 200.1, MealType.DINNER)).contains("większa niż całe danie"))
    }

    @Test fun `zle porcje - zero, ujemna, NaN, danie bez wagi`() {
        assertTrue(PortionCalc.byGrams(stored(), 0.0, MealType.SNACK) is PortionResult.Error)
        assertTrue(PortionCalc.byGrams(stored(), -1.0, MealType.SNACK) is PortionResult.Error)
        assertTrue(PortionCalc.byGrams(stored(), Double.NaN, MealType.SNACK) is PortionResult.Error)
        assertTrue(err(PortionCalc.byGrams(stored().copy(weightG = 0), 10.0, MealType.SNACK)).contains("nie ma wagi"))
    }

    @Test fun `porcje - 2 z 4 to polowa, ulamek porcji, bledy`() {
        val d = stored(portions = 4)
        val e = ok(PortionCalc.byPortions(d, 2.0, MealType.BREAKFAST))
        assertEquals(250, e.kcal); assertEquals(100.0, e.grams, 1e-9)
        assertEquals(63, ok(PortionCalc.byPortions(d, 0.5, MealType.BREAKFAST)).kcal) // 62,5 → 63
        assertTrue(PortionCalc.byPortions(d, 5.0, MealType.BREAKFAST) is PortionResult.Error)
        assertTrue(PortionCalc.byPortions(d, 0.0, MealType.BREAKFAST) is PortionResult.Error)
        assertTrue(err(PortionCalc.byPortions(stored(), 1.0, MealType.BREAKFAST)).contains("nie ma podziału na porcje"))
    }

    @Test fun `przyblizenie wagi widac w opisie, zwazona waga jest bez tyldy`() {
        assertTrue(ok(PortionCalc.byGrams(stored(), 100.0, MealType.LUNCH)).description.endsWith("~)"))
        val weighed = stored(cooked = 180.0)
        assertFalse(ok(PortionCalc.byGrams(weighed, 90.0, MealType.LUNCH)).description.contains("~"))
        assertEquals(250, ok(PortionCalc.byGrams(weighed, 90.0, MealType.LUNCH)).kcal) // 500 × 90/180
    }

    @Test fun `zrodlo to baza produktow, potwierdzenie dziedziczone z niesprawdzonego produktu`() {
        val e = ok(PortionCalc.byGrams(stored(confirmed = false), 100.0, MealType.LUNCH))
        assertEquals(EstimateSource.DATABASE, e.estimateSource); assertFalse(e.estimateConfirmed)
        assertTrue(ok(PortionCalc.byGrams(stored(), 100.0, MealType.LUNCH)).estimateConfirmed)
    }

    @Test fun `niekompletne mikro przechodzi do wpisu, a kompletne nie`() {
        val withGaps = PortionCalc.storedFrom(f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("majonez", 20.0, f.mayo))), "Omlet")
        assertTrue(withGaps.microIncomplete)
        assertTrue(ok(PortionCalc.byGrams(withGaps, 60.0, MealType.BREAKFAST)).microIncomplete)
        assertFalse(ok(PortionCalc.byGrams(stored(), 60.0, MealType.BREAKFAST)).microIncomplete)
    }

    @Test fun `mikro skalowane proporcjonalnie`() {
        val e = ok(PortionCalc.byGrams(stored(), 100.0, MealType.LUNCH)) // połowa
        assertEquals(73, e.sodiumMg) // (140 + 5) / 2 = 72,5 → 73
        assertEquals(1.15f, e.zincMg, 0.001f)
        assertEquals(1, e.fiberG) // 1 g / 2 = 0,5 → 1
    }

    @Test fun `starsze danie z szacunkiem AI liczy sie tak samo i zachowuje swoje zrodlo`() {
        val legacy = StoredDish("Stare", 400, 800, 70, 20, 60, 5, 600, 80, 2.5f, 20, 0, 0, 0, null, false, false, EstimateSource.AI, false)
        val e = ok(PortionCalc.byGrams(legacy, 100.0, MealType.DINNER))
        assertEquals(200, e.kcal); assertEquals(150, e.potassiumMg)
        assertEquals(EstimateSource.AI, e.estimateSource); assertFalse(e.estimateConfirmed)
    }

    @Test fun `zapis dania - zaokraglone sumy i waga co najmniej 1 g`() {
        val s = stored()
        assertEquals(500, s.kcal); assertEquals(200, s.weightG); assertTrue(s.weightApproximate)
        val tiny = PortionCalc.storedFrom(f.ok(f.draft(f.ing("sol", 0.2, f.rice))), "X")
        assertEquals(1, tiny.weightG)
    }
}
