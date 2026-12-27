package com.bioos.data.products

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.*
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.nutrition.LogMetaEdit
import com.bioos.domain.nutrition.ProductLogTitle
import com.bioos.domain.products.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Etap 12. Produkcyjne serwisy, deterministyczne magazyny w pamięci.
 * Test granicy transakcji nie zastępuje testu Room po śmierci procesu.
 * F04 jest oczekiwaniem UX. Zmiany równoległe wymuszamy w kontrolowanym momencie.
 */
class DiaryEtap12Test {
    private class Fault : RuntimeException()
    private class Store : DishStore {
        var dish: SavedDishEntity? = null
        var logs = linkedMapOf<Long, NutritionLogEntity>()
        private var nextId = 1L
        var afterRead: (() -> Unit)? = null
        var failMark = false
        var failDelete = false
        private var inTx = false

        // Udajemy widoczność drugiego zapisu tylko między odczytami poza transakcją.
        override suspend fun getDish(id: Long): SavedDishEntity? {
            val result = dish?.takeIf { it.id == id }
            if (!inTx) { val change = afterRead; afterRead = null; change?.invoke() }
            return result
        }
        override suspend fun <T> transaction(block: suspend () -> T): T {
            if (inTx) return block()
            val old = LinkedHashMap(logs)
            inTx = true
            return try { block() } catch (e: Throwable) { logs = old; throw e } finally { inTx = false }
        }
        override suspend fun insertDish(dish: SavedDishEntity): Long { this.dish = dish.copy(id = 1L); return 1L }
        override suspend fun updateDish(dish: SavedDishEntity) { this.dish = dish }
        override suspend fun insertLog(log: NutritionLogEntity): Long {
            val id = nextId++
            logs[id] = log.copy(id = id)
            return id
        }
        override suspend fun getLog(id: Long) = logs[id]
        override suspend fun updateLog(log: NutritionLogEntity) { check(log.id in logs); logs[log.id] = log }
        override suspend fun deleteLog(id: Long) { logs.remove(id); if (failDelete) throw Fault() }
        override suspend fun markUsed(id: Long, nowMs: Long) { if (failMark) throw Fault() }
    }
    private class Products : ProductStore {
        val rows = linkedMapOf<Long,ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            val id = (rows.keys.maxOrNull() ?: 0L) + 1
            rows[id] = product.copy(id = id)
            return id
        }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }
    private val now = java.time.LocalDate.of(2026, 12, 27).atTime(16, 0)
        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val rice = Kit.product(2L, "Ryż", n = Kit.rice) // 360 kcal / 100 g
    private val bag = ProductData(id = 3L, name = "Napój QA", nutrients = Nutrients100(40.0, 0.0, 0.0, 10.0),
        source = ProductSource.OWN, confirmed = true, portionBased = true, portionLabel = "1 saszetka")
    private val products = Products().apply { rows[rice.id] = rice; rows[bag.id] = bag }
    private val st = Store()
    private val ds = DishService(st, products) { now }
    private val edit = LogEditService(st, ds)
    private val meal = MealType.LUNCH
    private fun refs(g: Double) = listOf(IngredientRef(rice.id, rice.name, g))
    private fun spec(g: Double = 200.0) = DishSpec("Ryż QA", refs(g), portions = 2)
    private suspend fun draft(g: Double = 100.0, eaten: Double? = null): Long =
        (ds.logDraft(spec(g), meal, eaten) as LogMealResult.Logged).logId
    private suspend fun editGrams(id: Long, g: Double): NutritionLogEntity {
        val ready = edit.preview(id, refs(g)) as LogEditPreview.Ok
        val row = (edit.saveEdit(id, refs(g), null, now, expectedPreview = ready) as LogEditResult.Ok).entry
        assertEquals(row, st.getLog(id))
        assertEquals(g, checkNotNull(edit.load(id)).single().ref.grams, 0.0001)
        return row
    }

    @Test fun amountEditorCannotOverwriteSubsequentMetadata() = runBlocking {
        val id = draft()
        val p = edit.preview(id, refs(150.0)) as LogEditPreview.Ok
        val before = edit.preview(id, null) as LogEditPreview.Ok
        val other = edit.saveEdit(id, null, LogMetaEdit(MealType.SNACK.name, 751), now,
            expectedPreview = before) as LogEditResult.Ok
        assertEquals(360, other.entry.calories)
        assertTrue(edit.saveEdit(id, refs(150.0), null, now, expectedPreview = p) is LogEditResult.Rejected)
        assertFalse(ds.undoLog(id))
        assertEquals(other.entry, st.getLog(id))
    }

    @Test fun metadataEditorCannotOverwriteSubsequentAmount() = runBlocking {
        val id = draft()
        val stale = edit.preview(id, null) as LogEditPreview.Ok
        val changed = editGrams(id, 150.0)
        assertTrue(edit.saveEdit(id, null, LogMetaEdit(MealType.SNACK.name, 730), now,
            expectedPreview = stale) is LogEditResult.Rejected)
        assertEquals(changed, st.getLog(id))
    }

    @Test fun staleEditorDoesNotResurrectDeletedLog() = runBlocking {
        val id = draft()
        val p = edit.preview(id, refs(150.0)) as LogEditPreview.Ok
        assertTrue(ds.undoLog(id))
        assertTrue(edit.saveEdit(id, refs(150.0), null, now, expectedPreview = p) is LogEditResult.Rejected)
        assertTrue(st.logs.isEmpty())
    }

    @Test fun staleEditorAfterMidnightCannotOverwriteYesterday() = runBlocking {
        val id = draft()
        val before = st.getLog(id)
        val p = edit.preview(id, refs(150.0)) as LogEditPreview.Ok
        assertTrue(edit.saveEdit(id, refs(150.0), null, now + 86_400_000, expectedPreview = p) is LogEditResult.Rejected)
        assertEquals(before, st.getLog(id))
    }

    @Test fun newServiceCannotUndoOldProcessReceipt() = runBlocking {
        val id = draft()
        assertFalse(DishService(st, products) { now }.undoLog(id))
        assertEquals(360, checkNotNull(st.getLog(id)).calories)
    }

    @Test fun failedDeleteRollsBackAndCanBeRetriedOnce() = runBlocking {
        val id = draft()
        val before = st.getLog(id)
        st.failDelete = true
        try { ds.undoLog(id); fail("Wymuszony wyjątek magazynu") } catch (_: Fault) {}
        assertEquals(before, st.getLog(id))
        st.failDelete = false
        assertTrue(ds.undoLog(id))
        assertFalse(ds.undoLog(id))
        assertTrue(st.logs.isEmpty())
    }

    @Test fun failedMarkUsedRollsBackInsertAndRetryWritesOneRow() = runBlocking {
        val id = (ds.saveDish(spec()) as SaveDishResult.Saved).id
        st.failMark = true
        try { ds.logPortion(id, PortionSpec.Portions(1.0), meal); fail("Wymuszony wyjątek magazynu") } catch (_: Fault) {}
        assertTrue("Wpis poza granicą transakcji", st.logs.isEmpty())
        st.failMark = false
        val result = ds.logPortion(id, PortionSpec.Portions(1.0), meal) as LogMealResult.Logged
        assertEquals(360, st.logs.values.single().calories)
        assertTrue(ds.undoLog(result.logId))
        assertTrue(st.logs.isEmpty())
    }

    @Test fun concurrentEditCannotMixOldDishEnergyWithNewDishIngredients() = runBlocking {
        val id = (ds.saveDish(spec(100.0)) as SaveDishResult.Saved).id
        val first = checkNotNull(st.dish)
        assertTrue(ds.saveDish(spec(200.0), existingId = id) is SaveDishResult.Saved)
        val second = checkNotNull(st.dish)
        st.dish = first
        st.afterRead = { st.dish = second }
        val result = ds.logPortion(id, PortionSpec.Portions(1.0), meal)
        if (result is LogMealResult.Rejected) {
            assertTrue(st.logs.isEmpty())
        } else {
            val log = st.logs.values.single()
            val g = checkNotNull(IngredientsJson.decode(log.ingredientsJson)).single().grams
            assertTrue("Niespójna porcja. " + g + " g ryżu i " + log.calories + " kcal",
                (g == 50.0 && log.calories == 180) || (g == 100.0 && log.calories == 360))
        }
    }

    @Test fun fullDishTitleMustNotKeepPreviousWeight() = runBlocking {
        val id = draft()
        val after = editGrams(id, 150.0)
        assertEquals(540, after.calories)
        val shown = ProductLogTitle.forDisplay(after).mealDescription
        assertFalse(shown, shown.contains("100 g z 100 g"))
    }

    @Test fun secondEditOfPartialDishMustNotKeepFirstEditWeight() = runBlocking {
        val id = draft(200.0, 100.0)
        editGrams(id, 150.0)
        val after = editGrams(id, 175.0)
        assertEquals(630, after.calories)
        val shown = ProductLogTitle.forDisplay(after).mealDescription
        assertFalse(shown, shown.contains("150 g") || shown.contains("100 g z 200 g"))
    }

    private suspend fun checkPortions(n: Double, kcal: Int) {
        val id = (ds.saveDish(spec()) as SaveDishResult.Saved).id
        val result = ds.logPortion(id, PortionSpec.Portions(n), meal) as LogMealResult.Logged
        val saved = checkNotNull(st.getLog(result.logId))
        assertEquals(kcal, saved.calories)
        assertEquals(100.0 * n, checkNotNull(edit.load(result.logId)).single().ref.grams, 0.001)
        val text = saved.mealDescription
        val label = Regex("""([\d.,]+) z 2 porcji""").find(text)?.groupValues?.get(1)
        assertNotNull(text, label)
        assertEquals(text, n, checkNotNull(label).replace(',', '.').toDouble(), 0.00001)
    }
    @Test fun halfOfOneDishServing() = runBlocking { checkPortions(0.5, 180) }
    @Test fun quarterOfOneDishServing() = runBlocking { checkPortions(0.25, 90) }
    @Test fun smallFractionOfDishServing() = runBlocking { checkPortions(0.025, 9) }

    @Test fun sachetWithoutWeightExplainsBlockedGramsAtModelLevel() {
        val reason = ScannerDiary.decide(DiaryForm(bag, "24 g", meal, portionMode = false)) as DiaryDecision.Blocked
        assertTrue(reason.label, reason.label.contains("wag", ignoreCase = true))
        val ok = ScannerDiary.decide(DiaryForm(bag, meal = meal, portionsText = "2")) as DiaryDecision.Ready
        assertEquals(2.0, checkNotNull(ok.portions), 0.001)
    }

    @Test fun previewedPortionCardRejectsReplacementEvenWithSameEnergy() = runBlocking {
        products.rows[bag.id] = bag.copy(name = "Inny napój QA", portionLabel = "1 butelka")
        assertTrue(ds.logProductPortions(bag.id, 2.0, meal, expected = bag) is LogMealResult.Rejected)
        assertTrue(st.logs.isEmpty())
    }

    private suspend fun reselectPhotoCandidate(): Pair<MultiProductPhotoService, MultiPhotoDraftItem> {
        val other = Kit.product(6L, "Ryż ugotowany", n = Nutrients100(130.0, 2.5, 0.3, 28.0))
        var choose = false
        val service = MultiProductPhotoService(SharedResolver {
            if (choose) SharedResolution.Choose(listOf(rice, other), "Wskaż kartę") else SharedResolution.Sure(rice)
        })
        val row = service.resolveDetectedItems(listOf(DetectedPhotoItem("Ryż"))).single().copy(gramsText = "206")
        assertEquals(rice, row.selectedProduct)
        choose = true
        val ambiguous = service.rematchItem(row, "Ryż")
        assertNull(ambiguous.selectedProduct)
        assertFalse(ambiguous.isReadyToAdd)
        return service to ambiguous
    }

    @Test fun photoSameCardAfterExplicitChoiceKeepsAmount() = runBlocking {
        val (service, ambiguous) = reselectPhotoCandidate()
        val same = service.selectCandidate(ambiguous, rice)
        assertEquals(rice, same.selectedProduct)
        assertEquals("F04. Powrót do tej samej karty i miary po liście wyboru", "206", same.gramsText)
    }

    @Test fun photoDifferentUnitAfterExplicitChoiceDropsAmount() = runBlocking {
        val (service, ambiguous) = reselectPhotoCandidate()
        val different = service.selectCandidate(ambiguous, bag)
        assertEquals(bag, different.selectedProduct)
        assertTrue(different.gramsText.isBlank())
        assertFalse(different.isReadyToAdd)
    }
}
