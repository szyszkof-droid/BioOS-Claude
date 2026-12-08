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
        // graniczny: kalorie nie pokrywają białka+tłuszczu → węgle z podłogi 800 kcal = 200 g
        val m = EnergyMath.macros(100f, 1000, NutritionGoal.GAIN)
        assertEquals(200, m.carbsG)
    }
}
