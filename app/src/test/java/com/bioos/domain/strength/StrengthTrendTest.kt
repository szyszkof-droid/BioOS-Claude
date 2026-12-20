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

    @Test fun `ADD_LOAD - wyzszy ciezar i mniej powtorzen w zakresie to nie regresja, a spadek na tym samym ciezarze i porazka na wyzszym nadal sa regresja`() {
        val day = 24L * 3600 * 1000L
        val records = listOf(
            // bench_bb (6–12): 60 × 12 → 62,5 × 8 po dołożeniu ciężaru — e1RM 84,0 → 79,2 (−5,7%), ale to ADD_LOAD, nie spadek siły
            SetRecord("bench_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 60f, reps = 12, rir = 2),
            SetRecord("bench_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 62.5f, reps = 8, rir = 2),
            // squat_bb (6–12, +5 kg): 100 × 12 → 105 × 6 (dolna granica) — e1RM 140 → 126 (−10%), też ADD_LOAD
            SetRecord("squat_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 100f, reps = 12, rir = 2),
            SetRecord("squat_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 105f, reps = 6, rir = 2),
            // row_bb: ten sam ciężar, mniej powtórzeń 60 × 10 → 60 × 7 — e1RM 80 → 74 (−7,5%) = prawdziwy spadek
            SetRecord("row_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 60f, reps = 10, rir = 2),
            SetRecord("row_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 60f, reps = 7, rir = 1),
            // ohp_bb: wyższy ciężar, ale porażka poniżej dolnej granicy 40 × 12 → 42,5 × 4 — e1RM 56 → 48,2 = spadek
            SetRecord("ohp_bb", sessionId = 1, timestampMs = 1 * day, weightKg = 40f, reps = 12, rir = 2),
            SetRecord("ohp_bb", sessionId = 2, timestampMs = 4 * day, weightKg = 42.5f, reps = 4, rir = 0)
        )
        val t = StrengthTrend.analyzeExercises(records).associateBy { it.exerciseKey }

        val bench = t.getValue("bench_bb")
        assertTrue(bench.latestBestE1rm!! < bench.previousBestE1rm!!) // matematyczne e1RM spadło …
        assertEquals(0.0, bench.changePct!!, 1e-9)                    // … ale to nie regresja
        assertEquals(ExerciseTrendKind.PROGRESSING, bench.kind)
        val squat = t.getValue("squat_bb")
        assertEquals(0.0, squat.changePct!!, 1e-9)
        assertEquals(ExerciseTrendKind.PROGRESSING, squat.kind)

        val row = t.getValue("row_bb")
        assertEquals(ExerciseTrendKind.REGRESSING, row.kind)
        assertEquals(-0.075, row.changePct!!, 0.001)
        val ohp = t.getValue("ohp_bb")
        assertEquals(ExerciseTrendKind.REGRESSING, ohp.kind)
        assertTrue(ohp.changePct!! <= -0.05)
    }

    @Test fun `compute - ADD_LOAD nie daje spadku sily ponizej progu w Check-in, a realny spadek na tym samym ciezarze tak`() {
        val day = 24L * 3600 * 1000L
        val now = 100 * day
        /** 2 sesje w poprzednich 4 tygodniach i 2 w ostatnich. */
        fun lift(key: String, priorKg: Float, priorReps: Int, recentKg: Float, recentReps: Int, base: Long) = listOf(
            SetRecord(key, base + 1, now - 50 * day, priorKg, priorReps, 2), SetRecord(key, base + 2, now - 40 * day, priorKg, priorReps, 2),
            SetRecord(key, base + 3, now - 20 * day, recentKg, recentReps, 2), SetRecord(key, base + 4, now - 10 * day, recentKg, recentReps, 2)
        )
        // ciężar × powtórzenia spadłby o 31% i 37% (alarm „siła spada” w regule 9 / M4); e1RM spada o 5,7% i 10%, ale to dołożenie ciężaru
        val addLoad = StrengthTrend.compute(lift("bench_bb", 60f, 12, 62.5f, 8, 0) + lift("squat_bb", 100f, 12, 105f, 6, 10), now)
        assertEquals(2, addLoad.compared)
        assertEquals(0.0, addLoad.changePct!!, 1e-9)
        assertEquals(null, addLoad.weakestGroup)

        // ten sam ciężar, 10 → 7 powtórzeń: e1RM −7,5% w obu ćwiczeniach (poniżej progu −5%)
        val realDrop = StrengthTrend.compute(lift("bench_bb", 60f, 10, 60f, 7, 0) + lift("squat_bb", 100f, 10, 100f, 7, 10), now)
        assertEquals(-0.075, realDrop.changePct!!, 0.001)
        assertTrue(realDrop.weakestGroup != null)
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
