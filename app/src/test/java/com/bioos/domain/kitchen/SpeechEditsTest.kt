package com.bioos.domain.kitchen

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Poprawki i usunięcia z mowy rozwiązywane w kodzie: parser fraz oraz wykonanie na szkicu (nazwa → pozycja, także po polskim aliasie produktu o angielskiej nazwie). */
class SpeechEditsTest {
    private fun p(t: String) = SpeechEdits.parse(t)

    @Test fun `usun - warianty polecenia i dopelnienie`() {
        assertEquals(SpeechEdit.Remove("cebulę"), p("Usuń cebulę."))
        assertEquals(SpeechEdit.Remove("jajka"), p("usuń jajka"))
        assertEquals(SpeechEdit.Remove("masło"), p("Proszę usunąć masło".replace("usunąć", "usuń")))
        assertEquals(SpeechEdit.Remove("mleko"), p("Skasuj mleko ze szkicu."))
        assertEquals(SpeechEdit.Remove("ser"), p("Nie, wyrzuć ser"))
    }

    @Test fun `zamiana ostatniej pozycji - bez ilosci`() {
        assertEquals(SpeechEdit.ReplaceLast("mleko 2%", false), p("Nie, to było mleko 2%."))
        assertEquals(SpeechEdit.ReplaceLast("mleko dwa procent", false), p("Nie, to było mleko dwa procent."))
        assertEquals(SpeechEdit.ReplaceLast("mleko 3,2 proc", false), p("nie to było mleko 3,2 proc"))
        assertEquals(SpeechEdit.ReplaceLast("jogurt naturalny", false), p("Nie, chodziło o jogurt naturalny"))
        assertEquals(SpeechEdit.ReplaceLast("masło", false), p("Poprawka: masło"))
        assertEquals(SpeechEdit.ReplaceLast("ser żółty", false), p("Nie, miało być ser żółty."))
    }

    @Test fun `zamiana z nowa iloscia`() {
        assertEquals(SpeechEdit.ReplaceLast("trzy jajka", true), p("Nie, to było trzy jajka."))
        assertEquals(SpeechEdit.ReplaceLast("200 g twarogu", true), p("nie, to było 200 g twarogu"))
        assertEquals(SpeechEdit.ReplaceLast("pół szklanki mąki", true), p("Nie, to było pół szklanki mąki"))
    }

    @Test fun `zwykle wypowiedzi i bledy rozpoznawania nie sa poprawkami`() {
        for (t in listOf("Dodaj dwa jajka", "sto gramów twarogu", "posyp cebulę", "Ile to razem?", "to było dobre", "nie wiem", "", "Kochanie, gdzie są kluczyki?", "usuń")) assertNull(t, p(t))
    }

    // ---------- wykonanie na szkicu ----------

    private fun env(): Kit.Env {
        val e = Kit.Env()
        e.catalog.products += listOf(
            Kit.product(21, "Onions, raw", n = Nutrients100Local.onion, aliases = listOf("cebula", "cebule")),
            Kit.product(22, "Eggs, whole, raw", n = Kit.egg, piece = 50.0, aliases = listOf("jajka", "jajko"))
        )
        return e
    }

    private fun apply(e: Kit.Env, text: String): ToolResult? = runBlocking {
        when (val edit = p(text)) {
            is SpeechEdit.Remove -> e.executor.execute(ToolCall.RemoveIngredient(edit.target))
            is SpeechEdit.ReplaceLast -> {
                val last = e.drafts.draft.ingredients.last(); val idx = e.drafts.draft.ingredients.size
                e.executor.execute(ToolCall.ReplaceIngredient(idx.toString(), edit.phrase, Quantity(grams = last.grams), apply = true))
            }
            is SpeechEdit.Replace -> e.executor.execute(ToolCall.ReplaceIngredient(edit.target, edit.replacement, Quantity(), apply = true))
            // jak SpeechEditRunner: liczba porcji docelowa albo porcje szkicu × współczynnik
            is SpeechEdit.ScalePortions -> e.executor.execute(ToolCall.ScalePortions(edit.portions ?: Math.round((e.drafts.draft.portions ?: 1) * (edit.factor ?: 1.0)).toInt()))
            null -> null
        }
    }

    @Test fun `usun cebule - pozycja o angielskiej nazwie znaleziona po polskim aliasie`() = runBlocking {
        val e = env()
        e.executor.execute(ToolCall.AddIngredient("cebula", Quantity(grams = 150.0), productId = 21)); e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(grams = 100.0), productId = 22))
        assertEquals(2, e.drafts.draft.ingredients.size)
        val r = apply(e, "Usuń cebulę.")
        assertTrue(r.toString(), r is ToolResult.Ok)
        assertEquals(1, e.drafts.draft.ingredients.size); assertEquals("Eggs, whole, raw", e.drafts.draft.ingredients.single().name)
    }

    @Test fun `usun jajka - cala sekwencja z nagrania - dwa jajka, poprawka, usuniecie`() = runBlocking {
        val e = env()
        e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(grams = 100.0), productId = 22))
        // „nie, to było mleko 2%” po mleku: zamiana ostatniej pozycji, gramatura zostaje
        e.executor.execute(ToolCall.AddIngredient("mleko 3,2%", Quantity(grams = 250.0), productId = 9))
        val r = apply(e, "Nie, to było mleko 2%.")
        assertTrue(r.toString(), r is ToolResult.Simulated && r.message.contains("zastosowana"))
        assertEquals(2, e.drafts.draft.ingredients.size); assertEquals(250.0, e.drafts.draft.ingredients.last().grams, 0.0); assertTrue(e.drafts.draft.ingredients.last().name, e.drafts.draft.ingredients.last().name.contains("2%"))
        assertTrue(apply(e, "Usuń jajka") is ToolResult.Ok)
        assertEquals(1, e.drafts.draft.ingredients.size)
    }

    @Test fun `usun nieistniejacy skladnik - jawny komunikat, szkic bez zmian`() = runBlocking {
        val e = env(); e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(grams = 100.0), productId = 22))
        val r = apply(e, "Usuń cebulę")
        assertTrue(r is ToolResult.Rejected); assertEquals(1, e.drafts.draft.ingredients.size)
    }

    private object Nutrients100Local { val onion = com.bioos.domain.products.Nutrients100(40.0, 1.1, 0.1, 9.3) }
}
