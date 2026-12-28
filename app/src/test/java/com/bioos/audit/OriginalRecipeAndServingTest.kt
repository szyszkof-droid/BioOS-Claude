package com.bioos.audit

import com.bioos.data.dishes.*
import com.bioos.domain.dishes.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OriginalRecipeAndServingTest {
    private val dish = DishCard(9, "Mus", "owoce", 225, 501, 6, 2, 15, emptyList(), "",
        emptyList(), "PASTE", false, null, true, true)

    @Test fun roundingIsTheSameAsInTheEntry() {
        assertTrue(dish.portionLabel(1.0, true)!!.contains("251 kcal"))
        assertEquals(dish.portionLabel(1.0, true), dish.portionLabel(112.5, false))
    }

    @Test fun weighedDishAndEstimatedWeightAreDistinct() {
        val cooked = dish.copy(weightG = 375, kcal = 490)
        assertTrue(cooked.energyBasis!!.contains("130,67 kcal/100 g"))
        assertFalse(cooked.energyBasis!!.contains("ok."))
        assertTrue(cooked.copy(weightApproximate = true).energyBasis!!.contains("ok."))
    }

    @Test fun cannotSuggestMoreThanTheWholeOrADishWithUnknownWeight() {
        assertNull(dish.portionLabel(2.5, true))
        assertNull(dish.portionLabel(Double.NaN, false))
        assertNull(dish.copy(portions = null).portionLabel(1.0, true))
        assertNull(dish.copy(weightG = 0).energyBasis)
    }

    private fun original(title: String, lines: String): RecipeDraft = runBlocking {
        val html = """<html><script type="application/ld+json">{"@type":"Recipe","name":"$title","recipeIngredient":[$lines],
            "recipeInstructions":["Preheat the oven and mix the flour with the butter in a large bowl.","Bake for 25 minutes until golden brown."]}</script></html>"""
        val url = "https://example.com/cake"
        val parser = RecipeImportService(null, IngredientMatcher { error("unexpected matching") })
        val result = RecipeLinkService(PageFetcher { FetchResult.Ok(html, url) }, parser).fetchAndParse(url)
        val pending = result as LinkImportResult.NeedsAi
        val draft = requireNotNull(pending.original)
        assertEquals(url, draft.recipe.source)
        assertEquals(title, draft.recipe.name)
        assertEquals(RecipeLang.EN, draft.recipe.language)
        assertEquals(draft.recipe.steps, draft.recipe.originalSteps)
        assertTrue(draft.lines.none { it.ready })
        draft
    }

    @Test fun localOriginalPreservesFraction() {
        val result = original("Cinnamon rolls", """"1/2 cup sugar", "200 g flour", "2 eggs"""")
        assertTrue(result.recipe.originalText!!.contains("1/2 cup sugar"))
        assertTrue(result.lines.any { it.measure == "1/2 cup sugar" })
    }

    @Test fun sameIngredientRemainsTwiceInSourceSections() {
        val result = original("Peach pie", """"Pastry:", "120 g flour", "1/2 cup butter", "Filling:", "10 g flour", "2 peaches"""")
        assertEquals(listOf("Pastry", "Filling"), result.lines.filter { it.measure?.endsWith("flour") == true }.map { it.role })
    }
}
