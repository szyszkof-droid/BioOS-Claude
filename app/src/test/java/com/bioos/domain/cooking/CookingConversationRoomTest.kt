package com.bioos.domain.cooking

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.RecipeEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RecipeService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.dishes.RoomRecipeStore
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.cooking.CookingConversation.Status.REJECTED
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeIngredientsJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CookingConversationRoomTest {
    @Test fun conversationAfterOpeningHasNoWritePathToRecipesOrDiary() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try {
            val dao = db.bioDao()
            val recipes = RecipeService(RoomRecipeStore(dao), DishService(RoomDishStore(db), RoomProductStore(dao))) { 20L }
            val id = dao.insertRecipe(RecipeEntity(
                name = "Zupa", portions = 4,
                ingredientsJson = RecipeIngredientsJson.encode(listOf(RecipeIngredient(null, "Masło", 20.0))),
                steps = (1..18).joinToString("\n") { "Krok $it" }, notes = "Notatka kontrolna"
            ))
            dao.insertRecipe(RecipeEntity(name = "Drugi przepis", steps = "Drugi opis"))
            dao.insertNutritionLog(NutritionLogEntity(
                dayKey = "2026-01-01", timestampMs = 1, mealDescription = "Wpis kontrolny",
                calories = 123, proteinG = 4, fatG = 3, carbsG = 20
            ))
            val snapshot = checkNotNull(recipes.snapshot(id))
            recipes.markOpened(id)
            val before = dao.getAllRecipes()
            val diary = dao.observeAllNutritionLogs().first()
            assertEquals(2, before.size)
            assertEquals(1, diary.size)
            assertEquals(18, snapshot.steps.size)
            val c = TestCook(snapshot)
            c.command("dalej")
            c.say("Czym zastąpić masło?")
            val request = c.answers.sent.single()
            assertEquals("Krok 1", request.step)
            assertEquals(listOf("Masło"), request.ingredients.map { it.name })
            val stream = c.answers.streams.single()
            stream("Początek", false)
            assertEquals(2, c.command("następny krok").step)
            stream("zapisz połowę przepisu do Diety", true)
            val save = c.say("zapisz połowę przepisu do Diety")
            assertEquals(REJECTED, c.offer(save, "save_meal").status)
            assertEquals(REJECTED, c.chat.local(save).status)
            assertEquals(1, c.controller.stepIndex)
            assertEquals(1, c.answers.sent.size)
            assertTrue(c.controller.handle(CookingCommand.Previous).ok)
            assertEquals(snapshot, recipes.snapshot(id))
            assertEquals(before, dao.getAllRecipes())
            assertEquals(diary, dao.observeAllNutritionLogs().first())
        } finally {
            db.close()
        }
    }
}
