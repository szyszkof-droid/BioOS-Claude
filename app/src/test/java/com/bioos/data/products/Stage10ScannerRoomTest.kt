package com.bioos.data.products

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.*
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Stage10ScannerRoomTest {
    private val snack = MealType.SNACK
    private val original = ProductData(name = "Chleb bez glutenu", barcode = "5901234123457",
        nutrients = Nutrients100(200.0, 5.0, 4.0, 36.0), source = ProductSource.OWN)
    private val sachet = original.copy(name = "Mieszanka", portionBased = true, portionLabel = "1 saszetka",
        pieceWeightG = 12.0, nutrients = Nutrients100(40.0, 0.0, 0.0, 10.0))
    private val candidate = original.copy(source = ProductSource.OFF, confirmed = false)
    private val item = DetectedPhotoItem(rawName = candidate.name, brand = null, suggestedGrams = null)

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
        fun photo(result: SharedResolution) = MultiProductPhotoService(SharedResolver { result }, ::adopt)
    }

    private fun room(block: suspend Fixture.() -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try { Fixture(db).block() } finally { db.close() }
    }

    @Test fun eanCollisionCannotSubstituteEvenAtSameCalories() = room {
        val local = insert(original.copy(name = "Chleb z glutenem"))
        val photo = photo(SharedResolution.Choose(listOf(local, candidate)))
        val row = photo.resolveDetectedItems(listOf(item)).single()
        assertNull(row.selectedProduct)
        val picked = photo.selectCandidate(row, candidate).copy(gramsText = "100")
        assertNull(picked.selectedProduct)
        assertTrue(MultiProductPhotoParser.readyEntries(listOf(picked)).isEmpty())
        assertTrue(logger.add(candidate, DiaryDecision.Ready(100.0, null), snack) is ScanLogResult.Rejected)
        assertEquals(local, store.get(local.id))
        assertNull(dao.getNutritionLog(1))
    }

    @Test fun sureAndNearIdenticalCannotBypassValidation() = room {
        insert(original.copy(brand = "Firma A"))
        val foreign = candidate.copy(brand = "Firma B")
        for (result in listOf(SharedResolution.Sure(foreign),
            SharedResolution.Choose(listOf(foreign, foreign.copy(barcode = "4006381333931"))))) {
            val row = photo(result).resolveDetectedItems(listOf(item)).single()
            assertNull(row.selectedProduct)
            assertFalse(row.copy(gramsText = "100").isReadyToAdd)
        }
    }

    @Test fun distinctEanCanBeSelectedAndLogged() = room {
        insert(original.copy(name = "Chleb z glutenem"))
        val product = candidate.copy(barcode = "4006381333931")
        val photo = photo(SharedResolution.Choose(listOf(product)))
        val row = photo.selectCandidate(photo.resolveDetectedItems(listOf(item)).single(), product)
        val saved = checkNotNull(row.selectedProduct)
        val result = logger.add(saved, DiaryDecision.Ready(125.0, null), snack) as ScanLogResult.Added
        assertEquals(250, dao.getNutritionLog(result.logId)!!.calories)
        assertEquals(product.name, store.get(saved.id)!!.name)
    }

    @Test fun staleEnergyOrMacroCanOnlyBeSavedAfterNewConfirmation() = room {
        val before = insert(original)
        val ready = DiaryDecision.Ready(125.0, null)
        assertEquals(250.0, service.previewProduct(before.id, 125.0)!!.macros.kcal, 0.01)
        for (changed in listOf(before.copy(name = "Inny chleb"), before.copy(barcode = "4006381333931"),
            before.copy(nutrients = before.nutrients.copy(proteinG = 7.0)),
            before.copy(nutrients = before.nutrients.copy(kcal = 220.0)))) {
            store.update(changed, 2)
            assertTrue(logger.add(before, ready, snack) is ScanLogResult.Rejected)
            assertNull(dao.getNutritionLog(1))
        }
        val fresh = store.get(before.id)!!
        assertEquals(275.0, service.previewProduct(fresh.id, 125.0)!!.macros.kcal, 0.01)
        assertEquals(275, (logger.add(fresh, ready, snack) as ScanLogResult.Added).kcal)
    }

    @Test fun gramsRecheckedInsideLogTransaction() = room {
        val before = insert(original)
        val real = RoomDishStore(db)
        val race = object : DishStore by real {
            override suspend fun logTransaction(block: suspend () -> LogMealResult): LogMealResult {
                store.update(before.copy(brand = "Nowa"), 2)
                return real.logTransaction(block)
            }
        }
        val scanner = ScannerLogger(DishService(race, store)) { null }
        assertTrue(scanner.add(before, DiaryDecision.Ready(120.0, null), snack) is ScanLogResult.Rejected)
        assertNull(dao.getNutritionLog(1))
    }

    @Test fun changingPortionUnitOrWeightBlocksStaleDecision() = room {
        val before = insert(sachet)
        val ready = ScannerDiary.decide(DiaryForm(before, "30 g", snack, portionMode = false)) as DiaryDecision.Ready
        assertEquals(2.5, ready.portions!!, 0.0)
        for (changed in listOf(before.copy(pieceWeightG = 6.0), before.copy(portionLabel = "1 miarka"),
            before.copy(portionBased = false))) {
            store.update(changed, 2)
            assertTrue(logger.add(before, ready, snack) is ScanLogResult.Rejected)
            assertNull(dao.getNutritionLog(1))
        }
    }

    @Test fun portionPreviewUsesCountOnlyAndSupportsFractionalPortions() = room {
        val saved = insert(sachet)
        assertNull(service.previewProduct(saved.id, 2100.0))
        assertNull(service.previewProduct(saved.id, Double.NaN))
        assertTrue(service.logProductGrams(saved.id, 30.0, snack) is LogMealResult.Rejected)
        assertNull(ScannerDiary.previewGrams(DiaryForm(saved.copy(pieceWeightG = null), "30 g", snack, false)))
        val form = DiaryForm(saved, "30 g", snack, portionMode = false)
        val preview = service.previewProduct(saved.id, ScannerDiary.previewGrams(form)!!)!!
        val logged = logger.add(saved, ScannerDiary.decide(form) as DiaryDecision.Ready, snack) as ScanLogResult.Added
        assertEquals(100.0, preview.macros.kcal, 0.01)
        assertEquals(25.0, preview.macros.carbsG, 0.01)
        assertEquals(100, dao.getNutritionLog(logged.logId)!!.calories)
    }
}
