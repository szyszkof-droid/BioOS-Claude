package com.bioos.data.products
import com.bioos.domain.products.*
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.kitchen.SharedResolution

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

/** Wybór kandydata po syntetycznej detekcji. Bez aparatu i dostawcy. */
class PhotoEtap10Test {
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

    // Odtwarza sterownik adopcji z BioOsApp.multiProductPhotoService na 9a0d9b2.
    private fun tryPhoto(conflict: Boolean) = runBlocking {
        val existing = milk.copy(name = "Mleko z laktozą", nutrients = Nutrients100(60.0, 3.5, 3.0, 4.9))
        products.rows[milk.id] = existing
        val candidate = milk.copy(id = 0L, source = ProductSource.OFF, confirmed = false,
            barcode = if (conflict) milk.barcode else "5901234123495")
        val repo = ProductRepository(products, { error("Offline") })
        val photo = MultiProductPhotoService(
            resolver = SharedResolver { SharedResolution.Unknown },
            searchFallback = { listOf(existing, candidate) },
            adoptCandidate = { p ->
                when (val r = repo.adoptOnline(p)) {
                    is AdoptResult.Added -> r.product
                    is AdoptResult.Existing -> r.product
                    is AdoptResult.Rejected -> null
                }
            })
        val item = photo.resolveDetectedItems(listOf(DetectedPhotoItem(rawName = candidate.name, brand = null, suggestedGrams = null))).single()
        val picked = photo.selectCandidate(item, item.candidates.single { it.name == candidate.name }).copy(gramsText = "206")
        val ready = MultiProductPhotoParser.readyEntries(listOf(picked))
        for (r in ready) logger.add(r.product, r.decision, meal)
        val info = "wybrano ${candidate.name}, powiązano ${picked.selectedProduct?.name}, kcal=${logs.logs.map { it.calories }}"
        if (conflict) {
            assertTrue(info, logs.logs.isEmpty())
            assertFalse(info, picked.isReadyToAdd)
        } else {
            assertEquals(info, candidate.name, picked.selectedProduct?.name)
            assertEquals(info, 103, logs.logs.single().calories)
        }
    }

    @Test fun manualCandidateRejectsEanConflict() = tryPhoto(true)
    @Test fun manualCandidateAllowsDifferentEan() = tryPhoto(false)
}
