package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.RecipeProposal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transkrypt z mikrofonu trafia do istniejącego KitchenBrain: te same narzędzia i potwierdzenie zapisu, a głos dostaje tylko krótkie podsumowanie bez liczb odżywczych. */
class VoiceKitchenTest {
    private class Fixture(var exclusions: List<FoodExclusion> = emptyList()) {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts()); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { exclusions }, { LookupResult.Failed("atrapa") }, scope) }
    }

    private fun act(tool: String, args: String) = """{"tool":"$tool","args":$args}"""
    private fun json(reply: String, actions: List<String> = emptyList()) = """{"reply":"$reply","actions":[${actions.joinToString(",")}],"ignored":[]}"""

    @Test fun `wypowiedz z mikrofonu buduje szkic tymi samymi narzedziami, zapis dziennika nadal wymaga potwierdzenia`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""), act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        f.llm.reply(json("Dodano jajka i ryż do szkicu."))
        val r = c.sendForVoice("dodaj sto gramów jajek i sto gramów ryżu")
        assertNull(r.error)
        assertEquals("wartosci szkicu liczy kod", 500.0, c.state.value.evaluation!!.calculation!!.totals.macros.kcal, 1e-9)
        assertTrue("nic nie trafilo do dziennika bez potwierdzenia", f.writer.meals.isEmpty())
        assertEquals(2, c.state.value.messages.size)
        assertEquals("transkrypt jest wiadomoscia uzytkownika w czacie", "dodaj sto gramów jajek i sto gramów ryżu", c.state.value.messages.first().text)
        assertTrue(r.spoken.isNotBlank())
    }

    @Test fun `glos nie czyta liczb odzywczych ani listy ze szkicu`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""))))
        // jednoznaczne dodanie: odpowiedź składa kod; głos czyta tylko linię bez liczb („Dodano do szkicu: …”), nie ilość ani wartości
        val r = c.sendForVoice("dodaj sto gramów jajek")
        assertFalse(r.spoken.contains("kcal")); assertFalse(r.spoken.contains("białka")); assertFalse(r.spoken.any { it.isDigit() })
        assertTrue(r.spoken, r.spoken.startsWith("Dodano do szkicu"))
    }

    @Test fun `blad modelu wraca jako komunikat dla silnika, nie jako czytana odpowiedz`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.fail("brak sieci")
        val r = c.sendForVoice("dodaj jajka", askAi = true)
        assertEquals("", r.spoken); assertNotNull(r.error)
    }

    @Test fun `zajety asystent - polecenie glosowe jest odrzucone z komunikatem`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        val gate = kotlinx.coroutines.CompletableDeferred<Result<String>>()
        f.llm.custom { _, _ -> gate.await() }
        c.send("dodaj jajka")
        val r = c.sendForVoice("dodaj ryż")
        assertTrue(r.error!!.contains("poczekaj")); assertEquals("", r.spoken)
        gate.complete(Result.success(json("ok"))); c.join()
    }

    @Test fun `podsumowanie glosowe - propozycja przepisu to nazwa i odeslanie do ekranu`() {
        val p = RecipeProposal("Owsianka z bananem", 2, 10, emptyList(), listOf("Zagotuj mleko."), emptyList())
        val view = ProposalView(p, emptyList(), null)
        val r = TurnResult("długi tekst przepisu z 350 g mleka i 80 g płatków", emptyList(), emptyList(), null, null, null, false, proposal = view)
        assertEquals("Propozycja przepisu: Owsianka z bananem. Szczegóły i przyciski są na ekranie.", VoiceSummary.of(r))
    }

    @Test fun `podsumowanie glosowe - oczekujacy zapis przypomina o potwierdzeniu na ekranie`() {
        val pending = com.bioos.domain.kitchen.PendingAction.SaveMeal(com.bioos.domain.dishes.MealType.BREAKFAST, null, "Śniadanie", 1)
        val r = TurnResult("Gotowe do zapisu.", emptyList(), emptyList(), pending, null, null, false)
        assertEquals("Gotowe do zapisu. Zapis czeka na potwierdzenie na ekranie.", VoiceSummary.of(r))
    }
}
