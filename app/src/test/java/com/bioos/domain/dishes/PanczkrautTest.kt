package com.bioos.domain.dishes

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
import com.bioos.ui.dishes.RecipeFormState
import org.junit.Assert.*
import org.junit.Test

class PanczkrautTest {
    private val measure = "4 łyżki oleju do smażenia lub smalcu"
    private val oil = ProductData(2, "Olej Rzepakowy", brand = "Kaufland", nutrients = Nutrients100(900.0, 0.0, 100.0, 0.0), source = ProductSource.OFF)
    private val lard = oil.copy(id = 3, name = "Lard", brand = null, tbspG = 12.8)
    private fun saved(vararg items: RecipeIngredient) = RecipeCard(1, "Ciapkapusta", items.toList(), listOf("Gotuj"), 60, null, 4, null, null, "", emptyList(), "PASTE", false, null, null, false, 1)

    @Test fun selectedFatUsesSharedVolumeEvenAfterReopening() {
        val state = RecipeFormState.fromRecipe(saved(RecipeIngredient(oil.id, oil.name, 0.0, measure)))
        val original = state.lines.single()
        assertTrue(original.altQty)
        assertEquals(2, original.choiceNames.size)
        val chosenOil = FormLines.regram(original, oil)
        assertEquals("56", chosenOil.grams)
        val chosenLard = FormLines.select(chosenOil.copy(qtyOk = true), lard)
        assertEquals("51,2", chosenLard.grams)
        assertFalse(chosenLard.qtyOk)
        assertEquals("56", FormLines.select(chosenLard, oil).grams)
        assertEquals("", FormLines.select(chosenLard, oil.copy(name = "Mieszanka", id = 4)).grams)
        val accepted = state.copy(lines = listOf(chosenLard.copy(qtyOk = true, estimated = false)))
        val stored = accepted.toWrite(RecipeStatus.READY).ingredients.single()
        assertEquals(0, RecipeReview.pending(saved(stored)))
        assertTrue(RecipeFormState.fromRecipe(saved(stored)).lines.single().qtyOk)
    }

    @Test fun groundAndWholePepperHaveDifferentSpoonWeights() {
        val p = oil.copy(name = "Spices, pepper, black")
        val qty = QuantityParser.parse("pół łyżeczki pieprzu")
        assertEquals(1.15, QuantityResolver.grams(qty, p, "pieprz mielony")!!.grams, 0.00001)
        assertEquals(1.45, QuantityResolver.grams(qty, p, "ziarna pieprzu")!!.grams, 0.00001)
        val previous = FormLine(p.id, p.name, "1,8", qty = qty)
        assertEquals("1,8", FormLines.regram(previous, p).grams)
    }
}
