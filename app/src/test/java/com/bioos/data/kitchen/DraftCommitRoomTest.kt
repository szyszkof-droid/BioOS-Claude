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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DraftCommitRoomTest {
    private val name = "draft-" + UUID.randomUUID() + ".db"
    private fun open() = Room.databaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java, name).build()

    private fun restart(grams: Double, mode: String) = runBlocking {
        var db = open()
        val lunch = ToolCall.SaveMeal(MealType.LUNCH, null, null)
        fun repo() = KitchenRepository(RoomKitchenStore(db.bioDao()))
        fun executor(id: Long): KitchenToolExecutor {
            val dao = db.bioDao()
            val store = RoomProductStore(dao)
            val products = ProductRepository(store, OffSource { error("offline") })
            return KitchenWiring.create(KitchenLlm { _, _ -> error("offline") }, repo(), store, products,
                DishService(RoomDishStore(db), store), dao, { emptyList() }).session(id).executor
        }
        try {
            val product = RoomProductStore(db.bioDao()).insert(Kit.product(0, "Kasza", n = Kit.rice), 1)
            val initial = KitchenDraft("Kasza", listOf(IngredientRef(product, "Kasza", grams)), portions = 2)
            val id = repo().newConversation()
            repo().saveDraft(id, initial)
            val first = executor(id)
            val other = executor(id)
            val a = first.execute(lunch) as ToolResult.NeedsConfirmation
            val b = other.execute(lunch) as ToolResult.NeedsConfirmation
            val receipt = checkNotNull((first.confirm(a.pending) as ToolResult.Committed).id)
            if (mode == "late") assertTrue(other.confirm(b.pending) is ToolResult.Rejected)
            if (mode == "deleted") db.bioDao().deleteNutritionLog(receipt)
            db.close()
            db = open()
            assertEquals(initial, repo().draft(id))
            val fresh = mode == "another"
            val target = if (fresh) repo().newConversation().also { repo().saveDraft(it, initial) } else id
            if (mode == "edit") repo().saveDraft(id, initial.copy(name = "Kasza z warzywami"))
            val next = executor(target)
            val deliberate = fresh || mode == "edit" || mode == "deleted"
            if (!deliberate) {
                assertTrue(next.savedMealState()?.matchesDraft == true)
                assertTrue(next.execute(lunch) is ToolResult.Rejected)
                assertEquals(receipt, db.bioDao().logsWithIngredients().single().id)
            } else {
                val ask = next.execute(lunch) as ToolResult.NeedsConfirmation
                assertTrue(next.confirm(ask.pending) is ToolResult.Committed)
                assertEquals(if (mode == "deleted") 1 else 2, db.bioDao().logsWithIngredients().map { it.id }.distinct().size)
            }
        } finally { db.close() }
    }

    @Test fun restartAfterCommit() = restart(79.0, "same")
    @Test fun fractionalPortionAfterRestart() = restart(128.75, "same")
    @Test fun delayedConfirmationAfterCommit() = restart(167.0, "late")
    @Test fun sameMealInNewConversation() = restart(177.0, "another")
    @Test fun changedDraftMayBeSaved() = restart(95.0, "edit")
    @Test fun deletedLogDoesNotBlockNewIntent() = restart(166.0, "deleted")
}
