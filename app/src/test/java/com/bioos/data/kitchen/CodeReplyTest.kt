package com.bioos.data.kitchen

import com.bioos.domain.kitchen.AddOrigin
import com.bioos.domain.kitchen.DraftLine
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Faza 2 z kodu (decyzja 101): jednoznaczny wynik → odpowiedź z kodu (bezosobowa, wartości z bazy); wątpliwości, pytania i błędy → null (odpowiada model). */
class CodeReplyTest {
    private val rice = Kit.product(1, "Ryż", n = Nutrients100(360.0, 7.0, 1.0, 80.0))
    private fun addLine(name: String = "ryż", g: Double = 100.0) = ActionLine("AddIngredient", "Ok", "Dodano do szkicu: $name $g g.", ToolCall.AddIngredient(name, Quantity(grams = g)), ToolResult.Ok("Dodano do szkicu: $name.", draftChanged = true, origin = AddOrigin.LOCAL))
    private fun draftLine(g: Double = 100.0) = DraftLine(1, "Ryż", g, rice, null)

    @Test fun `jedno dodanie - bezosobowo, wartosci liczone z bazy, pierwsza linia bez liczb`() {
        val t = CodeReply.compose(listOf(addLine()), listOf(draftLine()), 0)!!
        assertEquals("Dodano do szkicu: Ryż.\n100 g — 360 kcal, B 7 g, T 1 g, W 80 g", t)
        assertFalse(t.lines().first().any { it.isDigit() })
        assertFalse("bez form rodzaju", Regex("(?i)\\b\\p{L}+(łem|łam)\\b").containsMatchIn(t))
    }

    @Test fun `dwa dodania i pozycje do uzupelnienia`() {
        val rice2 = DraftLine(2, "Ryż", 50.0, rice, null)
        val t = CodeReply.compose(listOf(addLine(), addLine(g = 50.0)), listOf(draftLine(), rice2), 2)!!
        assertTrue(t, t.contains("100 g — 360 kcal") && t.contains("50 g — 180 kcal") && t.endsWith("Do uzupełnienia: 2."))
    }

    @Test fun `usuniecie i zmiana ilosci - komunikat narzedzia (bezosobowy)`() {
        val rm = ActionLine("RemoveIngredient", "Ok", "Usunięto ze szkicu: Ryż 100 g.", ToolCall.RemoveIngredient("ryż"), ToolResult.Ok("Usunięto ze szkicu: Ryż 100 g.", draftChanged = true))
        assertEquals("Usunięto ze szkicu: Ryż 100 g.", CodeReply.compose(listOf(rm), emptyList(), 0))
    }

    @Test fun `watpliwosci pytania i bledy - null, odpowiada model`() {
        val needAmount = ActionLine("AddIngredient", "NeedAmount", "BEZ ILOŚCI", ToolCall.AddIngredient("ryż", Quantity()), ToolResult.NeedAmount("brak ilości", 1, "ryż", rice))
        assertNull(CodeReply.compose(listOf(needAmount), emptyList(), 1))
        val rejected = ActionLine("AddIngredient", "Rejected", "x", ToolCall.AddIngredient("ryż", Quantity(grams = 1.0)), ToolResult.Rejected("nie"))
        assertNull(CodeReply.compose(listOf(rejected), emptyList(), 0))
        val question = ActionLine("AddIngredient", "Ok", "Ile gram waży jedna sztuka?", ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)), ToolResult.Ok("Ile gram waży jedna sztuka?", draftChanged = true, origin = AddOrigin.LOCAL))
        assertNull("pytanie w treści", CodeReply.compose(listOf(question), listOf(draftLine()), 0))
        assertNull("mieszane: jedno udane, jedno z pytaniem", CodeReply.compose(listOf(addLine(), needAmount), listOf(draftLine()), 1))
        assertNull(CodeReply.compose(emptyList(), emptyList(), 0))
    }

    @Test fun `dodanie bez nowej linii w szkicu (przypisanie do czekajacej) nie jest jednoznaczne`() {
        assertNull(CodeReply.compose(listOf(addLine()), emptyList(), 0))
        assertNotNull(CodeReply.compose(listOf(addLine()), listOf(draftLine()), 0))
    }
}
