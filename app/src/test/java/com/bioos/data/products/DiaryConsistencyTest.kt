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
class DiaryConsistencyTest {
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

    @Test fun eighth() = runBlocking { checkPortions(0.125, 45) }
    @Test fun threeTwentieths() = runBlocking { checkPortions(0.15, 54) }
    @Test fun complete() = runBlocking { checkPortions(1.0, 360) }

    private fun title(initial: Double, part: Double?) = runBlocking {
        val id = draft(initial, part)
        for (next in listOf(128.0, 164.0, 139.0)) {
            val row = editGrams(id, next)
            assertTrue(row.mealDescription, row.mealDescription.contains("${next.toInt()} g"))
        }
    }
    @Test fun multipleEditsWhole() = title(172.0, null)
    @Test fun multipleEditsPartial() = title(250.0, 125.0)
    @Test fun legacyEditPreservesDescriptionButDisplaysNewWeight() = runBlocking {
        val id = draft(124.0)
        val before = checkNotNull(st.getLog(id))
        val after = (edit.changeGrams(id, 0, 174.0) as LogEditResult.Ok).entry
        assertEquals(before.mealDescription, after.mealDescription)
        assertTrue(ProductLogTitle.forDisplay(after).mealDescription.contains("174 g"))
    }
    @Test fun cookedWeightIsNotReplacedByRawWeightOnOpen() = runBlocking {
        val cooked = checkNotNull(st.getLog(draft(125.0))).copy(mealDescription = "Potrawa (310 g z 310 g)")
        assertEquals(cooked, ProductLogTitle.forDisplay(cooked))
    }
    @Test fun customNameIsKept() = runBlocking {
        val original = checkNotNull(st.getLog(draft())).copy(mealDescription = "Domowe 100 g")
        assertEquals(original.mealDescription, ProductLogTitle.current(original, refs(175.0)))
    }

    private fun interleave(before: Double, after: Double) = runBlocking {
        val id = (ds.saveDish(spec(before)) as SaveDishResult.Saved).id
        val old = st.dish
        ds.saveDish(spec(after), existingId = id)
        val newer = st.dish
        st.dish = old
        st.afterRead = { st.dish = newer }
        if (ds.logPortion(id, PortionSpec.Portions(0.5), meal) is LogMealResult.Rejected) {
            assertTrue(st.logs.isEmpty())
        } else {
            val log = st.logs.values.single()
            val grams = checkNotNull(IngredientsJson.decode(log.ingredientsJson)).single().grams
            assertEquals(grams * 3.6, log.calories.toDouble(), 0.001)
        }
    }
    @Test fun smallerRecipe() = interleave(400.0, 120.0)
    @Test fun largerRecipe() = interleave(220.0, 300.0)
    @Test fun identicalRecipe() = interleave(200.0, 200.0)

    private fun choose(next: ProductData, text: String, expected: String) = runBlocking {
        val other = rice.copy(id = 9)
        var first = true
        val service = MultiProductPhotoService(SharedResolver {
            if (first) SharedResolution.Sure(rice) else SharedResolution.Choose(listOf(rice, other, rice.copy(id = 10, nutrients = Nutrients100(130.0, 3.0, 0.1, 28.0))), "Wybierz")
        })
        val original = service.resolveDetectedItems(listOf(DetectedPhotoItem("Ryż"))).single().copy(gramsText = text)
        first = false
        val choosing = service.rematchItem(original, "Ryż")
        assertFalse(choosing.isReadyToAdd)
        val again = service.rematchItem(choosing, "Ryż")
        assertEquals(expected, service.selectCandidate(again, next).gramsText)
    }
    @Test fun sameAfterSecondSearch() = choose(rice, "257,5", "257,5")
    @Test fun sameAfterSecondSearchSmall() = choose(rice, "9", "9")
    @Test fun differentIdSameName() = choose(rice.copy(id = 9), "48", "")
    @Test fun changedBasis() = choose(bag.copy(id = rice.id), "51", "")
}
