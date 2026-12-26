package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.CodeCalls
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Model odpowiada samym tekstem (pytaniem): kod sam tworzy „brak ilości” dla znanego produktu i dodaje listę składników z ilością (z alternatywami); tryb offline i wybór „do wyboru”. */
class CodeCallsTest {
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

    private fun textOnly(reply: String) = """{"reply":"$reply","actions":[],"ignored":[]}"""

    @Test fun `bareProduct - tylko nazwa znanego produktu bez liczb i pytan`() {
        val known = Kit.catalogProducts()
        assertEquals("kakao Deco moreno", CodeCalls.bareProduct("kakao Deco moreno", known))
        assertNull(CodeCalls.bareProduct("czesc jak sie masz", known))
        assertNull(CodeCalls.bareProduct("ile kcal ma kakao?", known))
        assertNull(CodeCalls.bareProduct("200 g kakao", known))
        assertNull(CodeCalls.bareProduct("tak", known))
        assertNull(CodeCalls.bareProduct("tajemniczy produkt", known))
    }

    @Test fun `kakao bez ilosci - model tylko pyta, kod dodaje brak ilosci i karte Podaj ilosc`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(textOnly("Ile gramów kakao Deco Moreno dodać do szkicu?"))
        f.llm.reply("Podaj ilość kakao.")                                               // odpowiedź końcowa (faza 2)
        c.send("kakao Deco moreno"); c.join()
        val ev = c.state.value.evaluation!!
        assertEquals(1, ev.lines.size); assertTrue(ev.lines.single().needsAmount); assertFalse(ev.savable)
        assertTrue(c.state.value.lastActions.single().result is ToolResult.NeedAmount)
        c.setAmount(1, 10.0, null)
        assertTrue(c.state.value.evaluation!!.calculation!!.totals.macros.kcal > 0.0)
    }

    @Test fun `alternatywa w czacie - lub to pytanie ktory, oba warianty do wyboru, nic nie jest wybrane po cichu (decyzja 2026-11-25)`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(textOnly("Wolisz ryż czy majonez?"))
        f.llm.reply("Wybierz.")
        c.send("50 g ryż lub majonez"); c.join()
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        assertEquals(setOf("Ryż", "Majonez"), q.candidates.map { it.name }.toSet())
        val ev = c.state.value.evaluation!!
        assertTrue("żaden produkt nie jest dodany sam: linia czeka jako do wyboru", ev.lines.none { it.known })
        assertEquals(50.0, ev.lines.single().grams, 0.0)
    }

    @Test fun `alternatywa - gdy tylko jedna czesc jest w bazach, i tak pytanie ktory (bez cichego dodania), nieznana nie jest brakiem`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(textOnly("Co dodać?"))
        f.llm.reply("Dodano.")
        c.send("50 g oleju lub ryż"); c.join()                                              // „olej” nie istnieje w bazach testowych, „ryż” tak
        val ev = c.state.value.evaluation!!
        assertTrue("nic nie dodane po cichu", ev.lines.none { it.known })
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        assertEquals(listOf("Ryż"), q.candidates.map { it.name })
        assertTrue(q.text, q.text.contains("Nie znaleziono w bazach"))
        assertTrue(c.state.value.missing.isEmpty())
    }

    @Test fun `alternatywa z niejednoznaczna czescia - linia jest do wyboru, a nie nie znaleziono`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(textOnly("Co dodać?"))
        f.llm.reply("Dodano.")
        c.send("50 g mleka lub tajemniczego"); c.join()                                      // „mleka” pasuje do 2% i 3,2% (niejednoznaczne), drugiej części nie ma w bazach
        assertTrue("wybór czeka na karcie", c.state.value.questions.any { it is Question.Choose })
        assertTrue("linia „do wyboru” nie trafia do „nie znaleziono”", c.state.value.missing.isEmpty())
    }

    @Test fun `alternatywa z dwiema niejednoznacznymi czesciami - jeden wybor z kandydatami z obu stron`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.catalog.products += Kit.product(20, "Kasza gryczana", n = com.bioos.domain.products.Nutrients100(60.0, 4.0, 3.0, 5.0))
        f.catalog.products += Kit.product(21, "Kasza jaglana", n = com.bioos.domain.products.Nutrients100(120.0, 5.0, 10.0, 4.0))
        f.llm.reply(textOnly("Co dodać?"))
        f.llm.reply("Wybierz.")
        c.send("50 g mleka lub kaszy"); c.join()                                            // mleko: 2% / 3,2%; kasza: gryczana / jaglana
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().single()
        val names = q.candidates.map { it.name }
        assertTrue(names.toString(), names.any { it.startsWith("Mleko") } && names.any { it.startsWith("Kasza") })
        assertTrue(q.text, q.text.contains("mleka:") && q.text.contains("kaszy:"))
        assertTrue(c.state.value.missing.isEmpty())
        assertEquals("linia czeka pod pełną nazwą", listOf("mleka lub kaszy"), c.state.value.evaluation!!.lines.map { it.name })
    }

    @Test fun `brak sieci - baner offline bez komunikatu o zlym formacie, a wybor czeka mimo kolejnej wiadomosci`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.fail("brak sieci")
        c.send("200 g mleka", askAi = true); c.join()
        assertTrue(c.state.value.offline)
        assertTrue(c.state.value.notices.toString(), c.state.value.notices.none { it.text.contains("zły format") })
        assertTrue(c.state.value.questions.any { it is Question.Choose })
        f.llm.fail("brak sieci")
        c.send("czesc jak sie masz", askAi = true); c.join()                                             // kolejna wiadomość: wybór „mleko” nadal czeka
        assertTrue("linia do wyboru nie jest „nie znaleziono”", c.state.value.missing.isEmpty())
        assertTrue(c.state.value.questions.any { it is Question.Choose })
    }
}
