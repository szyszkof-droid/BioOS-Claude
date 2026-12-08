package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthTrendTest {

    @Test fun `analyzeExercises wykrywa progres, stan bez zmian (STEADY), stagnacje 3 sesji oraz regresje`() {
        val day = 24L * 3600 * 1000L
        val records = listOf(
            // bench_bb: 4 sesje bez poprawy (60 kg x 8 powt.) -> stalledSessions = 3 -> STAGNANT + needsSwapOrDeload
            SetRecord("bench_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 60f, reps = 8, rir = 2),
            SetRecord("bench_bb", sessionId = 2, timestampMs = 3 * day, weightKg = 60f, reps = 8, rir = 2),
            SetRecord("bench_bb", sessionId = 3, timestampMs = 5 * day, weightKg = 60f, reps = 8, rir = 1),
            SetRecord("bench_bb", sessionId = 4, timestampMs = 7 * day, weightKg = 60f, reps = 8, rir = 1),

            // ohp_bb: 2 sesje z tym samym wynikiem (stalledSessions = 1 < 3) -> STEADY, bez sygnału rotacji
            SetRecord("ohp_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 40f, reps = 8, rir = 2),
            SetRecord("ohp_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 40f, reps = 8, rir = 2),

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

        val ohp = trends.getValue("ohp_bb")
        assertEquals(ExerciseTrendKind.STEADY, ohp.kind)
        assertEquals(1, ohp.stalledSessions)
        assertFalse(ohp.needsSwapOrDeload)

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

    @Test fun `limit 10 serii na grupe w jednej sesji dziala przy jednym dniu oraz przy nierownym rozkladzie pozycji miedzy dniami (F2)`() {
        val singleDayPlan = TrainingPlan(
            split = SplitType.FULL_BODY,
            days = listOf(
                PlanDay("Dzień 1", listOf(PlanItem("bench_bb", MuscleGroup.CHEST), PlanItem("incline_db", MuscleGroup.CHEST)))
            )
        )
        val week4 = WeekInfo(WeekPhase.ACCUMULATION, 4, 4, "")
        val singleDaySets = PlanSets.forWeek(
            plan = singleDayPlan,
            experience = com.bioos.domain.profile.Experience.ADVANCED,
            strengthPriority = 3,
            week = week4,
            extraSets = mapOf(MuscleGroup.CHEST to 4)
        )
        assertEquals(VolumeRanges.MAX_SETS_PER_GROUP_PER_SESSION, singleDaySets.values.sum())

        // F2: Dzień A ma 2 ćwiczenia na klatkę, Dzień B ma 1 ćwiczenie na klatkę.
        // Średniozaawansowany w szczycie bloku (tydzień 5/5, priorytet 3) ma 16 serii klatki tygodniowo.
        // Bez korekty podział 16 na 3 pozycje dałby [6, 5, 5] -> 11 serii w Dniu A (> 10) i 5 w Dniu B.
        // Z korekcją per-sesja Dzień A dostaje max 10 serii (5+5), a Dzień B przejmuje nadmiar (6 serii), łącznie 16 serii.
        val asymmetricPlan = TrainingPlan(
            split = SplitType.UPPER_LOWER,
            days = listOf(
                PlanDay("Dzień A", listOf(PlanItem("bench_bb", MuscleGroup.CHEST), PlanItem("incline_db", MuscleGroup.CHEST))),
                PlanDay("Dzień B", listOf(PlanItem("dips", MuscleGroup.CHEST)))
            )
        )
        val peakWeek = WeekInfo(WeekPhase.ACCUMULATION, 5, 5, "")
        val asymSets = PlanSets.forWeek(
            plan = asymmetricPlan,
            experience = com.bioos.domain.profile.Experience.INTERMEDIATE,
            strengthPriority = 3,
            week = peakWeek
        )
        val dayASum = asymSets.getValue(ItemKey(0, 0)) + asymSets.getValue(ItemKey(0, 1))
        val dayBSum = asymSets.getValue(ItemKey(1, 0))
        assertEquals(10, dayASum)
        assertEquals(6, dayBSum)
        assertEquals(16, dayASum + dayBSum)
    }
}
