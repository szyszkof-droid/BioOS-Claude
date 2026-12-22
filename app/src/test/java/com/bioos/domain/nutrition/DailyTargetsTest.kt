package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class DailyTargetsTest {
    // 30 lat, 180 cm, 80 kg -> BMR = 10*80 + 6.25*180 - 5*30 + 5 = 1780
    private val p = validProfile()

    @Test fun `bmr z profilu`() = assertEquals(1780, DailyTargets.bmrKcal(p))

    @Test fun `kalorie jak dotychczas - BMR x 1,35 + kroki x 0,04 + korekta`() {
        val expected = (1780 * 1.35).roundToInt() + (6000 * 0.04).roundToInt() + 300
        assertEquals(expected, DailyTargets.targetKcal(p, 6000, 300))
    }

    @Test fun `zero krokow i zerowa korekta`() =
        assertEquals((1780 * 1.35).roundToInt(), DailyTargets.targetKcal(p, 0, 0))

    @Test fun `makro zalezy od celu z profilu`() {
        val mass = DailyTargets.macros(p, 0, 300)
        val cut = DailyTargets.macros(p.copy(goal = Goal.CUT), 0, -400)
        assertEquals(160, mass.proteinG) // 2,0 g/kg x 80
        assertEquals(176, cut.proteinG)  // 2,2 g/kg x 80
        assertEquals(80, mass.fatG)      // 1,0 g/kg
        assertEquals(64, cut.fatG)       // 0,8 g/kg
    }

    @Test fun `B05 - redukcja 50 kg i cel 1400 kcal - makro sumuje sie do celu`() {
        val cut50 = p.copy(goal = Goal.CUT, weightKg = 50f, targetWeightKg = 45f, paceKgPerWeek = 0.5f)
        val decision = CalorieDecision(CalorieMode.ADAPTIVE, 1400, 1800, null, emptyList())
        val t = DailyTargets.forToday(cut50, decision, 0, null)
        assertEquals(DailyTargets.Today(1400, 110, 40, 150), t)
        assertTrue(kotlin.math.abs(t.proteinG * 4 + t.fatG * 9 + t.carbsG * 4 - t.kcal) <= 10)
    }

    @Test fun `B05 - dla poprawnych profili suma makro zgadza sie z celem kcal (tryb wzoru i adaptacyjny)`() {
        for (goal in Goal.entries) for (kg in listOf(50f, 60f, 70f, 80f, 100f, 120f)) for (steps in listOf(0, 8000)) {
            val profile = p.copy(goal = goal, weightKg = kg)
            val formula = DailyTargets.today(profile, steps, null)
            val sum = formula.proteinG * 4 + formula.fatG * 9 + formula.carbsG * 4
            assertTrue("$goal $kg kg $steps kroków: cel ${formula.kcal}, suma $sum", kotlin.math.abs(sum - formula.kcal) <= 10)
            val floor = DailyTargets.floorKcal(profile)
            val adaptive = DailyTargets.forToday(profile, CalorieDecision(CalorieMode.ADAPTIVE, floor, floor, null, emptyList()), steps, null)
            val sumA = adaptive.proteinG * 4 + adaptive.fatG * 9 + adaptive.carbsG * 4
            assertTrue("$goal $kg kg (adaptacyjnie, dolna granica): cel ${adaptive.kcal}, suma $sumA", kotlin.math.abs(sumA - adaptive.kcal) <= 10)
        }
    }

    @Test fun `utrzymanie to utrzymanie`() =
        assertEquals(NutritionGoal.MAINTAIN, p.copy(goal = Goal.MAINTAIN).nutritionGoal())

    @Test fun `startowa korekta kalorii w zakresach z CLAUDE md`() {
        assertEquals(300, DailyTargets.interimAdjustmentKcal(Goal.MASS))
        assertEquals(-400, DailyTargets.interimAdjustmentKcal(Goal.CUT))
        assertEquals(0, DailyTargets.interimAdjustmentKcal(Goal.MAINTAIN))
    }

    @Test fun `reczne nadpisanie korekty ma pierwszenstwo, brak nadpisania = domyslna dla celu`() {
        assertEquals(150, DailyTargets.adjustmentFor(Goal.MASS, 150))
        assertEquals(0, DailyTargets.adjustmentFor(Goal.MASS, 0)) // 0 to wartosc, nie "brak"
        assertEquals(300, DailyTargets.adjustmentFor(Goal.MASS, null))
        assertEquals(-400, DailyTargets.adjustmentFor(Goal.CUT, null))
    }
}
