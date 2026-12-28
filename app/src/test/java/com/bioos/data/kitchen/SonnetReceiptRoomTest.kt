package com.bioos.data.kitchen

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.products.*
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

/** SON-004. Baza Robolectric o własnej losowej nazwie. Zero danych użytkownika. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SonnetReceiptRoomTest {
    private enum class Action { REOPEN, SAME_AMOUNT, CLEAR_AND_RESTORE, REAL_CHANGE }
    private fun checkReceipt(action: Action) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val name = "sonnet-audit-" + UUID.randomUUID() + ".db"
        fun open() = Room.databaseBuilder(app, BioDatabase::class.java, name).build()
        var db = open()
        val lunch = ToolCall.SaveMeal(MealType.LUNCH, null, null)
        fun repo() = KitchenRepository(RoomKitchenStore(db.bioDao()))
        fun executor(id: Long, repository: KitchenRepository): KitchenToolExecutor {
            val dao = db.bioDao()
            val store = RoomProductStore(dao)
            val products = ProductRepository(store, OffSource { error("offline") })
            return KitchenWiring.create(KitchenLlm { _, _ -> error("offline") }, repository, store,
                products, DishService(RoomDishStore(db), store), dao, { emptyList() }).session(id).executor
        }
        try {
            val product = RoomProductStore(db.bioDao()).insert(Kit.product(0, "Kasza", n = Kit.rice), 1)
            val r1 = repo()
            val id = r1.newConversation()
            val initial = KitchenDraft("Kasza", listOf(IngredientRef(product, "Kasza", 100.0)), portions = 2)
            r1.saveDraft(id, initial)
            val first = executor(id, r1)
            val ask = first.execute(lunch) as ToolResult.NeedsConfirmation
            val logId = checkNotNull((first.confirm(ask.pending) as ToolResult.Committed).id)
            db.close()
            db = open()
            val r2 = repo()
            val next = executor(id, r2)
            assertEquals(initial, r2.draft(id))
            assertTrue(next.savedMealState()?.matchesDraft == true)
            when (action) {
                Action.REOPEN -> Unit
                Action.CLEAR_AND_RESTORE -> {
                    // Odtwarza zapis repozytorium spod undoNewDraft w 4b2a99c. Bez weryfikacji przycisku Compose.
                    val before = r2.draft(id)
                    assertTrue(next.newDraft() is ToolResult.Ok)
                    assertTrue(r2.draft(id).ingredients.isEmpty())
                    r2.saveDraft(id, before)
                }
                Action.SAME_AMOUNT, Action.REAL_CHANGE -> {
                    val amount = if (action == Action.SAME_AMOUNT) 100.0 else 130.0
                    val change = ToolCall.ChangeAmount("Kasza", Quantity(grams = amount))
                    assertTrue(next.execute(change, localOnly = true) is ToolResult.Ok)
                    assertEquals(amount, r2.draft(id).ingredients.single().grams, 0.001)
                }
            }
            if (action == Action.REAL_CHANGE) {
                assertTrue(next.execute(lunch) is ToolResult.NeedsConfirmation)
            } else {
                assertEquals(initial, r2.draft(id))
                assertTrue("Zgubiono pokwitowanie po $action", next.savedMealState()?.matchesDraft == true)
                assertTrue("Duplikat możliwy po $action", next.execute(lunch) is ToolResult.Rejected)
            }
            assertEquals(logId, db.bioDao().logsWithIngredients().single().id)
        } finally {
            db.close()
            app.deleteDatabase(name)
        }
    }
    @Test fun simpleRestart() = checkReceipt(Action.REOPEN)
    @Test fun unchangedGramsAfterRestart() = checkReceipt(Action.SAME_AMOUNT)
    @Test fun undoClearingAfterRestart() = checkReceipt(Action.CLEAR_AND_RESTORE)
    @Test fun changedGramsRequireConfirmation() = checkReceipt(Action.REAL_CHANGE)
}
