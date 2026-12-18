package com.bioos.data.products

import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsageStat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase19PickerRecentProductsTest {

    private class UsageCatalog(
        private val products: List<ProductData>,
        private val usage: Map<Long, UsageStat>
    ) : ProductCatalog {
        override suspend fun all(): List<ProductData> = products
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            Result.failure(UnsupportedOperationException())
        override suspend fun usageForDictation(): Map<Long, UsageStat> = usage
    }

    private fun prod(id: Long, name: String, brand: String? = null) = ProductData(
        id = id,
        name = name,
        brand = brand,
        nutrients = Nutrients100(100.0, 10.0, 3.0, 8.0),
        source = ProductSource.OWN
    )

    @Test fun `otwarcie pustej wyszukiwarki laduje ostatnio uzywane od najnowszego bez modyfikacji hits`() = runBlocking {
        val banana = prod(1L, "Banan")
        val egg = prod(2L, "Jajko kurze")
        val serek = prod(3L, "Serek wiejski", "Piątnica")
        val unused = prod(4L, "Nie używany produkt")

        val cat = UsageCatalog(
            products = listOf(banana, egg, serek, unused),
            usage = mapOf(
                1L to UsageStat(count = 5, lastMs = 1_000L),
                2L to UsageStat(count = 1, lastMs = 3_000L),
                3L to UsageStat(count = 2, lastMs = 2_000L)
            )
        )
        val ctrl = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))

        ctrl.open("Szukaj produktu", "")
        assertTrue(ctrl.state.value.hits.isEmpty())
        assertEquals(
            listOf("Jajko kurze", "Serek wiejski", "Banan"),
            ctrl.state.value.recentHits.map { it.product.name }
        )

        // Wpisanie zapytania i wyczyszczenie pola zachowuje listę ostatnio używanych
        ctrl.setQuery("banan")
        ctrl.runSearch("banan")
        assertEquals(listOf("Banan"), ctrl.state.value.hits.map { it.product.name })
        ctrl.setQuery("")
        assertTrue(ctrl.state.value.hits.isEmpty())
        assertEquals(3, ctrl.state.value.recentHits.size)

        // Zamknięcie czyści recentHits
        ctrl.close()
        assertTrue(ctrl.state.value.recentHits.isEmpty())
    }

    @Test fun `ostatnio uzywane respektuje wykluczenia z profilu i limit 15 pozycji`() = runBlocking {
        val products = (1L..20L).map { id ->
            if (id == 19L) prod(id, "Orzechy włoskie") else prod(id, "Produkt $id")
        }
        val usage = (1L..20L).associateWith { id -> UsageStat(count = 1, lastMs = id * 1_000L) }
        val cat = UsageCatalog(products, usage)
        val ctrl = ProductPickerController(
            cat,
            CoroutineScope(Dispatchers.Unconfined),
            exclusions = { listOf(FoodExclusion("alergia", "orzechy")) }
        )

        ctrl.open("Szukaj produktu", "")
        val recent = ctrl.state.value.recentHits
        assertEquals(ProductPickerController.RECENT_LIMIT, recent.size)
        assertTrue(recent.none { it.product.name.contains("Orzechy") })
        assertEquals(20L, recent.first().product.id)
        assertEquals(18L, recent[1].product.id)
    }

    @Test fun `remis czasu uzycia rozstrzyga liczba uzyc malejaco`() = runBlocking {
        val p1 = prod(1L, "Mleko 2%")
        val p2 = prod(2L, "Jogurt naturalny")
        val cat = UsageCatalog(
            products = listOf(p1, p2),
            usage = mapOf(
                1L to UsageStat(count = 2, lastMs = 5_000L),
                2L to UsageStat(count = 7, lastMs = 5_000L)
            )
        )
        val ctrl = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))

        ctrl.open("Szukaj produktu", "")
        assertEquals(listOf("Jogurt naturalny", "Mleko 2%"), ctrl.state.value.recentHits.map { it.product.name })
    }
}
