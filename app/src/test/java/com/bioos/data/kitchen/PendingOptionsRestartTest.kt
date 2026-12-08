package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.DraftOptionsJson
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OptionRef
import com.bioos.domain.kitchen.PendingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opcje pozycji „do wyboru” zapisane razem ze szkicem: po restarcie (nowy wykonawca z pustą pamięcią, ta sama baza) pozycja pokazuje te same opcje, nie „nieznany produkt”. */
class PendingOptionsRestartTest {
    private val addMilk = """{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mleko","gramy":200}}],"ignored":[]}"""
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)

    private class Env { val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm(); var clock = 1_000L }

    private fun controller(e: Env, id: Long): KitchenChatController {
        val repo = KitchenRepository(e.store) { e.clock++ }
        val brain = KitchenBrain(e.llm, repo, { cid -> val d = RepoDraftStore(repo, cid); KitchenSession(cid, DefaultKitchenToolExecutor(e.catalog, d, e.writer, e.diary) { emptyList() }, d, e.catalog) }, { emptyList() })
        return KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("atrapa") }, scope)
    }

    @Test fun `opcje do wyboru przezywaja restart`() = runBlocking {
        val e = Env(); val id = KitchenRepository(e.store) { e.clock++ }.newConversation()
        val first = controller(e, id)
        e.llm.reply(addMilk).reply("Wybierz.")
        first.send("dodaj 200 g mleka"); first.join()
        val before = first.state.value.pending.single { it.status == PendingStatus.NEEDS_CHOICE }
        assertTrue("są opcje przed restartem", before.options.size >= 2)
        assertEquals("opcje zapisane ze szkicem (id i etykiety)", before.options.map { it.id }, e.store.drafts.getValue(id).options.values.single().map { it.id })
        assertTrue(e.store.drafts.getValue(id).options.values.single().all { it.label.isNotBlank() })

        val second = controller(e, id)                       // restart: nowy wykonawca, pusta pamięć kolejki, ta sama baza
        second.refresh()
        val after = second.state.value.pending.single()
        assertEquals(PendingStatus.NEEDS_CHOICE, after.status)
        assertEquals(before.options.map { it.id }, after.options.map { it.id })
    }

    @Test fun `usuniety produkt jest pomijany, reszta opcji zostaje, brak opcji = nieznana`() = runBlocking {
        val e = Env(); val id = KitchenRepository(e.store) { e.clock++ }.newConversation()
        val first = controller(e, id)
        e.llm.reply(addMilk).reply("Wybierz.")
        first.send("dodaj 200 g mleka"); first.join()
        val ids = first.state.value.pending.single().options.map { it.id }
        e.catalog.products.removeAll { it.id == ids.first() }  // produkt usunięty z bazy po zapisie szkicu
        val second = controller(e, id); second.refresh()
        val after = second.state.value.pending.single()
        assertEquals(ids.drop(1), after.options.map { it.id })
        assertEquals(if (ids.size > 1) PendingStatus.NEEDS_CHOICE else PendingStatus.UNKNOWN, after.status)
        e.catalog.products.removeAll { it.id in ids }
        val third = controller(e, id); third.refresh()
        assertEquals(PendingStatus.UNKNOWN, third.state.value.pending.single().status)
    }

    @Test fun `kodek opcji - zapis i odczyt, uszkodzony tekst to brak opcji`() {
        val m = mapOf("mleko" to listOf(OptionRef(3, "Mleko 2% (Łaciate)"), OptionRef(9, "Mleko \"zwykłe\"")))
        assertEquals(m, DraftOptionsJson.decode(DraftOptionsJson.encode(m)))
        assertEquals(emptyMap<String, List<OptionRef>>(), DraftOptionsJson.decode(""))
        assertEquals(emptyMap<String, List<OptionRef>>(), DraftOptionsJson.decode("{nie json"))
        assertEquals("", DraftOptionsJson.encode(emptyMap()))
    }

    // ---------- „Wpisz inny…” przy pozycji „do wyboru”: wynik rozstrzyga TĘ pozycję, nie dodaje nowej ----------

    @Test fun `wybor produktu dla pozycji mleko 200 g rozstrzyga ja - liczba pozycji szkicu bez zmian`() = runBlocking {
        val e = Env(); val id = KitchenRepository(e.store) { e.clock++ }.newConversation(); val c = controller(e, id)
        e.llm.reply(addMilk).reply("Wybierz.")
        c.send("dodaj 200 g mleka"); c.join()
        val before = c.state.value.pending.single()
        assertEquals(PendingStatus.NEEDS_CHOICE, before.status); assertEquals(1, c.state.value.draft.ingredients.size)
        val pick = e.catalog.products.first { it.name.contains("leko", ignoreCase = true) }
        c.replaceProduct(before.id, before.name, false, pick)                       // to robi pasek wyboru po dotknięciu wyniku
        val after = c.state.value
        assertEquals("liczba pozycji bez zmian", 1, after.draft.ingredients.size)
        assertEquals(pick.id, after.draft.ingredients.single().productId); assertEquals(200.0, after.draft.ingredients.single().grams, 0.001)
        assertTrue(after.pending.none { it.open })
    }
}
