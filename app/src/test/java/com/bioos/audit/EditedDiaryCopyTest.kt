package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.*
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.products.*
import com.bioos.modules.nutrition.DiaryMealCopies
import com.bioos.modules.nutrition.DiaryMealCopies.Plan
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class EditedDiaryCopyTest {
    private lateinit var db: BioDatabase
    private val dao get() = db.bioDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val time = 1798500000000L
    private val today = DayKeys.of(time)
    private val yesterday = DayKeys.plusDays(today, -1)
    private val meal = MealType.DINNER
    private val copies by lazy { DiaryMealCopies(db, scope, { time }, { 20L }) }
    private lateinit var source: NutritionLogEntity
    private lateinit var plan: Plan
    private var fruit = 0L

    @Before fun init() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        suspend fun food(name: String, kcal: Double) = RoomProductStore(dao).insert(
            ProductData(name = name, nutrients = Nutrients100(kcal, 6.0, 2.0, 10.0),
                source = ProductSource.OWN, confirmed = true), time)
        fruit = food("Agrest", 80.0)
        val refs = listOf(IngredientRef(fruit, "Agrest", 100.0), IngredientRef(food("Kakao", 300.0), "Kakao", 10.0),
            IngredientRef(fruit, "Agrest", 20.0))
        val row = NutritionLogEntity(dayKey = yesterday, timestampMs = time - 86400000, mealType = meal.id,
            mealDescription = "Deser (130 g)", calories = 126, proteinG = 8, fatG = 3, carbsG = 13,
            ingredientsJson = IngredientsJson.encode(refs))
        source = row.copy(id = dao.insertNutritionLog(row))
        plan = Plan(listOf(source), setOf(source.id))
    }
    @After fun close() { scope.cancel(); db.close() }

    private suspend fun preview(vararg grams: Double?) = copies.prepare(plan, mapOf(source.id to grams.toList()))

    @Test fun omissionAndHalfInsideOneEntryThenUndo() = runBlocking {
        val edited = requireNotNull(preview(50.0, null, 20.0))
        val before = edited.preview()!!.single()
        assertEquals(56, before.calories)
        assertEquals(listOf(50.0, 20.0), IngredientsJson.decode(before.ingredientsJson)!!.map { it.grams })
        assertEquals(source, dao.getNutritionLog(source.id))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
        assertTrue(copies.paste(today, meal, edited))
        val after = dao.getNutritionForDay(today).single()
        assertEquals(before.copy(id = after.id, timestampMs = time, dayKey = today), after)
        assertTrue(copies.undo(copies.pending.value.single()))
        assertEquals(listOf(source), dao.getNutritionForDay(yesterday))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
    }

    @Test fun cardChangedAfterPreviewRejectsEvenIfCaloriesMatch() = runBlocking {
        val edited = requireNotNull(preview(33.5, 10.0, null))
        val card = requireNotNull(dao.getProduct(fruit))
        dao.updateProduct(card.copy(name = "Inna karta"))
        assertFalse(copies.paste(today, meal, edited))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
    }

    @Test fun invalidIngredientPositionsAndAmountsCannotRevertToWholeEntry() = runBlocking {
        assertNull(preview(null, null, null))
        assertNull(preview(22.0))
        assertNull(preview(0.0, 1.0, 1.0))
        assertNull(preview(Double.NaN, 1.0, 1.0))
        assertNull(preview(12.0, -5.0, 1.0))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
        assertEquals(126, plan.preview()!!.single().calories)
    }
}
