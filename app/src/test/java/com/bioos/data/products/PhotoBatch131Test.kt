package com.bioos.data.products

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.*
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.*
import kotlinx.coroutines.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhotoBatch131Test {
    private val snack = MealType.SNACK
    private val original = ProductData(name = "Chleb bez glutenu", barcode = "5901234123457",
        nutrients = Nutrients100(200.0, 5.0, 4.0, 36.0), source = ProductSource.OWN)
    private val sachet = original.copy(name = "Mieszanka", portionBased = true, portionLabel = "1 saszetka",
        pieceWeightG = 12.0, nutrients = Nutrients100(40.0, 0.0, 0.0, 10.0))
    private val candidate = original.copy(source = ProductSource.OFF, confirmed = false)

    private class Fixture(val db: BioDatabase) {
        val dao = db.bioDao()
        val store = RoomProductStore(dao)
        val repo = ProductRepository(store, { error("Offline") })
        val service = DishService(RoomDishStore(db), store)
        val logger = ScannerLogger(service, ::adopt) { null }
        suspend fun insert(p: ProductData) = checkNotNull(store.get(store.insert(p, 1)))
        suspend fun adopt(p: ProductData) = when (val r = repo.adoptOnline(p)) {
            is AdoptResult.Rejected -> null
            is AdoptResult.Existing -> r.product
            is AdoptResult.Added -> r.product
        }
    }

    private val operation = UUID.randomUUID().toString()

    private suspend fun Fixture.submit(rows: List<ReadyMultiPhotoEntry>, key: String = operation): Boolean =
        PhotoBatchWriter(db, logger).save(key, rows, snack) is PhotoBatchResult.Saved

    private fun pair(p: ProductData) = (1..2).map { ReadyMultiPhotoEntry(it, p, DiaryDecision.Ready(100.0, null)) }

    private fun file(test: suspend Fixture.(reopen: () -> Fixture) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        val name = "photo-$operation.db"
        fun open() = Room.databaseBuilder(context, BioDatabase::class.java, name).build()
        var db = open()
        try {
            Fixture(db).test { db.close(); db = open(); Fixture(db) }
        } finally { db.close(); context.deleteDatabase(name) }
    }

    private suspend fun Fixture.count() = dao.getNutritionBetween("1900-01-01", "2999-12-31").size

    @Test fun identicalPhysicalPackagesKeepTwoStableIds() {
        val raw = """[{"name":"Jogurt","grams":150},{"name":"Jogurt","grams":150}]"""
        val parsed = MultiProductPhotoParser.parseVisionJson(raw)
        assertEquals(listOf(150.0, 150.0), parsed.map { it.suggestedGrams })
        assertEquals(listOf("Jogurt", "Jogurt"), parsed.map { it.rawName })
    }

    @Test fun gramsAndFractionalPortionsCommitAsOneBatch() = file {
        val gram = insert(original)
        val packet = insert(sachet.copy(barcode = null))
        val rows = listOf(
            ReadyMultiPhotoEntry(3, gram, DiaryDecision.Ready(50.0, null)),
            ReadyMultiPhotoEntry(7, packet, DiaryDecision.Ready(null, 0.25))
        )
        val saved = PhotoBatchWriter(db, logger).save(operation, rows, snack) as PhotoBatchResult.Saved
        assertEquals(110, saved.kcal)
        assertEquals(setOf(3, 7), saved.ids)
        assertEquals(2, count())
        assertFalse(submit(rows.reversed()))
        assertEquals(2, count())
    }

    @Test fun cancelledAdoptionRollsBackEarlierInsert() = file {
        val first = insert(original)
        val rows = pair(first).toMutableList()
        rows[1] = rows[1].copy(product = candidate.copy(barcode = "4006381333931"))
        val interrupted = ScannerLogger(service, { throw CancellationException("qa") }) { null }
        val error = runCatching { PhotoBatchWriter(db, interrupted).save(operation, rows, snack) }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(0, count())
        assertTrue(dao.photoItems(operation).isEmpty())
    }

    @Test fun savedDishKeepsExactPortionAfterRestart() = file { reopen ->
        val p = insert(original.copy(nutrients = Nutrients100(100.8, 2.8, 0.8, 20.8)))
        val spec = DishSpec("Danie", listOf(com.bioos.domain.dishes.IngredientRef(p.id, p.name, 100.0)), portions = 2)
        val saved = service.saveDish(spec) as SaveDishResult.Saved
        with(reopen()) {
            val portion = service.logPortion(saved.id, PortionSpec.Portions(1.0), snack) as LogMealResult.Logged
            val row = dao.getNutritionLog(portion.logId)!!
            assertEquals(50, row.calories)
            assertEquals(0, row.fatG)
            assertEquals(1, row.proteinG)
            assertEquals(10, row.carbsG)
        }
    }

    @Test fun interruptedSecondInsertRollsBackAndRetryAddsBoth() = file {
        val rows = pair(insert(original))
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_second BEFORE INSERT ON nutrition_logs WHEN (SELECT count(*) FROM nutrition_logs) > 0 BEGIN SELECT RAISE(ABORT, 'qa'); END")
        assertFalse(submit(rows))
        assertEquals(0, count())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_second")
        assertTrue(submit(rows))
        assertEquals(2, count())
    }

    @Test fun staleSecondCardRollsBackFirst() = file {
        val rows = pair(insert(original)).toMutableList()
        rows[1] = rows[1].copy(product = rows[1].product.copy(name = "Inna karta"))
        assertFalse(submit(rows))
        assertEquals(0, count())
    }

    @Test fun concurrentDoubleTap() = file {
        val rows = pair(insert(original))
        coroutineScope { List(2) { async { submit(rows) } }.awaitAll() }
        assertEquals(2, count())
    }

    @Test fun restoredProcessCannotReplayButNewPhotoCan() = file { reopen ->
        val rows = pair(insert(original))
        assertTrue(submit(rows))
        with(reopen()) {
            submit(rows)
            assertEquals(2, count())
            assertTrue(submit(rows, UUID.randomUUID().toString()))
            assertEquals(4, count())
        }
    }

    @Test fun partialReplayNeedsSeparateConfirmationForNewRows() = file {
        val rows = pair(insert(original))
        assertTrue(submit(rows.take(1)))
        val duplicate = PhotoBatchWriter(db, logger).save(operation, rows, snack)
        assertEquals(PhotoBatchResult.AlreadySaved(setOf(1)), duplicate)
        assertEquals(1, count())
        assertTrue(submit(rows.drop(1)))
        assertEquals(2, count())
    }

    @Test fun failureAlsoRollsBackNewCatalogCards() = file {
        val invalid = pair(candidate).toMutableList()
        invalid[1] = invalid[1].copy(decision = DiaryDecision.Ready(null, 1.0))
        assertFalse(submit(invalid))
        assertNull(store.get(1))
        assertTrue(dao.photoItems(operation).isEmpty())
        assertEquals(0, count())
    }

    @Test fun removedEntryDoesNotResurrectOnRetry() = file { reopen ->
        val rows = pair(insert(original))
        assertTrue(submit(rows))
        dao.deleteNutritionLog(1)
        with(reopen()) {
            submit(rows)
            assertEquals(1, count())
            assertNull(dao.getNutritionLog(1))
        }
    }
}
