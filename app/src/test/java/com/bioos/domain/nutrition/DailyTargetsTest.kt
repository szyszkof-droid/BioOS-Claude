package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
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

    @Test fun `wydolnosc to utrzymanie`() =
        assertEquals(NutritionGoal.MAINTAIN, p.copy(goal = Goal.ENDURANCE).nutritionGoal())

    @Test fun `startowa korekta kalorii w zakresach z CLAUDE md`() {
        assertEquals(300, DailyTargets.interimAdjustmentKcal(Goal.MASS))
        assertEquals(-400, DailyTargets.interimAdjustmentKcal(Goal.CUT))
        assertEquals(0, DailyTargets.interimAdjustmentKcal(Goal.ENDURANCE))
    }

    @Test fun `reczne nadpisanie korekty ma pierwszenstwo, brak nadpisania = domyslna dla celu`() {
        assertEquals(150, DailyTargets.adjustmentFor(Goal.MASS, 150))
        assertEquals(0, DailyTargets.adjustmentFor(Goal.MASS, 0)) // 0 to wartosc, nie "brak"
        assertEquals(300, DailyTargets.adjustmentFor(Goal.MASS, null))
        assertEquals(-400, DailyTargets.adjustmentFor(Goal.CUT, null))
    }
}
