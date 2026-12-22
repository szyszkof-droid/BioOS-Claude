package com.bioos.data.nutrition

import android.app.Application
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
}
