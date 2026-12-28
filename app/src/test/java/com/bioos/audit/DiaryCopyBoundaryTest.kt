package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.DayKeys
import com.bioos.modules.nutrition.DiaryDeletions
import com.bioos.modules.nutrition.DiaryMealCopies
import com.bioos.modules.nutrition.DiaryMealCopies.Plan
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiaryCopyBoundaryTest {
    private lateinit var db: BioDatabase
    private val dao get() = db.bioDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var now = 1_800_000_000_000L
    private var tick = 0L
    private val today = DayKeys.of(now)
    private val yesterday = DayKeys.plusDays(today, -1)
    private val meal = MealType.LUNCH
    private val copies by lazy { DiaryMealCopies(db, scope, { now }, { tick }) }

    @Before fun init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
    }
    @After fun close() { scope.cancel(); db.close() }

    private suspend fun seed(): List<NutritionLogEntity> {
        for (name in listOf("Agrest", "Mak", "Agrest")) {
            dao.insertNutritionLog(NutritionLogEntity(dayKey = yesterday, timestampMs = now - 86_400_000,
                mealDescription = "$name (60 g)", calories = 92, proteinG = 12, fatG = 4, carbsG = 2,
                mealType = meal.id))
        }
        return dao.getNutritionForDay(yesterday)
    }

    @Test fun halfOfOneDuplicateAndSkipAnotherIsOneUndoableAction() = runBlocking {
        val src = seed()
        val p = Plan(src, setOf(src.first().id, src.last().id), mapOf(src.first().id to 30.0))
        assertEquals(138, p.preview()!!.sumOf { it.calories })
        assertTrue(dao.getNutritionForDay(today).isEmpty())
        assertTrue(copies.paste(today, meal, p))
        val batch = copies.pending.value.single()
        assertFalse(copies.paste(today, meal, p))
        assertEquals(listOf(6,12), dao.getNutritionForDay(today).map { it.proteinG }.sorted())
        assertTrue(copies.undo(batch))
        assertFalse(copies.undo(batch))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
        assertEquals(src, dao.getNutritionForDay(yesterday))
    }

    @Test fun staleSourcePreventsInsertionOfEveryRow() = runBlocking {
        val src = seed()
        val plan = Plan(src, src.map { it.id }.toSet())
        dao.updateNutritionLog(src.first().copy(proteinG = 18))
        assertFalse(copies.paste(today, meal, plan))
        assertTrue(copies.pending.value.isEmpty())
        assertTrue(dao.getNutritionForDay(today).isEmpty())
    }

    @Test fun expiryOrLaterEditProtectsNewRows() = runBlocking {
        val src = seed()
        assertTrue(copies.paste(today, meal))
        val first = copies.pending.value.single()
        dao.updateNutritionLog(first.entries.last().copy(proteinG = 8))
        assertFalse(copies.undo(first))
        assertEquals(src.size, dao.getNutritionForDay(today).size)
        assertTrue(copies.paste(today, meal))
        val second = copies.pending.value.single()
        tick = second.expiresAt
        assertFalse(copies.undo(second))
        assertEquals(src.size * 2, dao.getNutritionForDay(today).size)
    }

    @Test fun staleHistoryAndUndoAreScopedToOneId() = runBlocking {
        val entries = seed()
        val history = DiaryDeletions(db, scope) { tick }
        assertTrue(copies.paste(today, meal))
        val unchanged = dao.getNutritionForDay(today)
        val old = entries.first()
        val changed = old.copy(calories = 134)
        dao.updateNutritionLog(changed)
        assertFalse(history.delete(old))
        assertTrue(history.delete(changed))
        assertEquals(entries.drop(1), dao.getNutritionForDay(yesterday))
        val token = history.pending.value.single()
        assertTrue(history.restore(token))
        assertFalse(history.restore(token))
        assertEquals(changed, dao.getNutritionLog(old.id))
        assertEquals(unchanged, dao.getNutritionForDay(today))
    }

    @Test fun invalidChangesAndMidnightNeverPaste() = runBlocking {
        val rows = seed()
        val id = rows.first().id
        for (amount in listOf(-1.0, Double.NaN, 0.0, 10_001.0)) {
            assertFalse(copies.paste(today, meal, Plan(rows, setOf(id), mapOf(id to amount))))
        }
        assertFalse(copies.paste(today, meal, Plan(rows, setOf(id, 90_000L))))
        assertFalse(copies.paste(today, meal, Plan(rows, emptySet())))
        now += 86_400_000
        assertFalse(copies.paste(today, meal, Plan(rows, setOf(id))))
        assertTrue(dao.getNutritionForDay(today).isEmpty())
    }
}
