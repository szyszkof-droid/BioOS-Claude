package com.bioos.data.products

import com.bioos.domain.micro.Micro
import com.bioos.domain.products.FdcImporter
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Foliany z USDA w DFE (nutrient 1190 „Folate, DFE”), nie suma (1177 „Folate, total”) — norma jest w DFE. Wartości w fikstury pochodzą z prawdziwego pliku SR Legacy 2018-04:
 * makaron ugotowany (wzbogacany kwasem foliowym): total 73 µg, DFE 119 µg. Brak DFE w pliku (nasiona chia) = brak wartości (null), nie zgadywanie z sumy.
 */
class UsdaFolateDfeTest {
    private fun res(name: String) = checkNotNull(javaClass.getResourceAsStream("/fdc/$name")) { name }.bufferedReader().readLines()
    private val built by lazy { FdcImporter.build(res("food.csv").asSequence(), res("food_nutrient.csv").asSequence(), portionLines = res("food_portion.csv").asSequence()) }

    @Test fun `foliany makaronu to DFE z pliku, a nie suma`() {
        val pasta = built.products.first { it.name == "Makaron ugotowany" }
        assertEquals(119.0, pasta.micro[Micro.FOLATE]!!.value!!, 1e-9)
    }

    @Test fun `produkt bez DFE w pliku nie dostaje folianow`() {
        val chia = built.products.first { it.name == "Nasiona chia" }
        assertNull(chia.micro[Micro.FOLATE])
    }

    @Test fun `pozostale produkty ze slownika maja foliany w DFE`() {
        val withFolate = built.products.count { it.micro[Micro.FOLATE]?.value != null }
        assertEquals("99 z 100 reguł ma DFE w pliku, chia nie", built.products.size - 1, withFolate)
    }

    @Test fun `witamina E zostaje alfa-tokoferolem z pliku - jest przyblizeniem mg alfa-TE`() {
        val v = built.products.mapNotNull { it.micro[Micro.VITAMIN_E]?.value }
        assertTrue(v.isNotEmpty() && v.all { it >= 0.0 })
        assertTrue(com.bioos.domain.products.UsdaNameMap.rules.isNotEmpty())
    }

    @Test fun `opis witaminy E w UI ma notke o wartosci przyblizonej, inne skladniki nie`() {
        val rows = com.bioos.domain.micro.MicroReport.today(
            listOf(com.bioos.domain.micro.LoggedMicros(emptyMap(), mapOf(Micro.VITAMIN_E to 5.0, Micro.IRON to 5.0), emptySet(), emptySet(), false, "DATABASE")),
            com.bioos.domain.nutrition.PolishNorms.TABLE, com.bioos.domain.profile.Sex.MALE, 30
        ).associateBy { it.micro }
        assertTrue(com.bioos.ui.nutrition.microLine(rows.getValue(Micro.VITAMIN_E)).contains("wartość przybliżona"))
        assertFalse(com.bioos.ui.nutrition.microLine(rows.getValue(Micro.IRON)).contains("przybliżona"))
    }

    // ---------- po aktualizacji do wersji 2 baza startowa jest importowana ponownie (nowe foliany) ----------

    private class Store(initial: List<ProductData>) : ProductStore {
        val items = MutableStateFlow(initial)
        override fun observeAll(): Flow<List<ProductData>> = items
        override suspend fun byBarcode(code: String) = items.value.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = items.value.firstOrNull { it.id == id }
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = (items.value.maxOfOrNull { it.id } ?: 0L) + 1; items.value = items.value + product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { items.value = items.value.map { if (it.id == product.id) product else it } }
        override suspend fun delete(id: Long) { items.value = items.value.filterNot { it.id == id } }
    }

    private class Flag(vararg done: Int) : RefreshFlag {
        val set = done.toMutableSet()
        override fun done(version: Int) = version in set
        override fun markDone(version: Int) { set += version }
    }

    private class Files : FdcSource {
        var opens = 0
        override suspend fun open(): Result<FdcFiles> {
            opens++
            return Result.success(object : FdcFiles {
                override fun foodLines() = sequenceOf("fdc_id,data_type,description", "1,sr_legacy_food,\"Egg, whole, raw, fresh\"")
                override fun nutrientLines() = sequenceOf("id,fdc_id,nutrient_id,amount", "1,1,1008,143", "2,1,1003,12.6", "3,1,1004,9.5", "4,1,1005,0.7", "5,1,1190,47")
                override fun close() {}
            })
        }
    }

    @Test fun `wersja odswiezenia to 3 - uzytkownik z wykonanym odswiezeniem v1 dostaje import foliany DFE`() = runBlocking {
        assertEquals(3, StarterRefresh.CURRENT)
        val egg = ProductData(id = 1, name = "Jajko kurze, całe, surowe", nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7), source = ProductSource.USDA)
        val store = Store(listOf(egg)); val files = Files(); val flag = Flag(1)      // v1 już wykonane na starej wersji aplikacji
        assertFalse(flag.done(StarterRefresh.CURRENT))
        val r = StarterRefresh(store, StarterImportService(store, files), flag).refreshIfNeeded()
        assertTrue(r is RefreshResult.Refreshed); assertEquals(1, files.opens)
        assertEquals(47.0, store.get(1)!!.micro[Micro.FOLATE]!!.value!!, 1e-9)
        assertTrue(flag.done(StarterRefresh.CURRENT)); assertNotNull(store.get(1))
    }
}
