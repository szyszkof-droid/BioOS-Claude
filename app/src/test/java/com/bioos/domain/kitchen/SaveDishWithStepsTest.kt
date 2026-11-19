package com.bioos.domain.kitchen

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jedna rzecz: danie (z krokami = przepis). „Zapisz jako danie” z czatu zachowuje kroki szkicu (np. po „Dodaj do szkicu” z propozycji przepisu); bez kroków zapisuje samo danie. */
class SaveDishWithStepsTest {
    private fun grams(g: Double) = Quantity(grams = g)

    @Test fun `zapis dania z czatu przekazuje kroki szkicu`() = runBlocking {
        val e = Kit.Env()
        e.executor.execute(ToolCall.AddIngredient("jajka", grams(120.0)))
        e.executor.execute(ToolCall.AddStep("Rozbij jajka.", null)); e.executor.execute(ToolCall.AddStep("Usmaż na patelni.", null))
        val ask = e.executor.execute(ToolCall.SaveDish("Jajecznica")) as ToolResult.NeedsConfirmation
        val done = e.executor.confirm(ask.pending)
        assertTrue(done.message, done is ToolResult.Committed)
        assertEquals(listOf(listOf("Rozbij jajka.", "Usmaż na patelni.")), e.writer.savedSteps)
        assertEquals(listOf("Jajecznica"), e.writer.dishes)
    }

    @Test fun `zapis dania bez krokow nie dopisuje krokow`() = runBlocking {
        val e = Kit.Env()
        e.executor.execute(ToolCall.AddIngredient("ryż", grams(100.0)))
        val ask = e.executor.execute(ToolCall.SaveDish("Ryż")) as ToolResult.NeedsConfirmation
        e.executor.confirm(ask.pending)
        assertEquals(listOf(emptyList<String>()), e.writer.savedSteps)
    }
}
