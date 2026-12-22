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

    @Test fun replacementPreservesOriginalAndAddsOnlyOneExtraEntry() = runBlocking {
        val original = NutritionLogEntity(dayKey = day, timestampMs = 10L, mealDescription = "Test",
            calories = 100, proteinG = 2, fatG = 3, carbsG = 4)
        val id = dao.insertNutritionLog(original)
        db.commitDietMeal(catalog, listOf(row), original, "2026-01-02", 42L, "", "lunch", id)
        val entries = dao.getNutritionForDay(day).sortedBy { it.timestampMs }
        assertEquals(listOf(548, 100), entries.map { it.calories })
        assertEquals(listOf(10L, 11L), entries.map { it.timestampMs })
        assertEquals(id, entries.first().id)
        assertEquals(listOf("lunch", "lunch"), entries.map { it.mealType })
    }
}
