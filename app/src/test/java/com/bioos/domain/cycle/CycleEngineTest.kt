package com.bioos.domain.cycle

import com.bioos.domain.nutrition.DayKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleEngineTest {
    private val on = CycleSettings(enabled = true)
    private val today = "2026-11-17"

    /** Początki co [len] dni, ostatni [lastAgo] dni temu; [n] początków. */
    private fun starts(n: Int, len: Int, lastAgo: Int = 10): List<String> =
        (0 until n).map { DayKeys.plusDays(today, -(lastAgo + (n - 1 - it) * len).toLong()) }

    private fun status(s: List<String>, settings: CycleSettings = on, now: String = today) = CycleEngine.assess(s, now, settings).status

    // ---------- statusy ----------
    @Test fun `wylaczone sledzenie i wylaczone prognozy maja pierwszenstwo`() {
        assertEquals(CycleStatus.NOT_TRACKING, status(starts(6, 28), CycleSettings(enabled = false)))
        assertEquals(CycleStatus.FORECASTS_OFF, status(starts(6, 28), CycleSettings(enabled = true, forecastsDisabled = true)))
    }

    @Test fun `za malo danych - mniej niz 4 poczatki, brak prognozy`() {
        assertEquals(CycleStatus.NO_DATA, status(emptyList()))
        assertEquals(CycleStatus.NO_DATA, status(starts(1, 28)))
        assertEquals(CycleStatus.NO_DATA, status(starts(3, 28)))     // 2 odstępy
        val a = CycleEngine.assess(starts(3, 28), today, on)
        assertNull(a.forecast); assertFalse(a.forecastActive)
        assertEquals(CycleStatus.REGULAR, status(starts(4, 28)))     // 3 odstępy
    }

    @Test fun `regularny - granice zakresu 21-35 dni`() {
        assertEquals(CycleStatus.REGULAR, status(starts(5, 21)))
        assertEquals(CycleStatus.REGULAR, status(starts(5, 35, lastAgo = 5)))
        assertEquals(CycleStatus.IRREGULAR, status(starts(5, 20)))
        assertEquals(CycleStatus.IRREGULAR, status(starts(5, 36, lastAgo = 5)))
    }

    @Test fun `regularny - rozstep max minus min nie wiekszy niz 7 dni`() {
        fun fromIntervals(vararg iv: Int): List<String> {
            var d = DayKeys.plusDays(today, -(10 + iv.sum()).toLong()); val out = mutableListOf(d)
            iv.forEach { d = DayKeys.plusDays(d, it.toLong()); out += d }
            return out
        }
        assertEquals(CycleStatus.REGULAR, status(fromIntervals(25, 28, 32)))     // rozstęp 7
        assertEquals(CycleStatus.IRREGULAR, status(fromIntervals(25, 28, 33)))   // rozstęp 8
    }

    @Test fun `prognoza - ostatni poczatek plus mediana odstepow, przedzial plus minus 2 dni`() {
        val s = starts(5, 28, lastAgo = 10)
        val f = CycleEngine.assess(s, today, on).forecast!!
        assertEquals(DayKeys.plusDays(s.last(), 28), f.expectedStartDayKey)
        assertEquals(DayKeys.plusDays(f.expectedStartDayKey, -2), f.fromDayKey); assertEquals(DayKeys.plusDays(f.expectedStartDayKey, 2), f.toDayKey)
        assertEquals(28, f.medianLengthDays)
    }

    // ---------- Przerwa ----------
    @Test fun `Przerwa - sztywno wiecej niz 60 dni od ostatniego poczatku, niezaleznie od sredniej`() {
        assertTrue(status(starts(5, 28, lastAgo = 60)) != CycleStatus.GAP)      // dokładnie 60: jeszcze nie
        assertEquals(CycleStatus.GAP, status(starts(5, 28, lastAgo = 61)))
        assertEquals(CycleStatus.GAP, status(starts(4, 35, lastAgo = 61)))      // długi cykl: też 60, nie średnia + 60
        assertEquals(CycleStatus.GAP, status(listOf(DayKeys.plusDays(today, -61))))   // bez żadnych odstępów
        assertEquals(CycleStatus.GAP, status(starts(2, 80, lastAgo = 70)))      // nieregularny/mało danych — bez dodatkowych warunków
        val a = CycleEngine.assess(starts(5, 28, lastAgo = 120), today, on)
        assertEquals(CycleStatus.GAP, a.status); assertNull(a.forecast); assertTrue(a.message.contains("lekarz"))
    }

    @Test fun `Przerwa tylko gdy sledzenie wlaczone i prognozy nie wylaczone recznie`() {
        assertEquals(CycleStatus.FORECASTS_OFF, status(starts(5, 28, lastAgo = 120), CycleSettings(enabled = true, forecastsDisabled = true)))
        assertEquals(CycleStatus.NOT_TRACKING, status(starts(5, 28, lastAgo = 120), CycleSettings(enabled = false)))
        assertEquals(CycleStatus.NO_DATA, status(emptyList()))   // brak początków: nie ma od czego liczyć
    }

    // ---------- walidacja wpisu ----------
    @Test fun `walidacja nowego poczatku - format, przyszlosc, duplikat, zbyt blisko`() {
        val ex = listOf("2026-10-20")
        assertTrue(CycleEngine.checkNewStart(ex, "2026-11-17", today) is CycleEngine.AddCheck.Ok)
        assertTrue(CycleEngine.checkNewStart(ex, "xx", today) is CycleEngine.AddCheck.Rejected)
        assertTrue(CycleEngine.checkNewStart(ex, "2026-11-18", today) is CycleEngine.AddCheck.Rejected)
        assertTrue(CycleEngine.checkNewStart(ex, "2026-10-20", today) is CycleEngine.AddCheck.Rejected)
        assertTrue(CycleEngine.checkNewStart(ex, "2026-10-29", today) is CycleEngine.AddCheck.Rejected) // 9 dni
        assertTrue(CycleEngine.checkNewStart(ex, "2026-10-30", today) is CycleEngine.AddCheck.Ok)       // 10 dni
        assertTrue(CycleEngine.checkNewStart(ex, "2015-01-01", today) is CycleEngine.AddCheck.Rejected)
    }

    // ---------- fazy wagi ----------
    @Test fun `okno zatrzymania wody - kilka dni wokol poczatku`() {
        val s = listOf("2026-10-01", "2026-10-29")
        assertTrue(CycleEngine.inRetentionWindow("2026-10-29", s, 28)); assertTrue(CycleEngine.inRetentionWindow("2026-11-02", s, 28))
        assertFalse(CycleEngine.inRetentionWindow("2026-11-03", s, 28)); assertTrue(CycleEngine.inRetentionWindow("2026-10-25", s, 28))
        assertFalse(CycleEngine.inRetentionWindow("2026-10-15", s, 28))
    }

    @Test fun `tygodnie z roznych faz tylko przy aktywnej prognozie`() {
        val s = starts(5, 28, lastAgo = 3) // ostatni początek 3 dni temu → ostatni tydzień w oknie, poprzedni nie
        val a = CycleEngine.assess(s, today, on)
        val recent = (0..6).map { DayKeys.plusDays(today, -it.toLong()) }; val previous = (7..13).map { DayKeys.plusDays(today, -it.toLong()) }
        assertTrue(CycleEngine.weightPhasesDiffer(recent, previous, s, a))
        assertFalse("brak prognozy = nie oceniamy", CycleEngine.weightPhasesDiffer(recent, previous, s, CycleEngine.assess(s.take(2), today, on)))
        assertFalse(CycleEngine.weightPhasesDiffer(recent, emptyList(), s, a))
    }
}
