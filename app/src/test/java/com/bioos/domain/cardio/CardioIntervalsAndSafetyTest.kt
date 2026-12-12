package com.bioos.domain.cardio

import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.validProfile
import com.bioos.domain.readiness.DayPlan
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.ProgressionDecision
import com.bioos.domain.strength.ProgressionKind
import com.bioos.domain.strength.RepRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioIntervalsAndSafetyTest {

    @Test
    fun `IntervalProtocol 4x4 poprawnie wylicza strefy i przejscia faz przez cale 38 minut`() {
        val workZone = IntervalProtocol.workZone(hrMax = 190)
        assertEquals(162..181, workZone)
        val easyZone = IntervalProtocol.easyZone(hrMax = 190)
        assertEquals(114..133, easyZone)

        // 0 s: rozgrzewka 8 min
        val warmup = IntervalProtocol.phaseAt(0L, 190)
        assertEquals(IntervalProtocol.PhaseKind.WARMUP, warmup.kind)
        assertEquals(480L, warmup.remainingSeconds)

        // 480 s (8:00): Interwał 1/4
        val w1 = IntervalProtocol.phaseAt(480L, 190)
        assertEquals(IntervalProtocol.PhaseKind.WORK, w1.kind)
        assertEquals("Interwał 1/4", w1.label)
        assertEquals(240L, w1.remainingSeconds)

        // 720 s (12:00): Odpoczynek aktywny 1/3
        val r1 = IntervalProtocol.phaseAt(720L, 190)
        assertEquals(IntervalProtocol.PhaseKind.RECOVERY, r1.kind)
        assertEquals("Odpoczynek aktywny 1/3", r1.label)
        assertEquals(180L, r1.remainingSeconds)

        // 1740 s (29:00): Interwał 4/4 (8 + 4+3 + 4+3 + 4+3 = 29 min)
        val w4 = IntervalProtocol.phaseAt(29L * 60L, 190)
        assertEquals(IntervalProtocol.PhaseKind.WORK, w4.kind)
        assertEquals("Interwał 4/4", w4.label)

        // 1980 s (33:00): Schłodzenie 5 min
        val cool = IntervalProtocol.phaseAt(33L * 60L, 190)
        assertEquals(IntervalProtocol.PhaseKind.COOLDOWN, cool.kind)
        assertEquals(300L, cool.remainingSeconds)

        // 2280 s (38:00): Zakończono
        val done = IntervalProtocol.phaseAt(38L * 60L, 190)
        assertEquals(IntervalProtocol.PhaseKind.DONE, done.kind)
        assertEquals(0L, done.remainingSeconds)
    }

    @Test
    fun `HeavyLegsInterference blokuje interwaly w oknie 24h przed lub po ciezkich nogach i wspolpracuje z CardioProgression`() {
        val dummyDecision = ProgressionDecision(80f, 8, RepRange(6, 10), ProgressionKind.KEEP, "t", 0)
        val heavyLegsDay = listOf(
            PlannedExercise(0, ExerciseRef.fromName("Przysiad ze sztangą"), MuscleGroup.QUADS, 4, dummyDecision, 150..180),
            PlannedExercise(1, ExerciseRef.fromName("Martwy ciąg rumuński"), MuscleGroup.HAMSTRINGS, 3, dummyDecision, 150..180)
        )
        val upperDay = listOf(
            PlannedExercise(0, ExerciseRef.fromName("Wyciskanie sztangi leżąc"), MuscleGroup.CHEST, 4, dummyDecision, 120..180),
            PlannedExercise(1, ExerciseRef.fromName("Wiosłowanie sztangą"), MuscleGroup.BACK, 4, dummyDecision, 120..180)
        )

        val blockedNext = HeavyLegsInterference.check(heavyLegsDay, recent24hLegSets = 0)
        assertTrue(blockedNext.blockHiit)
        assertNotNull(blockedNext.reason)

        val blockedRecent = HeavyLegsInterference.check(upperDay, recent24hLegSets = 6)
        assertTrue(blockedRecent.blockHiit)
        assertTrue(blockedRecent.reason!!.contains("24 h"))

        val allowed = HeavyLegsInterference.check(upperDay, recent24hLegSets = 2)
        assertFalse(allowed.blockHiit)
        assertNull(allowed.reason)

        // Integracja z CardioProgression
        val profile = validProfile().copy(trainingDays = 5, priorities = TrainingPriorities(strength = 2, zone2 = 2, intervals = 2))
        val recAllowed = CardioProgression.recommend(profile, emptyList(), 120..138, DayPlan.FULL, nowMs = 10_000_000L)
        assertTrue(recAllowed.hiitAllowedToday)

        val recBlocked = CardioProgression.recommend(
            profile, emptyList(), 120..138, DayPlan.FULL, nowMs = 10_000_000L,
            heavyLegsBlocked = blockedNext.blockHiit, heavyLegsReason = blockedNext.reason
        )
        assertFalse(recBlocked.hiitAllowedToday)
        assertTrue(recBlocked.reason.contains("ciężki dzień nóg"))
    }

    @Test
    fun `LiveCardioSafetyGuard reaguje na 5 kolejnych probek powyzej HRmax oraz skoki R-R bez falszywych alarmow`() {
        // 4 próbki powyżej HRmax to jeszcze nie alarm
        assertNull(LiveCardioSafetyGuard.evaluate(listOf(188, 191, 192, 193, 191), hrMax = 190, rhythmJumpsInSession = 0))

        // 5 kolejnych próbek powyżej HRmax → alert OVER_HR_MAX
        val over = LiveCardioSafetyGuard.evaluate(listOf(185, 191, 192, 193, 192, 194), hrMax = 190, rhythmJumpsInSession = 0)
        assertNotNull(over)
        assertEquals(LiveCardioSafetyGuard.AlertKind.OVER_HR_MAX, over!!.kind)
        assertTrue(over.message.contains("lekarzem"))

        // Skoki R-R ≥ 3 → alert RR_JUMPS
        val rr = LiveCardioSafetyGuard.evaluate(listOf(130, 131, 132), hrMax = 190, rhythmJumpsInSession = 3)
        assertNotNull(rr)
        assertEquals(LiveCardioSafetyGuard.AlertKind.RR_JUMPS, rr!!.kind)
        assertTrue(rr.message.contains("nie diagnoza"))
    }

    @Test
    fun `SustainedHrPeakFilter C17 odrzuca pojedynczy artefakt 225 bpm i akceptuje 3 spojne probki z rzedu`() {
        val filter = SustainedHrPeakFilter()

        // Pojedynczy skok artefaktowy 225 bpm w środku normalnego wysiłku — odrzucony!
        filter.offer(160)
        filter.offer(162)
        assertNull("Po 2 próbkach jeszcze brak szczytu", filter.peakBpm)
        filter.offer(225) // rozrzut 65 bpm > 8 bpm → brak aktualizacji!
        assertNull("Artefakt 225 bpm nie może ustawić szczytu", filter.peakBpm)
        filter.offer(163)
        filter.offer(164)
        assertNull("Okno 225,163,164 wciąż niespójne", filter.peakBpm)
        filter.offer(165) // okno 163,164,165 (rozrzut 2 bpm) → wiarygodny szczyt 163!
        assertEquals(163, filter.peakBpm)

        // Prawdziwy sustained szczyt 184, 186, 185 → 184 bpm
        filter.offer(184)
        filter.offer(186)
        filter.offer(185)
        assertEquals(184, filter.peakBpm)

        // Kolejny pojedynczy artefakt 228 bpm i odczyt spoza zakresu 255 bpm nie psują 184 bpm
        filter.offer(228)
        filter.offer(255)
        assertEquals(184, filter.peakBpm)

        // Dalszy prawdziwy wzrost: 188, 190, 189 → 188 bpm
        filter.offer(188)
        filter.offer(190)
        filter.offer(189)
        assertEquals(188, filter.peakBpm)
    }
}
