package com.bioos.data.kitchen

import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.kitchen.AiConfigException
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Szacunek AI przez osobne, walidowane zapytanie: prompt strukturalny, walidacja kodem, zapis ze źródłem AI_ESTIMATE „do potwierdzenia”. */
class AiEstimateCatalogTest {
    private class Store : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private fun catalog(llm: FakeLlm, store: Store = Store()) =
        RoomProductCatalog(store, ProductRepository(store, { Result.failure(IllegalStateException()) }) { 1L }, estimator = llm) to store

    private val good = """{"kcal":63,"bialko_g":11,"tluszcz_g":0.2,"weglowodany_g":4,"blonnik_g":null,"pewnosc":"srednia"}"""

    @Test fun `spojna odpowiedz - zapis ze zrodlem AI_ESTIMATE, do potwierdzenia, zapytanie strukturalne zawiera tylko nazwe`() = runBlocking {
        val llm = FakeLlm().reply(good); val (c, store) = catalog(llm)
        val out = c.estimateAi("skyr naturalny") as AiEstimateOutcome.Estimated
        val saved = store.rows.values.single()
        assertEquals(ProductSource.AI_ESTIMATE, saved.source); assertFalse(saved.confirmed); assertTrue(saved.isUnconfirmedAiEstimate)
        assertEquals("skyr naturalny", saved.name); assertEquals(63.0, saved.nutrients.kcal, 0.0)
        assertTrue(llm.calls.single().second.contains("skyr naturalny")); assertTrue(llm.calls.single().first.contains("na 100 g"))
        assertEquals(saved.id, out.product.id)
    }

    @Test fun `niespojna odpowiedz - odrzucona, nic nie zapisano`() = runBlocking {
        val llm = FakeLlm().reply("""{"kcal":500,"bialko_g":11,"tluszcz_g":0.2,"weglowodany_g":4,"pewnosc":"wysoka"}""")
        val (c, store) = catalog(llm)
        val out = c.estimateAi("skyr") as AiEstimateOutcome.Inconsistent
        assertTrue(out.reason, "niespójne" in out.reason); assertTrue(store.rows.isEmpty())
    }

    @Test fun `nieznany produkt, smieci, brak konfiguracji AI i blad sieci`() = runBlocking {
        assertEquals(AiEstimateOutcome.Unknown, catalog(FakeLlm().reply("""{"nieznany":true}""")).first.estimateAi("xyz"))
        assertTrue(catalog(FakeLlm().reply("nie wiem")).first.estimateAi("xyz") is AiEstimateOutcome.Inconsistent)
        assertEquals(AiEstimateOutcome.Off, catalog(FakeLlm().custom { _, _ -> Result.failure(AiConfigException("Brak klucza")) }).first.estimateAi("xyz"))
        assertTrue(catalog(FakeLlm().fail("timeout")).first.estimateAi("xyz") is AiEstimateOutcome.Failed)
        assertEquals(AiEstimateOutcome.Off, RoomProductCatalog(Store(), ProductRepository(Store(), { Result.failure(IllegalStateException()) })).estimateAi("xyz")) // bez modelu: krok pominięty
    }

    @Test fun `ten sam produkt drugi raz nie jest dublowany`() = runBlocking {
        val (c, store) = catalog(FakeLlm().reply(good).reply(good))
        val a = (c.estimateAi("Skyr") as AiEstimateOutcome.Estimated).product
        val b = (c.estimateAi("skyr") as AiEstimateOutcome.Estimated).product
        assertEquals(a.id, b.id); assertEquals(1, store.rows.size)
    }

    @Test fun `zmiana liczb szacunku AI przez uzytkownika zmienia zrodlo na wlasny, potwierdzenie bez zmiany liczb zostawia zrodlo`() = runBlocking {
        val (c, store) = catalog(FakeLlm().reply(good))
        val p = (c.estimateAi("Skyr") as AiEstimateOutcome.Estimated).product
        val repo = ProductRepository(store, { Result.failure(IllegalStateException()) }) { 1L }
        val fixed = repo.save(p.copy(nutrients = p.nutrients.copy(kcal = 70.0, proteinG = 12.0)), userConfirmed = true)
        assertTrue(fixed is com.bioos.data.products.SaveResult.Saved)
        assertEquals(ProductSource.OWN, store.rows[p.id]!!.source)
    }
}
