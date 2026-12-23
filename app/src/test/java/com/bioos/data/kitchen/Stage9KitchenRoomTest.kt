package com.bioos.data.kitchen

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.products.*
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Stage9KitchenRoomTest {
    private fun exercise(change: (ProductData) -> ProductData) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val dao = db.bioDao()
            val store = RoomProductStore(dao)
            val p = ProductData(0, "Ryż", barcode = "5901234123457", source = ProductSource.OWN,
                nutrients = Nutrients100(360.0, 7.0, 1.0, 80.0))
            val saved = store.get(store.insert(p, 1L))!!
            val catalog = RoomProductCatalog(store, ProductRepository(store, { error("Internet") }))
            val service = DishService(RoomDishStore(dao), store)
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            repo.saveDraft(id, KitchenDraft(portions = 1))
            val brain = KitchenBrain(FakeLlm(), repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, ServiceDishWriter(service), Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
            ui.join()
            ui.dictate("125 g ryżu")
            ui.join()
            ui.setMealType(MealType.LUNCH)
            assertTrue(ui.state.value.canSaveMeal)
            assertEquals(saved, ui.state.value.evaluation!!.lines.single().product)
            val changed = change(saved)
            store.update(changed, 2L)
            assertFalse(ui.saveMealOneTap())
            assertEquals(changed, store.get(saved.id))
            assertNull(dao.getNutritionLog(1L))
            assertEquals(125.0, repo.draft(id).ingredients.single().grams, 0.001)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test fun eanRetargetedAfterPreview() = exercise { it.copy(name = "Płatki ryżowe") }
    @Test fun nutritionChangedAfterPreview() = exercise { it.copy(nutrients = Nutrients100(325.0, 6.0, 1.0, 73.0)) }
    @Test fun barcodeChangedAfterPreview() = exercise { it.copy(barcode = "4006381333931") }
    @Test fun portionUnitChangedAfterPreview() = exercise { it.copy(portionBased = true, portionLabel = "1 saszetka") }
}
