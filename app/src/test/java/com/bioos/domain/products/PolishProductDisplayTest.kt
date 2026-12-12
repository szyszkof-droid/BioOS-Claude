package com.bioos.domain.products

import com.bioos.data.products.AdoptResult
import com.bioos.data.products.OffSource
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishProductDisplayTest {

    private class FakeStore : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        var nextId = 1L
        private val flow = MutableStateFlow<List<ProductData>>(emptyList())
        override fun observeAll(): Flow<List<ProductData>> = flow
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            val id = nextId++
            val saved = product.copy(id = id)
            rows[id] = saved
            flow.value = rows.values.toList()
            return id
        }
        override suspend fun update(product: ProductData, nowMs: Long) {
            rows[product.id] = product
            flow.value = rows.values.toList()
        }
        override suspend fun delete(id: Long) {
            rows.remove(id)
            flow.value = rows.values.toList()
        }
    }

    private val dummyOff = object : OffSource {
        override suspend fun fetch(barcode: String): Result<String> = Result.failure(IllegalStateException("offline"))
    }

    private val bananaCatalog = ProductData(
        id = 0L,
        name = "Bananas, raw",
        aliases = listOf("banan", "banany"),
        nutrients = Nutrients100(kcal = 89.0, proteinG = 1.1, fatG = 0.3, carbsG = 22.8),
        source = ProductSource.USDA,
        confirmed = true
    )

    private val oysterCatalog = ProductData(
        id = 0L,
        name = "Mushrooms, oyster, raw",
        aliases = listOf("boczniaki", "boczniak"),
        nutrients = Nutrients100(kcal = 33.0, proteinG = 3.3, fatG = 0.4, carbsG = 6.1),
        source = ProductSource.USDA,
        confirmed = true,
        polishLabel = PolishProductDisplay.labelFromDict("Mushrooms, oyster, raw", listOf("boczniaki"))
    )

    @Test fun `displayName polonizuje produkty referencyjne bez zmiany name`() {
        assertEquals("Bananas, raw", bananaCatalog.name)
        assertEquals("Banan, surowy", bananaCatalog.displayName)
        assertEquals("Mushrooms, oyster, raw", oysterCatalog.name)
        assertEquals("Boczniaki, surowe", oysterCatalog.displayName)
    }

    @Test fun `ProductSource label zwraca poprawne nazwy dla Matvaretabellen i CIQUAL`() {
        assertEquals("Matvaretabellen (Mattilsynet)", ProductSource.label(ProductSource.MATVARE))
        assertEquals("CIQUAL 2020 (ANSES)", ProductSource.label(ProductSource.CIQUAL))
    }

    @Test fun `produkty wlasne i OFF nie sa zmieniane przez PolishProductDisplay`() {
        val own = ProductData(
            id = 5L,
            name = "Bananas, raw",
            brand = "Moja",
            nutrients = Nutrients100(kcal = 90.0, proteinG = 1.0, fatG = 0.3, carbsG = 23.0),
            source = ProductSource.OWN
        )
        assertNull(PolishProductDisplay.resolvePolishName(own))
        assertEquals("Bananas, raw (Moja)", own.displayName)
    }

    @Test fun `labelFromDict wspiera slownik startowy, grupy do wyboru i fallback aliasu PL`() {
        assertEquals("Banan, surowy", PolishProductDisplay.labelFromDict("Bananas, raw", emptyList()))
        assertEquals("Boczniaki, surowe", PolishProductDisplay.labelFromDict("Mushrooms, oyster, raw", listOf("grzyby")))
        assertEquals("Jarmuż świeży", PolishProductDisplay.labelFromDict("Unknown ref food", listOf("jarmuż świeży")))
        assertNull(PolishProductDisplay.labelFromDict("Unknown ref food", emptyList()))
    }

    @Test fun `adoptCatalog zapisuje polska nazwe, zachowuje angielski alias i deduplikuje oba warianty`() = runBlocking {
        val store = FakeStore()
        val repo = ProductRepository(store, dummyOff) { 1000L }

        val first = repo.adoptCatalog(bananaCatalog)
        assertTrue(first is AdoptResult.Added)
        val saved = (first as AdoptResult.Added).product
        assertEquals("Banan, surowy", saved.name)
        assertTrue("Bananas, raw" in saved.aliases)
        assertEquals("Bananas, raw", UsdaSourceInfo.description(saved))

        // Ponowna adopcja tej samej pozycji katalogowej zwraca Existing bez duplikatu
        val second = repo.adoptCatalog(bananaCatalog)
        assertTrue(second is AdoptResult.Existing)
        assertEquals(saved.id, (second as AdoptResult.Existing).product.id)
        assertEquals(1, store.rows.size)

        // Pozycja spoza UsdaNameMap (z polishLabel): po adopcji nadal zwraca angielski opis w UsdaSourceInfo
        val adoptedOyster = repo.adoptCatalog(oysterCatalog) as AdoptResult.Added
        assertEquals("Boczniaki, surowe", adoptedOyster.product.name)
        assertTrue("Mushrooms, oyster, raw" in adoptedOyster.product.aliases)
        assertEquals("Mushrooms, oyster, raw", UsdaSourceInfo.description(adoptedOyster.product.copy(polishLabel = null)))
    }

    @Test fun `adoptCatalog nie tworzy duplikatu gdy stara baza ma juz angielska nazwe`() = runBlocking {
        val store = FakeStore()
        val repo = ProductRepository(store, dummyOff) { 1000L }
        val legacyId = store.insert(bananaCatalog, 500L)

        val res = repo.adoptCatalog(bananaCatalog)
        assertTrue(res is AdoptResult.Existing)
        assertEquals(legacyId, (res as AdoptResult.Existing).product.id)
        assertEquals(1, store.rows.size)
    }

    @Test fun `UsdaSourceInfo description dla starego rekordu USDA zwraca angielski opis a nie polski alias (E4)`() {
        val legacyBanana = ProductData(
            id = 42L,
            name = "Bananas, raw",
            aliases = listOf("banan", "banany", "banana", "bananas", "Banan, surowy"),
            nutrients = Nutrients100(kcal = 89.0, proteinG = 1.1, fatG = 0.3, carbsG = 22.8),
            source = ProductSource.USDA,
            confirmed = true
        )
        assertEquals("Banan, surowy", legacyBanana.displayName)
        assertEquals("Bananas, raw", UsdaSourceInfo.description(legacyBanana))
        assertTrue(UsdaSourceInfo.text(legacyBanana)!!.contains("„Bananas, raw”"))
    }

    @Test fun `dodatkowe popularne opisy USDA maja polskie nazwy wyswietlane`() {
        fun usda(name: String) = ProductData(0L, name, null, null, emptyList(), Nutrients100(100.0, 1.0, 1.0, 1.0), ProductSource.USDA, confirmed = true)
        assertEquals("Majonez klasyczny", usda("Salad dressing, mayonnaise, regular").displayName)
        assertEquals("Kapusta kiszona", usda("Sauerkraut, canned, solids and liquids").displayName)
        assertEquals("Pieprz czarny mielony", usda("Spices, pepper, black").displayName)
        assertEquals("Majeranek suszony", usda("Spices, marjoram, dried").displayName)
        assertEquals("Żelki owocowe", usda("Candies, gumdrops, starch jelly pieces").displayName)
    }
}
