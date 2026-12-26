package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Błąd „Mlekovita” (telefon): stary zapisany fragment z mowy (z poprzedniej sesji) został potraktowany jako odpowiedź na otwarte pytanie o produkt i zamknął je bez udziału użytkownika.
 * Odpowiedź może pochodzić wyłącznie z wypowiedzi/wpisu PO zadaniu pytania.
 */
class StaleAnswerTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        var wall = 10_000L
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope, wallMs = { wall }) }
    }

    private fun openPending(c: KitchenChatController) = c.state.value.pending.filter { it.open }

    @Test fun `fragment sprzed pytania nie zamyka pytania, wypowiedz po pytaniu zamyka`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mleko","gramy":100}}],"ignored":[]}""").reply("Wybierz.")
        f.wall = 10_000L
        c.send("dodaj 100 g mleka"); c.join()
        assertEquals("pytanie o mleko jest otwarte", 1, openPending(c).size)
        val askedAt = f.wall
        // stary fragment (z poprzedniej sesji / sprzed pytania) wygląda jak odpowiedź „pierwszy”, ale nie zamyka pytania
        f.llm.reply("""{"reply":"","actions":[],"ignored":[]}""")
        val callsBefore = f.llm.calls.size
        val messagesBefore = c.state.value.messages
        val stale = c.sendForVoice("pierwszy", spokenAtMs = askedAt - 5_000)
        assertEquals(callsBefore, f.llm.calls.size)
        assertEquals(messagesBefore, c.state.value.messages)
        assertEquals("pytanie nadal otwarte po starym fragmencie", 1, openPending(c).size)
        assertTrue("stary fragment nie dał potwierdzenia wyboru: ${stale.spoken}", !stale.spoken.startsWith("Wybrano"))
        // ta sama wypowiedź PO zadaniu pytania jest odpowiedzią
        f.wall += 10_000
        val fresh = c.sendForVoice("pierwszy", spokenAtMs = f.wall)
        assertTrue("wypowiedź po pytaniu zamyka je: ${fresh.spoken}", fresh.spoken.startsWith("Wybrano"))
        assertEquals(0, openPending(c).size)
    }

    @Test fun `wpis z klawiatury zawsze moze odpowiedziec`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"mleko","gramy":100}}],"ignored":[]}""").reply("Wybierz.")
        c.send("dodaj 100 g mleka"); c.join()
        assertEquals(1, openPending(c).size)
        c.send("pierwszy"); c.join()
        assertEquals(0, openPending(c).size)
    }
}
