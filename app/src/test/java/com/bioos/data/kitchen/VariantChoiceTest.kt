package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** „serek wiejski” z kilkoma równorzędnymi trafieniami: karta z kandydatami, składnik czeka w szkicu jako „do wyboru (N opcji)”, wybór bez duplikatu, „Inny wariant” nigdy nie jest pusty przy kandydatach. */
class VariantChoiceTest {
    private class Fixture {
        val store = FakeKitchenStore()
        // trzy równorzędne warianty bez „zwykłego” serka (każdy z dodatkiem) — remis typowości, więc pytanie o wybór
        val catalog = Kit.FakeCatalog(Kit.catalogProducts().apply {
            removeAll { it.id == 4L || it.id == 5L }
            add(Kit.product(20, "Serek wiejski ziołowy", "Piątnica", Nutrients100(95.0, 11.0, 3.5, 3.2)))
            add(Kit.product(21, "Serek wiejski czosnkowy", "Bakoma", Nutrients100(100.0, 12.0, 4.0, 3.0)))
            add(Kit.product(22, "Serek wiejski pikantny", "Mlekovita", Nutrients100(110.0, 12.0, 5.0, 3.0)))
        })
        val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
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

    private suspend fun ambiguous(f: Fixture): KitchenChatController {
        val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"mleko","gramy":200}"""))))
        f.llm.reply("Wybierz serek.")
        c.send("200 g mleka"); c.join()
        assertTrue("brak karty wyboru: " + c.state.value.questions.map { it::class.simpleName } + c.state.value.lastActions.map { a -> a.result?.message } + c.state.value.error, c.state.value.questions.any { it is Question.Choose })
        return c
    }

    @Test fun `mleko z kilkoma trafieniami - karta z kandydatami i skladnik do wyboru w szkicu`() = runBlocking {
        val f = Fixture(); val c = ambiguous(f)
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        assertTrue(q.candidates.size >= 2)
        val line = c.state.value.evaluation!!.lines.single()
        assertFalse(line.known); assertEquals(200.0, line.grams, 0.0)
        assertEquals("do wyboru (N opcji) w szkicu", q.candidates.size, c.state.value.choiceCount(line.name))
        assertTrue("nierozstrzygniety skladnik nie jest 'brakujacym produktem'", c.state.value.missing.isEmpty())
        assertTrue(c.state.value.messages.last().text.contains("opcji"))
    }

    @Test fun `wybor kandydata przypisuje produkt do linii czekajacej w szkicu, bez duplikatu i z zachowana ilosca`() = runBlocking {
        val f = Fixture(); val c = ambiguous(f)
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        val pick = q.candidates.first { it.id == 9L }
        c.choose(q, pick)
        val ev = c.state.value.evaluation!!
        assertEquals(1, ev.lines.size); assertEquals(9L, ev.lines.single().product!!.id); assertEquals(200.0, ev.lines.single().grams, 0.0)
        assertNotNull(ev.calculation); assertTrue(c.state.value.questions.none { it is Question.Choose })
    }

    @Test fun `Inny wariant po wyborze pokazuje pozostale warianty - lista nie jest pusta`() = runBlocking {
        val f = Fixture(); val c = ambiguous(f)
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        c.choose(q, q.candidates.first { it.id == 9L })
        c.openVariants(1)
        val panel = c.state.value.variants!!
        assertTrue(panel.items.any { it.id == 8L }); assertTrue(panel.items.none { it.id == 9L })
    }

    @Test fun `Inny wariant dla produktu bez innych wariantow podaje co sprawdzono, a przy kandydatach z wyboru ich pokazuje`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        f.llm.reply("Dodane.")
        c.send("100 g ryżu"); c.join()
        c.openVariants(1)
        val empty = c.state.value.variants!!
        assertTrue(empty.items.isEmpty()); assertTrue(empty.checked.any { it.contains("baza PL") })
    }

    @Test fun `serek wiejski z kilkoma trafieniami - Inny wariant pokazuje pozostale warianty, nie komunikat o braku`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"serek wiejski","gramy":200}"""))))
        f.llm.reply("Dodane.")
        c.send("200 g serka wiejskiego"); c.join()
        val line = c.state.value.evaluation!!.lines.single()
        assertTrue(line.known)
        c.openVariants(1)
        val others = c.state.value.variants!!.items
        assertEquals("pozostałe dwa warianty z trzech", 2, others.size); assertTrue(others.none { it.id == line.product!!.id })
    }
}
