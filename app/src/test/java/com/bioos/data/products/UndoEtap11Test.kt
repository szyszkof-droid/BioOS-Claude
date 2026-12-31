package com.bioos.data.products

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishStore
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bioos.data.dishes.LogEditPreview
import com.bioos.data.dishes.LogEditResult
import com.bioos.data.dishes.LogEditService
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.data.kitchen.ServiceDishWriter
import com.bioos.domain.nutrition.LogMetaEdit

/** Zapis w Kuchni, edycja w Dzienniku i cofnięcie w tej samej sesji Kuchni.
 * Prawdziwy executor, writer i oba serwisy. In-memory tylko magazyny i wejścia.
 * Fikstury na bazie ScannerEtap10Test oraz KitchenTestKit.
 */
class UndoEtap11Test {
    private class Logs : DishStore {
        val logs = mutableListOf<NutritionLogEntity>()
        private var nextId = 1L
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 0L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = nextId++; logs += log.copy(id = id); return id }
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

    private val now = 1800000000000L
    private val rice = Kit.product(2L, "Ryż", n = Kit.rice)
    private val products = Products().apply { rows[rice.id] = rice }
    private val logs = Logs()
    private val service = DishService(logs, products) { now }
    private val drafts = Kit.FakeDrafts(KitchenDraft("Ryż QA", listOf(IngredientRef(rice.id, rice.name, 100.0))))
    private val kitchen = DefaultKitchenToolExecutor(
        Kit.FakeCatalog(mutableListOf(rice)), drafts, ServiceDishWriter(service), Kit.FakeDiary()
    ) { emptyList() }

    private suspend fun saveMeal(): Long {
        val ask = kitchen.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(logs.logs.isEmpty())
        val result = kitchen.confirm(ask.pending) as ToolResult.Committed
        val id = checkNotNull(result.id)
        assertEquals(360, checkNotNull(logs.getLog(id)).calories)
        return id
    }

    @Test fun undoUnchangedMealOnce() = runBlocking {
        saveMeal()
        assertTrue(kitchen.undoLastMeal() is ToolResult.Ok)
        assertTrue(logs.logs.isEmpty())
        assertTrue(kitchen.undoLastMeal() is ToolResult.Rejected)
    }

    @Test fun undoOriginalDoesNotTouchLaterScan() = runBlocking {
        val first = saveMeal()
        val form = com.bioos.domain.products.DiaryForm(rice, "50 g", MealType.SNACK)
        val ready = com.bioos.domain.products.ScannerDiary.decide(form) as com.bioos.domain.products.DiaryDecision.Ready
        val scan = ScannerLogger(service) { logs.logs.sumOf { it.calories } }
        val added = scan.add(rice, ready, MealType.SNACK) as ScanLogResult.Added
        val later = checkNotNull(logs.getLog(added.logId))
        assertEquals(180, later.calories)
        assertTrue(first != later.id)
        assertTrue(kitchen.undoLastMeal() is ToolResult.Ok)
        assertEquals(listOf(later), logs.logs)
    }

    @Test fun changingOnlyKitchenDraftStillAllowsUndo() = runBlocking {
        saveMeal()
        drafts.save(KitchenDraft())
        assertTrue(kitchen.undoLastMeal() is ToolResult.Ok)
        assertTrue(logs.logs.isEmpty())
    }

    private suspend fun assertPreservedAfterDiaryEdit(changeAmount: Boolean) {
        val id = saveMeal()
        val editor = LogEditService(logs, service)
        val refs = if (changeAmount) listOf(checkNotNull(editor.load(id)).single().ref.copy(grams = 150.0)) else null
        val meta = if (changeAmount) null else LogMetaEdit(MealType.SNACK.name, 0)
        val preview = editor.preview(id, refs) as LogEditPreview.Ok
        val saved = editor.saveEdit(id, refs, meta, now, expectedPreview = preview) as LogEditResult.Ok
        val edited = checkNotNull(logs.getLog(id))
        assertEquals(saved.entry, edited)
        assertEquals(if (changeAmount) 540 else 360, edited.calories)
        assertEquals(if (changeAmount) "LUNCH" else "SNACK", edited.mealType)
        val outcome = kitchen.undoLastMeal()
        assertEquals("Cofnięcie po edycji w Dzienniku usunęło lub zmieniło wiersz. Wynik $outcome", edited, logs.getLog(id))
        assertTrue("Kuchnia powinna odmówić lub poprosić o ponowne potwierdzenie.",
            outcome is ToolResult.Rejected || outcome is ToolResult.NeedsConfirmation)
    }

    @Test fun diaryAmountEditSurvivesStaleKitchenUndo() = runBlocking {
        assertPreservedAfterDiaryEdit(changeAmount = true)
    }

    @Test fun diaryMetadataEditSurvivesStaleKitchenUndo() = runBlocking {
        assertPreservedAfterDiaryEdit(changeAmount = false)
    }
}
