package com.bioos.data.products

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishStore
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.DiaryDecision
import com.bioos.domain.products.DiaryForm
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.ScannerDiary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skaner. Decyzja, podgląd i zapis przez serwis aplikacji na syntetycznych produktach. */
class ScannerEtap10Test {
    private class Logs : DishStore {
        val logs = mutableListOf<NutritionLogEntity>()
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 0L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = logs.size + 1L; logs += log.copy(id = id); return id }
        override suspend fun getLog(id: Long) = logs.firstOrNull { it.id == id }
        override suspend fun deleteLog(id: Long) { logs.removeAll { it.id == id } }
    }
    private class Products : com.bioos.data.products.ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val sachet = ProductData(
        id = 1L, name = "Napój w saszetce", barcode = "5901234123457",
        nutrients = Nutrients100(40.0, 0.0, 0.0, 10.0), source = ProductSource.OWN,
        confirmed = true, portionBased = true, pieceWeightG = 12.0, portionLabel = "1 saszetka"
    )
    private val milk = ProductData(
        id = 2L, name = "Mleko bez laktozy", barcode = "4006381333931",
        nutrients = Nutrients100(50.0, 3.0, 2.0, 5.0), source = ProductSource.OWN,
        confirmed = true
    )
    private val logs = Logs()
    private val products = Products().apply { rows[sachet.id] = sachet; rows[milk.id] = milk }
    private val service = DishService(logs, products)
    private val logger = ScannerLogger(service) { logs.logs.sumOf { it.calories } }
    private val meal = MealType.SNACK

    private fun roundTrip(form: DiaryForm, kcal: Int) = runBlocking {
        val p = form.product
        val decision = ScannerDiary.decide(form) as DiaryDecision.Ready
        val units = checkNotNull(ScannerDiary.previewGrams(form))
        val preview = service.previewProduct(p.id, units)
        assertTrue(logs.logs.isEmpty())
        val result = logger.add(p, decision, meal) as ScanLogResult.Added
        assertEquals(kcal, result.kcal)
        assertEquals(kcal, logs.logs.single().calories)
        assertNotNull("Zapisano $kcal kcal, ale nie było podglądu przy $units jednostkach.", preview)
        assertEquals(kcal.toDouble(), checkNotNull(preview).macros.kcal, 0.001)
    }

    @Test fun oneAndAHalfPortionsPreviewMatchesLog() =
        roundTrip(DiaryForm(sachet, meal = meal, portionsText = "1,5"), 60)

    @Test fun convertedPortionsPreviewMatchesLog() =
        roundTrip(DiaryForm(sachet, "24 g", meal, portionMode = false), 80)

    @Test fun plainGramsPreviewMatchesLog() =
        roundTrip(DiaryForm(milk, "200 g", meal), 100)

    @Test fun invalidPortionsStayBlocked() {
        val form = DiaryForm(sachet, meal = meal, portionsText = "0")
        assertTrue(ScannerDiary.decide(form) is DiaryDecision.Blocked)
        assertEquals(null, ScannerDiary.previewGrams(form))
    }

    @Test fun unconvertedPortionCardNeverEntersGramsLog() = runBlocking {
        val result = logger.add(sachet, DiaryDecision.Ready(24.0, null), meal)
        assertTrue(result is ScanLogResult.Rejected)
        assertTrue(logs.logs.isEmpty())
    }

    @Test fun staleMilkPreviewCannotSaveDifferentVariant() = runBlocking {
        val form = DiaryForm(milk, "200 g", meal)
        val ready = ScannerDiary.decide(form) as DiaryDecision.Ready
        val preview = checkNotNull(service.previewProduct(milk.id, checkNotNull(ScannerDiary.previewGrams(form))))
        assertEquals(100.0, preview.macros.kcal, 0.001)
        products.rows[milk.id] = milk.copy(name = "Mleko z laktozą", nutrients = Nutrients100(60.0, 3.5, 3.0, 4.9))
        val result = logger.add(milk, ready, meal)
        assertTrue("Karta zmieniona po podglądzie została przyjęta. Wynik $result", result is ScanLogResult.Rejected)
        assertTrue(logs.logs.isEmpty())
    }
}
