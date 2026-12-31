package com.bioos.domain.checkin

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.MuscleGroup
import org.junit.Assert.*
import org.junit.Test

/** Etap 12. Sygnały, reguły i granice rekomendacji. Bez zapisu zmian oraz wysyłania danych. */
class CaloriesEtap12Test {
    private val today = "2026-12-27"
    private val profile = validProfile()
    private fun day(delta: Int) = DayKeys.plusDays(today, delta.toLong())
    private fun waist(d: Int, cm: Double) = BodyMeasurement(day(d), d * 86400000L, mapOf(Site.WAIST to Reading(cm, cm)))
    private val weights = (-20..0).map { WeightEntry(day(it), 80f) }
    private val intake = (-14..-1).map { DayIntake(day(it), 2700) }
    private val input = AdaptiveCalories.Input(profile, today, weights, intake, null, null)
    private val ctx = CorrectionContext(Goal.MASS, 200, 2900, diet = Adherence(7, 7), training = Adherence(3, 3))
    private val stall = Signals(weightRate = 0.0, prevWeightRate = 0.0, waist2w = 0.0, bicepsDelta = 0.0, chestDelta = 0.0, thighDelta = 0.0)
    private fun correction(s: Signals, context: CorrectionContext = ctx) = WeeklyCorrection.decide(s, context)
    private fun CorrectionReport.kcal() = changes.filterIsInstance<Change.KcalOffset>()
    private fun spike(n: Int) = weights.dropLast(n) + weights.takeLast(n).map { it.copy(weightKg = 82f) }

    @Test fun oneAndTwoWaterSpikesDoNotMoveAdaptiveMaintenance() {
        val clean = AdaptiveCalories.evaluate(input)
        assertEquals(CalorieMode.ADAPTIVE, clean.mode)
        for (n in 1..2) {
            val result = AdaptiveCalories.evaluate(input.copy(weights = spike(n)))
            assertEquals(clean.maintenanceKcal, result.maintenanceKcal)
            assertEquals(clean.targetKcal, result.targetKcal)
        }
    }

    @Test fun checkinShouldNotTurnTwoRejectedSpikesIntoAChangeOfCalories() {
        val raw = spike(2)
        assertEquals(19, AdaptiveCalories.removeWaterSpikes(raw, 1.5f).size)
        val signals = SignalsBuilder.build(today, raw, listOf(waist(-14, 85.0), waist(0, 86.3)))
        val report = correction(signals)
        assertTrue("Dwa odrzucone skoki dały trend ${signals.weightRate} i ${report.kcal()}", report.kcal().isEmpty())
    }

    @Test fun threeMeasurementsAreThreeDistinctDays() {
        val duplicates = weights.filter { it.dayKey < day(-5) } + List(5) { WeightEntry(today, 81f) }
        assertNull(SignalsBuilder.weeklyMean(duplicates, today, 0))
    }

    @Test fun sparseMeasurementsTenTwentyFiveThirtyFiveDays() {
        fun signal(distance: Int) = SignalsBuilder.build(today, weights, listOf(waist(-distance, 90.0), waist(0, 89.0))).waist2w
        assertEquals(-1.0, checkNotNull(signal(10)), 0.001)
        assertEquals(-0.6, checkNotNull(signal(25)), 0.001)
        assertNull(signal(35))
    }

    @Test fun oldMeasurementsMustNotDriveTodaysKcalCut() {
        val rising = weights.map { if (it.dayKey >= day(-6)) it.copy(weightKg = 80.8f) else it }
        val s = SignalsBuilder.build(today, rising, listOf(waist(-104, 85.0), waist(-90, 86.5)))
        val report = correction(s)
        assertTrue("90 dni od ostatniej talii, trend ${s.waist2w}, zmiany ${report.kcal()}", report.kcal().isEmpty())
    }

    @Test fun aFutureWaistCannotReplaceTheLatestHistoricalReading() {
        val s = SignalsBuilder.build(today, weights, listOf(waist(-14, 85.0), waist(0, 84.5), waist(1, 89.0)))
        assertEquals(84.5, checkNotNull(s.currentWaistCm), 0.001)
        assertEquals(-0.5, checkNotNull(s.waist2w), 0.001)
    }

    @Test fun noIncreaseForRecompAtNegativePointOne() {
        val report = correction(stall.copy(weightRate = -0.1, waist2w = -0.6, chestDelta = 0.5, thighDelta = 0.6))
        assertEquals(VerdictKind.IDEAL, report.verdictKind)
        assertTrue(report.kcal().isEmpty())
    }

    @Test fun chestAndThighGrowthMatterEvenWithFlatBiceps() {
        val gain = stall.copy(weightRate = 0.4, waist2w = 0.8)
        assertEquals(0, correction(gain).kcal().single().newOffsetKcal)
        assertTrue(correction(gain.copy(chestDelta = 0.5, thighDelta = 0.6)).kcal().isEmpty())
    }

    @Test fun noBicepsOrderWhenGroupDoesNotExistInPlan() {
        val signal = stall.copy(weightRate = 0.35, chestDelta4w = 2.3, bicepsDelta4w = 0.0)
        val groups = setOf(MuscleGroup.CHEST, MuscleGroup.QUADS)
        assertTrue(correction(signal).changes.filterIsInstance<Change.Volume>().any { it.group == MuscleGroup.BICEPS })
        assertTrue(correction(signal, ctx.copy(plannedGroups = groups)).changes.filterIsInstance<Change.Volume>().none { it.group !in groups })
    }

    @Test fun realFatigueOverridesAStall() {
        val report = correction(stall, ctx.copy(hrvWeekly = listOf(45.0, 50.0, 56.0), sleepHours = 5.2))
        assertEquals(VerdictKind.DELOAD, report.verdictKind)
        assertTrue(report.changes.single() is Change.Deload)
    }

    @Test fun boundaryHrvDropMatchesAtLeastThreePercentComment() {
        // Thresholds.HRV_DROP opisuje spadek o co najmniej 3 procent.
        val report = correction(stall, ctx.copy(hrvWeekly = listOf(92.0, 97.0, 100.0), sleepHours = 5.2))
        assertEquals(report.verdict, VerdictKind.DELOAD, report.verdictKind)
    }

    @Test fun sixHoursOrMissingHrvDoNotForceDeload() {
        for (c in listOf(ctx.copy(hrvWeekly = listOf(45.0, 50.0, 56.0), sleepHours = 6.0),
            ctx.copy(hrvWeekly = listOf(45.0, null, 56.0), sleepHours = 5.0))) {
            assertFalse(correction(stall, c).changes.any { it is Change.Deload })
        }
    }

    @Test fun proteinAtOnePointSixFiveGramsPerKgByGoal() {
        val window = (1..7).map { day(-it) }
        val perDay = window.associateWith { 132 }
        val mass = DailyTargets.today(profile, 0, null).proteinG
        val cut = DailyTargets.today(profile.copy(goal = Goal.CUT, targetWeightKg = 75f), 0, null).proteinG
        // Ułamki zgodne z CheckInService.proteinFractionFor. Osobny test warstwy usług jest wymagany.
        assertEquals(7, AdherenceMath.protein(perDay, window, mass, 0.8).done)
        assertEquals(0, AdherenceMath.protein(perDay, window, cut, 0.85).done)
    }

    @Test fun fourGoodDaysCannotUnblockDietCorrection() {
        assertTrue(correction(stall, ctx.copy(diet = Adherence(4, 7))).kcal().isEmpty())
        assertEquals(150, correction(stall, ctx.copy(diet = Adherence(5, 7))).kcal().single().deltaKcal)
    }

    @Test fun weeklyLockAppliesOnDayOneAndExpiresOnDaySeven() {
        val state = CalorieTargetState(2850, today, Goal.MASS, 2700)
        for (d in 0..6) assertFalse(AdaptiveCalories.changeAllowed(state, day(d), Goal.MASS))
        assertTrue(AdaptiveCalories.changeAllowed(state, day(7), Goal.MASS))
        assertTrue(correction(stall, ctx.copy(kcalChangeAllowed = false)).kcal().isEmpty())
    }

    @Test fun currentGoalChangesWithoutReusingOldLock() {
        val mass = CalorieTargetState(2950, today, Goal.MASS, 2700)
        val cutProfile = profile.copy(goal = Goal.CUT, targetWeightKg = 75f)
        val cut = AdaptiveCalories.evaluate(input.copy(profile = cutProfile, state = mass))
        assertEquals(Goal.CUT, checkNotNull(cut.newState).goal)
        assertTrue(checkNotNull(cut.targetKcal) in 2700..2949)
        val maintenance = profile.copy(goal = Goal.MAINTAIN, targetWeightKg = 80f)
        val m = AdaptiveCalories.evaluate(input.copy(profile = maintenance, state = cut.newState))
        assertEquals(Goal.MAINTAIN, checkNotNull(m.newState).goal)
        assertEquals(m.maintenanceKcal, checkNotNull(m.targetKcal))
    }

    @Test fun highStepCountsAreCappedAndNeverAddedAgainInAdaptiveMode() {
        assertEquals(4500, DailyTargets.today(profile, 125000, null).kcal)
        val decision = AdaptiveCalories.evaluate(input)
        assertEquals(CalorieMode.ADAPTIVE, decision.mode)
        assertEquals(DailyTargets.forToday(profile, decision, 0, null), DailyTargets.forToday(profile, decision, 125000, null))
    }

    @Test fun lowBmrKeepsTheEffectiveFloorAndLockedDate() {
        val small = profile.copy(heightCm = 150, ageYears = 75, weightKg = 49f, targetWeightKg = 48f, goal = Goal.CUT)
        val low = CalorieTargetState(800, day(-1), Goal.CUT, 1800)
        val d = AdaptiveCalories.evaluate(input.copy(profile = small, state = low, weights = weights.map { it.copy(weightKg = 49f) }))
        assertEquals(DailyTargets.floorKcal(small), checkNotNull(d.targetKcal))
        assertEquals(day(-1), checkNotNull(d.newState).changedOnDayKey)
    }

    @Test fun checkinCannotPromiseAnIncreaseBeyondTheDailyCeiling() {
        val report = correction(stall, ctx.copy(targetKcal = DailyTargets.CEILING_KCAL))
        assertTrue("Już 4500 kcal i propozycja ${report.kcal()}", report.kcal().none { it.deltaKcal > 0 })
    }
}
