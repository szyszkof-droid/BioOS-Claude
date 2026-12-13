package com.bioos.domain.strength

import com.bioos.domain.readiness.DayDecision
import com.bioos.domain.readiness.DayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthAutopilotTest {

    private fun planned(
        pos: Int,
        name: String,
        group: MuscleGroup,
        sets: Int,
        rest: IntRange = 120..180
    ): PlannedExercise {
        val ref = ExerciseRef.fromName(name)
        val decision = ProgressionDecision(
            weightKg = 60f,
            targetReps = 8,
            repRange = RepRange(6, 12),
            kind = ProgressionKind.HOLD,
            reason = "test",
            stalledSessions = 0
        )
        return PlannedExercise(pos, ref, group, sets, decision, rest)
    }

    @Test
    fun `SessionTimeEstimator zwraca 0 dla pustego planu i realistyczny czas dla sesji 5 cwiczen`() {
        assertEquals(0, SessionTimeEstimator.estimateMinutes(emptyList()))
        val workout = listOf(
            planned(0, "Przysiad ze sztangą", MuscleGroup.QUADS, 4, 150..180),
            planned(1, "Wyciskanie sztangi leżąc", MuscleGroup.CHEST, 4, 120..180),
            planned(2, "Wiosłowanie sztangą", MuscleGroup.BACK, 4, 120..150),
            planned(3, "Wznosy bokiem hantlami", MuscleGroup.SHOULDERS, 3, 60..90),
            planned(4, "Uginanie ramion hantlami", MuscleGroup.BICEPS, 3, 60..90)
        )
        val minutes = SessionTimeEstimator.estimateMinutes(workout)
        assertTrue("Oczekiwano ok. 45–65 min, było $minutes", minutes in 45..65)
    }

    @Test
    fun `SessionTimeEstimator applyBudget zdejmuje nadmiarowe serie bez schodzenia ponizej 2 serii`() {
        val longWorkout = listOf(
            planned(0, "Przysiad ze sztangą", MuscleGroup.QUADS, 5, 180..180),
            planned(1, "Martwy ciąg rumuński", MuscleGroup.HAMSTRINGS, 5, 180..180),
            planned(2, "Wyciskanie sztangi leżąc", MuscleGroup.CHEST, 5, 150..180),
            planned(3, "Wiosłowanie sztangą", MuscleGroup.BACK, 5, 150..180),
            planned(4, "Wyciskanie żołnierskie", MuscleGroup.SHOULDERS, 4, 120..150)
        )
        val original = SessionTimeEstimator.estimateMinutes(longWorkout)
        assertTrue("Długi trening powinien przekraczać 75 min (było $original)", original > 75)

        val trimmed = SessionTimeEstimator.applyBudget(longWorkout, 75)
        assertTrue("Powinien zdjąć część serii", trimmed.trimmedSets > 0)
        assertTrue("Po dopasowaniu czas <= 75 min (było ${trimmed.estimatedMinutes})", trimmed.estimatedMinutes <= 75)
        assertFalse(trimmed.overBudget)
        assertTrue("Żadne ćwiczenie nie schodzi poniżej 2 serii", trimmed.adjusted.all { it.sets >= 2 })

        // Brak limitu (0) nie rusza planu
        val unlimited = SessionTimeEstimator.applyBudget(longWorkout, 0)
        assertEquals(0, unlimited.trimmedSets)
        assertEquals(longWorkout, unlimited.adjusted)

        // Zbyt ciasny limit (30 min) oznacza overBudget, ale zachowuje min. 2 serie na ćwiczenie
        val tight = SessionTimeEstimator.applyBudget(longWorkout, 30)
        assertTrue(tight.overBudget)
        assertTrue(tight.adjusted.all { it.sets == 2 })
    }

    @Test
    fun `DailyStrengthCorrector jest wylaczony domyslnie i redukuje serie po wlaczeniu przy niskiej gotowosci`() {
        val workout = listOf(
            planned(0, "Przysiad ze sztangą", MuscleGroup.QUADS, 5),
            planned(1, "Wyciskanie sztangi leżąc", MuscleGroup.CHEST, 4),
            planned(2, "Wiosłowanie sztangą", MuscleGroup.BACK, 3)
        )
        val reducedDay = DayDecision(
            plan = DayPlan.REDUCED,
            title = "Plan −20% objętości",
            reasons = listOf("Sen 5,5 h — poniżej 7 h."),
            factors = 1,
            hrvRatio = 0.85
        )
        // Wyłączony — bez zmian
        val off = DailyStrengthCorrector.apply(workout, reducedDay, enabled = false, skippedToday = false)
        assertFalse(off.applied)
        assertEquals(workout, off.adjusted)

        // Włączony dla REDUCED — redukcja ok. 20%, min. 2 serie
        val on = DailyStrengthCorrector.apply(workout, reducedDay, enabled = true, skippedToday = false)
        assertTrue(on.applied)
        assertFalse(on.recommendRestOrLightCardio)
        assertTrue(on.removedSets > 0)
        assertEquals(listOf(4, 3, 2), on.adjusted.map { it.sets })
        assertTrue(on.headline!!.contains("−20%"))

        // Pominięty przez użytkownika — wraca pełny plan
        val skipped = DailyStrengthCorrector.apply(workout, reducedDay, enabled = true, skippedToday = true)
        assertFalse(skipped.applied)
        assertTrue(skipped.skippedByUser)
        assertEquals(workout, skipped.adjusted)

        // LIGHT — rekomenduje lekki dzień / cardio
        val lightDay = DayDecision(DayPlan.LIGHT, "Lekki dzień", listOf("HRV 72% normy."), factors = 1, hrvRatio = 0.72)
        val light = DailyStrengthCorrector.apply(workout, lightDay, enabled = true, skippedToday = false)
        assertTrue(light.applied)
        assertTrue(light.recommendRestOrLightCardio)
        assertTrue(light.adjusted.sumOf { it.sets } < workout.sumOf { it.sets })
    }

    @Test
    fun `RirCalibrator wykrywa niedoszacowanie i przeszacowanie RIR oraz milczy przy normalnym przebiegu`() {
        // Niedoszacowanie: RIR 0 w serii 1, a w serii 2 więcej powtórzeń na tym samym ciężarze
        val sandbagged = listOf(
            RirCalibrator.LoggedSetSample(80f, reps = 8, rir = 0, restSecondsBeforeSet = 0),
            RirCalibrator.LoggedSetSample(80f, reps = 10, rir = 1, restSecondsBeforeSet = 150)
        )
        val fbLow = RirCalibrator.feedback(sandbagged)
        assertNotNull(fbLow)
        assertTrue(fbLow!!.contains("RIR 2+"))

        // Przeszacowanie: RIR 3 w serii 1, a w serii 2 spadek o 4 powtórzenia do RIR 0 przy normalnej przerwie
        val overestimated = listOf(
            RirCalibrator.LoggedSetSample(80f, reps = 12, rir = 3, restSecondsBeforeSet = 0),
            RirCalibrator.LoggedSetSample(80f, reps = 8, rir = 0, restSecondsBeforeSet = 150)
        )
        val fbHigh = RirCalibrator.feedback(overestimated)
        assertNotNull(fbHigh)
        assertTrue(fbHigh!!.contains("RIR 1–2"))

        // Normalny przebieg: RIR 2 (10 powt.) → RIR 1 (9 powt.) — brak fałszywego alarmu
        val normal = listOf(
            RirCalibrator.LoggedSetSample(80f, reps = 10, rir = 2, restSecondsBeforeSet = 0),
            RirCalibrator.LoggedSetSample(80f, reps = 9, rir = 1, restSecondsBeforeSet = 150)
        )
        assertNull(RirCalibrator.feedback(normal))

        // Inny ciężar — nie porównujemy
        val differentLoad = listOf(
            RirCalibrator.LoggedSetSample(80f, reps = 8, rir = 0, restSecondsBeforeSet = 0),
            RirCalibrator.LoggedSetSample(70f, reps = 11, rir = 2, restSecondsBeforeSet = 150)
        )
        assertNull(RirCalibrator.feedback(differentLoad))
    }
}
