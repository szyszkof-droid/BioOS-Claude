package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przeskalowanie wpisu (proporcjonalna zmiana zjedzonej ilości) skaluje też zapisane składniki (v35) — edycja składników nie wraca do starej gramatury. */
class LogEditIngredientsTest {
    private fun log(json: String?) = NutritionLogEntity(dayKey = "2026-11-24", timestampMs = 1, mealDescription = "Zupa (200 g z 400 g)", calories = 200, proteinG = 10, fatG = 5, carbsG = 30, ingredientsJson = json)

    @Test fun `skladniki skaluja sie razem z iloscia`() {
        val json = IngredientsJson.encode(listOf(IngredientRef(1, "Ryż", 100.0), IngredientRef(2, "Olej", 10.0)))
        val r = LogEdit.rescale(log(json), 100.0) as LogEdit.Result.Ok
        assertEquals(listOf(50.0, 5.0), IngredientsJson.decode(r.log.ingredientsJson)!!.map { it.grams })
        assertEquals(100, r.log.calories)
    }

    @Test fun `wpis bez skladnikow zostaje bez skladnikow`() {
        val r = LogEdit.rescale(log(null), 100.0) as LogEdit.Result.Ok
        assertNull(r.log.ingredientsJson)
    }

    @Test fun `uszkodzony zapis zostaje bez zmian`() {
        assertEquals("zepsute", LogEdit.scaleIngredients("zepsute", 2.0)); assertTrue(true)
    }
}
