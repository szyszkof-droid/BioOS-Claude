package com.bioos.domain.quality

import com.bioos.domain.ingredients.ChoiceMemory
import com.bioos.domain.ingredients.ChoiceStore
import com.bioos.domain.ingredients.RememberedChoice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lokalny dziennik poprawek: ryzyko, statystyki (30 dni, brak danych ≠ 0%), propozycje domyślnych (≥ 2 razy ten sam produkt), składniki o dużym wpływie, licznik bez zdarzeń, retencja 12 mies., kasowanie, eksport. */
@OptIn(ExperimentalCoroutinesApi::class)
class CorrectionLogTest {
    private class MemStore : CorrectionStore {
        val events = mutableListOf<CorrectionEvent>(); val counters = mutableMapOf<String, Int>()
        override suspend fun add(e: CorrectionEvent) { events += e }
        override suspend fun all() = events.sortedByDescending { it.timestampMs }
        override suspend fun purgeBefore(ms: Long): Int { val n = events.count { it.timestampMs < ms }; events.removeAll { it.timestampMs < ms }; return n }
        override suspend fun clearAll() { events.clear(); counters.clear() }
        override suspend fun addConfirmed(dayKey: String, n: Int) { counters[dayKey] = (counters[dayKey] ?: 0) + n }
        override suspend fun confirmedSince(dayKey: String) = counters.filterKeys { it >= dayKey }.values.sum()
        override suspend fun purgeCountersBefore(dayKey: String) { counters.keys.removeAll { it < dayKey } }
    }

    private val day = 86_400_000L
    private var now = 1_000_000_000_000L
    private fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
    private fun svc(store: MemStore) = CorrectionLogService(store, { now }, { it.trim().lowercase() }, ::day)

    private fun ev(phrase: String, ageDays: Long = 0, status: OriginalStatus = OriginalStatus.SURE, kind: ChosenKind = ChosenKind.PRODUCT, ref: String? = "OFF:1", name: String? = "Produkt", ctx: CorrectionContext = CorrectionContext.IMPORT) =
        CorrectionEvent(now - ageDays * day, ctx, phrase.lowercase(), phrase, 1, "USDA", status, kind, if (ref != null) 2 else null, if (ref != null) "OFF" else null, ref, name, CorrectionRisk.classify(phrase, name))

    @Test fun `kategorie ryzyka - tluszcze, nabial, stan, miara, inne`() {
        assertEquals(RiskCategory.FAT, CorrectionRisk.classify("oliwa z oliwek")); assertEquals(RiskCategory.FAT, CorrectionRisk.classify("masło"))
        assertEquals(RiskCategory.DAIRY, CorrectionRisk.classify("twaróg półtłusty")); assertEquals(RiskCategory.DAIRY, CorrectionRisk.classify("mleko 2%")); assertEquals(RiskCategory.DAIRY, CorrectionRisk.classify("ser żółty"))
        assertEquals(RiskCategory.STATE, CorrectionRisk.classify("pomidory z puszki")); assertEquals(RiskCategory.STATE, CorrectionRisk.classify("ryż gotowany"))
        assertEquals(RiskCategory.MEASURE, CorrectionRisk.classify("2 łyżki kakao")); assertEquals(RiskCategory.OTHER, CorrectionRisk.classify("jabłko"))
        assertEquals("nazwa produktu też się liczy", RiskCategory.FAT, CorrectionRisk.classify("coś", "Butter, salted"))
    }

    @Test fun `skladniki o duzym wplywie - olej, maslo, ser, make, cukier, ale nie makaron ani maslanka`() {
        for (p in listOf("olej rzepakowy", "oliwa z oliwek", "masło", "ser żółty", "serek wiejski", "mąka pszenna", "mąki", "cukier puder", "cukru")) assertTrue(p, CorrectionRisk.highImpact(p))
        for (p in listOf("makaron", "maślanka", "jabłko", "jajka", "twaróg", "mleko")) assertFalse(p, CorrectionRisk.highImpact(p))
    }

    @Test fun `odsetek zmienionych pewnych - 30 dni, zatwierdzone bez zmian w mianowniku, brak danych to null`() = runBlocking {
        val s = MemStore(); val svc = svc(s)
        assertNull(svc.stats().changedShare30d)
        s.events += ev("a"); s.events += ev("b"); s.events += ev("c", status = OriginalStatus.CHOOSE); s.events += ev("d", ageDays = 40)
        svc.confirmedUnchanged(6)
        val st = svc.stats()
        assertEquals(2, st.sureChanged30d); assertEquals(6, st.confirmedUnchanged30d); assertEquals(0.25, st.changedShare30d!!, 1e-9)
        assertEquals(4, st.totalEvents); assertEquals(3, st.events30d)
    }

    @Test fun `Dodaj jednak nie jest poprawka przypisania`() = runBlocking {
        val s = MemStore(); s.events += ev("a", kind = ChosenKind.ADDED_ANYWAY, ref = null, status = OriginalStatus.UNKNOWN, ctx = CorrectionContext.SPEECH)
        val st = svc(s).stats(); assertEquals(0, st.sureChanged30d); assertNull(st.changedShare30d); assertEquals(1, st.byContext[CorrectionContext.SPEECH])
    }

    @Test fun `najczesciej poprawiane frazy`() = runBlocking {
        val s = MemStore(); repeat(3) { s.events += ev("mleko 2%") }; repeat(2) { s.events += ev("jajka") }; s.events += ev("cebula")
        val top = svc(s).stats().topPhrases; assertEquals(listOf("mleko 2%", "jajka", "cebula"), top.map { it.phrase }); assertEquals(3, top[0].count)
    }

    @Test fun `zatwierdz pewne bez zmian zapisuje tylko licznik, zadnych zdarzen`() = runBlocking {
        val s = MemStore(); val svc = svc(s); svc.confirmedUnchanged(5); svc.confirmedUnchanged(0); svc.confirmedUnchanged(3)
        assertTrue(s.events.isEmpty()); assertEquals(8, s.counters.values.sum()); assertEquals(1, s.counters.size)
    }

    @Test fun `zapis zdarzenia - fraza znormalizowana, ryzyko, bez pustej frazy`() = runBlocking {
        val s = MemStore(); val svc = svc(s)
        svc.record(CorrectionContext.CHAT, "  Oliwa z Oliwek ", OriginalStatus.SURE, 5, "USDA", ChosenKind.PRODUCT, 9, "OFF", "OFF:900", "Oliwa extra", originalName = "Oil, olive")
        svc.record(CorrectionContext.CHAT, "   ", OriginalStatus.SURE, null, null, ChosenKind.REMOVED)
        assertEquals(1, s.events.size); val e = s.events.single()
        assertEquals("oliwa z oliwek", e.phraseKey); assertEquals(RiskCategory.FAT, e.risk); assertEquals(CorrectionContext.CHAT, e.context); assertEquals("OFF:900", e.chosenRef); assertEquals(now, e.timestampMs)
    }

    @Test fun `propozycja domyslnego - fraza poprawiona co najmniej 2 razy na ten sam produkt`() = runBlocking {
        val s = MemStore(); s.events += ev("mleko 2%", ref = "OFF:7", name = "Mleko 2% Łaciate"); s.events += ev("mleko 2%", ref = "OFF:7", name = "Mleko 2% Łaciate")
        s.events += ev("jajka", ref = "USDA:1"); s.events += ev("jajka", ref = "USDA:2")            // dwa RÓŻNE produkty — bez propozycji
        s.events += ev("cebula", ref = "USDA:3")                                                   // tylko raz
        val sug = svc(s).suggestions(emptySet())
        assertEquals(listOf("mleko 2%"), sug.map { it.phrase }); assertEquals("OFF:7", sug.single().productRef); assertEquals(2, sug.single().count); assertFalse(sug.single().highImpact)
        assertTrue("istniejący domyślny nie jest proponowany ponownie", svc(s).suggestions(setOf("mleko 2%")).isEmpty())
    }

    @Test fun `usuniecia i pominiecia nie tworza propozycji domyslnego`() = runBlocking {
        val s = MemStore(); repeat(3) { s.events += ev("cebula", kind = ChosenKind.REMOVED, ref = null) }; repeat(3) { s.events += ev("pory", kind = ChosenKind.SKIPPED, ref = null) }
        assertTrue(svc(s).suggestions(emptySet()).isEmpty())
    }

    @Test fun `propozycja dla skladnika o duzym wplywie jest oznaczona`() = runBlocking {
        val s = MemStore(); repeat(2) { s.events += ev("olej", ref = "OFF:11", name = "Olej rzepakowy") }
        assertTrue(svc(s).suggestions(emptySet()).single().highImpact)
    }

    private class MemChoices : ChoiceStore {
        val m = linkedMapOf<String, RememberedChoice>()
        override fun all() = m.values.toList(); override fun put(choice: RememberedChoice) { m[choice.phraseKey] = choice }; override fun remove(phraseKey: String) { m.remove(phraseKey) }; override fun clear() { m.clear() }
    }

    @Test fun `domyslny dla oleju, maslo, sera, maki i cukru tylko po jawnej decyzji`() {
        val mem = ChoiceMemory(MemChoices()) { it.trim().lowercase() }
        for (p in listOf("olej", "masło", "ser żółty", "mąka", "cukier")) { assertFalse(p, mem.remember(p, "OFF:1", "Produkt")); assertNull(p, mem.lookup(p)) }
        assertTrue(mem.remember("olej", "OFF:1", "Olej rzepakowy", explicit = true)); assertNotNull(mem.lookup("olej"))
        assertTrue("zwykły składnik zapisuje się bez dodatkowej decyzji", mem.remember("jajka", "USDA:1", "Jajka")); assertNotNull(mem.lookup("jajka"))
    }

    @Test fun `retencja 12 miesiecy usuwa stare zdarzenia i liczniki`() = runBlocking {
        val s = MemStore(); val svc = svc(s)
        s.events += ev("stare", ageDays = 400); s.events += ev("granica", ageDays = 364); s.events += ev("swieze", ageDays = 1)
        s.counters[day(now - 400 * day)] = 5; s.counters[day(now - 1 * day)] = 2
        assertEquals(1, svc.purgeOld()); assertEquals(listOf("swieze", "granica"), s.all().map { it.phraseKey }); assertEquals(setOf(day(now - day)), s.counters.keys)
    }

    @Test fun `kasowanie usuwa zdarzenia i liczniki`() = runBlocking {
        val s = MemStore(); val svc = svc(s); s.events += ev("a"); svc.confirmedUnchanged(3); svc.clearAll()
        assertTrue(s.events.isEmpty()); assertTrue(s.counters.isEmpty()); assertNull(svc.stats().changedShare30d)
    }

    @Test fun `eksport zawiera tylko pola dziennika - bez dzwieku i danych zdrowotnych`() = runBlocking {
        val s = MemStore(); s.events += ev("mleko 2%", name = "Mleko"); val json = JSONObject(svc(s).exportJson())
        assertEquals("bioos-dziennik-poprawek", json.getString("typ")); val z = json.getJSONArray("zdarzenia").getJSONObject(0)
        val allowed = setOf("czas", "kontekst", "fraza", "klucz", "status_pierwotny", "produkt_pierwotny_id", "produkt_pierwotny_zrodlo", "wynik", "produkt_wybrany_id", "produkt_wybrany_zrodlo", "produkt_wybrany_nazwa", "ryzyko")
        assertEquals(allowed, z.keys().asSequence().toSet())
    }

    @Test fun `rejestrator - bez uslugi nic nie robi, z usluga zapisuje asynchronicznie i polyka bledy`() {
        CorrectionRecorder.service = null; CorrectionRecorder.scope = null
        CorrectionRecorder.correction(CorrectionContext.CHAT, "a", OriginalStatus.SURE, null, null, ChosenKind.REMOVED)   // bez wyjątku
        val s = MemStore(); val scope = TestScope(UnconfinedTestDispatcher())
        CorrectionRecorder.service = svc(s); CorrectionRecorder.scope = scope
        CorrectionRecorder.correction(CorrectionContext.CHAT, "cebula", OriginalStatus.UNKNOWN, null, null, ChosenKind.REMOVED); CorrectionRecorder.confirmedUnchanged(4)
        assertEquals(1, s.events.size); assertEquals(4, s.counters.values.sum())
        var err: Throwable? = null; CorrectionRecorder.onError = { err = it }
        CorrectionRecorder.service = CorrectionLogService(object : CorrectionStore by s { override suspend fun add(e: CorrectionEvent) { error("awaria magazynu") } })
        CorrectionRecorder.correction(CorrectionContext.CHAT, "x", OriginalStatus.SURE, null, null, ChosenKind.REMOVED)
        assertNotNull("błąd dziennika nie psuje działania, trafia do logu", err)
        CorrectionRecorder.service = null; CorrectionRecorder.scope = null; CorrectionRecorder.onError = {}
    }
}
