package com.bioos.domain.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Charakteryzacja logiki ekranu Dieta wyciągniętej z `NutritionModule` (2c0): zachowanie identyczne z dotychczasowym kodem w composable. */
class DietaInputsTest {
    @Test fun `waga dzis - przecinek i kropka, zakres 40-250, komunikaty jak dotad`() {
        assertEquals(WeightInputResult.Ok(78.5f), WeightInput.parse("78,5")); assertEquals(WeightInputResult.Ok(78.5f), WeightInput.parse(" 78.5 "))
        assertEquals(WeightInputResult.Ok(40f), WeightInput.parse("40")); assertEquals(WeightInputResult.Ok(250f), WeightInput.parse("250"))
        for (bad in listOf("39,9", "250,1", "", "abc", "78,5kg", "-5")) {
            val r = WeightInput.parse(bad); assertTrue(bad, r is WeightInputResult.Invalid)
            assertEquals("Podaj wagę 40–250 kg.", (r as WeightInputResult.Invalid).message)
        }
        assertEquals("Zapisano wagę 78.5 kg na dziś.", WeightInput.savedMessage(78.5f)); assertEquals("Nie udało się zapisać wagi.", WeightInput.FAILED_MESSAGE)
    }

    @Test fun `porcja Zjedz Xg - domyslne 200, przecinek, brak liczby = null i komunikat`() {
        assertEquals("200", PortionInput.DEFAULT_TEXT)
        assertEquals(150.0, PortionInput.grams("150")!!, 0.0); assertEquals(125.5, PortionInput.grams(" 125,5 ")!!, 0.0)
        assertNull(PortionInput.grams("")); assertNull(PortionInput.grams("dużo")); assertNull(PortionInput.grams("150 g"))
        assertEquals("Podaj porcję w gramach (liczba), np. 150.", PortionInput.INVALID_MESSAGE)
    }

    @Test fun `sumy dnia i brakujace do celu - nigdy ponizej zera`() {
        val logs = listOf(LogMacros("2026-11-27", 500, 30, 20, 60), LogMacros("2026-11-27", 700, 40, 25, 80))
        val e = DietaSums.eaten(logs)
        assertEquals(MacroSums(1200, 70, 45, 140), e)
        assertEquals(MacroSums(1601, 90, 35, 220), e.remainingTo(MacroSums(2801, 160, 80, 360)))
        assertEquals("przekroczony cel = 0, nie ujemne", MacroSums(0, 0, 0, 0), MacroSums(3000, 200, 100, 400).remainingTo(MacroSums(2801, 160, 80, 360)))
        assertEquals(MacroSums(0, 0, 0, 0), DietaSums.eaten(emptyList()))
    }

    @Test fun `historia - dni od najnowszego, sumy dnia, etykieta bilansu`() {
        val logs = listOf(LogMacros("2026-11-25", 100, 1, 1, 1), LogMacros("2026-11-27", 200, 2, 2, 2), LogMacros("2026-11-25", 300, 3, 3, 3), LogMacros("2026-11-26", 50, 0, 0, 0))
        val g = DietaSums.groupByDay(logs)
        assertEquals(listOf("2026-11-27", "2026-11-26", "2026-11-25"), g.map { it.first })
        val t = DietaSums.dayTotals("2026-11-25", g.last().second)
        assertEquals(HistoryView.DayTotals("2026-11-25", 400, 4, 4, 4, 2), t)
        assertEquals("+120", DietaSums.diffLabel(120)); assertEquals("+0", DietaSums.diffLabel(0)); assertEquals("-80", DietaSums.diffLabel(-80))
    }
}
