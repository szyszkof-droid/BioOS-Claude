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

/**
 * Nowy interfejs, etap (c): JEDNO potwierdzenie zapisu. „Zapisz” jest nieaktywny, dopóki każda pozycja nie jest rozstrzygnięta; stuknięcie = prośba + potwierdzenie.
 * Nic nie trafia do dziennika wcześniej; model tylko podpowiada (jego prośba o zapis nie zapisuje, przenosi do przeglądu).
 */
class OneTapSaveTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope) }
    }

    private val addRice = """{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"ryż","gramy":100}}],"ignored":[]}"""
    private val addMilk = """{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mleko","gramy":200}}],"ignored":[]}"""

    @Test fun `nierozstrzygnieta pozycja blokuje zapis - nic nie trafia do dziennika`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(addMilk).reply("Wybierz.")
        c.send("dodaj 200 g mleka"); c.join()
        assertTrue("jest otwarta pozycja", c.state.value.pending.any { it.open })
        assertFalse(c.saveMealOneTap())
        assertTrue("dziennik bez zmian", f.writer.meals.isEmpty())
        assertNull("żaden baner potwierdzenia nie został zostawiony", c.state.value.confirm)
    }

    @Test fun `jedno stukniecie zapisuje raz - prosba i potwierdzenie razem, bez drugiego potwierdzenia`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(addRice).reply("Dodano.")
        c.send("dodaj 100 g ryżu"); c.join()
        assertTrue(c.state.value.pending.none { it.open }); assertTrue("przed stuknięciem nic nie zapisano", f.writer.meals.isEmpty())
        assertTrue(c.saveMealOneTap())
        assertEquals(1, f.writer.meals.size)
        assertNull("po zapisie nie zostaje baner „Potwierdź zapis”", c.state.value.confirm)
        // ponowne stuknięcie nie dubluje zapisu (szkic już zapisany)
        assertFalse(c.saveMealOneTap()); assertEquals(1, f.writer.meals.size)
    }

    @Test fun `prosba modelu o zapis nie zapisuje - jest anulowana i prowadzi do przegladu`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"ryż","gramy":100}},{"tool":"zapisz_posilek","args":{"typ":"obiad"}}],"ignored":[]}""").reply("Prośba o zapis.")
        c.send("dodaj 100 g ryżu i zapisz obiad", askAi = true); c.join()
        assertTrue("model tylko poprosił — nic nie zapisano", f.writer.meals.isEmpty())
        assertTrue("prośba czeka jako potwierdzenie posiłku", c.state.value.confirm != null)
        c.redirectModelSaveToReview()
        assertNull("prośba modelu anulowana", c.state.value.confirm); assertTrue("widok przechodzi do przeglądu", c.state.value.showReview)
        assertTrue("nadal nic w dzienniku", f.writer.meals.isEmpty())
        // zapis dopiero przyciskiem „Zapisz”
        assertTrue(c.saveMealOneTap()); assertEquals(1, f.writer.meals.size)
    }

    @Test fun `prosba o zapis podczas zapisu jednym stukniec nie jest odrzucana`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply(addRice).reply("Dodano.")
        c.send("dodaj 100 g ryżu"); c.join()
        assertFalse(c.isOneTapSaving)
        assertTrue(c.saveMealOneTap()); assertFalse("flaga zapisu zwolniona", c.isOneTapSaving)
    }
}
