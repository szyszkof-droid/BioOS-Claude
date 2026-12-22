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
 * Zgłoszenie z czatu Kuchni: model wpisał do „ignored” „jajka m 2 szt”, „szklanka coli”, „szklanka mleka”, a „łyżki pieprzu” trafiły do nazwy produktu.
 * ZASADA: żaden element wypowiedzi nie jest ignorowany bez widocznego powodu — składnik z ilością wraca jako polecenie, brak danych = „do uzupełnienia” z pytaniem.
 */
class NoSilentIgnoreTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts().also {
            it += Kit.product(30, "Cola", n = Nutrients100(42.0, 0.0, 0.0, 10.6))
            it += Kit.product(31, "Mleko UHT 3,2%", n = Nutrients100(60.0, 3.2, 3.2, 4.8))
            it += Kit.product(32, "Pieprz czarny mielony", n = Nutrients100(251.0, 10.0, 3.3, 64.0))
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

    @Test fun `cztery frazy ze zgloszenia - zadna nie jest ignorowana po cichu`() = runBlocking {
        val f = Fixture(); f.catalog.knownBrands += "Cola"; val c = f.controller()     // „cola” jest też marką w bazie PL: odzyskany składnik nie może zostać scalony z „jajka” w „jajka cola”
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"łyżki pieprzu"}}],"ignored":["jajka m 2 szt","szklanka coli","szklanka mleka","umyłeś już łazienkę?"]}""")
        f.llm.reply("Zapisane.")
        c.send("jajka M 2 szt, szklanka coli, szklanka mleka, 2 łyżki pieprzu", askAi = true); c.join()
        val ev = c.state.value.evaluation!!
        val byName = ev.lines.associateBy { it.name }
        assertEquals(100.0, byName.getValue("Jajka").grams, 1e-9)                           // M ≈ US large 50 g × 2
        assertEquals(260.0, byName.getValue("Cola").grams, 0.5)                             // 250 ml × 1,04
        val milk = ev.lines.single { it.name.contains("mleka", true) || it.name.contains("mleko", true) }                       // „mleka” pasuje do kilku produktów: czeka w szkicu „do wyboru” z gramami z miary
        assertEquals(257.5, milk.grams, 0.5)                                                // 250 ml × 1,03
        val pepper = byName.getValue("Pieprz czarny mielony")                               // „łyżki pieprzu” → szukany pieprz, bez liczby = do uzupełnienia
        assertTrue(pepper.needsAmount)
        val text = c.state.value.messages.last().text
        assertFalse(text, text.contains("Nie znaleziono produktu „łyżki pieprzu”"))
        assertTrue(text, text.contains("Ile łyżki") || text.contains("Ile "))
        // tylko rozmowa jest pominięta i ma widoczny powód
        assertTrue(text, text.contains("Pominięte") && text.contains("umyłeś już łazienkę?"))
        assertFalse(text, text.contains("„szklanka coli”") || text.contains("„jajka m 2 szt”"))
    }

    @Test fun `cola jako marka nie skleja sie z jajkami gdy model zwraca oba skladniki z wlasna iloscia`() = runBlocking {
        val f = Fixture(); f.catalog.knownBrands += "Cola"; val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"jajka","sztuki":2,"rozmiar":"M"}},{"tool":"dodaj_skladnik","args":{"produkt":"cola","miara":"1 szklanka"}}],"ignored":[]}""")
        f.llm.reply("Zapisane.")
        c.send("jajka M 2 szt, szklanka coli"); c.join()
        val byName = c.state.value.evaluation!!.lines.associateBy { it.name }
        assertEquals(100.0, byName.getValue("Jajka").grams, 1e-9)
        assertEquals(260.0, byName.getValue("Cola").grams, 0.5)
    }

    @Test fun `zalozenia z wykrzyknikiem sa widoczne w komunikacie dodania`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"cola","miara":"1 szklanka"}}],"ignored":[]}""")
        f.llm.reply("Zapisane.")
        c.send("szklanka coli"); c.join()
        val text = c.state.value.messages.last().text
        assertTrue(text, text.contains("założenie") && text.contains("!"))
    }
}
