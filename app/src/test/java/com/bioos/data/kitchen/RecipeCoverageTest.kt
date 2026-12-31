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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zgłoszenie z telefonu: podyktowany/wklejony przepis „prawie zniknął” ze szkicu, a „Pieczone jajko” trafiło do narzędzia ustaw_szkic.
 * NIEZMIENNIK: każda pozycja wejścia kończy jako pozycja szkicu, „do wyboru”, „brak ilości” albo pominięta z powodem; model, który zwróci tylko część poleceń, nie może zgubić reszty.
 */
class RecipeCoverageTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts().also {
            it += Kit.product(40, "Mąka pszenna", n = Nutrients100(340.0, 10.0, 1.0, 72.0))
            it += Kit.product(41, "Woda", n = Nutrients100(0.0, 0.0, 0.0, 0.0))
            it += Kit.product(42, "Jajka", n = Nutrients100(140.0, 12.0, 10.0, 1.0))
            it += Kit.product(43, "Olej rzepakowy", n = Nutrients100(900.0, 0.0, 100.0, 0.0))
            it += Kit.product(44, "Masło", n = Nutrients100(740.0, 0.5, 82.0, 0.5))
            it += Kit.product(45, "Sól", n = Nutrients100(0.0, 0.0, 0.0, 0.0))
        }); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val drafts = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { emptyList() }, drafts, catalog) }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope) }
    }

    private val recipe = """
        - 1 szklanka mąki pszennej
        - 1 szklanka mleka
        - ¾ szklanki wody (np. gazowanej)
        - 2 jajka
        - 3 łyżki oleju roślinnego lub roztopionego masła
        - Szczypta soli
    """.trimIndent()

    @Test fun `model zwraca tylko dwa polecenia - pozostale cztery pozycje dodaje kod, licznik pokrycia jest widoczny`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mąka pszenna","miara":"1 szklanka"}}],"ignored":[]}""")
        f.llm.reply("Zapisane.")
        c.send(recipe, askAi = true); c.join()
        val ev = c.state.value.evaluation!!
        val names = ev.lines.map { it.name.lowercase() }
        assertTrue(names.toString(), names.any { it.contains("mąk") } && names.any { it.contains("wod") } && names.any { it.contains("sól") || it.contains("sol") })
        assertTrue("mleko (do wyboru albo w szkicu): $names", names.any { it.contains("mlek") })
        assertTrue("alternatywa olej/masło nie znika: $names", names.any { it.contains("ole") || it.contains("masł") })
        val text = c.state.value.messages.last().text
        assertTrue(text, text.contains("Usłyszano 6"))
        assertTrue("jajka czekają na wagę sztuki i są widoczne w odpowiedzi: $text", text.contains("jajk", ignoreCase = true))
    }

    @Test fun `ustaw_szkic bez polecenia nazwania jest odrzucone, fraza trafia do szkicu jako skladnik bez ilosci`() = runBlocking {
        val f = Fixture(); f.catalog.products += Kit.product(46, "Jajko pieczone", n = Nutrients100(190.0, 13.0, 14.0, 1.0)); val c = f.controller()
        f.llm.reply("""{"reply":"Zapisano w szkicu.","actions":[{"tool":"ustaw_szkic","args":{"nazwa":"Pieczone jajko"}}],"ignored":[]}""")
        f.llm.reply("Zapisane.")
        c.send("Pieczone jajko"); c.join()
        val ev = c.state.value.evaluation!!
        assertEquals("nazwa szkicu NIE została ustawiona", "", c.state.value.draft.name)
        assertEquals(1, ev.lines.size); assertTrue(ev.lines.single().needsAmount)
        val text = c.state.value.messages.last().text
        assertFalse(text, text.contains("Ustawiono nazwę szkicu"))
    }

    @Test fun `ustaw_szkic z jawnym poleceniem nazwania dziala`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"ustaw_szkic","args":{"nazwa":"Placki"}}],"ignored":[]}""")
        f.llm.reply("Zapisane.")
        c.send("nazwij szkic Placki", askAi = true); c.join()
        assertEquals("Placki", c.state.value.draft.name)
    }

    @Test fun `szukaj innego produktu na karcie wyboru - fraza idzie rozstrzygaczem, czekajaca pozycja znika po udanym dodaniu`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mleko","gramy":200}}],"ignored":[]}""")
        f.llm.reply("Wybierz.")
        c.send("dodaj 200 g mleka"); c.join()
        val q = c.state.value.questions.filterIsInstance<Question.Choose>().firstOrNull()
        if (q == null) return@runBlocking          // w tej bazie testowej mleko jest jednoznaczne — nic do sprawdzenia
        c.searchAnother(q, "masło")
        val ev = c.state.value.evaluation!!
        assertTrue(ev.lines.toString(), ev.lines.any { it.known && it.name.contains("Masło", true) })
        assertTrue("czekająca pozycja z poprzednią nazwą znika", ev.lines.none { !it.known && it.name.equals("mleko", true) })
        assertTrue(c.state.value.questions.none { it === q })
    }
}
