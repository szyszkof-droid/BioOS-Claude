package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.LabelBarcodeReader
import com.bioos.data.products.LabelOcr
import com.bioos.data.products.LabelSession
import com.bioos.data.products.OcrOutput
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.data.products.SaveResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroCodec
import com.bioos.domain.micro.ProductsFile
import com.bioos.domain.products.LabelBuild
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.LabelField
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

/** Produkt liczony w porcjach (suplement „Animal Flex”): zapis wartości NA PORCJĘ bez wagi, rejestrowanie liczbą porcji, sumy dnia, kopia JSON. */
class PortionProductTest {
    private val names = """
        Serving size: 1 sachet (8 tablets)
        Amount per serving
        AF Tablet Complex (4 tablets)
        Energy
        Total Fat
        Vitamin C (as ascorbic acid)
        Vitamin E (as d-alpha tocopheryl)
        Zinc (as zinc citrate)
        Selenium (as selenomethionine)
        Manganese (as manganese sulphate)
    """.trimIndent()
    private val values = "37 kJ / 9 kcal\n1 g\n100 mg 125%\n45 mg α-TE 375%\n9 mg 90%\n70 µg 127%\n1 mg 50%"

    private class Products : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); private var next = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }
    private class Dishes : DishStore {
        val logs = mutableListOf<NutritionLogEntity>()
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 1L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity): Long { logs += log; return logs.size.toLong() }
        override suspend fun getLog(id: Long) = logs.getOrNull(id.toInt() - 1)
        override suspend fun deleteLog(id: Long) {}
    }

    private suspend fun savedSupplement(store: Products): Long {
        val s = LabelSession(LabelOcr { id -> Result.success(OcrOutput(if (id == 1) names else values)) }, LabelBarcodeReader { null }, null)
        s.add(1); s.add(2)
        val m = s.state.value.merged
        assertTrue(m.portionMode)
        var edit = LabelEdit().sync(m).withName("Animal Flex").withChecked(true)
        // etykieta nie podaje białka ani węglowodanów: bez wpisania 0 produkt nie powstaje, a komunikat podpowiada, co zrobić
        val blocked = edit.build(m) as LabelBuild.Errors
        assertTrue(blocked.messages.any { it.contains("białko") || it.contains("Białko") }); assertTrue(blocked.messages.any { it.contains("wpisz 0") })
        edit = edit.set(LabelField.PROTEIN, "0").set(LabelField.CARBS, "0").withChecked(true)
        val built = edit.build(m, nowMs = 5L) as LabelBuild.Ok
        val p = built.product
        assertTrue(p.portionBased); assertEquals("1 sachet (8 tablets)", p.portionLabel); assertNull(p.pieceWeightG); assertEquals(ProductSource.LABEL_PHOTO, p.source)
        assertEquals(9.0, p.nutrients.kcal, 0.0); assertEquals(1.0, p.nutrients.fatG, 0.0); assertEquals(9.0, p.nutrients.zincMg!!, 0.0); assertEquals(70.0, p.nutrients.seleniumMcg!!, 0.0)
        assertEquals(100.0, p.micro.getValue(Micro.VITAMIN_C).value!!, 0.0); assertEquals(45.0, p.micro.getValue(Micro.VITAMIN_E).value!!, 0.0)     // wit. E w mg α-TE (jednostka norm w źródle)
        assertTrue(p.micro.keys.none { it.label.contains("angan") })
        val repo = ProductRepository(store, object : com.bioos.data.products.OffSource { override suspend fun fetch(barcode: String) = Result.failure<String>(IllegalStateException("offline")) }) { 1L }
        assertTrue(repo.save(p, userConfirmed = true) is SaveResult.Saved)
        return store.rows.keys.single()
    }

    @Test fun `zapis suplementu bez wagi - wartosci na porcje, etykieta porcji, bez przeliczania na 100 g`() = runBlocking {
        val store = Products(); val id = savedSupplement(store)
        val saved = store.rows.getValue(id)
        assertTrue(saved.portionBased); assertEquals(9.0, saved.nutrients.kcal, 0.0); assertEquals("1 sachet (8 tablets)", saved.portionLabel)
        // zapis bez „sprawdzone z opakowaniem” nie powstaje
        val s2 = LabelSession(LabelOcr { id2 -> Result.success(OcrOutput(if (id2 == 1) names else values)) }, LabelBarcodeReader { null }, null); s2.add(1); s2.add(2)
        assertTrue(LabelEdit().sync(s2.state.value.merged).withName("Xx").build(s2.state.value.merged) is LabelBuild.Errors)
        // brak etykiety porcji = brak produktu
        val e = LabelEdit().sync(s2.state.value.merged).withName("Xx").set(LabelField.PROTEIN, "0").set(LabelField.CARBS, "0").withPortionLabel("").withChecked(true)
        assertTrue((e.build(s2.state.value.merged) as LabelBuild.Errors).messages.any { it.contains("etykietę porcji") })
    }

    @Test fun `zjadlem 1 saszetke - wpis w dzienniku z kcal, makro i mikro, 2 porcje to podwojone wartosci`() = runBlocking {
        val store = Products(); val id = savedSupplement(store); val dishes = Dishes()
        val svc = DishService(dishes, store) { 1_800_000_000_000L }
        val one = svc.logProductPortions(id, 1.0, MealType.SNACK) as LogMealResult.Logged
        val log = dishes.logs.single()
        assertEquals(9, log.calories); assertEquals(1, log.fatG); assertEquals(0, log.proteinG); assertEquals(9f, log.zincMg, 0.0f); assertEquals(70, log.seleniumMcg)
        assertTrue(log.mealDescription.contains("Animal Flex") && log.mealDescription.contains("1 ×") && log.mealDescription.contains("sachet")); assertEquals("SNACK", log.mealType)
        val extra = MicroCodec.decodeValues(log.microExtra)
        assertEquals(100.0, extra.getValue(Micro.VITAMIN_C), 1e-6); assertEquals(45.0, extra.getValue(Micro.VITAMIN_E), 1e-6)
        assertTrue("brak danych o żelazie to flaga, nie zero", Micro.IRON in MicroCodec.decodeSet(log.microMissing)); assertTrue(log.microIncomplete)
        assertEquals(9, one.entry.kcal)
        svc.logProductPortions(id, 2.0, MealType.SNACK)
        val two = dishes.logs.last()
        assertEquals(18, two.calories); assertEquals(140, two.seleniumMcg); assertEquals(200.0, MicroCodec.decodeValues(two.microExtra).getValue(Micro.VITAMIN_C), 1e-6)
        assertTrue(two.mealDescription.contains("2 ×"))
    }

    @Test fun `bledne wywolania - produkt w gramach, zla liczba porcji, brak produktu`() = runBlocking {
        val store = Products(); val dishes = Dishes()
        store.rows[1] = ProductData(1, "Ryż", null, null, emptyList(), Nutrients100(360.0, 7.0, 1.0, 80.0), ProductSource.OWN)
        val svc = DishService(dishes, store) { 1L }
        assertTrue(svc.logProductPortions(1, 1.0, null) is LogMealResult.Rejected)
        assertTrue(svc.logProductPortions(99, 1.0, null) is LogMealResult.Rejected)
        val id = savedSupplement(store.also { it.rows.clear() })
        for (bad in listOf(0.0, -1.0, Double.NaN, 21.0)) assertTrue("liczba $bad", svc.logProductPortions(id, bad, null) is LogMealResult.Rejected)
        assertTrue(dishes.logs.isEmpty())
    }

    @Test fun `kopia JSON bazy produktow zachowuje tryb porcji`() {
        val p = ProductData(1, "Animal Flex", null, null, emptyList(), Nutrients100(9.0, 0.0, 1.0, 0.0), ProductSource.LABEL_PHOTO, portionBased = true, portionLabel = "1 saszetka (8 tabletek)")
        val back = (ProductsFile.decode(ProductsFile.encode(listOf(p), 31, 1L)) as ProductsFile.Decoded.Ok).products.single()
        assertTrue(back.portionBased); assertEquals("1 saszetka (8 tabletek)", back.portionLabel)
        val plain = (ProductsFile.decode(ProductsFile.encode(listOf(p.copy(portionBased = false, portionLabel = null)), 31, 1L)) as ProductsFile.Decoded.Ok).products.single()
        assertFalse(plain.portionBased); assertNull(plain.portionLabel); assertNotNull(back)
    }
}
