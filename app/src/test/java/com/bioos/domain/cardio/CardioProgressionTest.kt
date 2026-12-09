package com.bioos.domain.cardio

import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.validProfile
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
    ) = validProfile().copy(
        trainingDays = trainingDays,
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
        assertTrue(rec.headline.contains("min cardio"))
    }

    @Test fun `stabilna sesja o czasie bazy z Z2 co najmniej 75 procent i dryfem ponizej 5 procent wydluza cel o 5 minut`() {
        // Dla priorytetu Z2 = 2 i bazy 45 min → po stabilnej sesji 45 min cel rośnie o +5 min do 50 min
        val s1Start = nowMs - 2 * dayMs
        val s1End = s1Start + 45 * 60_000L
        val s1 = CardioSessionRow(
            id = 1L,
            startedAtMs = s1Start,
            endedAtMs = s1End,
            distanceMeters = 7000.0,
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
        assertEquals(45, rec.completedWeeklyMinutes)
        assertEquals(50, rec.targetMinutes)
        assertEquals(CardioProgressionStatus.PROGRESS_DURATION, rec.status)
        assertTrue(rec.reason.contains("+5 min (cel: 50 min)"))
    }

    @Test fun `F1 - priorytet 1 z baza 60 min nie obniza celu do 50 min i przy suficie zwraca STEADY`() {
        // Dla priorytetu Z2 = 1 podział tygodnia to 2 × 60 min (baza 60 min)
        val s1Start = nowMs - 2 * dayMs
        val s1 = CardioSessionRow(
            id = 10L,
            startedAtMs = s1Start,
            endedAtMs = s1Start + 60 * 60_000L,
            distanceMeters = 9000.0,
            avgBpm = 129,
            zone2Pct = 90,
            hrDriftPct = 2.0,
            driftKind = DriftKind.PA_HR
        )
        val rec = CardioProgression.recommend(
            profile = profile(zone2Prio = 1),
            recentSessions = listOf(s1),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(60, rec.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, rec.status)
        assertTrue(rec.reason.contains("utrzymaj 60 min (górna granica celu)"))
    }

    @Test fun `F2 - krotka sesja 20 min nie przeskakuje od razu na 50 min a sesja sprzed 90 dni wraca do bazy`() {
        // 1) Krótka stabilna sesja 20 min (baza = 45 min) -> cel zostaje na 45 min (STEADY), bez skoku na 50 min
        val shortStart = nowMs - dayMs
        val shortSession = CardioSessionRow(
            id = 11L,
            startedAtMs = shortStart,
            endedAtMs = shortStart + 20 * 60_000L,
            distanceMeters = 3200.0,
            avgBpm = 128,
            zone2Pct = 88,
            hrDriftPct = 2.1
        )
        val shortRec = CardioProgression.recommend(
            profile = profile(zone2Prio = 2),
            recentSessions = listOf(shortSession),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(45, shortRec.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, shortRec.status)
        assertTrue(shortRec.reason.contains("krótsza od bazy"))

        // 2) Trzy stabilne sesje po 60 min przy priorytecie 2 -> nie obniżamy celu poniżej wykonanych 60 min, a status to STEADY (R1)
        val s60 = (1..3).map { idx ->
            val st = nowMs - idx * 2 * dayMs
            CardioSessionRow(
                id = 20L + idx,
                startedAtMs = st,
                endedAtMs = st + 60 * 60_000L,
                distanceMeters = 9000.0,
                avgBpm = 130,
                zone2Pct = 90,
                hrDriftPct = 2.0
            )
        }
        val rec60 = CardioProgression.recommend(
            profile = profile(zone2Prio = 2),
            recentSessions = s60,
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(60, rec60.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, rec60.status)
        assertTrue(rec60.reason.contains("utrzymaj 60 min (górna granica celu)"))

        // 2b) R1: Pojedyncza sesja 50 min przy priorytecie 2 (sufit 50 min) -> cel 50 min i status STEADY (bez fałszywego "+5 min")
        val s50Start = nowMs - dayMs
        val s50 = CardioSessionRow(
            id = 25L,
            startedAtMs = s50Start,
            endedAtMs = s50Start + 50 * 60_000L,
            distanceMeters = 7800.0,
            avgBpm = 129,
            zone2Pct = 88,
            hrDriftPct = 2.4
        )
        val rec50 = CardioProgression.recommend(
            profile = profile(zone2Prio = 2),
            recentSessions = listOf(s50),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(50, rec50.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, rec50.status)
        assertTrue(rec50.reason.contains("utrzymaj 50 min (górna granica celu)"))

        // 2c) R1: Para sesji [20 min, 60 min] bierze ostrożniejszą dolną medianę (20 min) -> cel 45 min (baza) i STEADY
        val pairRec = CardioProgression.recommend(
            profile = profile(zone2Prio = 2),
            recentSessions = listOf(shortSession, s60.first()),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(45, pairRec.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, pairRec.status)
        assertTrue(pairRec.reason.contains("krótsza od bazy"))

        // 3) Sesja sprzed 90 dni (> 14 dni przerwy) -> powrót do bazy 45 min ze statusem STEADY
        val oldStart = nowMs - 90 * dayMs
        val oldSession = CardioSessionRow(
            id = 30L,
            startedAtMs = oldStart,
            endedAtMs = oldStart + 45 * 60_000L,
            distanceMeters = 7000.0,
            avgBpm = 130,
            zone2Pct = 90,
            hrDriftPct = 2.0
        )
        val oldRec = CardioProgression.recommend(
            profile = profile(zone2Prio = 2),
            recentSessions = listOf(oldSession),
            zone2Target = zone2,
            dayPlan = DayPlan.FULL,
            nowMs = nowMs
        )
        assertEquals(45, oldRec.targetMinutes)
        assertEquals(CardioProgressionStatus.STEADY, oldRec.status)
        assertTrue(oldRec.reason.contains("Przerwa w sesjach"))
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
