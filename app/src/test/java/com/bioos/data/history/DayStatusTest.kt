package com.bioos.data.history

import com.bioos.data.db.DayKcalRow
import com.bioos.data.db.DayStatusEntity
import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.history.DayStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dzienne flagi „waga zapisana” i „zapisy kompletne” (v35): reguła (>= 1000 kcal), zapis tylko zmian, brak wiersza = brak wpisów. */
class DayStatusTest {
    @Test fun `zapisy kompletne od 1000 kcal, waga gdy jest wpis`() {
        assertTrue(DayStatus.compute(1, 1000).entriesComplete); assertFalse(DayStatus.compute(1, 999).entriesComplete)
        assertTrue(DayStatus.compute(1, 0).weightLogged); assertFalse(DayStatus.compute(0, 2500).weightLogged)
        assertEquals(2500, DayStatus.compute(0, 2500).loggedKcal)
    }

    @Test fun `dzien bez wag i bez wpisow nie ma danych`() {
        assertFalse(DayStatus.hasAnyData(0, 0)); assertTrue(DayStatus.hasAnyData(1, 0)); assertTrue(DayStatus.hasAnyData(0, 1))
    }

    private class Store : DayStatusStore {
        val kcal = mutableListOf<DayKcalRow>(); val weights = mutableListOf<WeightEntryEntity>(); val rows = linkedMapOf<String, DayStatusEntity>(); var writes = 0
        override suspend fun kcalSince(fromDayKey: String) = kcal.filter { it.dayKey >= fromDayKey }
        override suspend fun weights() = weights.toList()
        override suspend fun get(dayKey: String) = rows[dayKey]
        override suspend fun put(e: DayStatusEntity) { rows[e.dayKey] = e; writes++ }
        override suspend fun delete(dayKey: String) { rows.remove(dayKey); writes++ }
        override suspend fun since(fromDayKey: String) = rows.values.filter { it.dayKey >= fromDayKey }
    }

    private val now = 1_795_600_000_000L   // 2026-11-24

    @Test fun `serwis zapisuje statusy dni z dziennika i wagi`() {
        val s = Store(); val svc = DayStatusService(s) { now }
        s.kcal += DayKcalRow("2026-11-23", 2400); s.kcal += DayKcalRow("2026-11-22", 600); s.weights += WeightEntryEntity("2026-11-22", 80f, 1); s.weights += WeightEntryEntity("2026-11-21", 80.5f, 1)
        runBlocking { svc.recomputeSince("2026-11-01") }
        assertEquals(DayStatusEntity("2026-11-23", false, true, 2400, now), s.rows["2026-11-23"])
        assertEquals(true, s.rows["2026-11-22"]!!.weightLogged); assertEquals(false, s.rows["2026-11-22"]!!.entriesComplete)
        assertEquals(true, s.rows["2026-11-21"]!!.weightLogged); assertEquals(0, s.rows["2026-11-21"]!!.loggedKcal)   // sama waga: wiersz jest, kcal 0 to „brak wpisów jedzenia”
        assertNull(s.rows["2026-11-20"])                                                                                // dzień bez żadnych wpisów: brak wiersza
    }

    @Test fun `ponowne przeliczenie bez zmian nie zapisuje nic`() {
        val s = Store(); val svc = DayStatusService(s) { now }
        s.kcal += DayKcalRow("2026-11-23", 2400)
        runBlocking { svc.recomputeSince("2026-11-01") }; val w = s.writes
        assertEquals(0, runBlocking { svc.recomputeSince("2026-11-01") }); assertEquals(w, s.writes)
    }

    @Test fun `edycja dziennika zmienia status, usuniecie wszystkich wpisow usuwa wiersz`() {
        val s = Store(); val svc = DayStatusService(s) { now }
        s.kcal += DayKcalRow("2026-11-23", 1200)
        runBlocking { svc.recomputeSince("2026-11-01") }; assertTrue(s.rows["2026-11-23"]!!.entriesComplete)
        s.kcal.clear(); s.kcal += DayKcalRow("2026-11-23", 700)                       // wpis zmniejszony po edycji składników
        runBlocking { svc.recomputeSince("2026-11-01") }; assertFalse(s.rows["2026-11-23"]!!.entriesComplete); assertEquals(700, s.rows["2026-11-23"]!!.loggedKcal)
        s.kcal.clear()                                                                 // dziennik z tego dnia usunięty, wagi brak
        runBlocking { svc.recomputeSince("2026-11-01") }; assertNull(s.rows["2026-11-23"])
    }

    @Test fun `dzien z samym wpisem 0 kcal ma wiersz, ale nie jest kompletny`() {
        val s = Store(); val svc = DayStatusService(s) { now }
        s.kcal += DayKcalRow("2026-11-23", 0)
        runBlocking { svc.recomputeSince("2026-11-01") }
        assertFalse(s.rows["2026-11-23"]!!.entriesComplete); assertFalse(s.rows["2026-11-23"]!!.weightLogged)
    }
}
