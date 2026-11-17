package com.bioos.data.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductLookupSource
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.RateLimiter
import com.bioos.domain.products.SourceOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchTest {
    private fun prod(name: String, code: String, brand: String? = null) =
        ProductData(0, name, brand, code, emptyList(), Nutrients100(98.0, 11.0, 4.0, 3.5), ProductSource.OFF, confirmed = false)

    private class FakeSource(override val id: String, var outcome: SourceOutcome) : ProductLookupSource {
        override val attribution = "Dane: $id"
        val queries = mutableListOf<String>()
        override suspend fun search(query: String, limit: Int): SourceOutcome { queries += query; return outcome }
    }

    private val hit = prod("Cottage cheese", "4006381333931", "Hochland")

    // ---------- przełącznik ----------
    @Test fun `przelacznik niezapytany lub wylaczony - nic nie jest wysylane`() = runBlocking {
        val src = FakeSource("a", SourceOutcome.Hits(listOf(hit)))
        assertEquals(OnlineResult.NotAsked, ProductSearchService(listOf(src), MemoryOnlineSearchPrefs(null)).search("cottage"))
        assertEquals(OnlineResult.Disabled, ProductSearchService(listOf(src), MemoryOnlineSearchPrefs(false)).search("cottage"))
        assertTrue("zadne zapytanie nie wyszlo", src.queries.isEmpty())
    }

    @Test fun `wlaczenie przelacznika odblokowuje szukanie`() = runBlocking {
        val prefs = MemoryOnlineSearchPrefs(null)
        val s = ProductSearchService(listOf(FakeSource("a", SourceOutcome.Hits(listOf(hit)))), prefs)
        prefs.set(true)
        assertTrue(s.search("cottage") is OnlineResult.Hits)
        s.setEnabled(false)
        assertEquals(OnlineResult.Disabled, s.search("cottage"))
    }

    // ---------- kolejność źródeł ----------
    @Test fun `pierwsze zrodlo z trafieniem konczy szukanie`() = runBlocking {
        val a = FakeSource("a", SourceOutcome.Hits(listOf(hit))); val b = FakeSource("b", SourceOutcome.Hits(listOf(prod("Inny", "5901234123457"))))
        val r = ProductSearchService(listOf(a, b), MemoryOnlineSearchPrefs(true)).search("cottage") as OnlineResult.Hits
        assertEquals(listOf("Cottage cheese"), r.products.map { it.name }); assertEquals("Dane: a", r.attribution)
        assertTrue(b.queries.isEmpty())
    }

    @Test fun `puste pierwsze zrodlo - pytamy kolejne`() = runBlocking {
        val a = FakeSource("a", SourceOutcome.Hits(emptyList())); val b = FakeSource("b", SourceOutcome.Hits(listOf(hit)))
        val r = ProductSearchService(listOf(a, b), MemoryOnlineSearchPrefs(true)).search("cottage")
        assertTrue(r is OnlineResult.Hits); assertEquals(1, b.queries.size)
    }

    @Test fun `brak wynikow to NoHits z atrybucja, a nie blad`() = runBlocking {
        val r = ProductSearchService(listOf(FakeSource("a", SourceOutcome.Hits(emptyList()))), MemoryOnlineSearchPrefs(true)).search("qwertyuiop")
        assertEquals(OnlineResult.NoHits("Dane: a"), r)
    }

    // ---------- bufor ----------
    @Test fun `ten sam wyraz drugi raz idzie z bufora, po uplywie TTL znow do zrodla`() = runBlocking {
        var now = 0L
        val src = FakeSource("a", SourceOutcome.Hits(listOf(hit)))
        val s = ProductSearchService(listOf(src), MemoryOnlineSearchPrefs(true), clock = { now }, ttlMs = 1000)
        assertFalse((s.search("Cottage") as OnlineResult.Hits).fromCache)
        now = 500
        assertTrue((s.search("  cottage ") as OnlineResult.Hits).fromCache)
        assertEquals(1, src.queries.size)
        now = 1500
        assertFalse((s.search("cottage") as OnlineResult.Hits).fromCache)
        assertEquals(2, src.queries.size)
    }

    @Test fun `bledy i limity nie sa buforowane`() = runBlocking {
        val src = FakeSource("a", SourceOutcome.Unavailable("Brak sieci"))
        val s = ProductSearchService(listOf(src), MemoryOnlineSearchPrefs(true))
        assertEquals(OnlineResult.Failed("Brak sieci"), s.search("cottage"))
        src.outcome = SourceOutcome.RateLimited(30)
        assertEquals(OnlineResult.RateLimited(30), s.search("cottage"))
        src.outcome = SourceOutcome.Hits(listOf(hit))
        assertTrue(s.search("cottage") is OnlineResult.Hits)
    }

    @Test fun `za krotkie zapytanie nie idzie do zrodla`() = runBlocking {
        val src = FakeSource("a", SourceOutcome.Hits(listOf(hit)))
        assertTrue(ProductSearchService(listOf(src), MemoryOnlineSearchPrefs(true)).search(" a ") is OnlineResult.Failed)
        assertTrue(src.queries.isEmpty())
    }

    // ---------- Open Food Facts po nazwie ----------
    private fun offJson(vararg items: String) = "{\"count\":${items.size},\"products\":[${items.joinToString(",")}]}"
    private fun item(code: String, name: String, brand: String, country: String, kcal: Double? = 98.0): String {
        val k = if (kcal != null) "\"energy-kcal_100g\":$kcal," else ""
        return "{\"code\":\"$code\",\"product_name\":\"$name\",\"brands\":\"$brand\",\"countries_tags\":[\"$country\"]," +
            "\"nutriments\":{$k\"proteins_100g\":11,\"fat_100g\":4,\"carbohydrates_100g\":3.5}}"
    }

    @Test fun `OFF - produkty z Polski najpierw, niepelne odrzucone, dopasowanie nazwy wymagane`() = runBlocking {
        val json = offJson(
            item("4006381333931", "Cottage cheese", "Hochland", "en:germany"),
            item("5900820000011", "Serek cottage naturalny", "Piątnica", "en:poland"),
            item("5900820000028", "Cottage bez kcal", "X", "en:poland", kcal = null),
            item("5900820000035", "Czekolada mleczna", "Y", "en:poland")
        )
        val src = OffNameSource({ _, _ -> Result.success(json) }, RateLimiter(8, 60_000) { 0L })
        val r = src.search("cottage", 5) as SourceOutcome.Hits
        assertEquals(listOf("Serek cottage naturalny", "Cottage cheese"), r.products.map { it.name })
        assertTrue(r.products.all { it.source == ProductSource.OFF && !it.confirmed })
    }

    @Test fun `OFF - limit zapytan, potem komunikat z czasem oczekiwania, a nie wywolanie sieci`() = runBlocking {
        var now = 0L; var calls = 0
        val src = OffNameSource({ _, _ -> calls++; Result.success(offJson()) }, RateLimiter(2, 60_000) { now })
        repeat(2) { assertTrue(src.search("cottage", 5) is SourceOutcome.Hits) }
        val r = src.search("cottage", 5)
        assertTrue(r.toString(), r is SourceOutcome.RateLimited && r.retryAfterSec == 60)
        assertEquals(2, calls)
        now = 61_000
        assertTrue(src.search("cottage", 5) is SourceOutcome.Hits)
    }

    @Test fun `OFF - brak sieci i nieczytelna odpowiedz to Unavailable`() = runBlocking {
        val limiter = RateLimiter(8, 60_000) { 0L }
        val down = OffNameSource({ _, _ -> Result.failure(java.io.IOException("timeout")) }, limiter).search("cottage", 5)
        assertTrue(down is SourceOutcome.Unavailable && "timeout" in down.message)
        assertTrue(OffNameSource({ _, _ -> Result.success("<html>") }, limiter).search("cottage", 5) is SourceOutcome.Unavailable)
    }

    // ---------- zapis wybranego produktu: niepotwierdzony, bez nadpisywania ----------
    private class FakeStore : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var nextId = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = nextId++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private fun repo(store: FakeStore) = ProductRepository(store, { Result.failure(IllegalStateException()) }) { 5L }

    @Test fun `produkt z internetu trafia do bazy jako OFF i do potwierdzenia`() = runBlocking {
        val store = FakeStore()
        val r = repo(store).adoptOnline(hit.copy(confirmed = true, source = ProductSource.OWN, pieceWeightG = 50.0)) as AdoptResult.Added
        val saved = store.rows[r.product.id]!!
        assertEquals(ProductSource.OFF, saved.source); assertFalse(saved.confirmed); assertNull(saved.pieceWeightG)
    }

    @Test fun `adopcja nie nadpisuje wlasnego produktu o tym samym kodzie`() = runBlocking {
        val store = FakeStore()
        val mine = hit.copy(name = "Mój cottage", source = ProductSource.OWN, confirmed = true, nutrients = Nutrients100(120.0, 12.0, 6.0, 2.0))
        val id = store.insert(mine, 1L)
        val r = repo(store).adoptOnline(hit) as AdoptResult.Existing
        assertEquals(id, r.product.id)
        assertEquals(1, store.rows.size)
        assertEquals(mine.copy(id = id), store.rows[id])
    }

    @Test fun `niespojne dane z internetu sa odrzucone`() = runBlocking {
        val store = FakeStore()
        val bad = hit.copy(nutrients = Nutrients100(100.0, 90.0, 50.0, 40.0))
        assertTrue(repo(store).adoptOnline(bad) is AdoptResult.Rejected)
        assertTrue(store.rows.isEmpty())
    }
}
