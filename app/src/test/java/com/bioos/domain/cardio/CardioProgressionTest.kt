package com.bioos.domain.cardio

import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.readiness.DayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioProgressionTest {
    private val zone2 = 123..137
    private val nowMs = 1_765_000_000_000L
    private val dayMs = 24L * 3600 * 1000L

    private fun profile(
        trainingDays: Int = 4,
        strength: Int = 3,
        zone2Prio: Int = 2,
        intervals: Int = 1
    ) = UserProfile(
        sex = Sex.MALE,
        ageYears = 38,
        heightCm = 180,
        weightKg = 82f,
        goal = Goal.RECOMP,
        experience = Experience.INTERMEDIATE,
        trainingDays = trainingDays,
        equipment = setOf(Equipment.GYM),
        priorities = TrainingPriorities(strength = strength, zone2 = zone2Prio, intervals = intervals)
    )

    @Test fun `brak historii daje bazowy czas sesji ze splitu tygodniowego`() {
        // Dla priorytetu Z2 = 2: 3 sesje po 45 min (135 min / tydz.)
        val rec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = emptyList(),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(3, rec.plannedZone2Sessions)
        assertEquals(135, rec.plannedWeeklyMinutes)
        assertEquals(0, rec.completedWeeklySessions)
        assertEquals(45, rec.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, rec.status)
        assertTrue(rec.hiitAllowedToday)
    }

    @Test fun `stabilna sesja z Z2 co najmniej 75 procent i dryfem ponizej 5 procent wydluza cel o 5 minut`() {
        // Dla priorytetu Z2 = 2 i własnej bazy 45 min → po 1 stabilnej sesji cel rośnie o +5 min do 50 min
        val s1Start = nowMs - 2 * dayMs
        val s1End = s1Start + 30 * 60_000L
        val s1 = CardioSessionRow(
            id = 1L,
            startedAtMs = s1Start,
            endedAtMs = s1End,
            distanceMeters = 5000.0,
            avgBpm = 130,
            zone2Pct = 86,
            hrDriftPct = 2.8,
            driftKind = DriftKind.PA_HR
        )
        val rec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = listOf(s1),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(1, rec.completedWeeklySessions)
        assertEquals(30, rec.completedWeeklyMinutes)
        assertEquals(50, rec.targetMinutes)
        assertEquals(CardioProgressionStatus.PROGRESS_DURATION, rec.status)
        assertTrue(rec.reason.contains("+5 min"))
    }

    @Test fun `wysoki dryf powyzej 10 procent skraca docelowy czas sesji o 5 minut i blokuje interwaly`() {
        val s1Start = nowMs - dayMs
        val s1End = s1Start + 40 * 60_000L
        val highDrift = CardioSessionRow(
            id = 2L,
            startedAtMs = s1Start,
            endedAtMs = s1End,
            distanceMeters = 6000.0,
            avgBpm = 135,
            zone2Pct = 78,
            hrDriftPct = 12.4,
            driftKind = DriftKind.PA_HR
        )
        val rec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = listOf(highDrift),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(40, rec.targetMinutes) // 45 base - 5 min = 40 min
        assertEquals(CardioProgressionStatus.HOLD_HIGH_DRIFT, rec.status)
        assertFalse(rec.hiitAllowedToday)
        assertTrue(rec.reason.contains("wysoki dryf"))
    }

    @Test fun `niski udzial Strefy 2 ponizej 60 procent wstrzymuje progresje czasu`() {
        val s1Start = nowMs - dayMs
        val s1End = s1Start + 35 * 60_000L
        val lowZ2 = CardioSessionRow(
            id = 3L,
            startedAtMs = s1Start,
            endedAtMs = s1End,
            distanceMeters = 5500.0,
            avgBpm = 144,
            zone2Pct = 42,
            hrDriftPct = 3.1
        )
        val rec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = listOf(lowZ2),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(45, rec.targetMinutes)
        assertEquals(CardioProgressionStatus.HOLD_LOW_Z2, rec.status)
        assertTrue(rec.reason.contains("42%"))
    }

    @Test fun `decyzja dnia LIGHT ogranicza czas do 30 min a REST zeruje cel`() {
        val lightRec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = emptyList(),
            zone2Target = zone2,
            dayPlan = DayPlan.LIGHT,
            nowMs = nowMs
        )
        assertEquals(30, lightRec.targetMinutes)
        assertFalse(lightRec.hiitAllowedToday)

        val restRec = CardioProgression.recommend(
            profile = profile(),
            recentSessions = emptyList(),
            zone2Target = zone2,
            dayPlan = DayPlan.REST,
            nowMs = nowMs
        )
        assertEquals(0, restRec.targetMinutes)
        assertEquals(CardioProgressionStatus.REST_DAY, restRec.status)
        assertFalse(restRec.hiitAllowedToday)
    }
}
