package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthTrendTest {

    @Test fun `analyzeExercises wykrywa progres, stagnacje 3 sesji oraz regresje`() {
        val day = 24L * 3600 * 1000L
        val records = listOf(
            // bench_bb: 4 sesje bez poprawy (60 kg x 8 powt.) -> stalledSessions = 3 -> STAGNANT + needsSwapOrDeload
            SetRecord("bench_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 60f, reps = 8, rir = 2),
            SetRecord("bench_bb", sessionId = 2, timestampMs = 3 * day, weightKg = 60f, reps = 8, rir = 2),
            SetRecord("bench_bb", sessionId = 3, timestampMs = 5 * day, weightKg = 60f, reps = 8, rir = 1),
            SetRecord("bench_bb", sessionId = 4, timestampMs = 7 * day, weightKg = 60f, reps = 8, rir = 1),

            // squat_bb: progres z 80x8 na 85x8 -> PROGRESSING
            SetRecord("squat_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 80f, reps = 8, rir = 2),
            SetRecord("squat_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 85f, reps = 8, rir = 2),

            // row_bb: spadek z 70x10 (700) na 60x10 (600, -14.3%) -> REGRESSING
            SetRecord("row_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 70f, reps = 10, rir = 2),
            SetRecord("row_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 60f, reps = 10, rir = 1),

            // curl_db: tylko 1 sesja -> INSUFFICIENT_DATA
            SetRecord("curl_db", sessionId = 1, timestampMs = 1 * day, weightKg = 14f, reps = 10, rir = 2)
        )

        val trends = StrengthTrend.analyzeExercises(records).associateBy { it.exerciseKey }

        val bench = trends.getValue("bench_bb")
        assertEquals(ExerciseTrendKind.STAGNANT, bench.kind)
        assertEquals(3, bench.stalledSessions)
        assertTrue(bench.needsSwapOrDeload)
        assertEquals(MuscleGroup.CHEST, bench.group)

        val squat = trends.getValue("squat_bb")
        assertEquals(ExerciseTrendKind.PROGRESSING, squat.kind)
        assertEquals(0, squat.stalledSessions)
        assertFalse(squat.needsSwapOrDeload)
        assertTrue(squat.changePct!! > 0.05)

        val row = trends.getValue("row_bb")
        assertEquals(ExerciseTrendKind.REGRESSING, row.kind)
        assertTrue(row.changePct!! <= -0.05)

        val curl = trends.getValue("curl_db")
        assertEquals(ExerciseTrendKind.INSUFFICIENT_DATA, curl.kind)
        assertFalse(curl.needsSwapOrDeload)
    }

    @Test fun `limit serii na grupe w jednej sesji nie przekracza 10 nawet gdy grupa jest tylko w 1 dniu`() {
        val singleDayPlan = TrainingPlan(
            split = SplitType.FULL_BODY,
            days = listOf(
                PlanDay("Dzień 1", listOf(PlanItem("bench_bb", MuscleGroup.CHEST), PlanItem("incline_db", MuscleGroup.CHEST)))
            )
        )
        val week4 = WeekInfo(WeekPhase.ACCUMULATION, 4, 4, "")
        val sets = PlanSets.forWeek(
            plan = singleDayPlan,
            experience = com.bioos.domain.profile.Experience.ADVANCED,
            strengthPriority = 3,
            week = week4,
            extraSets = mapOf(MuscleGroup.CHEST to 4)
        )
        assertEquals(VolumeRanges.MAX_SETS_PER_GROUP_PER_SESSION, sets.values.sum())
    }
}
