package com.bioos.data.cycle

import com.bioos.data.db.DbBackup
import com.bioos.domain.cycle.CycleSettings
import com.bioos.domain.cycle.CycleStatus
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CycleRepositoryTest {
    private class FakeStore : CycleStore {
        val rows = linkedMapOf<String, CyclePeriod>()
        private val flow = MutableStateFlow<List<CyclePeriod>>(emptyList())
        override fun observe(): Flow<List<CyclePeriod>> = flow
        override suspend fun all() = rows.values.sortedBy { it.startDayKey }
        override suspend fun insert(p: CyclePeriod, nowMs: Long) { rows[p.startDayKey] = p; flow.value = all() }
        override suspend fun setEnd(startDayKey: String, endDayKey: String?) { rows[startDayKey]?.let { rows[startDayKey] = it.copy(endDayKey = endDayKey) } }
        override suspend fun delete(startDayKey: String) { rows.remove(startDayKey); flow.value = all() }
    }

    private val nowMs = LocalDate.parse("2026-11-17").atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun repo(store: FakeStore = FakeStore(), prefs: MemoryCyclePrefs = MemoryCyclePrefs(CycleSettings(enabled = true)), changed: () -> Unit = {}) =
        CycleRepository(store, prefs, { nowMs }, changed)

    @Test fun `zapis poczatku waliduje date i wola przeliczenie przypomnienia`() = runBlocking {
        var changes = 0
        val r = repo(changed = { changes++ })
        assertTrue(r.addStart("2026-11-10") is CycleResult.Ok); assertEquals(1, changes)
        assertTrue(r.addStart("2026-11-10") is CycleResult.Rejected)      // duplikat
        assertTrue(r.addStart("2026-11-15") is CycleResult.Rejected)      // < 10 dni
        assertTrue(r.addStart("2027-01-01") is CycleResult.Rejected)      // przyszłość
        assertEquals(1, changes)
        assertTrue(r.delete("2026-11-10") is CycleResult.Ok); assertEquals(2, changes)
    }

    @Test fun `koniec nie moze byc przed poczatkiem ani odlegly o ponad 14 dni`() = runBlocking {
        val r = repo(); r.addStart("2026-11-01")
        assertTrue(r.setEnd("2026-11-01", "2026-10-30") is CycleResult.Rejected)
        assertTrue(r.setEnd("2026-11-01", "2026-11-16") is CycleResult.Rejected)
        assertTrue(r.setEnd("2026-11-01", "2026-11-05") is CycleResult.Ok)
    }

    @Test fun `ocena z zapisanych poczatkow, ustawienia zmieniaja status`() = runBlocking {
        val store = FakeStore(); val prefs = MemoryCyclePrefs(CycleSettings(enabled = true)); val r = repo(store, prefs)
        listOf("2026-08-01", "2026-08-29", "2026-09-26", "2026-10-24").forEach { store.insert(CyclePeriod(it, null), 0) }
        assertEquals(CycleStatus.REGULAR, r.assessment().status)
        r.updateSettings { it.copy(forecastsDisabled = true) }
        assertEquals(CycleStatus.FORECASTS_OFF, r.assessment().status)
        r.updateSettings { it.copy(forecastsDisabled = false, enabled = false) }
        assertEquals(CycleStatus.NOT_TRACKING, r.assessment().status)
    }

    @Test fun `dni przed przypomnieniem sa ograniczone do 1-3, domyslnie kopia wlaczona`() {
        val r = repo()
        assertTrue(r.settings.value.includeInBackup)
        r.updateSettings { it.copy(reminderDaysBefore = 7) }; assertEquals(3, r.settings.value.reminderDaysBefore)
        r.updateSettings { it.copy(reminderDaysBefore = 0) }; assertEquals(1, r.settings.value.reminderDaysBefore)
    }

    // ---------- przełącznik kopii ----------
    private val tables = listOf("body_measurements", "cycle_period", "nutrition_logs", "user_profile")

    @Test fun `kopia - tabele cyklu tylko przy wlaczonym przelaczniku, pozostale zawsze`() {
        assertEquals(tables, DbBackup.selectTables(tables, includeCycle = true))
        assertEquals(listOf("body_measurements", "nutrition_logs", "user_profile"), DbBackup.selectTables(tables, includeCycle = false))
        assertFalse(DbBackup.selectTables(tables, false).any { it.startsWith("cycle_") })
    }

    @Test fun `nazwa tabeli cyklu w bazie ma prefiks pomijany w kopii`() {
        val create = com.bioos.data.db.MigrationSql.V21_TO_V22.single()
        assertTrue(create, create.contains("`${DbBackup.CYCLE_TABLE_PREFIX}period`"))
    }
}
