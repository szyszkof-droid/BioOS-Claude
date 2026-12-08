package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.ConversationTitle
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.KitchenDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Decyzja 109: nazwa szkicu/rozmowy NIE powstaje z pierwszej wypowiedzi; tylko jawna nazwa (polecenie nazwania) zmienia „Nowy szkic”. */
class ConversationNamingTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private class Env { val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm(); var clock = 1_000L }

    private fun controller(e: Env, id: Long): KitchenChatController {
        val repo = KitchenRepository(e.store) { e.clock++ }
        val brain = KitchenBrain(e.llm, repo, { cid -> val d = RepoDraftStore(repo, cid); KitchenSession(cid, DefaultKitchenToolExecutor(e.catalog, d, e.writer, e.diary) { emptyList() }, d, e.catalog) }, { emptyList() })
        return KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("atrapa") }, scope)
    }

    @Test fun `pierwszy skladnik nie nazywa szkicu - tytul zostaje Nowy szkic`() = runBlocking {
        val e = Env(); val id = KitchenRepository(e.store) { e.clock++ }.newConversation(); val c = controller(e, id)
        e.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"ryż","gramy":100}}],"ignored":[]}""").reply("Dodano.")
        c.send("łyżka cukru, 100 g ryżu"); c.join()
        assertEquals(ConversationTitle.DEFAULT, c.state.value.title); assertEquals("Nowy szkic", ConversationTitle.display(c.state.value.title))
    }

    @Test fun `tytul nienazwanej rozmowy to Nowy szkic z data i godzina utworzenia`() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val t = java.util.GregorianCalendar(utc).apply { clear(); set(2026, java.util.Calendar.NOVEMBER, 26, 13, 41) }.timeInMillis
        assertEquals("Nowy szkic · 26 lis, 13:41", ConversationTitle.display(ConversationTitle.DEFAULT, t, utc))
        assertEquals("Nowy szkic · 3 paź, 07:05", ConversationTitle.display("", java.util.GregorianCalendar(utc).apply { clear(); set(2026, java.util.Calendar.OCTOBER, 3, 7, 5) }.timeInMillis, utc))
        assertEquals("jawna nazwa zostaje bez daty", "Omlet", ConversationTitle.display("Omlet", t, utc))
        assertEquals("brak czasu = sam Nowy szkic", "Nowy szkic", ConversationTitle.display(ConversationTitle.DEFAULT, 0L, utc))
    }

    @Test fun `jawnie ustawiona nazwa szkicu staje sie tytulem rozmowy`() = runBlocking {
        val e = Env(); val repo = KitchenRepository(e.store) { e.clock++ }; val id = repo.newConversation(); val c = controller(e, id)
        repo.saveDraft(id, KitchenDraft(name = "Omlet"))   // nazwa trafia do szkicu wyłącznie przez jawne polecenie (DraftNameGate)
        c.refresh()
        assertEquals("Omlet", c.state.value.title); assertEquals("Omlet", repo.conversation(id)!!.title)
    }

    @Test fun `tytul ustawiony jawnie nie jest nadpisywany pozniej`() = runBlocking {
        val e = Env(); val repo = KitchenRepository(e.store) { e.clock++ }; val id = repo.newConversation(); val c = controller(e, id)
        repo.saveDraft(id, KitchenDraft(name = "Omlet")); c.refresh()
        repo.saveDraft(id, KitchenDraft(name = "Inna nazwa")); c.refresh()
        assertEquals("Omlet", c.state.value.title)
    }
}
