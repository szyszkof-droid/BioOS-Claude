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
class SignalBoundariesTest {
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

    private fun waistAt(first: Int, last: Int) = SignalsBuilder.build(
        today, weights, listOf(waist(first, 77.0), waist(last, 78.0))
    ).waist2w

    @Test fun previousQuarter() = assertNull(waistAt(-70, -56))
    @Test fun previousYear() = assertNull(waistAt(-390, -380))
    @Test fun genuineChange() = assertEquals(1.0, checkNotNull(waistAt(-14, 0)), 0.001)
    @Test fun futureWeekOnly() = assertNull(waistAt(-7, 7))
    @Test fun futureMonth() = assertNull(SignalsBuilder.build(today, weights, listOf(waist(30, 78.0))).currentWaistCm)
    @Test fun firstSpike() = assertEquals(0.0, checkNotNull(SignalsBuilder.build(today, spike(1), emptyList()).weightRate), 0.001)
    @Test fun largerSpike() {
        val w = weights.dropLast(2) + weights.takeLast(2).map { it.copy(weightKg = 82.3f) }
        assertEquals(0.0, checkNotNull(SignalsBuilder.build(today, w, emptyList()).weightRate), 0.001)
    }
    @Test fun persistentChange() = assertTrue(checkNotNull(SignalsBuilder.build(today, spike(7), emptyList()).weightRate) > 0.3)

    private fun fatigue(a: Double, b: Double, c: Double) =
        correction(stall, ctx.copy(hrvWeekly = listOf(c, b, a), sleepHours = 5.4)).verdictKind
    @Test fun firstBoundary() = assertEquals(VerdictKind.DELOAD, fatigue(50.0, 48.5, 43.0))
    @Test fun secondBoundary() = assertEquals(VerdictKind.DELOAD, fatigue(54.0, 50.0, 48.5))
    @Test fun belowBoundary() = assertNotEquals(VerdictKind.DELOAD, fatigue(50.0, 48.6, 43.0))

    private fun increase(target: Int) = correction(stall, ctx.copy(targetKcal = target)).kcal().sumOf { it.deltaKcal }
    @Test fun limitedHeadroom() = assertTrue(increase(4460) in 0..40)
    @Test fun oneCalorieLeft() = assertTrue(increase(4499) in 0..1)
    @Test fun enoughHeadroom() = assertEquals(150, increase(4250))
}
