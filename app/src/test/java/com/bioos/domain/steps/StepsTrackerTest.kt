package com.bioos.domain.steps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsTrackerTest {

    private val hour = 3_600_000L
    private val day0 = 1_000_000_000_000L          // początek dnia 1 (północ)
    private val day1 = day0 + 24 * hour            // północ dnia 2
    private val boot = day0 - 50 * hour            // telefon uruchomiony 2 doby wcześniej

    private fun step(prev: StepState?, total: Long, now: Long, key: String, midnight: Long, bootMs: Long = boot) =
        StepsTracker.apply(prev, total, now, key, midnight, bootMs)

    @Test fun `pierwsze uruchomienie - zero krokow, liczenie od teraz, oznaczone jako przyblizone`() {
        val r = step(null, 8_000, day0 + 10 * hour, "d1", day0)
        assertEquals(0, r.stepsToday); assertTrue(r.approximate); assertNotNull(r.note)
        assertEquals(8_000, r.state.base)
    }

    @Test fun `ten sam dzien - kroki to roznica odczytu, takze po dlugiej przerwie bez dzialania aplikacji`() {
        val first = step(null, 8_000, day0 + 8 * hour, "d1", day0)
        // aplikacja zabita; po 10 godzinach otwarta — czujnik liczył sprzętowo
        val later = step(first.state, 12_345, day0 + 18 * hour, "d1", day0)
        assertEquals(4_345, later.stepsToday); assertFalse(later.approximate); assertNull(later.note)
        // kolejny odczyt tego samego dnia
        assertEquals(5_000, step(later.state, 13_000, day0 + 20 * hour, "d1", day0).stepsToday)
    }

    @Test fun `zmiana dnia bez dzialania aplikacji o polnocy - kroki od ostatniego odczytu dzielone proporcjonalnie do czasu`() {
        val first = step(null, 10_000, day0 + 20 * hour, "d1", day0)      // ostatni odczyt 20:00
        // otwarcie następnego dnia o 08:00: od ostatniego odczytu minęło 12 h (4 h wczoraj + 8 h dziś), czujnik +1200 kroków
        val r = step(first.state, 11_200, day1 + 8 * hour, "d2", day1)
        assertEquals(800, r.stepsToday)                                    // 1200 * 8/12
        assertTrue(r.approximate); assertTrue(r.note!!.contains("o północy"))
        assertEquals("d2", r.state.dayKey)
        // dalej już zwykła różnica od ustalonej bazy
        assertEquals(1_000, step(r.state, 11_400, day1 + 10 * hour, "d2", day1).stepsToday)
    }

    @Test fun `zmiana dnia bez nowych krokow - zero i bez ostrzezenia o szacunku`() {
        val first = step(null, 10_000, day0 + 20 * hour, "d1", day0)
        val r = step(first.state, 10_000, day1 + 8 * hour, "d2", day1)
        assertEquals(0, r.stepsToday); assertFalse(r.approximate); assertNull(r.note)
    }

    @Test fun `kilka dob przerwy - dzisiejszy udzial to czas od polnocy do calego przedzialu`() {
        val first = step(null, 10_000, day0 + 12 * hour, "d1", day0)
        // 3 doby później (dzień 4) o 12:00; midnight dnia 4 = day0 + 72h; przedział 72 h, dziś 12 h; +6000 kroków
        val midnight4 = day0 + 72 * hour
        val r = step(first.state, 16_000, midnight4 + 12 * hour, "d4", midnight4)
        assertEquals(1_000, r.stepsToday)
    }

    @Test fun `restart telefonu tego samego dnia - kroki sprzed restartu zachowane, czujnik od zera`() {
        val first = step(null, 20_000, day0 + 8 * hour, "d1", day0)
        val before = step(first.state, 23_000, day0 + 12 * hour, "d1", day0)            // 3000 dziś
        assertEquals(3_000, before.stepsToday)
        val newBoot = day0 + 13 * hour
        val after = step(before.state, 400, day0 + 14 * hour, "d1", day0, bootMs = newBoot)
        assertEquals(3_400, after.stepsToday); assertTrue(after.approximate); assertTrue(after.note!!.contains("restartowany"))
        // kolejny odczyt po restarcie — zwykła różnica z zachowanym „carried”
        assertEquals(4_000, step(after.state, 1_000, day0 + 16 * hour, "d1", day0, bootMs = newBoot).stepsToday)
    }

    @Test fun `restart wykryty po czasie startu telefonu nawet gdy odczyt jest wiekszy niz poprzedni`() {
        val first = step(null, 100, day0 + 8 * hour, "d1", day0)
        val newBoot = day0 + 9 * hour
        // telefon zrestartowany i przeszedł 5000 kroków zanim otwarto aplikację (odczyt 5000 > 100)
        val r = step(first.state, 5_000, day0 + 12 * hour, "d1", day0, bootMs = newBoot)
        assertEquals(5_000, r.stepsToday)    // carried = 0 (100 − 100) + 5000 od zera
        assertTrue(r.approximate)
    }

    @Test fun `restart i zmiana dnia - kroki od startu telefonu dzielone proporcjonalnie`() {
        val first = step(null, 10_000, day0 + 22 * hour, "d1", day0)
        val newBoot = day1 - 2 * hour                     // telefon wystartował o 22:00 poprzedniego dnia
        // teraz 06:00 nowego dnia: od startu telefonu 8 h (2 h wczoraj + 6 h dziś), czujnik 800 kroków
        val r = step(first.state, 800, day1 + 6 * hour, "d2", day1, bootMs = newBoot)
        assertEquals(600, r.stepsToday); assertTrue(r.approximate)
    }

    @Test fun `restart po polnocy - wszystkie kroki od startu to dzisiejsze`() {
        val first = step(null, 10_000, day0 + 22 * hour, "d1", day0)
        val newBoot = day1 + hour                          // start telefonu 01:00 nowego dnia
        val r = step(first.state, 300, day1 + 6 * hour, "d2", day1, bootMs = newBoot)
        assertEquals(300, r.stepsToday)
    }

    @Test fun `udzial przedzialu - granice i brak dzielenia przez zero`() {
        assertEquals(0.5, StepsTracker.shareOfIntervalToday(day1, day1 + 6 * hour, day1 - 6 * hour), 1e-9)
        assertEquals(1.0, StepsTracker.shareOfIntervalToday(day1, day1 + 6 * hour, day1 + hour), 1e-9)   // przedział w całości dziś
        assertEquals(0.0, StepsTracker.shareOfIntervalToday(day1, day1 - hour, day1 - 5 * hour), 1e-9)   // przedział w całości wczoraj
        assertEquals(0.0, StepsTracker.shareOfIntervalToday(day0, day0 + 1000, day0 + 1000), 1e-9)      // pusty przedział: bez wyjątku i bez dzielenia przez zero
    }

    @Test fun `zegar cofniety w tym samym dniu - bez ujemnych krokow`() {
        val first = step(null, 9_000, day0 + 12 * hour, "d1", day0)
        val r = step(first.state, 9_100, day0 + 11 * hour, "d1", day0)
        assertEquals(100, r.stepsToday)
    }
}
