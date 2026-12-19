package com.bioos.domain

import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.validProfile
import com.bioos.domain.steps.StepState
import com.bioos.domain.steps.StepsTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase20StepsRebootAndFormulaCapTest {
    private val hour = 3_600_000L
    private val day0 = 1_700_000_000_000L
    private val day1 = day0 + 24 * hour
    private val boot = day0 - 7 * 24 * hour

    @Test fun `skok zegara lub zmiana czasu przy tym samym BOOT_COUNT nie udaje restartu i nie dolicza wielodniowego licznika`() {
        val prev = StepState(
            dayKey = "2026-12-18",
            base = 45_000,
            carried = 0,
            lastTotal = 51_672,
            lastTsMs = day0 + 16 * hour,
            bootTimeMs = boot,
            bootCount = 12
        )
        // NTP / tryb samolotowy / DST przesunął bootTimeMs o +1 godzinę, ale BOOT_COUNT nadal 12
        val shiftedForward = StepsTracker.apply(
            prev = prev,
            total = 51_739,
            nowMs = day0 + 19 * hour,
            todayKey = "2026-12-18",
            midnightMs = day0,
            bootTimeMs = boot + hour,
            bootCount = 12
        )
        assertEquals(6_739, shiftedForward.stepsToday)
        assertFalse(shiftedForward.approximate)
        assertNull(shiftedForward.note)
        assertEquals(12, shiftedForward.state.bootCount)

        // Przesunięcie zegara wstecz (np. zmiana czasu −1 h) również nie udaje restartu
        val shiftedBackward = StepsTracker.apply(
            prev = shiftedForward.state,
            total = 51_800,
            nowMs = day0 + 20 * hour,
            todayKey = "2026-12-18",
            midnightMs = day0,
            bootTimeMs = boot - hour,
            bootCount = 12
        )
        assertEquals(6_800, shiftedBackward.stepsToday)
        assertFalse(shiftedBackward.approximate)
        assertNull(shiftedBackward.note)
    }

    @Test fun `chwilowo nizszy odczyt FIFO przy tym samym BOOT_COUNT jest ignorowany zamiast doliczac 50 tys krokow`() {
        val prev = StepState(
            dayKey = "2026-12-18",
            base = 45_000,
            carried = 0,
            lastTotal = 51_672,
            lastTsMs = day0 + 16 * hour,
            bootTimeMs = boot,
            bootCount = 12
        )
        val dip = StepsTracker.apply(
            prev = prev,
            total = 51_670,
            nowMs = day0 + 16 * hour + 5_000L,
            todayKey = "2026-12-18",
            midnightMs = day0,
            bootTimeMs = boot,
            bootCount = 12
        )
        assertEquals(6_672, dip.stepsToday)
        assertEquals(51_672L, dip.state.lastTotal)
        assertFalse(dip.approximate)
        assertNull(dip.note)
    }

    @Test fun `prawdziwy restart zwiekszajacy BOOT_COUNT jest wykrywany niezaleznie od zegara`() {
        val prev = StepState(
            dayKey = "2026-12-18",
            base = 45_000,
            carried = 0,
            lastTotal = 51_672,
            lastTsMs = day0 + 16 * hour,
            bootTimeMs = boot,
            bootCount = 12
        )
        val afterReboot = StepsTracker.apply(
            prev = prev,
            total = 400,
            nowMs = day0 + 18 * hour,
            todayKey = "2026-12-18",
            midnightMs = day0,
            bootTimeMs = day0 + 17 * hour,
            bootCount = 13
        )
        assertEquals(6_672 + 400, afterReboot.stepsToday)
        assertTrue(afterReboot.approximate)
        assertEquals(13, afterReboot.state.bootCount)
        assertEquals(0L, afterReboot.state.base)
        assertEquals(6_672L, afterReboot.state.carried)

        // Nawet jeśli po restarcie licznik zdążył przekroczyć poprzedni (np. 100 → 5000), zmiana BOOT_COUNT nadal wykrywa restart
        val lowPrev = StepState("2026-12-18", base = 100, carried = 0, lastTotal = 100, lastTsMs = day0 + 8 * hour, bootTimeMs = boot, bootCount = 12)
        val highAfterReboot = StepsTracker.apply(lowPrev, total = 5_000, nowMs = day0 + 12 * hour, todayKey = "2026-12-18", midnightMs = day0, bootTimeMs = boot, bootCount = 13)
        assertEquals(5_000, highAfterReboot.stepsToday)
        assertTrue(highAfterReboot.approximate)
        assertEquals(13, highAfterReboot.state.bootCount)
    }

    @Test fun `wyzerowanie czujnika do bliskiego zera bez zmiany BOOT_COUNT zachowuje kroki sprzed resetu`() {
        val prev = StepState("2026-12-18", base = 45_000, carried = 0, lastTotal = 51_672, lastTsMs = day0 + 16 * hour, bootTimeMs = boot, bootCount = 12)
        val reset = StepsTracker.apply(prev, total = 15, nowMs = day0 + 17 * hour, todayKey = "2026-12-18", midnightMs = day0, bootTimeMs = boot, bootCount = 12)
        assertEquals(6_672 + 15, reset.stepsToday)
        assertTrue(reset.approximate)
    }

    @Test fun `kalibracja z BOOT_COUNT ignoruje skok zegara i zachowuje baze biezacej sesji`() {
        val prev = StepState("2026-12-18", base = 45_000, carried = 0, lastTotal = 51_672, lastTsMs = day0 + 16 * hour, bootTimeMs = boot, bootCount = 12)
        val cal = StepsTracker.calibrateToday(prev, exactStepsToday = 6_000, todayKey = "2026-12-18", nowMs = day0 + 17 * hour, bootTimeMs = boot + hour, bootCount = 12)
        assertEquals(6_000, cal.stepsToday)
        assertEquals(45_672L, cal.state.base)
        assertEquals(51_672L, cal.state.lastTotal)
        assertEquals(12, cal.state.bootCount)
    }

    @Test fun `tryb wzoru ma bezpieczny gorny sufit 4500 kcal i poprawne 1,35 w wyjasnieniu`() {
        val profile = validProfile().copy(weightKg = 80f, heightCm = 198, ageYears = 38, sex = Sex.MALE, goal = Goal.MASS)
        // Normalny dzień: 6608 kroków → 2502 + 264 + 300 = 3066 kcal
        assertEquals(3_066, DailyTargets.targetKcal(profile, stepsToday = 6_608, calorieAdjustmentKcal = 300))
        // Skrajny skok kroków (51 739) → przycięte do sufitu 4500 kcal zamiast 4872 kcal
        assertEquals(DailyTargets.CEILING_KCAL, DailyTargets.targetKcal(profile, stepsToday = 51_739, calorieAdjustmentKcal = 300))
        assertEquals(DailyTargets.CEILING_KCAL, DailyTargets.today(profile, stepsToday = 100_000, userOverrideKcal = null).kcal)
        // Ujemne kroki nie zaniżają poniżej zera kroków
        assertEquals(DailyTargets.targetKcal(profile, 0, 300), DailyTargets.targetKcal(profile, -500, 300))

        val decision = AdaptiveCalories.evaluate(
            AdaptiveCalories.Input(
                profile = profile,
                todayKey = "2026-12-19",
                weights = emptyList(),
                intake = emptyList(),
                state = null,
                userOverrideKcal = null
            )
        )
        assertEquals(CalorieMode.FORMULA, decision.mode)
        assertTrue(decision.explanation.any { it.contains("1,35") })
        assertFalse(decision.explanation.any { it.contains("1,4") })
    }
}
