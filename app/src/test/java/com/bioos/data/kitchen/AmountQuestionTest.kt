package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Składnik bez ilości („kakao Deco Moreno”): jest w szkicu jako „brak ilości”, UI pokazuje kartę z polem; końcowa odpowiedź nie ukrywa pytania ani nie twierdzi, że dodano składniki. */
class AmountQuestionTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts()); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { emptyList() }, drafts, catalog)
            }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope) }
    }

    private fun act(tool: String, args: String) = """{"tool":"$tool","args":$args}"""
    private fun json(reply: String, actions: List<String> = emptyList()) = """{"reply":"$reply","actions":[${actions.joinToString(",")}],"ignored":[]}"""

    @Test fun `skladnik bez ilosci trafia do szkicu jako brak ilosci, a koncowa odpowiedz o dodaniu jest odrzucona`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"kakao Deco Moreno"}"""))))
        f.llm.reply("Składniki zostały dodane.")                                        // model twierdzi, że dodał — a ilości nie ma
        c.send("dodaj kakao Deco Moreno"); c.join()
        val ev = c.state.value.evaluation!!
        assertEquals(1, ev.lines.size); assertTrue(ev.lines.single().needsAmount); assertEquals(1, ev.missingAmount.size)
        assertEquals("Kakao ciemne", ev.lines.single().name)
        assertFalse("szkic bez ilosci nie moze byc zapisany", ev.savable)
        val text = c.state.value.messages.last().text
        assertFalse(text, text.contains("Składniki zostały dodane"))
        assertTrue(text, text.contains("BEZ ILOŚCI") && text.contains("Podaj ilość"))
        assertTrue(c.state.value.lastActions.single().result is com.bioos.domain.kitchen.ToolResult.NeedAmount)
    }

    @Test fun `karta ilosci - ustawienie gramow uzupelnia skladnik i liczy sumy z kodu`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"kakao Deco Moreno"}"""))))
        f.llm.reply("Podaj ilość kakao.")
        c.send("kakao Deco Moreno"); c.join()
        assertNull("bez ilosci nie ma sum", c.state.value.evaluation!!.calculation)
        c.setAmount(1, 10.0, null)
        val ev = c.state.value.evaluation!!
        assertTrue(ev.missingAmount.isEmpty()); assertEquals(10.0, ev.lines.single().grams, 0.0)
        assertTrue(ev.calculation!!.totals.macros.kcal > 0.0)
    }

    @Test fun `karta ilosci - sztuki przelicza kod, a zero i pustka sa odrzucone z komunikatem`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.catalog.products[0] = f.catalog.products[0].copy(pieceWeightG = 55.0)
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"jajka"}"""))))
        f.llm.reply("Podaj ilość jajek.")
        c.send("jajka"); c.join()
        c.setAmount(1, null, null)
        assertTrue(c.state.value.notices.any { it.text.contains("Wpisz ilość") })
        assertTrue(c.state.value.evaluation!!.lines.single().needsAmount)
        c.setAmount(1, null, 2.0)
        val line = c.state.value.evaluation!!.lines.single()
        assertFalse(line.needsAmount); assertTrue(line.grams > 0.0)
    }

    @Test fun `pytanie modelu bez akcji zostaje widoczne i nie jest zastapione ogolnym tekstem`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Ile gramów kakao Deco Moreno dodać?"))
        c.send("dodaj kakao Deco Moreno", askAi = true); c.join()
        assertEquals("Ile gramów kakao Deco Moreno dodać?", c.state.value.messages.last().text)
        assertTrue(c.state.value.evaluation == null || c.state.value.evaluation!!.lines.isEmpty())
    }
}
