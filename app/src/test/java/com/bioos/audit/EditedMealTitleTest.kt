package com.bioos.audit

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.LogEdit
import com.bioos.domain.nutrition.ProductLogTitle
import org.junit.Assert.*
import org.junit.Test

class EditedMealTitleTest {
    private val food = IngredientRef(91L, "Makaron", 90.0)
    private fun meal(title: String) = NutritionLogEntity(
        id = 16, dayKey = "2026-03-26", timestampMs = 100L, mealDescription = title,
        calories = 270, proteinG = 12, fatG = 2, carbsG = 51,
        estimateSource = EstimateSource.DATABASE,
        ingredientsJson = IngredientsJson.encode(listOf(food))
    )

    private fun roundTrip(name: String, suffix: String, amount: Double) {
        val updated = ProductLogTitle.current(meal("$name ($suffix)"), listOf(food.copy(grams = amount)), true)
        val parsed = requireNotNull(LogEdit.parse(updated)) { updated }
        assertEquals(name, parsed.name)
        assertEquals(amount, parsed.amount, 0.000001)
        assertEquals(LogEdit.Unit.GRAMS, parsed.unit)
        assertEquals(updated, LogEdit.describe(parsed))
        assertEquals(suffix.endsWith("~"), parsed.rest.contains('~'))
    }

    @Test fun halfWithEstimatedWeight() = roundTrip("Sos", "90 g z 180 g ~", 110.0)
    @Test fun changedWholeEstimatedWeight() = roundTrip("Makaron", "90 g z 90 g ~", 80.0)
    @Test fun changedPortionsWithEstimatedWeight() = roundTrip("Własne danie", "1 z 4 porcji ~", 69.5)
    @Test fun exactWeight() = roundTrip("Mix", "90 g z 270 g", 100.0)
    @Test fun estimatedWeightRetainsAnnotationWhenRenamed() {
        val log = meal("Obiad (90 g ~)")
        assertEquals("Zupa (90 g ~)", LogEdit.rename(log, "Zupa").mealDescription)
    }
    @Test fun manualParentheticalTitleIsNotAnAmount() {
        val title = "Makaron (wersja 2)"
        assertNull(LogEdit.parse(title))
        assertEquals(title, ProductLogTitle.current(meal(title), listOf(food.copy(grams = 110.0)), true))
    }
}
