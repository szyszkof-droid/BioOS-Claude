package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

/** Sesje syntetyczne. Sprawdzamy współpracę rzeczywistych silników, bez Androida. */
class TrainingEtap12Test {
    private val now = 1_798_000_000_000L
    private val day = 86_400_000L
    private val bench = checkNotNull(ExerciseCatalog.get("bench_bb"))
    private val keys = listOf("bench_bb", "row_bb", "lat_pulldown")
    private fun session(daysAgo: Int, vararg sets: LoggedSet) =
        SessionSets(daysAgo.toLong() + 1, now - day * daysAgo, sets.toList())
    private fun records(key: String, vararg sessions: SessionSets) =
        sessions.flatMap { s -> s.sets.map { SetRecord(key, s.sessionId, s.timestampMs, it.weightKg, it.reps, it.rir) } }
    private fun set(w: Float, reps: Int, rir: Int = 2) = LoggedSet(w, reps, rir)
    private fun next(vararg h: SessionSets) = DoubleProgression.next(bench, h.toList(), 80f)

    @Test fun reserveDoesNotDoubleAnIntermediateStep() {
        val history = listOf(session(1, set(20f, 4, 6), set(35f, 5, 5), set(60f, 15, 4), set(60f, 16, 5)))
        val novice = DoubleProgression.next(bench, history, 80f, experience = Experience.BEGINNER)
        val regular = DoubleProgression.next(bench, history, 80f, experience = Experience.INTERMEDIATE)
        assertEquals(65f, novice.weightKg, 0.001f)
        assertEquals(62.5f, regular.weightKg, 0.001f)
        assertEquals(bench.repRange.min, regular.targetReps)
    }

    @Test fun beginnerWithOneHarderSetReceivesOnlyOneStep() {
        val h = listOf(session(1, set(60f, 15, 4), set(60f, 15, 3)))
        assertEquals(62.5f, DoubleProgression.next(bench, h, 80f, experience = Experience.BEGINNER).weightKg, 0.001f)
    }

    @Test fun s06ExistingPlanIncludesTheExerciseAndReturnsToNormalWeight() {
        val plan = TrainingPlan(SplitType.FULL_BODY,
            listOf(PlanDay("A", listOf(PlanItem(bench.id, bench.group))), PlanDay("B", listOf(PlanItem("bench_db", bench.group)))))
        val history = records(bench.id, session(10, set(60f, 12)), session(6, set(62.5f, 8)), session(3, set(40f, 8, 4)))
        fun build(d: Int) = WorkoutBuilder.build(plan, d, Experience.INTERMEDIATE, 3,
            WeekInfo(WeekPhase.ACCUMULATION, 2, 5, "QA"), 80f) { key ->
            SessionGrouper.group(history.filter { it.exerciseKey == key })
        }.single().decision
        assertEquals(62.5f, build(0).weightKg, 0.001f)
        assertEquals(9, build(0).targetReps)
        assertEquals(ProgressionKind.START, build(1).kind)
    }

    @Test fun changedEquipmentCannotKeepBarbellBenchInHomePlan() {
        val plan = checkNotNull(PlanGenerator.generate(PlanInput(3, EquipmentTier.HOME)).plan)
        assertTrue(plan.exercises().isNotEmpty())
        assertTrue(plan.exercises().all { ExerciseCatalog.get(it.exerciseId)?.tier == EquipmentTier.HOME })
    }

    @Test fun feelWeakProtectsBaseAfterOneSession() {
        val light = DoubleProgression.feelWeakWeight(60f)
        val p = next(session(1, set(light, 8, 4)), session(4, set(60f, 12)))
        assertEquals(60f, p.weightKg, 0.001f)
        assertEquals(ProgressionKind.HOLD, p.kind)
    }

    @Test fun aRealFailureAllowsALighterBase() {
        val p = next(session(1, set(52.5f, 8, 3)), session(5, set(60f, 5, 0)))
        assertEquals(52.5f, p.weightKg, 0.001f)
        assertEquals(ProgressionKind.ADD_REPS, p.kind)
    }

    @Test fun successfulAddLoadRestsNeitherOnRawE1rmNorOnWarmups() {
        val h = keys.flatMap { k ->
            records(k, session(23, set(60f, 12, 3)), session(18, set(60f, 12, 3)),
                session(8, set(62.5f, 4, 4), set(62.5f, 8, 2)), session(3, set(62.5f, 8, 1)))
        }
        val trend = StrengthTrend.compute(h, now, windowDays = 14)
        val fatigue = FatigueDetector.evaluate(h, now)
        assertEquals(3, trend.compared)
        assertEquals(0.0, checkNotNull(trend.changePct), 0.001)
        assertNull(trend.weakestGroup)
        assertEquals(3, fatigue.compared)
        assertEquals(0, fatigue.symptomatic)
        assertFalse(fatigue.detected)
    }

    @Test fun realFatigueRequiresWorkSetsInBothWindows() {
        val h = keys.flatMap { k ->
            records(k, session(24, set(60f, 12, 3)), session(18, set(60f, 11, 3)),
                session(8, set(60f, 9, 1)), session(4, set(60f, 7, 0)), session(1, set(60f, 6, 0)))
        }
        val result = FatigueDetector.evaluate(h, now)
        assertEquals(3, result.symptomatic)
        assertTrue(result.detected)
        assertFalse(FatigueDetector.evaluate(h.filter { it.exerciseKey == bench.id }, now).detected)
    }

    @Test fun threeWeeksOffDoNotProduceAFalseFatigueComparison() {
        val h = keys.flatMap { k ->
            records(k, session(27, set(60f, 12)), session(24, set(60f, 12)), session(2, set(52.5f, 7)))
        }
        assertEquals(0, FatigueDetector.evaluate(h, now).compared)
        assertFalse(FatigueDetector.evaluate(h, now).detected)
    }

    @Test fun aFailedSecondWorkingSetMustNotProduceAProgressBadge() {
        val h = listOf(session(1, set(62.5f, 8), set(62.5f, 5, 0)), session(4, set(60f, 12)))
        assertEquals(ProgressionKind.HOLD_FAILED, next(*h.toTypedArray()).kind)
        assertFalse(DoubleProgression.isProgress(h.first(), h.last(), bench.repRange))
        val trend = StrengthTrend.analyzeExercises(records(bench.id, *h.toTypedArray())).single()
        assertNotEquals(trend.toString(), ExerciseTrendKind.PROGRESSING, trend.kind)
    }

    @Test fun trendIgnoresASetBelowTheWorkingWeightCutoff() {
        val previous = session(5, set(60f, 8))
        val second = session(2, set(50f, 20, 6), set(60f, 8))
        assertEquals(listOf(set(60f, 8)), DoubleProgression.workingSets(second, bench.repRange))
        val t = StrengthTrend.analyzeExercises(records(bench.id, second, previous)).single()
        assertEquals(t.toString(), 0.0, checkNotNull(t.changePct), 0.0001)
    }

    @Test fun windowedTrendIgnoresASetRejectedByTheWorkingWeightRule() {
        val h = keys.flatMap { k ->
            records(k, session(42, set(60f, 8)), session(35, set(60f, 8)),
                session(7, set(50f, 20, 6), set(60f, 8)), session(2, set(60f, 8)))
        }
        val t = StrengthTrend.compute(h, now)
        assertEquals(t.toString(), 0.0, checkNotNull(t.changePct), 0.0001)
    }

    @Test fun orderOfInputRowsCannotMoveTheMostRecentSession() {
        val h = records(bench.id, session(15, set(60f, 12)), session(3, set(62.5f, 8)), session(1, set(62.5f, 9)))
        val t = StrengthTrend.analyzeExercises(h)
        assertEquals(t, StrengthTrend.analyzeExercises(h.reversed()))
        assertEquals(ExerciseTrendKind.PROGRESSING, t.single().kind)
    }
}
