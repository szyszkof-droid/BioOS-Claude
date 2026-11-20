package com.bioos.data.products

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Import zwartego assetu USDA (prawdziwy plik z assets) do magazynu: wsadowo, idempotentnie, z ukrytymi kategoriami nieogólnymi. */
class UsdaCatalogImporterTest {
    private class MemStore : UsdaStore {
        val data = LinkedHashMap<Long, UsdaRow>(); var batches = 0; var maxBatch = 0
        override suspend fun count() = data.size
        override suspend fun clear() { data.clear() }
        override suspend fun insert(batch: List<UsdaRow>) { batches++; maxBatch = maxOf(maxBatch, batch.size); batch.forEach { data[it.fdcId] = it } }
        override suspend fun rows(includeHidden: Boolean) = data.values.filter { includeHidden || !it.hidden }
    }
    private class MemFlag : RefreshFlag {
        private val done = HashSet<Int>()
        override fun done(version: Int) = version in done
        override fun markDone(version: Int) { done += version }
    }
    private class MemPrefs : UsdaPrefs {
        override val showNonGeneric = kotlinx.coroutines.flow.MutableStateFlow(false)
        override fun setShowNonGeneric(value: Boolean) { showNonGeneric.value = value }
    }
    private fun asset() = File("src/main/assets/usda_sr_legacy.tsv").inputStream()

    @Test fun `import wsadowy wstawia wszystkie pozycje i ustawia znacznik`() = runBlocking {
        val store = MemStore(); val flag = MemFlag()
        val st = UsdaCatalogImporter(store, ::asset, flag, batchSize = 500).importIfNeeded()
        assertEquals(7793, store.data.size); assertEquals(7793, st.rows); assertFalse(st.skipped)
        assertTrue("wsadowo: ${store.batches} partii", store.batches >= 16); assertTrue(store.maxBatch <= 500)
        assertTrue(flag.done(UsdaCatalogImporter.CURRENT))
        assertEquals(1012, store.data.values.count { it.hidden })
    }

    @Test fun `drugi import jest pominiety, a przerwany zostaje powtorzony`() = runBlocking {
        val store = MemStore(); val flag = MemFlag()
        UsdaCatalogImporter(store, ::asset, flag).importIfNeeded()
        val again = UsdaCatalogImporter(store, ::asset, flag).importIfNeeded()
        assertTrue(again.skipped); assertEquals(7793, again.rows)
        val store2 = MemStore(); store2.data[1L] = UsdaRow(1, 1, "x", false, "stary", "stary")
        UsdaCatalogImporter(store2, ::asset, MemFlag()).importIfNeeded()
        assertEquals(7793, store2.data.size); assertFalse(1L in store2.data)
    }

    @Test fun `katalog domyslnie ukrywa kategorie nieogolne, przelacznik je pokazuje`() = runBlocking {
        val store = MemStore(); UsdaCatalogImporter(store, ::asset, MemFlag()).importIfNeeded()
        val prefs = MemPrefs(); val cat = UsdaCatalog(store, prefs)
        val generic = cat.foods(); val all = cat.foods(includeHidden = true)
        assertEquals(6781, generic.size); assertEquals(7793, all.size)
        assertTrue(generic.all { it.generic }); assertTrue(all.any { !it.generic })
        prefs.setShowNonGeneric(true); assertEquals(7793, cat.foods().size)
        assertEquals(143.0, all.first { it.description == "Egg, whole, raw, fresh" }.kcal, 0.5)
    }

    @Test fun `uszkodzony asset to blad, nic nie jest oznaczone jako zrobione`() = runBlocking {
        val flag = MemFlag()
        val r = runCatching { UsdaCatalogImporter(MemStore(), { "to nie jest asset\n".byteInputStream() }, flag).importIfNeeded() }
        assertTrue(r.isFailure); assertFalse(flag.done(UsdaCatalogImporter.CURRENT))
    }
}
