package com.bioos.data.products

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.ImportDelta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Aktualizuj” polską bazę: wynik z bilansem zmian (nowe / zmienione / bez zmian / usunięte), ten sam plik, niewłaściwy plik, brak dostępu — z powodem. */
class CommunityUpdateTest {
    private class Store : CommunityStore {
        var items = listOf<CommunityProduct>(); var at: Long? = null; val meta = HashMap<String, String>()
        override suspend fun count() = items.size
        override suspend fun importedAtMs() = at
        override suspend fun candidates(queryTerms: List<String>, limit: Int) = emptyList<CommunityProduct>()
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) { items = products.toList(); at = nowMs }
        override suspend fun fingerprints() = items.associate { it.code to ImportDelta.fingerprint(it) }
        override suspend fun meta(key: String) = meta[key]
        override suspend fun setMeta(key: String, value: String) { meta[key] = value }
    }

    private val header = "code\tproduct_name\tbrands\tcountries_tags\tenergy-kcal_100g\tproteins_100g\tfat_100g\tcarbohydrates_100g\tfiber_100g\tsugars_100g\tsalt_100g\tsodium_100g"
    private fun row(code: String, name: String, kcal: Int, country: String = "en:poland") = "$code\t$name\tMarka\t$country\t$kcal\t0\t${"%.2f".format(java.util.Locale.US, kcal / 18.0)}\t${"%.2f".format(java.util.Locale.US, kcal / 8.0)}\t1\t2\t0.5\t0.2"   // makro spójne z kcal (4B+4W+9T), bo import odrzuca niespójne
    private fun file(vararg rows: String) = (listOf(header) + rows).joinToString("\n")

    private val a = "4006381333931"; private val b = "5901234123457"; private val c = "5000159484695"; private val d = "8000500310427"

    private class Rig(val store: Store = Store()) {
        var files = mutableMapOf<String, String?>()
        val service = CommunityImportService(store, CoroutineScope(Job() + Dispatchers.Unconfined), { uri -> files[uri]?.byteInputStream() }, displayName = { "off_pl.tsv.gz" })
        suspend fun await(): CommunityImportState = withTimeout(10_000) {
            while (true) { val s = service.state.value; if (s is CommunityImportState.Done || s is CommunityImportState.Failed) return@withTimeout s; delay(10) }
            @Suppress("UNREACHABLE_CODE") service.state.value
        }
        suspend fun import(uri: String): CommunityImportState { service.importFromUri(uri); return await() }
        suspend fun updateAndAwait(): CommunityImportState {
            val r = service.update(); assertTrue(r.toString(), r is CommunityImportService.UpdateStart.Started); return await()
        }
        fun reset() { service.cancel() }
    }

    @Test fun `pierwszy import i aktualizacja nowym plikiem - bilans nowych zmienionych bez zmian i usunietych, zmiana liczby produktow`() = runBlocking {
        val r = Rig(); val uri = "content://plik/off_pl"
        r.files[uri] = file(row(a, "Serek A", 100), row(b, "Serek B", 110))
        val first = r.import(uri) as CommunityImportState.Done
        assertTrue(first.message, first.message.startsWith("Zaimportowano z pliku „off_pl.tsv.gz”") && first.message.contains("2 produktów"))
        assertEquals(2, r.store.count()); assertEquals("off_pl.tsv.gz", r.store.meta["sourceLabel"]); assertEquals(uri, r.store.meta["sourceUri"])

        // plik nadpisany nowszą wersją: A zmieniony (kcal), B usunięty, C i D nowe
        r.files[uri] = file(row(a, "Serek A", 105), row(c, "Jogurt C", 60), row(d, "Ser D", 300))
        r.reset()
        val updated = r.updateAndAwait() as CommunityImportState.Done
        assertTrue(updated.message, updated.message.contains("nowych 2, zmienionych 1, bez zmian 0, usuniętych 1") && updated.message.contains("Razem 3 produktów"))
        assertEquals(3, r.store.count()); assertEquals(updated.message, r.service.lastResult.value)
        assertEquals(105.0, r.store.items.first { it.code == a }.kcal, 0.0)
    }

    @Test fun `ten sam plik - bez zmian z wyjasnieniem, baza nietknieta`() = runBlocking {
        val r = Rig(); val uri = "content://plik/off_pl"
        r.files[uri] = file(row(a, "Serek A", 100))
        r.import(uri); r.reset()
        val atBefore = r.store.at
        val again = r.updateAndAwait() as CommunityImportState.Done
        assertTrue(again.message, again.message.startsWith("Bez zmian: plik „off_pl.tsv.gz” jest taki sam"))
        assertEquals("nie zapisywano ponownie", atBefore, r.store.at)
    }

    @Test fun `niewlasciwy plik i plik bez polskich produktow - niepowodzenie z przyczyna, stare dane zostaja`() = runBlocking {
        val r = Rig(); val uri = "content://plik/off_pl"
        r.files[uri] = file(row(a, "Serek A", 100), row(b, "Serek B", 110))
        r.import(uri); r.reset()
        r.files["content://inny"] = "kolumna1\tkolumna2\nx\ty"
        val wrong = r.import("content://inny") as CommunityImportState.Failed
        assertTrue(wrong.message, wrong.message.contains("To nie jest eksport Open Food Facts") && wrong.message.contains("off_pl.tsv.gz") && wrong.message.contains("Poprzednie dane zostały bez zmian"))
        r.reset()
        r.files["content://obcy"] = file(row(c, "Obcy", 100, country = "en:germany"))
        val none = r.import("content://obcy") as CommunityImportState.Failed
        assertTrue(none.message, none.message.contains("nie ma żadnego poprawnego produktu z Polski"))
        assertEquals("dane po nieudanych próbach bez zmian", 2, r.store.count())
    }

    @Test fun `brak dostepu do poprzedniego pliku albo brak zapamietanego zrodla - prosba o wskazanie pliku z powodem`() = runBlocking {
        val r = Rig(); val uri = "content://plik/off_pl"
        val none = r.service.update() as CommunityImportService.UpdateStart.NeedsFile
        assertTrue(none.reason, none.reason.contains("nie pamięta"))
        r.files[uri] = file(row(a, "Serek A", 100))
        r.import(uri); r.reset()
        r.files[uri] = null                                                       // plik usunięty albo wygasł dostęp
        val gone = r.service.update() as CommunityImportService.UpdateStart.NeedsFile
        assertTrue(gone.reason, gone.reason.contains("niedostępny"))
        assertNotNull(CommunityImportService.HOW_TO_PREPARE); assertTrue(CommunityImportService.HOW_TO_PREPARE.contains("tools/build_off_pl.py"))
    }

    @Test fun `bilans zmian - rozbicie kodow miedzy dwoma zestawami`() {
        val p = { code: String, kcal: Int -> ImportDelta.fingerprint(CommunityProduct(code, "x", null, kcal.toDouble(), 1.0, 1.0, 1.0, null, null, null, null)) }
        val d1 = ImportDelta.between(mapOf("1" to p("1", 10), "2" to p("2", 20), "3" to p("3", 30)), mapOf("1" to p("1", 10), "2" to p("2", 21), "4" to p("4", 40)))
        assertEquals(ImportDelta(added = 1, changed = 1, unchanged = 1, removed = 1), d1); assertEquals(3, d1.total)
        assertEquals("nowych 1, zmienionych 1, bez zmian 1, usuniętych 1", d1.text())
    }
}
