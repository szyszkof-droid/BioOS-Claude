package com.bioos.domain.training

import com.bioos.domain.profile.TrainingPriorities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklySplitTest {

    private fun split(days: Int, s: Int, z: Int, i: Int) =
        WeeklySplitCalculator.compute(days, TrainingPriorities(s, z, i))!!

    @Test fun `same zerowe priorytety nie maja podzialu`() =
        assertNull(WeeklySplitCalculator.compute(4, TrainingPriorities(0, 0, 0)))

    @Test fun `tylko sila - wszystkie dni na sile`() {
        val s = split(4, 3, 0, 0)
        assertEquals(4, s.strengthDays)
        assertEquals(0, s.cardioSessions)
        assertEquals(0, s.zone2MinutesTotal)
        assertEquals(0, s.freeDays)
    }

    @Test fun `sila z lekka strefa 2 - 3 dni sily, strefa 2 czesciowo po treningu`() {
        val s = split(4, 3, 1, 0)
        assertEquals(3, s.strengthDays)
        assertEquals(2, s.zone2Sessions)
        assertEquals(1, s.zone2OwnDays)
        assertEquals(1, s.zone2StackedSessions)
        assertEquals(120, s.zone2MinutesTotal)
        assertEquals(60, s.zone2MinutesPerSession)
        assertEquals(0, s.intervalSessions)
    }

    @Test fun `4 dni z priorytetem sily 3 i strefy 2 rownej 2 - 3 dni sily i 1 osobny dzien strefy 2`() {
        val s = split(4, 3, 2, 0)
        assertEquals(3, s.strengthDays)
        assertEquals(1, s.zone2OwnDays)
        assertEquals(1, s.zone2StackedSessions)
        assertEquals(135, s.zone2MinutesTotal)
    }

    @Test fun `wszystko po rowno przy 3 dniach - sila min 2 dni, interwaly 1 dzien, strefa 2 dokladana`() {
        val s = split(3, 2, 2, 2)
        assertEquals(2, s.strengthDays)
        assertEquals(1, s.intervalSessions)
        assertEquals(0, s.zone2OwnDays)
        assertEquals(3, s.zone2StackedSessions)
        assertEquals(135, s.zone2MinutesTotal)
        assertEquals(45, s.zone2MinutesPerSession)
        assertEquals(0, s.freeDays)
    }

    @Test fun `bez sily - kondycja i wydolnosc dostaja wlasne dni`() {
        val s = split(5, 0, 3, 3)
        assertEquals(0, s.strengthDays)
        assertEquals(2, s.intervalSessions)
        assertEquals(3, s.zone2OwnDays)
        assertEquals(0, s.zone2StackedSessions)
        assertEquals(150, s.zone2MinutesTotal)
        assertEquals(50, s.zone2MinutesPerSession)
    }

    @Test fun `tylko interwaly - max 2 sesje, reszta dni wolna`() {
        val s = split(5, 0, 0, 3)
        assertEquals(2, s.intervalSessions)
        assertEquals(3, s.freeDays)
    }

    @Test fun `priorytet interwalow 1 i 2 daje jedna sesje, 3 dwie`() {
        assertEquals(1, split(5, 2, 0, 1).intervalSessions)
        assertEquals(1, split(5, 2, 0, 2).intervalSessions)
        assertEquals(2, split(5, 2, 0, 3).intervalSessions)
    }

    @Test fun `minuty strefy 2 na granicach z CLAUDE md`() {
        assertEquals(120, WeeklySplitCalculator.zone2TotalMinutes(1))
        assertEquals(135, WeeklySplitCalculator.zone2TotalMinutes(2))
        assertEquals(150, WeeklySplitCalculator.zone2TotalMinutes(3))
        assertEquals(0, WeeklySplitCalculator.zone2TotalMinutes(0))
    }

    @Test fun `opis tygodnia zawiera sile, strefe 2 i interwaly`() {
        val lines = split(4, 3, 1, 1).summaryLines()
        assertTrue(lines.any { it.startsWith("Siła") })
        assertTrue(lines.any { it.startsWith("Strefa 2") })
        assertTrue(lines.any { it.startsWith("Interwały") })
    }

    /** Pełny przegląd: 3 liczby dni × 63 kombinacje priorytetów — niezmienniki muszą zawsze zachodzić. */
    @Test fun `niezmienniki dla wszystkich kombinacji`() {
        for (days in 3..5) for (s in 0..3) for (z in 0..3) for (i in 0..3) {
            val p = TrainingPriorities(s, z, i)
            val tag = "dni=$days sila=$s z2=$z int=$i"
            val r = WeeklySplitCalculator.compute(days, p)
            if (p.total == 0) { assertNull(tag, r); continue }
            r!!
            assertEquals(tag, days, r.strengthDays + r.intervalSessions + r.zone2OwnDays + r.freeDays)
            assertTrue(tag, r.strengthDays >= 0 && r.intervalSessions >= 0 && r.freeDays >= 0)
            // siła: 0 dni albo min. 2 (każda grupa 2x/tydz.)
            if (s == 0) assertEquals(tag, 0, r.strengthDays) else assertTrue(tag, r.strengthDays >= WeeklySplitCalculator.STRENGTH_MIN_DAYS)
            // strefa 2: 0 albo 120-150 min
            if (z == 0) assertEquals(tag, 0, r.zone2MinutesTotal)
            else assertTrue(tag, r.zone2MinutesTotal in WeeklySplitCalculator.ZONE2_MIN_TOTAL..WeeklySplitCalculator.ZONE2_MAX_TOTAL)
            assertEquals(tag, r.zone2Sessions, r.zone2OwnDays + r.zone2StackedSessions)
            // interwały: 0 albo 1-2, ale zawsze co najmniej jedna sesja, gdy priorytet > 0
            if (i == 0) assertEquals(tag, 0, r.intervalSessions)
            else assertTrue(tag, r.intervalSessions in 1..WeeklySplitCalculator.INTERVALS_MAX)
            assertNotNull(tag, r.summaryLines())
        }
    }
}
