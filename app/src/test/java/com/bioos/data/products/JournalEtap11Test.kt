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
import com.bioos.data.dishes.LogEditPreview
import com.bioos.data.dishes.LogEditResult
import com.bioos.data.dishes.LogEditService
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiProductPhotoParser

/** Etap 11. Skaner, zdjęcie po syntetycznej detekcji i edycja. Fikstury na bazie ScannerEtap10Test. Bez urządzenia i dostawcy. */
class JournalEtap11Test {
    private class Logs : DishStore {
        val logs = mutableListOf<NutritionLogEntity>()
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 0L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = logs.size + 1L; logs += log.copy(id = id); return id }
        override suspend fun updateLog(log: NutritionLogEntity) { logs[logs.indexOfFirst { it.id == log.id }] = log }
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
    private val now = 1800000000000L
    private val service = DishService(logs, products) { now }
    private val logger = ScannerLogger(service) { logs.logs.sumOf { it.calories } }
    private val meal = MealType.SNACK

    private val photo = MultiProductPhotoService(SharedResolver { phrase ->
        products.rows.values.singleOrNull { it.name == phrase }?.let { SharedResolution.Sure(it) } ?: SharedResolution.Unknown
    })

    private suspend fun photoLine(p: ProductData, amount: String) =
        photo.resolveDetectedItems(listOf(DetectedPhotoItem(p.name))).single().copy(gramsText = amount)

    @Test fun selectManuallyChangingUnitRequiresNewQuantity() = runBlocking {
        val picked = photo.selectCandidate(photoLine(milk, "12"), sachet)
        assertEquals(sachet, picked.selectedProduct)
        assertTrue(picked.gramsText.isBlank())
        assertFalse(picked.isReadyToAdd)
    }

    @Test fun rematchGramsCannotBecomePortions() = runBlocking {
        val r = photo.rematchItem(photoLine(milk, "12"), sachet.name)
        assertEquals(sachet, r.selectedProduct)
        val ready = MultiProductPhotoParser.readyEntries(listOf(r))
        assertTrue("12 g po zmianie produktu daje ${ready.singleOrNull()?.decision?.portions} porcji", ready.isEmpty())
    }

    @Test fun rematchPortionsCannotBecomeGrams() = runBlocking {
        val r = photo.rematchItem(photoLine(sachet, "1,5"), milk.name)
        assertEquals(milk, r.selectedProduct)
        assertFalse("1,5 porcji po poprawieniu nazwy daje ${r.toDiaryDecision()?.grams} g", r.isReadyToAdd)
    }

    @Test fun clearingProductMustNotTransferPortionsToGrams() = runBlocking {
        val emptied = photo.rematchItem(photoLine(sachet, "2"), "")
        val r = photo.selectCandidate(emptied, milk)
        assertEquals(milk, r.selectedProduct)
        assertFalse("2 porcje po wyczyszczeniu nazwy i wyborze dają ${r.toDiaryDecision()?.grams} g", r.isReadyToAdd)
    }

    @Test fun rematchSameUnitPreservesGrams() = runBlocking {
        val row = photo.rematchItem(photoLine(milk, "206"), milk.name)
        val entry = MultiProductPhotoParser.readyEntries(listOf(row)).single()
        assertEquals(206.0, checkNotNull(entry.decision.grams), 0.001)
        assertEquals(103, (logger.add(entry.product, entry.decision, meal) as ScanLogResult.Added).kcal)
    }

    @Test fun autoMatchRejectsChangedNutrientsDespiteSameNameAndCode() = runBlocking {
        val p = milk.copy(id = 0L, source = ProductSource.OFF, confirmed = false)
        val conflicting = MultiProductPhotoService(SharedResolver { SharedResolution.Sure(p) },
            adoptCandidate = { milk.copy(nutrients = milk.nutrients.copy(kcal = 88.0)) })
        val row = conflicting.resolveDetectedItems(listOf(DetectedPhotoItem(p.name))).single().copy(gramsText = "206")
        assertFalse(row.isReadyToAdd)
        assertTrue(MultiProductPhotoParser.readyEntries(listOf(row)).isEmpty())
    }

    @Test fun localPortionWeightChangeAfterConversionRequiresConfirmation() = runBlocking {
        val ready = ScannerDiary.decide(DiaryForm(sachet, "24 g", meal, portionMode = false)) as DiaryDecision.Ready
        assertEquals(2.0, checkNotNull(ready.portions), 0.001)
        products.rows[sachet.id] = sachet.copy(pieceWeightG = 24.0)
        assertTrue(logger.add(sachet, ready, meal) is ScanLogResult.Rejected)
        assertTrue(logs.logs.isEmpty())
    }

    @Test fun transientPieceConflictMustNotSilentlyChooseOneWeight() = runBlocking {
        val stored = milk.copy(name = "Baton owsiany", pieceWeightG = 60.0,
            nutrients = Nutrients100(400.0, 10.0, 12.0, 63.0))
        products.rows[stored.id] = stored
        val candidate = stored.copy(id = 0L, source = ProductSource.OFF, confirmed = false, pieceWeightG = 30.0)
        val ready = ScannerDiary.decide(DiaryForm(candidate, "2 szt.", meal)) as DiaryDecision.Ready
        assertEquals(60.0, checkNotNull(ready.grams), 0.001)
        val repo = ProductRepository(products, { error("Offline") })
        val adopted = ScannerLogger(service, adopt = {
            try { repo.adoptForGrams(it) } catch (_: com.bioos.domain.products.DietProductConflict) { null }
        }) { logs.logs.sumOf { it.calories } }
        val result = adopted.add(candidate, ready, meal)
        assertTrue("2 szt. po 30 g powiązano z kartą 60 g/szt., wynik $result",
            result is ScanLogResult.Rejected && logs.logs.isEmpty())
    }

    private suspend fun checkPortionTitle(raw: String, expected: Double, kcal: Int) {
        val form = DiaryForm(sachet, meal = meal, portionsText = raw)
        val ready = ScannerDiary.decide(form) as DiaryDecision.Ready
        val preview = checkNotNull(service.previewTransientProduct(sachet, checkNotNull(ScannerDiary.previewGrams(form))))
        assertEquals(kcal.toDouble(), preview.macros.kcal, 0.0001)
        val result = logger.add(sachet, ready, meal) as ScanLogResult.Added
        assertEquals(kcal, result.kcal)
        val saved = checkNotNull(logs.getLog(result.logId))
        val label = saved.mealDescription.substringAfterLast(": ").substringBefore(" ×").replace(',', '.')
        assertEquals("Zapis ${saved.mealDescription}, ${saved.calories} kcal", expected, label.toDouble(), 0.0001)
    }

    @Test fun halfPortionTitleMatchesEnergy() = runBlocking { checkPortionTitle("0,5", 0.5, 20) }
    @Test fun quarterPortionTitleMatchesEnergy() = runBlocking { checkPortionTitle("0,25", 0.25, 10) }
    @Test fun smallPortionTitleCannotSayZero() = runBlocking { checkPortionTitle("0,025", 0.025, 1) }

    // Testy edycji. Odczyt po zapisie przez nowy serwis i ten sam magazyn w pamięci, bez Room.
    private fun editor() = LogEditService(logs, DishService(logs, products) { now })
    private suspend fun addMilk(): Long {
        val ready = ScannerDiary.decide(DiaryForm(milk, "200 g", meal)) as DiaryDecision.Ready
        return (logger.add(milk, ready, meal) as ScanLogResult.Added).logId
    }

    @Test fun editGramsReopenAndEditAgain() = runBlocking {
        val id = addMilk()
        for ((grams, kcal) in listOf(160.0 to 80, 212.0 to 106)) {
            val edit = editor()
            val refs = listOf(checkNotNull(edit.load(id)).single().ref.copy(grams = grams))
            val preview = edit.preview(id, refs) as LogEditPreview.Ok
            assertEquals(kcal, preview.kcal)
            assertTrue(edit.saveEdit(id, refs, null, now, expectedPreview = preview) is LogEditResult.Ok)
            val row = logs.logs.single()
            assertEquals(id, row.id)
            assertEquals(now, row.timestampMs)
            assertEquals(kcal, row.calories)
            assertTrue(row.mealDescription.endsWith(": ${grams.toInt()} g"))
            assertEquals(grams, checkNotNull(editor().load(id)).single().ref.grams, 0.001)
        }
    }

    private suspend fun assertStaleEditRejected(changed: ProductData) {
        val id = addMilk()
        val before = logs.logs.single()
        val edit = editor()
        val refs = listOf(checkNotNull(edit.load(id)).single().ref.copy(grams = 160.0))
        val preview = edit.preview(id, refs) as LogEditPreview.Ok
        products.rows[milk.id] = changed
        val result = edit.saveEdit(id, refs, null, now, expectedPreview = preview)
        val after = logs.logs.single()
        val line = editor().load(id)?.singleOrNull()
        assertTrue("Przyjęto zmianę karty: tytuł=${after.mealDescription}, po ponownym otwarciu=${line?.displayName}, kcal=${after.calories}",
            result is LogEditResult.Rejected && before == after)
    }

    @Test fun changedEnergyDuringEditIsRejected() = runBlocking {
        assertStaleEditRejected(milk.copy(nutrients = milk.nutrients.copy(kcal = 76.0)))
    }

    @Test fun changedVariantDuringEditIsRejectedEvenWithSameMacros() = runBlocking {
        assertStaleEditRejected(milk.copy(name = "Mleko z laktozą", barcode = "5901234123495"))
    }
}
