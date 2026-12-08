package com.bioos.domain.readiness

import com.bioos.data.readiness.InMemoryReadinessDataSource
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** 2g1: co z dzisiejszego poranka jest zapisane (zwinięta karta, etykieta przycisku) oraz granica północy: dzień zapisu wyznacza chwila zapisu. */
class MorningStatusTest {
    private val zone = ZoneId.systemDefault()
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int) = ZonedDateTime.of(y, mo, d, h, mi, s, 0, zone).toInstant().toEpochMilli()
    private fun rec(day: String, sleep: Double? = null, ready: Int? = null) = MorningRecord(day, 1L, sleepHours = sleep, readiness = ready)

    @Test fun `nic zapisanego - brak linii, przycisk Zapisz poranek`() {
        val s = MorningStatus.of("2026-11-27", null, emptyList())
        assertFalse(s.saved); assertNull(s.line()); assertEquals("Zapisz poranek", s.saveLabel())
    }

    @Test fun `linia wymienia tylko to, co zapisano, a przycisk zmienia sie na Zaktualizuj`() {
        assertEquals("Poranek zapisany ✓ · waga", MorningStatus.of("2026-11-27", null, listOf(WeightEntry("2026-11-27", 80f))).line())
        assertEquals("Poranek zapisany ✓ · sen, gotowość", MorningStatus.of("2026-11-27", rec("2026-11-27", 7.5, 8), emptyList()).line())
        assertEquals("Poranek zapisany ✓ · waga, sen, gotowość", MorningStatus.of("2026-11-27", rec("2026-11-27", 7.5, 8), listOf(WeightEntry("2026-11-27", 80f))).line())
        assertEquals("Zaktualizuj poranek", MorningStatus.of("2026-11-27", rec("2026-11-27", null, 6), emptyList()).saveLabel())
    }

    @Test fun `zapis z poprzedniego dnia nie liczy sie jako dzisiejszy - nowy dzien zaczyna od zera`() {
        val s = MorningStatus.of("2026-11-28", rec("2026-11-27", 7.0, 7), listOf(WeightEntry("2026-11-27", 80f)))
        assertFalse(s.saved); assertEquals("Zapisz poranek", s.saveLabel())
    }

    @Test fun `czas do polnocy - tuz przed i tuz po`() {
        assertEquals(1_000L, MorningStatus.msToNextMidnight(ms(2026, 11, 27, 23, 59, 59), zone))
        assertEquals(86_399_000L, MorningStatus.msToNextMidnight(ms(2026, 11, 28, 0, 0, 1), zone))
        assertTrue(MorningStatus.msToNextMidnight(ms(2026, 11, 27, 12, 0, 0), zone) > 0)
    }

    @Test fun `zapis tuz przed polnoca trafia na stary dzien, tuz po - na nowy (dzien wyznacza chwila zapisu)`() = runBlocking {
        val src = InMemoryReadinessDataSource()
        var now = ms(2026, 11, 27, 23, 59, 59)
        val repo = ReadinessRepository(src, CoroutineScope(SupervisorJob() + Dispatchers.Default)) { now }
        assertTrue(repo.recordSubjective(7.0, null) is ReadinessRepository.SubjectiveOutcome.Saved)
        now = ms(2026, 11, 28, 0, 0, 1)
        assertTrue(repo.recordSubjective(null, 8) is ReadinessRepository.SubjectiveOutcome.Saved)
        assertEquals(setOf("2026-11-27", "2026-11-28"), src.morning.keys)
        assertEquals(7.0, src.morning["2026-11-27"]!!.sleepHours!!, 0.0); assertNull(src.morning["2026-11-27"]!!.readiness)
        assertEquals(8, src.morning["2026-11-28"]!!.readiness); assertNull("sen z wczoraj nie przechodzi na nowy dzień", src.morning["2026-11-28"]!!.sleepHours)
        assertEquals("2026-11-27", DayKeys.of(ms(2026, 11, 27, 23, 59, 59))); assertEquals("2026-11-28", DayKeys.of(ms(2026, 11, 28, 0, 0, 1)))
    }
}
