package com.bioos.data.kitchen

import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zawieszone wywołanie modelu: limit czasu → „Model nie odpowiada. Spróbuj ponownie.” (kind NETWORK = przycisk „Ponów”), wiadomość zapisana, kolejna próba działa. */
class LlmTimeoutTest {
    private class World {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(timeoutMs: Long): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() }, llmTimeoutMs = timeoutMs)
        }
    }

    @Test fun `zawieszenie modelu - po limicie komunikat i mozliwosc ponowienia, nie wieczne oczekiwanie`() = runBlocking {
        val w = World(); val brain = w.brain(300); val id = w.repo().newConversation()
        w.llm.custom { _, _ -> awaitCancellation() }
        val t0 = System.currentTimeMillis()
        val r = brain.send(id, "dodaj 2 jajka")
        assertTrue("limit zadziałał w ok. 0,3 s, nie wisi: ${System.currentTimeMillis() - t0} ms", System.currentTimeMillis() - t0 < 5_000)
        assertEquals(ErrorKind.NETWORK, r.errorKind)
        assertTrue(r.error, r.error!!.contains("Model nie odpowiada. Spróbuj ponownie."))
        assertTrue("wiadomość użytkownika zapisana", w.repo().messages(id).any { it.text == "dodaj 2 jajka" })
        // ponowienie po zawieszeniu działa
        w.llm.reply("""{"reply":"","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"jajka","sztuki":2}}],"ignored":[]}""").reply("Dodano.")
        val r2 = brain.send(id, "dodaj 2 jajka")
        assertEquals(null, r2.error)
    }

    @Test fun `zawieszone streszczenie w tle nie blokuje glownego wywolania`() = runBlocking {
        val w = World(); val brain = w.brain(60_000); val id = w.repo().newConversation()
        // streszczenie (wywołanie z promptem STRESZCZENIE_ROZMOWY) wisi, a główna tura odpowiada normalnie
        w.llm.custom { sys, _ -> if (sys.contains("STRESZCZENIE_ROZMOWY")) awaitCancellation() else Result.success("""{"reply":"ok","actions":[],"ignored":[]}""") }
        repeat(3) { w.llm.custom { sys, _ -> if (sys.contains("STRESZCZENIE_ROZMOWY")) awaitCancellation() else Result.success("""{"reply":"ok","actions":[],"ignored":[]}""") } }
        val r = brain.send(id, "dzień dobry")
        assertNotNull(r)
        assertEquals(null, r.error)
    }
}
