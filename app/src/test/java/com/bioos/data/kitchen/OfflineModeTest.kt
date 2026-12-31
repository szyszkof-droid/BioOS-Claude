package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.AiConfigException
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brak sieci: prosta lista składników z ilościami jest rozpoznawana regułami z kodu (RuleFallback) względem lokalnych baz, z banerem „tryb offline”; nic nie jest wymyślane, a inne wiadomości dostają zwykły błąd z „Ponów”. */
class OfflineModeTest {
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

    @Test fun `brak sieci - lista skladnikow z iloscia trafia do szkicu z lokalnych baz, baner offline, bez wywolan AI`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.catalog.products[0] = f.catalog.products[0].copy(pieceWeightG = 55.0)   // waga sztuki jajka znana z bazy (sztuki przelicza kod)
        f.llm.fail("brak sieci")
        c.send("200 g serka wiejskiego Piątnica, 2 jajka", askAi = true); c.join()
        val s = c.state.value
        assertTrue("baner offline", s.offline); assertNull(s.error)
        assertEquals(2, s.evaluation!!.lines.size); assertTrue(s.evaluation!!.lines.all { it.known })
        assertTrue("wartosci licza sie z lokalnej bazy", s.evaluation!!.calculation!!.totals.macros.kcal > 0.0)
        assertTrue(s.messages.last().text.startsWith("Tryb offline: proste reguły"))
        assertEquals("tylko ta jedna nieudana proba", 1, f.llm.calls.size)
    }

    @Test fun `tryb offline nie wymysla produktow - nieznany skladnik zostaje nieznany, bez wartosci`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.fail("brak sieci")
        c.send("150 g twarożku Tajemniczego", askAi = true); c.join()
        val line = c.state.value.evaluation!!.lines.single()
        assertFalse(line.known); assertEquals(150.0, line.grams, 0.0); assertNull(c.state.value.evaluation!!.calculation)
        assertTrue(c.state.value.offline)
    }

    @Test fun `brak sieci przy wiadomosci spoza prostej listy - zwykly blad z mozliwoscia ponowienia, bez banera`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.fail("brak sieci")
        c.send("co zrobić na kolację?", askAi = true); c.join()
        assertNotNull(c.state.value.error); assertEquals(ErrorKind.NETWORK, c.state.value.error!!.kind); assertFalse(c.state.value.offline)
    }

    @Test fun `blad konfiguracji nie uruchamia trybu offline`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.custom { _, _ -> Result.failure(AiConfigException("Brak klucza API")) }
        c.send("100 g ryżu", askAi = true); c.join()
        assertEquals(ErrorKind.CONFIG, c.state.value.error!!.kind); assertFalse(c.state.value.offline)
        assertTrue(c.state.value.evaluation?.lines.isNullOrEmpty())
    }

    @Test fun `po powrocie sieci baner znika przy zwyklej turze`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.fail("brak sieci")
        c.send("100 g ryżu", askAi = true); c.join(); assertTrue(c.state.value.offline)
        f.llm.reply("""{"reply":"Dobrze.","actions":[],"ignored":[]}""")
        c.send("dziękuję", askAi = true); c.join()
        assertFalse(c.state.value.offline)
    }
}
