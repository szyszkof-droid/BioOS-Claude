package com.bioos.data.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaNameMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarterImportTest {
    private class FakeStore : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var nextId = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = nextId++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private fun res(name: String) = checkNotNull(javaClass.getResourceAsStream("/fdc/$name")) { name }.bufferedReader().readLines()

    private val fixture = FdcSource {
        Result.success(object : FdcFiles {
            override fun foodLines() = res("food.csv").asSequence()
            override fun nutrientLines() = res("food_nutrient.csv").asSequence()
            override fun portionLines() = res("food_portion.csv").asSequence()
            override fun close() {}
        })
    }

    @Test fun `import dodaje produkty USDA i raportuje liczby`() = runBlocking {
        val store = FakeStore()
        val r = StarterImportService(store, fixture).import() as ImportResult.Done
        assertEquals(UsdaNameMap.rules.size, r.outcome.added); assertEquals(0, r.outcome.updated)
        assertTrue(store.rows.values.all { it.source == ProductSource.USDA })
    }

    @Test fun `ponowny import aktualizuje produkty USDA, zachowuje wage sztuki i nie dubluje`() = runBlocking {
        val store = FakeStore(); val svc = StarterImportService(store, fixture)
        svc.import()
        val egg = store.rows.values.first { it.name.startsWith("Jajko") }
        store.update(egg.copy(pieceWeightG = 55.0, pieceWeightDefault = false, nutrients = egg.nutrients.copy(kcal = 1.0)), 0)
        val r = svc.import() as ImportResult.Done
        assertEquals(0, r.outcome.added); assertEquals(UsdaNameMap.rules.size, r.outcome.updated)
        assertEquals(UsdaNameMap.rules.size, store.rows.size)
        val after = store.rows[egg.id]!!
        assertEquals(55.0, after.pieceWeightG!!, 0.0); assertTrue("liczby wróciły do wartości ze źródła", after.nutrients.kcal > 50)
    }

    @Test fun `jajko nie wymaga pytania o wage - domyslna waga sztuki z USDA, reczna waga uzytkownika zostaje po aktualizacji`() = runBlocking {
        val store = FakeStore(); val svc = StarterImportService(store, fixture)
        svc.import()
        val egg = store.rows.values.first { it.name.startsWith("Jajko kurze, całe, surowe") }
        assertEquals(50.0, egg.pieceWeightG!!, 0.0); assertTrue(egg.pieceWeightDefault)
        store.update(egg.copy(pieceWeightG = 58.0, pieceWeightDefault = false), 0)     // użytkownik ustawił własną
        val banana = store.rows.values.first { it.name.startsWith("Banan") }
        store.update(banana.copy(pieceWeightG = 1.0, pieceWeightDefault = true), 0)    // stara domyślna zostaje odświeżona
        svc.import()
        assertEquals(58.0, store.rows[egg.id]!!.pieceWeightG!!, 0.0); assertFalse(store.rows[egg.id]!!.pieceWeightDefault)
        assertEquals(118.0, store.rows[banana.id]!!.pieceWeightG!!, 0.0); assertTrue(store.rows[banana.id]!!.pieceWeightDefault)
    }

    @Test fun `import nie rusza produktow wlasnych, z etykiety i z OFF - nawet o tej samej nazwie`() = runBlocking {
        val store = FakeStore()
        val n = Nutrients100(1.0, 1.0, 1.0, 1.0)
        val mine = listOf(
            ProductData(0, "Serek wiejski 2% tłuszczu", null, null, emptyList(), n, ProductSource.OWN),
            ProductData(0, "Masło solone", null, "4006381333931", emptyList(), n, ProductSource.OFF, confirmed = false),
            ProductData(0, "Miód", null, null, emptyList(), n, ProductSource.LABEL)
        ).map { it.copy(id = store.insert(it, 0)) }
        StarterImportService(store, fixture).import()
        StarterImportService(store, fixture).import()
        mine.forEach { assertEquals(it, store.rows[it.id]) }
        assertEquals(mine.size + UsdaNameMap.rules.size, store.rows.size)
    }

    @Test fun `brak sieci lub zly plik - komunikat i zero zmian w bazie`() = runBlocking {
        val store = FakeStore()
        val down = StarterImportService(store, { Result.failure(java.io.IOException("timeout")) }).import()
        assertTrue(down is ImportResult.Failed && "timeout" in down.message && "Nic nie zostało" in down.message)
        val bad = FdcSource { Result.success(object : FdcFiles {
            override fun foodLines() = sequenceOf("a,b", "1,2")
            override fun nutrientLines() = sequenceOf("x,y")
            override fun close() {}
        }) }
        assertTrue(StarterImportService(store, bad).import() is ImportResult.Failed)
        assertTrue(store.rows.isEmpty())
    }
}
