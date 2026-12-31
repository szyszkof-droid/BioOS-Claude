package com.bioos.data.dishes

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.*
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ServingTransactionRoomTest {
    private val name = "serving-" + UUID.randomUUID() + ".db"
    private fun open() = Room.databaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java, name).build()

    private fun portion(after: Double?, fail: Boolean) = runBlocking {
        var db = open()
        try {
            val store = RoomDishStore(db)
            val products = RoomProductStore(db.bioDao())
            val clock = 1798012800000L
            val rice = products.insert(Kit.product(0L, "Ryż", n = Kit.rice), clock)
            fun spec(g: Double) = DishSpec("Danie", listOf(IngredientRef(rice, "Ryż", g)), portions = 2)
            val service = DishService(store, products) { clock }
            val id = (service.saveDish(spec(100.0)) as SaveDishResult.Saved).id
            // Change the underlying row immediately after any unprotected read.
            val racing = object : DishStore by store {
                var fired = false
                override suspend fun getDish(id: Long): SavedDishEntity? {
                    val row = store.getDish(id)
                    if (!fired && after != null && !db.inTransaction()) {
                        fired = true
                        assertTrue(service.saveDish(spec(after), existingId = id) is SaveDishResult.Saved)
                    }
                    return row
                }
            }
            val writer = DishService(racing, products) { clock }
            suspend fun log() = writer.logPortion(id, PortionSpec.Portions(1.0), MealType.LUNCH)
            if (fail) {
                val sql = db.openHelper.writableDatabase
                sql.execSQL("CREATE TRIGGER stop_mark BEFORE UPDATE OF lastUsedAtMs ON saved_dishes " +
                    "BEGIN SELECT RAISE(ABORT, 'qa abort'); END")
                val failed = runCatching { log() }
                assertTrue(failed.isFailure || failed.getOrNull() is LogMealResult.Rejected)
                assertTrue(db.bioDao().logsWithIngredients().isEmpty())
                sql.execSQL("DROP TRIGGER stop_mark")
            }
            val receipt = (log() as LogMealResult.Logged).logId
            db.close()
            db = open()
            val row = db.bioDao().logsWithIngredients().single()
            assertEquals(receipt, row.id)
            val amount = checkNotNull(IngredientsJson.decode(row.ingredientsJson)).single().grams
            assertEquals(amount * 3.6, row.calories.toDouble(), 0.001)
            assertTrue(amount == 50.0 || after != null && amount == after / 2)
            assertTrue(row.mealDescription.contains("1 z 2 porcji"))
        } finally { db.close() }
    }

    @Test fun doubleRecipe() = portion(200.0, false)
    @Test fun smallerRecipe() = portion(70.0, false)
    @Test fun noConcurrentWriter() = portion(null, false)
    @Test fun markFailureThenRetry() = portion(null, true)

    private fun storageFailure(onUndo: Boolean, grams: Double) = runBlocking {
        val db = open()
        try {
            val dao = db.bioDao()
            val products = RoomProductStore(dao)
            val rice = products.insert(Kit.product(0, "Ryż", n = Kit.rice), 1)
            val service = DishService(RoomDishStore(db), products)
            val writer = com.bioos.data.kitchen.ServiceDishWriter(service)
            val spec = DishSpec("Próba", listOf(IngredientRef(rice, "Ryż", grams)))
            val op = if (onUndo) "DELETE" else "INSERT"
            suspend fun save() = service.logDraft(spec, MealType.LUNCH)
            val n = if (onUndo) (save() as LogMealResult.Logged).logId else null
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER refused AFTER $op ON nutrition_logs BEGIN SELECT RAISE(ABORT, 'qa fault'); END")
            if (n != null) {
                val failure = writer.undoMeal(n)
                assertFalse(failure.ok)
                assertTrue(failure.message.isNotBlank())
                assertEquals(n, dao.logsWithIngredients().single().id)
                sql.execSQL("DROP TRIGGER refused")
                assertTrue(writer.undoMeal(n).ok)
                assertTrue(dao.logsWithIngredients().isEmpty())
            } else {
                val failure = save() as LogMealResult.Rejected
                assertTrue(failure.message.isNotBlank())
                assertTrue(dao.logsWithIngredients().isEmpty())
                sql.execSQL("DROP TRIGGER refused")
                val receipt = (save() as LogMealResult.Logged).logId
                assertEquals(receipt, dao.logsWithIngredients().single().id)
            }
        } finally { db.close() }
    }
    @Test fun failedInsertCanBeRetried() = storageFailure(false, 130.0)
    @Test fun failedFractionalInsertCanBeRetried() = storageFailure(false, 205.5)
    @Test fun failedUndoCanBeRetried() = storageFailure(true, 90.0)
    @Test fun failedFractionalUndoCanBeRetried() = storageFailure(true, 76.5)
}
