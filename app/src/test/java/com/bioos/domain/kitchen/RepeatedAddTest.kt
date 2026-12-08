package com.bioos.domain.kitchen

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Decyzja 98: nowa wypowiedź z tym samym produktem to NOWA pozycja (nie scalanie); zmiana ilości tylko jawną korektą. */
class RepeatedAddTest {
    private fun add(e: Kit.Env, q: String, qty: Quantity) = runBlocking { e.executor.execute(ToolCall.AddIngredient(q, qty)) }

    @Test fun `2 jajka, 2 jajka XL, 2 jajka - trzy osobne pozycje`() {
        val e = Kit.Env()
        runBlocking { e.executor.execute(ToolCall.SetPieceWeight("jajka", 50.0)) }      // waga sztuki zwykłego jajka (bez rozmiaru)
        add(e, "jajka", Quantity(pieces = 2.0))
        add(e, "jajka", Quantity(pieces = 2.0, eggSize = EggSize.ofEu("xl")))
        add(e, "jajka", Quantity(pieces = 2.0))
        val ing = e.drafts.draft.ingredients
        assertEquals(ing.toString(), 3, ing.size)
        assertTrue(ing[1].name, ing[1].name.contains("XL"))                 // rozmiar widoczny w nazwie pozycji
        assertEquals("2 × 63 g (UE XL)", 126.0, ing[1].grams, 1e-9); assertEquals(100.0, ing[0].grams, 1e-9)
        assertEquals(ing[0].grams, ing[2].grams, 0.0)
    }

    @Test fun `ten sam produkt w gramach dwa razy - dwie pozycje, nie suma`() {
        val e = Kit.Env()
        add(e, "jajka", Quantity(grams = 100.0)); add(e, "jajka", Quantity(grams = 50.0))
        assertEquals(listOf(100.0, 50.0), e.drafts.draft.ingredients.map { it.grams })
    }

    @Test fun `jawna korekta zmienia istniejaca pozycje zamiast dodawac`() {
        val e = Kit.Env()
        add(e, "jajka", Quantity(grams = 100.0))
        runBlocking { e.executor.execute(ToolCall.ChangeAmount("jajka", Quantity(grams = 150.0))) }
        assertEquals(listOf(150.0), e.drafts.draft.ingredients.map { it.grams })
    }
}

/** Odpowiedzi czatu bez form rodzaju: prompt systemowy i końcowy niosą regułę bezosobową (liczy się też na telefonie; tu pilnujemy, że reguła jest w obu promptach). */
class NeutralVoicePromptTest {
    @Test fun `prompt systemowy i koncowy zawieraja regule bezosobowa`() {
        assertTrue(KitchenPrompts.system(emptyList()).contains(KitchenPrompts.NEUTRAL_VOICE))
        assertTrue(KitchenPrompts.finalSystem(AskMode.END).contains(KitchenPrompts.NEUTRAL_VOICE))
        assertTrue(KitchenPrompts.NEUTRAL_VOICE.contains("Dodano do szkicu") && KitchenPrompts.NEUTRAL_VOICE.contains("Zapisano w szkicu"))
        assertTrue("reguła nie może sama zawierać form rodzaju", !Regex("(?i)\\b\\p{L}+(łem|łam)\\b").containsMatchIn(KitchenPrompts.NEUTRAL_VOICE.replace("-łem/-łam", "")))
    }
}
