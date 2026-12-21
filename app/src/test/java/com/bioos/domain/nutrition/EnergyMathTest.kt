package com.bioos.domain.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyMathTest {

    @Test
    fun mifflin_knownValue() {
        // 10*78 + 6.25*180 - 5*32 + 5 = 780 + 1125 - 160 + 5 = 1750
        assertEquals(1750, EnergyMath.mifflinBmrKcal(78f, 180, 32, com.bioos.domain.profile.Sex.MALE))
    }

    @Test
    fun macros_gain_usesGPerKg() {
        val m = EnergyMath.macros(80f, 3000, NutritionGoal.GAIN)
        assertEquals(160, m.proteinG) // 2.0 g/kg
        assertEquals(80, m.fatG)      // 1.0 g/kg
        assertEquals((3000 - 160 * 4 - 80 * 9) / 4, m.carbsG)
    }

    @Test
    fun macros_cut_hasHigherProteinLowerFat() {
        val gain = EnergyMath.macros(80f, 2500, NutritionGoal.GAIN)
        val cut = EnergyMath.macros(80f, 2500, NutritionGoal.CUT)
        assertTrue(cut.proteinG > gain.proteinG)
        assertTrue(cut.fatG < gain.fatG)
    }

    @Test
    fun macros_proteinWithinIssnRanges() {
        assertTrue(EnergyMath.proteinPerKg(NutritionGoal.GAIN) in 1.6f..2.2f)
        assertTrue(EnergyMath.proteinPerKg(NutritionGoal.CUT) in 2.0f..2.4f)
    }

    @Test
    fun macros_carbFloorAppliesWhenKcalTooLow() {
        // jawna podłoga węglowodanów (parametr): kalorie nie pokrywają białka i tłuszczu → węgle z podłogi 800 kcal = 200 g
        val m = EnergyMath.macros(100f, 1000, NutritionGoal.GAIN, minCarbBudgetKcal = 800)
        assertEquals(200, m.carbsG)
    }

    private fun kcalOf(m: MacroTargets) = m.proteinG * 4 + m.fatG * 9 + m.carbsG * 4

    @Test
    fun macros_B05_cut50kg1400kcal_sumMatchesTarget() {
        // wcześniej domyślna podłoga 800 kcal dawała 110 B + 40 T + 200 W = 1600 kcal przy celu 1400
        val m = EnergyMath.macros(50f, 1400, NutritionGoal.CUT)
        assertEquals(MacroTargets(110, 40, 150), m)
        assertEquals(1400, kcalOf(m))
    }

    @Test
    fun macros_B05_defaultHasNoCarbFloor_fatLoweredToFitTarget() {
        // białko 200 g (800 kcal) + tłuszcz 100 g (900 kcal) > 1500 → tłuszcz obniżony do 77 g (≥ 0,5 g/kg), węgle z reszty
        val m = EnergyMath.macros(100f, 1500, NutritionGoal.GAIN)
        assertEquals(200, m.proteinG)
        assertEquals(77, m.fatG)
        assertTrue("suma ${kcalOf(m)}", kotlin.math.abs(kcalOf(m) - 1500) <= 10)
    }

    @Test
    fun macros_B05_extremeBudget_fatStopsAtHalfGramPerKg() {
        // skrajnie niski budżet: nawet 0,5 g/kg tłuszczu się nie mieści — tłuszcz nie schodzi niżej, węgle 0 (nadwyżka zostaje)
        val m = EnergyMath.macros(100f, 1000, NutritionGoal.GAIN)
        assertEquals(50, m.fatG)
        assertEquals(0, m.carbsG)
    }
}
