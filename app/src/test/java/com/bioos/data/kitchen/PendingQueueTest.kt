package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.AnswerMatcher
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.PendingAnswer
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kolejka „do uzupełnienia”: pozycje zawsze trafiają do szkicu, pytania można pominąć, odpowiedź rozpoznawana tylko jednoznacznie, nowy składnik nie zamyka otwartego pytania. */
class PendingQueueTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts()); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope) }
    }

    private fun act(tool: String, args: String) = """{"tool":"$tool","args":$args}"""
    private fun json(vararg actions: String) = """{"reply":"","actions":[${actions.joinToString(",")}],"ignored":[]}"""

    /** Trzy wypowiedzi z rzędu: nieznany produkt (bez gramów), znany bez gramów, wieloznaczny wybór. */
    private suspend fun threeUtterances(f: Fixture): KitchenChatController {
        val c = f.controller()
        f.llm.reply(json(act("dodaj_skladnik", """{"produkt":"tajemniczy twarożek"}"""))); f.llm.reply("Dodane do uzupełnienia."); c.send("tajemniczy twarożek"); c.join()
        f.llm.reply(json(act("dodaj_skladnik", """{"produkt":"kakao Deco Moreno"}"""))); f.llm.reply("Dodane do uzupełnienia."); c.send("kakao"); c.join()
        f.llm.reply(json(act("dodaj_skladnik", """{"produkt":"mleko"}"""))); f.llm.reply("Dodane do uzupełnienia."); c.send("mleko"); c.join()
        return c
    }

    @Test fun `trzy wypowiedzi - kazda pozycja jest w szkicu ze statusem, licznik z kodu`() = runBlocking {
        val f = Fixture(); val c = threeUtterances(f)
        val items = c.state.value.pending
        assertEquals(3, items.size)
        assertEquals(PendingStatus.UNKNOWN, items[0].status)
        assertEquals(PendingStatus.NEEDS_AMOUNT, items[1].status)
        assertEquals(PendingStatus.NEEDS_CHOICE, items[2].status); assertEquals(2, items[2].options.size)
        assertEquals(3, c.state.value.pendingOpen)
        assertTrue(c.state.value.summaryBar!!.text(), c.state.value.summaryBar!!.text().contains("do uzupełnienia: 3"))
        assertFalse("zapis zablokowany, dopóki są otwarte pozycje", c.state.value.canSaveMeal)
    }

    @Test fun `pominiecie pytania glosem i cofniecie`() = runBlocking {
        val f = Fixture(); val c = threeUtterances(f)
        val spoken = c.tryAnswerOpenQuestion("potem")                      // bieżące pytanie = ostatnie otwarte (mleko)
        assertTrue(spoken, spoken!!.startsWith("Pominięto"))
        assertEquals(PendingStatus.SKIPPED, c.state.value.pending[2].status); assertEquals(2, c.state.value.pendingOpen)
        c.restorePending(3)
        assertEquals(PendingStatus.NEEDS_CHOICE, c.state.value.pending[2].status); assertEquals(3, c.state.value.pendingOpen)
    }

    @Test fun `odpowiedz na otwarte pytanie - pierwszy, potem gramy`() = runBlocking {
        val f = Fixture(); val c = threeUtterances(f)
        val a = c.tryAnswerOpenQuestion("pierwszy")                        // mleko: opcja 1
        assertTrue(a, a!!.startsWith("Wybrano"))
        assertEquals(PendingStatus.NEEDS_AMOUNT, c.state.value.pending[2].status)   // produkt wybrany, gramów dalej brak
        assertEquals(3, c.state.value.pendingOpen)
        val b = c.tryAnswerOpenQuestion("200 gramów")                      // bieżące: ostatnia otwarta (mleko, brak gramów)
        assertTrue(b, b!!.startsWith("Ustawiono"))
        assertEquals(PendingStatus.RESOLVED, c.state.value.pending[2].status); assertEquals(2, c.state.value.pendingOpen)
    }

    @Test fun `nowy skladnik przy otwartym pytaniu nie jest odpowiedzia, pytanie zostaje otwarte`() = runBlocking {
        val f = Fixture(); val c = threeUtterances(f)
        assertNull(c.tryAnswerOpenQuestion("sto gramów ryżu"))              // nie pasuje do wzorca odpowiedzi na to pytanie → idzie do asystenta
        f.llm.reply(json(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))); f.llm.reply("Dodano ryż."); c.send("sto gramów ryżu"); c.join()
        assertEquals(4, c.state.value.pending.size)
        assertEquals(PendingStatus.RESOLVED, c.state.value.pending[3].status)
        assertEquals(3, c.state.value.pendingOpen)                          // trzy poprzednie nadal czekają
    }

    @Test fun `po usunieciu pominietych zapis jest mozliwy dopiero gdy nic nie czeka`() = runBlocking {
        val f = Fixture(); val c = threeUtterances(f)
        c.skipPending(1); c.skipPending(2); c.skipPending(3)
        assertEquals(0, c.state.value.pendingOpen); assertFalse(c.state.value.canSaveMeal)   // pominięte zostają w szkicu (nieznane / bez gramów)
        c.removeSkipped()
        assertTrue(c.state.value.draft.ingredients.isEmpty())
    }

    @Test fun `wzorce odpowiedzi - tylko jednoznaczne, w przeciwnym razie nowy skladnik`() {
        fun item(status: PendingStatus, n: Int = 2) = PendingItem(1, "x", status, 0.0, null, 0.0, (1..n).map { Kit.product(it.toLong(), "Opcja $it", n = Nutrients100(1.0, 0.0, 0.0, 0.0)) as ProductData })
        val choice = item(PendingStatus.NEEDS_CHOICE)
        assertEquals(PendingAnswer.Pick(0), AnswerMatcher.match("pierwszy", choice)); assertEquals(PendingAnswer.Pick(1), AnswerMatcher.match("Drugi.", choice)); assertEquals(PendingAnswer.Pick(1), AnswerMatcher.match("numer 2", choice))
        assertNull(AnswerMatcher.match("trzeci", choice)); assertNull(AnswerMatcher.match("dwieście gramów ryżu", choice)); assertNull(AnswerMatcher.match("tak", choice))   // „tak” tylko przy jednej opcji
        assertEquals(PendingAnswer.Pick(0), AnswerMatcher.match("tak", item(PendingStatus.NEEDS_CHOICE, 1)))
        val amount = item(PendingStatus.NEEDS_AMOUNT, 0)
        assertEquals(PendingAnswer.Grams(200.0), AnswerMatcher.match("200 gramów", amount)); assertEquals(PendingAnswer.Grams(150.0), AnswerMatcher.match("15 dag", amount))
        assertNull(AnswerMatcher.match("200", amount)); assertNull(AnswerMatcher.match("pierwszy", amount)); assertNull(AnswerMatcher.match("200 g cebuli", amount))
        for (w in listOf("potem", "pomiń", "zostaw", "nie to")) { assertEquals(w, PendingAnswer.Skip, AnswerMatcher.match(w, choice)); assertEquals(w, PendingAnswer.Skip, AnswerMatcher.match(w, amount)) }
        assertNull(AnswerMatcher.match("potem dodaj masło", choice))
    }
}
