package com.bioos.audit

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PendingVariantTest {
    private val raw = Kit.product(40, "Ryż biały długoziarnisty, surowy", n = Kit.rice,
        aliases = listOf("ryż", "ryż basmati"))
    private val dry = "ryż basmati suchego"
    private val other = Kit.product(41, "Makaron pełnoziarnisty surowy", n = Kit.rice, aliases = listOf("makaron"))
    private val milk = Kit.product(42, "Mleko 2%", n = Kit.rice)
    private fun kitchen() = Kit.Env(Kit.FakeCatalog(mutableListOf(raw, other, milk)))

    private fun pending(name: String, grams: Double) = runBlocking {
        val env = kitchen()
        val r = env.executor.execute(ToolCall.AddIngredient(name, Quantity(grams = grams)), localOnly = true)
        val entry = env.drafts.load().ingredients.singleOrNull()
        assertNotNull("$name / $r", entry)
        assertNull(entry!!.productId)
        assertEquals(name, entry.name)
        assertEquals(grams, entry.grams, 0.0001)
        assertTrue(env.catalog.aiAsked.isEmpty())
        assertTrue(env.writer.meals.isEmpty())
    }

    @Test fun riceAfterPreviousSelection() = pending(dry, 70.0)
    @Test fun cookingStateDiffers() = pending("makaron pełnoziarnisty ugotowany", 125.0)
    @Test fun explicitFatPercentage() = pending("mleko 3,2%", 180.0)

    @Test fun incompatibleCandidateDoesNotStealAPieceWeight() = runBlocking {
        val env = kitchen()
        val quantity = Quantity(pieces = 3.0)
        env.executor.execute(ToolCall.AddIngredient("makaron pełnoziarnisty ugotowany", quantity), true)
        val draft = env.drafts.load()
        assertEquals(1, draft.ingredients.size)
        assertNull(draft.ingredients.single().productId)
        assertEquals(listOf(quantity), draft.pendingQuantities.values.toList())
    }

    @Test fun keepsAllThreeLinesAndUnits() = runBlocking {
        val env = kitchen()
        val parsed = IngredientDictation.parse("kurczak zagrodowy pierś 180 gramów, ryż basmati 70 gramów suchego i brokuł na parze 200 gramów", true)
        for (entry in parsed.entries) env.executor.execute(entry.call, true)
        val lines = env.drafts.load().ingredients
        assertEquals(listOf(180.0, 70.0, 200.0), lines.map { it.grams })
        assertEquals(dry, lines[1].name)
        assertNull(lines[1].productId)
        assertEquals("brokuł na parze", lines.last().name)
    }

    @Test fun explicitSelectionStillWorks() = runBlocking {
        val env = kitchen()
        val result = env.executor.execute(ToolCall.AddIngredient(milk.name, Quantity(grams = 250.0), productId = milk.id), true)
        assertTrue(result is ToolResult.Ok)
        assertEquals(milk.id, env.drafts.load().ingredients.single().productId)
    }

    @Test fun regularQuestionDoesNotChangeTheDraft() = runBlocking {
        val env = kitchen()
        val before = env.drafts.load()
        val result = env.executor.execute(ToolCall.AddIngredient("makaron pełnoziarnisty ugotowany", Quantity(grams = 120.0)), false)
        assertTrue(result is ToolResult.Ambiguous)
        assertEquals(before, env.drafts.load())
    }
}
