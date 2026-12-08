package com.bioos.data.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductRepositoryTest {

    private class FakeStore : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        var nextId = 1L
        private val flow = MutableStateFlow<List<ProductData>>(emptyList())
        override fun observeAll(): Flow<List<ProductData>> = flow
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = nextId++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private class FakeOff(var result: Result<String>) : OffSource {
        var calls = 0
        override suspend fun fetch(barcode: String): Result<String> { calls++; return result }
    }

    private val goodJson = """{"status":1,"product":{"product_name":"Serek wiejski","brands":"Piątnica","nutriments":{"energy-kcal_100g":98,"proteins_100g":11,"fat_100g":4,"carbohydrates_100g":3.5}}}"""
    private val ean = "4006381333931"

    private fun draft(id: Long = 0, name: String = "Mój serek", barcode: String? = null, source: String = ProductSource.OWN, kcal: Double = 98.0) =
        ProductData(id, name, null, barcode, emptyList(), Nutrients100(kcal, 11.0, 4.0, 3.5), source)

    private fun repo(store: FakeStore = FakeStore(), off: FakeOff = FakeOff(Result.success(goodJson))) = Triple(ProductRepository(store, off) { 1000L }, store, off)

    @Test fun poprawienieLiterowkiPozostawiaSzacunekAiBezPotwierdzenia() = runBlocking {
        val (repo, store, _) = repo()
        val p = draft(name = "twaro", source = ProductSource.AI_ESTIMATE).copy(confirmed = false)
        val id = store.insert(p, 0)
        assertTrue(repo.rename(id, "Twaróg") is SaveResult.Saved)
        assertEquals(p.copy(id = id, name = "Twaróg"), store.get(id))
        assertTrue(repo.rename(id, " ") is SaveResult.Rejected)
        assertEquals("Twaróg", store.get(id)?.name)
    }

    @Test fun `bez potwierdzenia uzytkownika nic nie jest zapisywane`() = runBlocking {
        val (r, store, _) = repo()
        val res = r.save(draft(), userConfirmed = false)
        assertTrue(res is SaveResult.Rejected)
        assertTrue(store.rows.isEmpty())
    }

    @Test fun `zapis po potwierdzeniu - dane oczyszczone, zawsze potwierdzone`() = runBlocking {
        val (r, store, _) = repo()
        val res = r.save(draft(name = "  Mój serek ", barcode = "4006 3813 33931").copy(aliases = listOf(" ser ", "ser", "")), true) as SaveResult.Saved
        val p = store.rows[res.id]!!
        assertEquals("Mój serek", p.name); assertEquals(ean, p.barcode); assertEquals(listOf("ser"), p.aliases); assertTrue(p.confirmed)
    }

    @Test fun `bledy walidacji blokuja zapis, ostrzezenia nie`() = runBlocking {
        val (r, store, _) = repo()
        assertTrue(r.save(draft(name = "A"), true) is SaveResult.Rejected)
        assertTrue(r.save(draft(barcode = "123"), true) is SaveResult.Rejected)
        val warn = r.save(draft(kcal = 500.0), true) as SaveResult.Saved // makro dają ~94 kcal
        assertTrue(warn.warnings.isNotEmpty())
        assertEquals(1, store.rows.size)
    }

    @Test fun `duplikat kodu kreskowego odrzucony, edycja tego samego produktu dozwolona`() = runBlocking {
        val (r, store, _) = repo()
        val id = (r.save(draft(barcode = ean), true) as SaveResult.Saved).id
        assertTrue(r.save(draft(name = "Inny", barcode = ean), true) is SaveResult.Rejected)
        assertTrue(r.save(draft(id = id, name = "Zmieniony", barcode = ean), true) is SaveResult.Saved)
        assertEquals("Zmieniony", store.rows[id]!!.name)
    }

    @Test fun `zmiana liczb produktu z OFF zmienia zrodlo na wlasny, sama nazwa nie`() = runBlocking {
        val (r, store, off) = repo()
        val fetched = (r.lookupBarcode(ean) as LookupResult.Fetched).product
        assertEquals(ProductSource.OFF, fetched.source); assertFalse(fetched.confirmed)
        r.save(fetched.copy(name = "Serek wiejski ŁAT"), true)
        assertEquals(ProductSource.OFF, store.rows[fetched.id]!!.source)
        r.save(store.rows[fetched.id]!!.copy(nutrients = fetched.nutrients.copy(kcal = 105.0)), true)
        assertEquals(ProductSource.OWN, store.rows[fetched.id]!!.source)
        assertEquals(1, off.calls)
    }

    @Test fun `lookup - najpierw lokalnie (offline), siec tylko gdy brak`() = runBlocking {
        val (r, _, off) = repo()
        assertTrue(r.lookupBarcode(ean) is LookupResult.Fetched)
        off.result = Result.failure(java.io.IOException("brak sieci"))
        assertTrue(r.lookupBarcode(ean) is LookupResult.Local) // z bufora, bez sieci
        assertEquals(1, off.calls)
    }

    @Test fun `lookup - brak sieci i brak w buforze daje jasny komunikat`() = runBlocking {
        val (r, store, _) = repo(off = FakeOff(Result.failure(java.io.IOException("timeout"))))
        val res = r.lookupBarcode(ean) as LookupResult.Failed
        assertTrue("Brak połączenia" in res.message)
        assertTrue(store.rows.isEmpty())
    }

    @Test fun `lookup - zly kod nie wywoluje sieci, brak w OFF i niekompletne dane`() = runBlocking {
        val off = FakeOff(Result.success("""{"status":0}"""))
        val (r, store, _) = repo(off = off)
        assertTrue(r.lookupBarcode("123") is LookupResult.Failed); assertEquals(0, off.calls)
        assertTrue(r.lookupBarcode(ean) is LookupResult.NotFound)
        off.result = Result.success("""{"status":1,"product":{"product_name":"Cos","nutriments":{"energy-kcal_100g":100}}}""")
        assertTrue(r.lookupBarcode(ean) is LookupResult.Incomplete)
        assertTrue(store.rows.isEmpty()) // nic niekompletnego nie trafia do bazy
    }

    @Test fun `potwierdzenie produktu z OFF i usuwanie`() = runBlocking {
        val (r, store, _) = repo()
        val id = (r.lookupBarcode(ean) as LookupResult.Fetched).product.id
        assertTrue(r.confirmOff(id)); assertTrue(store.rows[id]!!.confirmed)
        assertFalse(r.confirmOff(999))
        r.delete(id); assertNull(store.rows[id])
    }

    @Test fun `waga sztuki - zapis przy produkcie nie zmienia liczb ani zrodla, zle wartosci odrzucone`() = runBlocking {
        val (r, store, _) = repo()
        val id = (r.save(draft(name = "Jajko"), true) as SaveResult.Saved).id
        val before = store.rows[id]!!
        assertTrue(r.setPieceWeight(id, 55.0).isSuccess)
        assertEquals(55.0, store.rows[id]!!.pieceWeightG!!, 0.0)
        assertEquals(before.nutrients, store.rows[id]!!.nutrients); assertEquals(before.source, store.rows[id]!!.source)
        assertTrue(r.setPieceWeight(id, 0.0).isFailure)
        assertTrue(r.setPieceWeight(id, -5.0).isFailure)
        assertTrue(r.setPieceWeight(id, 2000.1).isFailure)
        assertTrue(r.setPieceWeight(id, 2000.0).isSuccess) // granica włącznie
        assertTrue(r.setPieceWeight(999, 10.0).isFailure)
    }

    @Test fun `zapis produktu z zla waga sztuki jest odrzucony`() = runBlocking {
        val (r, store, _) = repo()
        assertTrue(r.save(draft().copy(pieceWeightG = -1.0), true) is SaveResult.Rejected)
        assertTrue(store.rows.isEmpty())
    }
}
