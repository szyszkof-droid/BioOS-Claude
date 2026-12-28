package com.bioos.domain.checkin

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.*
import org.junit.Assert.*
import org.junit.Test

/** Próby graniczne. Obserwacje dotyczą zasad programu, nie zaleceń treningowych. */
class Etap13AdaptiveTest {
    private val today = "2026-12-28"
    private val profile = validProfile()
    private fun date(ago: Int) = DayKeys.plusDays(today, -ago.toLong())
    private val weights = (20 downTo 0).map { WeightEntry(date(it), 80f) }
    private val food = (14 downTo 1).map { DayIntake(date(it), 2700) }
    private val input = AdaptiveCalories.Input(profile, today, weights, food, null, null)
    private fun measure(site: Site, ago: Int, cm: Double) =
        BodyMeasurement(date(ago), 1_798_000_000_000L - ago * 86_400_000L, mapOf(site to Reading(cm, cm)))

    @Test fun siteFreshnessIsSeparateAndOrderIndependent() {
        val records = listOf(measure(Site.WAIST, 15, 86.0), measure(Site.CHEST, 0, 100.7),
            measure(Site.WAIST, 29, 85.0), measure(Site.CHEST, 14, 100.0))
        val s = SignalsBuilder.build(today, weights, records)
        assertNull(s.waist2w)
        assertNull(s.currentWaistCm)
        assertEquals(0.7, checkNotNull(s.chestDelta), 0.001)
        assertEquals(s, SignalsBuilder.build(today, weights.reversed(), records.reversed()))
    }

    @Test fun lastPermittedChestPair() {
        val s = SignalsBuilder.build(today, weights, listOf(
            measure(Site.CHEST, 49, 100.0), measure(Site.CHEST, 14, 101.2)))
        assertEquals(1.2, checkNotNull(s.chestDelta4w), 0.001)
        assertNull(s.chestDelta)
    }

    @Test fun waistAt14DaysSurvivesInvalidFutureReplacement() {
        val s = SignalsBuilder.build(today, weights, listOf(measure(Site.WAIST, 42, 87.0),
            measure(Site.WAIST, 14, 88.0), measure(Site.WAIST, -1, 150.0)))
        assertEquals(88.0, checkNotNull(s.currentWaistCm), 0.001)
        assertEquals(0.5, checkNotNull(s.waist2w), 0.001)
    }

    private val stall = Signals(weightRate = 0.0, prevWeightRate = 0.0, waist2w = 0.0,
        bicepsDelta = 0.0, chestDelta = 0.0, thighDelta = 0.0)
    private val context = CorrectionContext(Goal.MASS, 200, 2900, diet = Adherence(7, 7), training = Adherence(3, 3))

    @Test fun ceilingIsNotTheSameAsMaximumOffset() {
        val r = WeeklyCorrection.decide(stall, context.copy(targetKcal = 4500))
        assertTrue(3 in r.matchedRules)
        assertTrue(r.changes.none { it is Change.KcalOffset })
        assertTrue("Pokaż powód braku miejsca na korektę", r.deferred.isNotEmpty())
        assertFalse("Naddatek wynosi 200, nie jest przy limicie 350. Rady: " + r.advice,
            r.advice.any { it.contains("naddatek jest już na górnej granicy", ignoreCase = true) })
    }

    @Test fun partialCeilingAt4473Leaves27() {
        val change = WeeklyCorrection.decide(stall, context.copy(targetKcal = 4473))
            .changes.filterIsInstance<Change.KcalOffset>().single()
        assertEquals(27, change.deltaKcal)
        assertEquals(227, change.newOffsetKcal)
    }

    @Test fun recompositionWithNoDecisionIsNotATapTarget() {
        val s = stall.copy(weightRate = -0.1, waist2w = -0.6, chestDelta = 0.7, thighDelta = 0.5)
        val r = WeeklyCorrection.decide(s, context)
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(r.changes.isEmpty())
        assertTrue(WeeklyCorrection.decide(stall, context).changes.any { it is Change.KcalOffset })
    }

    @Test fun limitedPlanNeverPrescribesAnAbsentGroup() {
        val c = context.copy(plannedGroups = setOf(MuscleGroup.CHEST))
        val r = WeeklyCorrection.decide(stall.copy(bicepsDelta = -0.2, chestDelta = 0.0), c)
        val changes = r.changes.filterIsInstance<Change.Volume>()
        assertTrue(changes.isNotEmpty())
        assertTrue(changes.all { it.group == MuscleGroup.CHEST })
    }

    private fun checkRemaining(used: Int, age: Int, expected: Int) {
        val baseline = AdaptiveCalories.evaluate(input)
        assertEquals(CalorieMode.ADAPTIVE, baseline.mode)
        val now = 2800
        val direction = if (used < 0) -1 else 1
        val offset = now + 150 * direction - baseline.maintenanceKcal
        val state = CalorieTargetState(now, date(age), profile.goal, now - used)
        val result = AdaptiveCalories.evaluate(input.copy(state = state, userOverrideKcal = offset, amendLastStep = true))
        assertEquals(expected, checkNotNull(result.targetKcal))
    }

    @Test fun lastPositiveCalorieSameDay() = checkRemaining(249, 0, 2801)
    @Test fun lastNegativeCalorieFollowingDay() = checkRemaining(-249, 1, 2799)
    @Test fun completePositiveStepLockedSixDays() = checkRemaining(250, 6, 2800)
    @Test fun nextWindowCanUseNewStep() = checkRemaining(250, 7, 2950)

    @Test fun stepsOnlyModifyTheFormula() {
        val decision = AdaptiveCalories.evaluate(input)
        assertEquals(CalorieMode.ADAPTIVE, decision.mode)
        assertEquals(DailyTargets.forToday(profile, decision, 0, null), DailyTargets.forToday(profile, decision, 5000, null))
        assertEquals(200, DailyTargets.forToday(profile, null, 5000, null).kcal - DailyTargets.forToday(profile, null, 0, null).kcal)
    }

    @Test fun hugePositiveAdjustmentCannotFlipToLowerBound() {
        // Test granicy typu. W UI warto odrzucić nieracjonalną liczbę przed zapisem.
        assertEquals(DailyTargets.CEILING_KCAL, DailyTargets.targetKcal(profile, 0, Int.MAX_VALUE))
    }

    private val now = 1_798_000_000_000L
    private fun series(index: Long, vararg sets: LoggedSet) =
        SessionSets(index, now - index * 86_400_000L, sets.toList())
    private fun trend(vararg history: SessionSets) = StrengthTrend.analyzeExercises(history.flatMap { h ->
        h.sets.map { SetRecord("bench_bb", h.sessionId, h.timestampMs, it.weightKg, it.reps, it.rir) }
    }).single()

    @Test fun harderLastSetAfterSuccessfulFirstIsNotACompletedProgression() {
        val recent = series(2, LoggedSet(77.5f, 10, 2), LoggedSet(77.5f, 4, 0))
        val prior = series(6, LoggedSet(75f, 8, 2))
        val bench = checkNotNull(ExerciseCatalog.get("bench_bb"))
        val next = DoubleProgression.next(bench, listOf(recent, prior), 80f)
        assertEquals(ProgressionKind.HOLD_FAILED, next.kind)
        assertNotEquals(ExerciseTrendKind.PROGRESSING, trend(recent, prior).kind)
    }

    @Test fun simpleStepUpWithWarmupHasNoNegativeChange() {
        val recent = series(1, LoggedSet(20f, 4, 6), LoggedSet(77.5f, 8, 2))
        val prior = series(5, LoggedSet(75f, 12, 2))
        val t = trend(recent, prior)
        assertEquals(ExerciseTrendKind.PROGRESSING, t.kind)
        assertEquals(0.0, checkNotNull(t.changePct), 0.001)
    }
}
