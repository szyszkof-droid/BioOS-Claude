package com.bioos.domain.cycle

import com.bioos.data.cycle.CyclePeriod
import com.bioos.data.cycle.CycleRepository
import com.bioos.data.cycle.CycleResult
import com.bioos.data.cycle.CycleStore
import com.bioos.data.cycle.MemoryCyclePrefs
import com.bioos.domain.format.PolishDates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Daty dd.mm.rrrr (format, maska, parsowanie), opisy statusów cyklu z uzasadnieniem, termin przypomnienia oraz edycja i usuwanie wpisów. */
class CycleDatesAndExplainTest {
    private val utc = ZoneId.of("UTC")
    private fun ms(day: String, hour: Int = 10) = LocalDate.parse(day).atTime(hour, 0).atZone(utc).toInstant().toEpochMilli()
    private val on = CycleSettings(enabled = true, reminderEnabled = true, reminderDaysBefore = 2)

    // ---------- format dat ----------

    @Test fun `format dd mm rrrr - data, klucz dnia i czas`() {
        assertEquals("05.03.2026", PolishDates.format(LocalDate.of(2026, 3, 5)))
        assertEquals("05.03.2026", PolishDates.formatDayKey("2026-03-05"))
        assertEquals("nie-data", PolishDates.formatDayKey("nie-data"))
        assertEquals("05.03.2026 14:30", PolishDates.formatDateTime(ms("2026-03-05", 14).let { it + 30 * 60_000 }, utc))
        assertEquals("05.03.2026", PolishDates.format(ms("2026-03-05"), utc))
    }

    @Test fun `parsowanie - tylko prawdziwe daty w formacie dd mm rrrr`() {
        assertEquals("2026-03-05", PolishDates.parseToDayKey("05.03.2026")); assertEquals("2024-02-29", PolishDates.parseToDayKey("29.02.2024"))
        for (bad in listOf("5.3.2026", "05.03.26", "2026-03-05", "31.02.2026", "29.02.2025", "00.01.2026", "05/03/2026", "", "abc")) assertNull(bad, PolishDates.parseToDayKey(bad))
    }

    @Test fun `maska pola tekstowego - cyfry same dostaja kropki, reszta jest ignorowana`() {
        assertEquals("05.03.2026", PolishDates.mask("05032026")); assertEquals("05.03", PolishDates.mask("0503")); assertEquals("05", PolishDates.mask("05")); assertEquals("0", PolishDates.mask("0"))
        assertEquals("05.03.2026", PolishDates.mask("05.03.2026")); assertEquals("05.03.2026", PolishDates.mask("05-03-2026x9999")); assertEquals("", PolishDates.mask("abc"))
        assertEquals("05.03.20", PolishDates.mask("05.03.20"))
    }

    @Test fun `komunikaty bledow pola daty`() {
        assertNull(PolishDates.error("")); assertNull(PolishDates.error("05.03.2026"))
        assertTrue(PolishDates.error("05.03")!!.contains("dd.mm.rrrr")); assertTrue(PolishDates.error("31.02.2026")!!.contains("prawdziwa data"))
    }

    // ---------- opisy statusów ----------

    private fun starts(vararg intervals: Int): List<String> {
        var d = LocalDate.of(2026, 1, 1); val out = mutableListOf(d.toString())
        for (i in intervals) { d = d.plusDays(i.toLong()); out += d.toString() }
        return out
    }

    @Test fun `cykl regularny - odstepy, srednia, uzasadnienie, nastepny poczatek i przypomnienie z data i godzina`() {
        val v = CycleExplainer.describe(starts(27, 29, 31), "2026-04-01", on, ms("2026-04-01"), utc)      // początki: 01.01, 28.01, 26.02, 29.03
        assertEquals("Odstępy między początkami: 27, 29, 31 dni • średnia: 29,0 dni", v.intervalsLine)
        assertEquals("Cykl regularny", v.statusTitle); assertTrue(v.statusReason, v.statusReason.startsWith("Regularny: wszystkie odstępy w zakresie 21–35 dni, rozstęp nie większy niż 7 dni (jest 4)"))
        assertEquals("Następny początek: ok. 27.04.2026 (±2 dni)", v.forecastLine)
        assertEquals("Przypomnienie: 25.04.2026, godz. 09:00 (2 dni przed)", v.reminderLine)
        val one = CycleExplainer.describe(starts(27, 29, 31), "2026-04-01", on.copy(reminderDaysBefore = 1), ms("2026-04-01"), utc)
        assertEquals("Przypomnienie: 26.04.2026, godz. 09:00 (1 dzień przed)", one.reminderLine)
    }

    @Test fun `za malo danych - ile wpisow jeszcze potrzeba`() {
        assertTrue(CycleExplainer.describe(starts(28), "2026-02-10", on, ms("2026-02-10"), utc).statusReason.startsWith("Za mało danych: potrzeba jeszcze 2 wpisy"))
        assertTrue(CycleExplainer.describe(starts(28, 28), "2026-03-10", on, ms("2026-03-10"), utc).statusReason.contains("potrzeba jeszcze 1 wpis (prognoza wymaga co najmniej 4 początków, jest 3)"))
        assertTrue(CycleExplainer.describe(emptyList(), "2026-03-10", on, ms("2026-03-10"), utc).statusReason.contains("potrzeba jeszcze 4 wpisy"))
        assertNull(CycleExplainer.describe(emptyList(), "2026-03-10", on, ms("2026-03-10"), utc).intervalsLine)
    }

    @Test fun `nieregularny - powod z liczbami - poza zakresem i albo rozstep`() {
        val both = CycleExplainer.describe(starts(20, 40, 28), "2026-04-01", on, ms("2026-04-01"), utc)
        assertEquals("Cykl nieregularny", both.statusTitle)
        assertTrue(both.statusReason, both.statusReason.contains("odstępy poza zakresem 21–35 dni (20, 40)") && both.statusReason.contains("rozstęp między najkrótszym a najdłuższym odstępem większy niż 7 dni (20)"))
        val spread = CycleExplainer.describe(starts(22, 33, 28), "2026-04-01", on, ms("2026-04-01"), utc)
        assertTrue(spread.statusReason, spread.statusReason.contains("rozstęp") && spread.statusReason.contains("(11)") && !spread.statusReason.contains("poza zakresem"))
        assertNull("bez prognozy nie ma terminu następnego początku", both.forecastLine)
    }

    @Test fun `powody braku przypomnienia - wylaczone, bez prognozy, termin minal, sledzenie wylaczone`() {
        val s = starts(27, 29, 31)
        assertEquals("Przypomnienie: wyłączone (włącz przełącznik „Przypomnienie”).", CycleExplainer.describe(s, "2026-04-01", on.copy(reminderEnabled = false), ms("2026-04-01"), utc).reminderLine)
        assertTrue(CycleExplainer.describe(starts(20, 40, 28), "2026-04-01", on, ms("2026-04-01"), utc).reminderLine.contains("brak — cykl nieregularny, więc nie ma prognozy"))
        val late = CycleExplainer.describe(s, "2026-04-26", on, ms("2026-04-26"), utc).reminderLine
        assertTrue(late, late.startsWith("Przypomnienie: brak — termin (2 dni przed 27.04.2026) już minął"))
        assertTrue(CycleExplainer.describe(s, "2026-04-01", on.copy(enabled = false), ms("2026-04-01"), utc).reminderLine.contains("śledzenie cyklu jest wyłączone"))
    }

    @Test fun `termin przypomnienia - 09 00 lokalnie N dni przed prognoza i granice dni`() {
        val a = CycleEngine.assess(starts(27, 29, 31), "2026-04-01", on)
        for (n in 1..3) {
            val at = CycleReminderPlanner.nextFireMs(a, on.copy(reminderDaysBefore = n), ms("2026-04-01"), utc)!!
            assertEquals("27.04.2026".let { PolishDates.parseToDayKey(it)!! }.let { LocalDate.parse(it).minusDays(n.toLong()).atTime(9, 0).atZone(utc).toInstant().toEpochMilli() }, at)
        }
        assertNull(CycleReminderPlanner.nextFireMs(a, on, ms("2026-04-25", 9) + 1, utc))              // 09:00 już minęła
    }

    // ---------- edycja i usuwanie wpisów ----------

    private class Store(initial: List<CyclePeriod> = emptyList()) : CycleStore {
        val rows = MutableStateFlow(initial)
        override fun observe(): Flow<List<CyclePeriod>> = rows
        override suspend fun all() = rows.value
        override suspend fun insert(p: CyclePeriod, nowMs: Long) { rows.value = rows.value.filter { it.startDayKey != p.startDayKey } + p }
        override suspend fun setEnd(startDayKey: String, endDayKey: String?) { rows.value = rows.value.map { if (it.startDayKey == startDayKey) it.copy(endDayKey = endDayKey) else it } }
        override suspend fun delete(startDayKey: String) { rows.value = rows.value.filter { it.startDayKey != startDayKey } }
    }

    private fun repo(store: Store, changes: IntArray) = CycleRepository(store, MemoryCyclePrefs(CycleSettings(enabled = true)), clock = { ms("2026-06-01") }, onChanged = { changes[0]++ })

    @Test fun `edycja wpisu - zmiana daty i konca, walidacja, komunikaty w formacie dd mm rrrr`() = runBlocking {
        val store = Store(); val changes = IntArray(1); val r = repo(store, changes)
        r.addStart("2026-01-01"); r.addStart("2026-01-29"); r.addStart("2026-02-26")
        val ok = r.edit("2026-01-29", "2026-01-30", "2026-02-03") as CycleResult.Ok
        assertEquals("Zapisano wpis: 30.01.2026 → 03.02.2026.", ok.message)
        assertEquals(listOf("2026-01-01", "2026-01-30", "2026-02-26"), store.rows.value.map { it.startDayKey }.sorted()); assertEquals("2026-02-03", store.rows.value.first { it.startDayKey == "2026-01-30" }.endDayKey)
        assertTrue((r.edit("2026-01-30", "2026-01-05", null) as CycleResult.Rejected).message.contains("01.01.2026"))        // za blisko innego wpisu
        assertTrue((r.edit("2026-01-30", "2026-01-30", "2026-01-20") as CycleResult.Rejected).message.contains("Koniec nie może być przed początkiem"))
        assertTrue((r.edit("2026-01-30", "2026-01-30", "2026-02-20") as CycleResult.Rejected).message.contains("maks. 14 dni"))
        assertTrue((r.edit("2026-01-30", "2026-07-01", null) as CycleResult.Rejected).message.contains("z przyszłości"))
        assertTrue((r.edit("2026-03-03", "2026-03-05", null) as CycleResult.Rejected).message.contains("Nie ma już takiego wpisu"))
        assertEquals("nieudane edycje niczego nie zmieniły", 3, store.rows.value.size)
        assertTrue((r.edit("2026-01-30", "2026-01-30", null) as CycleResult.Ok).message.endsWith("30.01.2026."))            // ta sama data, usunięty koniec
        assertNull(store.rows.value.first { it.startDayKey == "2026-01-30" }.endDayKey)
    }

    @Test fun `usuwanie pojedynczego wpisu i wszystkich - z przeliczeniem przypomnienia`() = runBlocking {
        val store = Store(listOf(CyclePeriod("2026-01-01", null), CyclePeriod("2026-01-29", null), CyclePeriod("2026-02-26", null))); val changes = IntArray(1); val r = repo(store, changes)
        assertEquals("Usunięto wpis z 29.01.2026.", (r.delete("2026-01-29") as CycleResult.Ok).message); assertEquals(2, store.rows.value.size); assertEquals(1, changes[0])
        assertEquals("Usunięto wszystkie wpisy cyklu (2).", (r.deleteAll() as CycleResult.Ok).message)
        assertTrue(store.rows.value.isEmpty()); assertEquals(2, changes[0]); assertNotNull(r.settings.value)
        assertTrue("ustawienia cyklu zostają", r.settings.value.enabled)
    }

    @Test fun `dodanie wpisu z blednym formatem i zbyt bliskiego - komunikaty po polsku w nowym formacie`() = runBlocking {
        val store = Store(listOf(CyclePeriod("2026-01-01", null))); val r = repo(store, IntArray(1))
        assertTrue((r.addStart("nie-data") as CycleResult.Rejected).message.contains("dd.mm.rrrr"))
        assertTrue((r.addStart("2026-01-05") as CycleResult.Rejected).message.contains("01.01.2026"))
        assertEquals("Zapisano początek: 29.01.2026.", (r.addStart("2026-01-29") as CycleResult.Ok).message)
    }
}
