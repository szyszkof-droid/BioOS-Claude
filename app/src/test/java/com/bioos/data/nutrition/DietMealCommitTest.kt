package com.bioos.data.nutrition

import android.app.Application
import com.bioos.domain.micro.*
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.kitchen.RoomProductCatalog
import com.bioos.data.kitchen.UsageReader
import com.bioos.data.products.PickerHit
import com.bioos.data.products.ProductPickerController
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Tylko baza Room w pamięci, bez inicjalizacji BioOsApp i importu danych. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DietMealCommitTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
    private val dao = db.bioDao()
    private val store = RoomProductStore(dao)
    private val repo = ProductRepository(store, { error("network") }) { 1L }
    private val rice = ProductData(0, "Ryż", nutrients = Nutrients100(365.0, 7.13, 0.66, 79.95), source = ProductSource.USDA)
    private val catalog = RoomProductCatalog(store, repo, shared = object : SharedResolver {
        override suspend fun resolve(phrase: String): SharedResolution = error("unexpected write")
        override suspend fun preview(phrase: String) = SharedResolution.Sure(rice)
    })
    private val row = EditableMenuIngredient(1, "150 g ryżu", "150", rice)
    private val day = "2026-01-01"

    @After fun close() = db.close()

    @Test fun savingDietMealDoesNotVerifyAnOffSource() = runBlocking {
        val p = rice.copy(source = ProductSource.OFF, confirmed = false, barcode = "5901234123457")
        val saved = store.get(store.insert(p, 1L))!!
        db.commitDietMeal(catalog, listOf(row.copy(product = saved)), null, day, 42L, "", null, null)
        val log = dao.getNutritionForDay(day).single()
        assertFalse(log.estimateConfirmed)
        assertFalse(store.get(saved.id)!!.confirmed)
    }

    @Test fun kitchenRejectsPortionProductEvenWhenCalledDirectly() = runBlocking {
        val p = rice.copy(name = "Kapsułka", source = ProductSource.OWN, portionBased = true, portionLabel = "1 sztuka")
        val id = store.insert(p, 1L)
        val service = com.bioos.data.dishes.DishService(com.bioos.data.dishes.RoomDishStore(db), store)
        val ref = com.bioos.domain.dishes.IngredientRef(id, p.name, 15.0)
        val r = service.logDraft(com.bioos.data.dishes.DishSpec("Próba", listOf(ref)), com.bioos.domain.dishes.MealType.LUNCH)
        assertTrue(r is com.bioos.data.dishes.LogMealResult.Rejected)
        assertEquals(p.copy(id = id), store.get(id))
    }

    @Test fun referenceCatalogIdIsNotTheRoomPrimaryKey() = runBlocking {
        val other = rice.copy(name = "Płatki", source = ProductSource.OWN)
        val existing = store.insert(other, 1L)
        val external = rice.copy(id = existing)
        val adopted = checkNotNull(repo.adoptForGrams(external))
        assertNotEquals(existing, adopted.id)
        assertEquals(rice.name, adopted.name)
        assertEquals(other.copy(id = existing), store.get(existing))
        assertEquals(adopted, repo.adoptForGrams(external))
    }

    @Test fun staleConfirmationIsRejectedInsideRoomTransaction() = runBlocking {
        val saved = store.get(store.insert(rice, 1L))!!
        val spec = com.bioos.data.dishes.DishSpec("Próba", listOf(com.bioos.domain.dishes.IngredientRef(saved.id, saved.name, 70.0)))
        val service = com.bioos.data.dishes.DishService(com.bioos.data.dishes.RoomDishStore(db), store)
        val fresh = saved.copy(nutrients = saved.nutrients.copy(sodiumMg = 82.0))
        store.update(fresh, 2L)
        suspend fun log(p: ProductData) = service.logDraft(spec, com.bioos.domain.dishes.MealType.LUNCH, expectedProducts = mapOf(p.id to p))
        assertTrue(log(saved) is com.bioos.data.dishes.LogMealResult.Rejected)
        assertNull(dao.getNutritionLog(1L))
        assertTrue(log(fresh) is com.bioos.data.dishes.LogMealResult.Logged)
        assertTrue(dao.getNutritionLog(1L)!!.estimateConfirmed)
        assertEquals(fresh, store.get(saved.id))
    }

    @Test fun portionProductCannotBeCommittedAsGrams() = runBlocking {
        val p = milk.copy(name = "Baton", source = ProductSource.OWN, portionBased = true,
            portionLabel = "1 sztuka", nutrients = Nutrients100(120.0, 3.6, 4.8, 15.6))
        val product = store.get(store.insert(p, 1L))!!
        val invalid = row.copy(id = 2, rawText = "30 g batonu", product = product, gramsText = "30")
        assertTrue(runCatching { db.commitDietMeal(catalog, listOf(row, invalid), null, day, 42L, "", null, null) }.isFailure)
        assertEquals(listOf(product), store.observeAll().first())
        assertTrue(catalog.all().isEmpty())
        assertTrue(dao.getNutritionForDay(day).isEmpty())
    }

    @Test fun barcodeUnitChangesDespiteSameNumbersRollBack() = runBlocking {
        val off = milk.copy(name = "Baton", source = ProductSource.OFF, barcode = "5901234123457")
        val own = off.copy(portionBased = true, portionLabel = "1 baton", source = ProductSource.OWN)
        val local = store.get(store.insert(own, 1L))!!
        val result = runCatching {
            db.commitDietMeal(catalog, listOf(row, row.copy(id = 2, product = off)), null, day, 42L, "", null, null)
        }
        assertTrue(result.isFailure)
        assertEquals(listOf(local), store.observeAll().first())
        assertTrue(catalog.all().isEmpty())
        assertTrue(dao.getNutritionForDay(day).isEmpty())
    }

    @Test fun sevenConflictingCodesStayUnmatched() = runBlocking {
        val pairs = listOf("Chleb bez glutenu" to "Chleb z glutenem", "Serek 3%" to "Serek 5%",
            "Baton" to "Batonik z kakao", "Jogurt bez cukru" to "Jogurt z cukrem",
            "Makaron surowy" to "Makaron ugotowany", "Migdały" to "Napój z migdałów",
            "Masło" to "Masło orzechowe")
        for ((i, pair) in pairs.withIndex()) {
            val prefix = "59012341234$i"
            val checksum = (10 - prefix.mapIndexed { pos, digit -> digit.digitToInt() * (if (pos % 2 == 0) 1 else 3) }.sum() % 10) % 10
            val off = milk.copy(name = pair.first, source = ProductSource.OFF, barcode = prefix + checksum)
            assertNull(catalog.existingForDiet(off))
            val local = off.copy(name = pair.second, source = ProductSource.OWN)
            val id = store.insert(local, 1L)
            assertTrue(runCatching { catalog.existingForDiet(off) }.exceptionOrNull() is com.bioos.domain.products.DietProductConflict)
            assertEquals(local.copy(id = id), store.get(id))
        }
        assertEquals(7, store.observeAll().first().size)
        assertTrue(dao.getNutritionForDay(day).isEmpty())
    }

    @Test fun manualBarcodeConflictMustBeVisible() = runBlocking {
        val off = milk.copy(name = "Chleb bez glutenu", source = ProductSource.OFF, barcode = "5901234123457")
        val own = off.copy(name = "Chleb z glutenem", source = ProductSource.OWN)
        val local = store.get(store.insert(own, 1L))!!
        val lookup = runCatching { catalog.existingForDiet(off) }
        assertTrue(lookup.exceptionOrNull() is com.bioos.domain.products.DietProductConflict)
        val selected = lookup.getOrNull()
        assertFalse("Kolizja EAN nie może podmienić wybranego produktu", selected == local)
        assertEquals(listOf(local), catalog.all())
    }

    @Test fun extraMicrosPreserveKnownZeroAndAi() = runBlocking {
        val food = milk.copy(name = "Jogurt", micro = mapOf(
            Micro.CALCIUM to MicroEntry(120.0, MicroSource.MANUAL, MicroConfidence.HIGH),
            Micro.IRON to MicroEntry(1.0, MicroSource.AI_ESTIMATE, MicroConfidence.MEDIUM),
            Micro.VITAMIN_C to MicroEntry(0.0, MicroSource.MANUAL, MicroConfidence.HIGH)))
        val local = store.get(store.insert(food, 1L))!!
        db.commitDietMeal(catalog, listOf(row.copy(rawText = "200 g jogurtu", product = local, gramsText = "200")),
            null, day, 42L, "", null, null)
        val log = dao.getNutritionForDay(day).single()
        assertEquals(mapOf(Micro.CALCIUM to 240.0, Micro.IRON to 2.0, Micro.VITAMIN_C to 0.0), MicroCodec.decodeValues(log.microExtra))
        assertEquals(setOf(Micro.IRON), MicroCodec.decodeSet(log.microAi))
        val missing = MicroCodec.decodeSet(log.microMissing)
        assertTrue(Micro.FOLATE in missing)
        assertFalse(missing.any { it == Micro.IRON || it == Micro.CALCIUM || it == Micro.VITAMIN_C })
    }

    @Test fun incompleteMicrosKeepPartialAmount() = runBlocking {
        val food = milk.copy(micro = mapOf(Micro.CALCIUM to MicroEntry(100.0, MicroSource.OFF, MicroConfidence.HIGH)))
        val local = store.get(store.insert(food, 1L))!!
        db.commitDietMeal(catalog, listOf(row, row.copy(id = 2, product = local)), null, day, 42L, "", null, null)
        val log = dao.getNutritionForDay(day).single()
        assertEquals(150.0, MicroCodec.decodeValues(log.microExtra)[Micro.CALCIUM])
        assertTrue(Micro.CALCIUM in MicroCodec.decodeSet(log.microMissing))
        assertTrue(log.microIncomplete)
    }


    private val milk = ProductData(0, "Mleko 2%", nutrients = Nutrients100(50.0, 3.4, 2.0, 4.8),
        source = ProductSource.OFF_TYPICAL)
    private val actual = Nutrients100(60.0, 3.5, 3.0, 4.9, 1.0, 12.0, 145.0, 10.0, 1.4, 3.0, 12.0, 5.0)

    private suspend fun parity(source: String, barcode: String? = null) {
        val candidate = milk.copy(source = source, barcode = barcode)
        val current = candidate.copy(nutrients = actual)
        val id = store.insert(current, 1L)
        val existing = store.get(id)!!
        val products = RoomProductCatalog(store, repo, shared = object : SharedResolver {
            override suspend fun resolve(phrase: String) = error("write during preview")
            override suspend fun preview(phrase: String) = SharedResolution.Sure(candidate, note = "twoje domyślne")
        })
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("szklanka mleka"), products)
        val shown = com.bioos.domain.nutrition.AiMenuIngredients.sumExactDbItems(rows)
        assertEquals(257.5, rows.single().parsedGrams!!, 0.0)
        assertEquals(155, shown.kcal)
        assertEquals(actual, rows.single().product!!.nutrients)
        assertEquals(listOf(existing), products.all())
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        db.commitDietMeal(products, rows, null, day, 42L, "", null, null)
        val log = dao.getNutritionForDay(day).single()
        assertEquals(shown, com.bioos.domain.nutrition.ExactIngredientMacros(log.calories, log.proteinG,
            log.fatG, log.carbsG, log.fiberG, log.potassiumMg, log.magnesiumMg, log.sodiumMg, log.zincMg,
            log.seleniumMcg, log.vitaminDIu, log.omega3Mg))
        assertEquals(id, IngredientsJson.decode(log.ingredientsJson)!!.single().productId)
        assertEquals(listOf(existing), products.all())
    }

    @Test fun typicalMilkUsesStoredNutritionAlreadyInPreview() = runBlocking { parity(ProductSource.OFF_TYPICAL) }
    @Test fun referenceMilkUsesStoredNutritionAlreadyInPreview() = runBlocking { parity(ProductSource.USDA) }
    @Test fun offMilkUsesBarcodeForPreviewAndCommit() = runBlocking { parity(ProductSource.OFF, "5901234123457") }

    @Test fun staleBarcodeDuringEditRollsBackOtherAdoptions() = runBlocking {
        val transient = milk.copy(source = ProductSource.OFF, barcode = "5901234123457")
        val original = NutritionLogEntity(dayKey = day, timestampMs = 7L, mealDescription = "Test",
            calories = 100, proteinG = 2, fatG = 3, carbsG = 4)
        val logId = dao.insertNutritionLog(original)
        val currentId = store.insert(transient.copy(nutrients = actual), 1L)
        val old = store.get(currentId)
        val result = runCatching {
            db.commitDietMeal(catalog, listOf(row, row.copy(id = 2, product = transient)), null,
                day, 42L, "", "lunch", original.copy(id = logId))
        }
        assertTrue("changed barcode requires confirmation", result.isFailure)
        assertEquals(listOf(old), catalog.all())
        assertEquals(original.copy(id = logId), dao.getNutritionLog(logId))
    }

    @Test fun changedMicronutrientWithSameCaloriesRequiresReconfirmation() = runBlocking {
        val id = store.insert(milk.copy(nutrients = actual), 1L)
        val before = store.get(id)!!
        val snapshot = row.copy(product = before)
        store.update(before.copy(nutrients = actual.copy(sodiumMg = 333.0)), 2L)
        val result = runCatching {
            db.commitDietMeal(catalog, listOf(snapshot), null, day, 42L, "", null, null)
        }
        assertTrue(result.isFailure)
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        val fresh = snapshot.copy(product = store.get(id))
        db.commitDietMeal(catalog, listOf(fresh), null, day, 43L, "", null, null)
        assertEquals(500, dao.getNutritionForDay(day).single().sodiumMg)
    }

    @Test fun removedProductCannotBeSavedFromStalePreview() = runBlocking {
        val id = store.insert(rice, 1L)
        val snapshot = row.copy(product = store.get(id))
        store.delete(id)
        assertTrue(runCatching { db.commitDietMeal(catalog, listOf(snapshot), null, day, 42L, "", null, null) }.isFailure)
        assertTrue(dao.getNutritionForDay(day).isEmpty())
    }

    @Test fun existingReferenceRowIsNeverRenamedOrRefreshedByCommit() = runBlocking {
        val id = store.insert(rice, 1L)
        val before = store.get(id)
        db.commitDietMeal(catalog, listOf(row.copy(product = rice.copy(cupG = 160.0))), null, day, 1L, "", null, null)
        assertEquals(before, store.get(id))
    }

    @Test fun discardLeavesNoTraceAndConfirmationSavesRealReferences() = runBlocking {
        val preview = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(row.rawText), catalog)
        assertEquals(row, preview.single())
        val picker = ProductPickerController(catalog, this)
        assertEquals(rice, picker.pickTransient(PickerHit(rice, "USDA")))
        assertTrue(catalog.all().isEmpty())
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        assertTrue(UsageReader.read(dao).isEmpty())

        db.commitDietMeal(catalog, preview, null, day, 42L, "Obiad", null, null)
        val product = catalog.all().single()
        val entry = dao.getNutritionForDay(day).single()
        assertTrue(product.id > 0)
        assertEquals(548, entry.calories)
        assertEquals(product.id, IngredientsJson.decode(entry.ingredientsJson)!!.single().productId)
        assertEquals(setOf(product.id), UsageReader.read(dao).keys)
    }

    @Test fun rejectedSecondProductRollsBackFirstAdoption() = runBlocking {
        val bad = rice.copy(name = "", source = ProductSource.OFF)
        val result = runCatching {
            db.commitDietMeal(catalog, listOf(row, row.copy(id = 2, product = bad)), null, day, 42L, "", null, null)
        }
        assertTrue(result.isFailure)
        assertTrue(catalog.all().isEmpty())
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        assertTrue(UsageReader.read(dao).isEmpty())
    }

    @Test fun editingAnOutdatedLogDoesNotOverwriteNewerValues() = runBlocking {
        val log = NutritionLogEntity(dayKey = day, timestampMs = 10L, mealDescription = "Test",
            calories = 100, proteinG = 2, fatG = 3, carbsG = 4)
        val snapshot = log.copy(id = dao.insertNutritionLog(log))
        val current = snapshot.copy(calories = 180, proteinG = 22)
        dao.updateNutritionLog(current)
        val result = runCatching {
            db.commitDietMeal(catalog, listOf(row), null, day, 42L, "", "lunch", snapshot)
        }
        assertTrue("outdated edit", result.isFailure)
        assertEquals(listOf(current), dao.getNutritionForDay(day))
        assertTrue(catalog.all().isEmpty())
    }

    @Test fun replacementPreservesOriginalAndAddsOnlyOneExtraEntry() = runBlocking {
        val original = NutritionLogEntity(dayKey = day, timestampMs = 10L, mealDescription = "Test",
            calories = 100, proteinG = 2, fatG = 3, carbsG = 4)
        val id = dao.insertNutritionLog(original)
        db.commitDietMeal(catalog, listOf(row), original, "2026-01-02", 42L, "", "lunch", original.copy(id = id))
        val entries = dao.getNutritionForDay(day).sortedBy { it.timestampMs }
        assertEquals(listOf(548, 100), entries.map { it.calories })
        assertEquals(listOf(10L, 11L), entries.map { it.timestampMs })
        assertEquals(id, entries.first().id)
        assertEquals(listOf("lunch", "lunch"), entries.map { it.mealType })
    }

    private val correctedRice = listOf(
        "dodaj sto gramów ryżu, nie, jednak piętnaście",
        "dodaj sto gramów ryżu, nie, jednak sto pięćdziesiąt"
    )

    @Test fun cancelSpeechReviewLeavesBothStoresEmpty() = runBlocking {
        for (pair in listOf(correctedRice, correctedRice.reversed())) {
            val result = com.bioos.domain.nutrition.DietSpeechResult.from(pair)
            assertTrue(result is com.bioos.domain.nutrition.DietSpeechResult.Review)
            assertEquals(pair, (result as com.bioos.domain.nutrition.DietSpeechResult.Review).alternatives)
        }
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        assertTrue(store.observeAll().first().isEmpty())
    }

    @Test fun selectingAndConfirmingOneCorrectionWritesOneRice() = runBlocking {
        val review = com.bioos.domain.nutrition.DietSpeechResult.from(correctedRice)
            as com.bioos.domain.nutrition.DietSpeechResult.Review
        val preview = DietaVoiceMatcher.matchSpeechResult(review.alternatives.last(), catalog)
        assertTrue(preview.single().isDbMatched)
        assertEquals(150.0, preview.single().parsedGrams!!, 0.0001)
        assertEquals("Ryż", preview.single().product!!.name)
        assertTrue(dao.getNutritionForDay(day).isEmpty())
        assertTrue(store.observeAll().first().isEmpty())
        val saved = db.commitDietMeal(catalog, preview, null, day, 42L, "", null, null)
        assertEquals(548, saved.calories)
        assertEquals(548, dao.getNutritionForDay(day).single().calories)
        assertEquals("Ryż", store.observeAll().first().single().name)
    }
}
