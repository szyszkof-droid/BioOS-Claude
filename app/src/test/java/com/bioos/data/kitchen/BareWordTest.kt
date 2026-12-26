package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.IgnoredGuard
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.KitchenPrompts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samo znane słowo bez ilości („Toxic Waste” u użytkownika): model oddał je w „ignored”, kod dodał je do szkicu BEZ ILOŚCI — nie jest „pominięte”, a druga faza modelu nie jest wołana. */
class BareWordTest {
    private val store = FakeKitchenStore(); private val catalog = Kit.FakeCatalog(Kit.catalogProducts()); private val writer = Kit.FakeWriter(); private val diary = Kit.FakeDiary(); private val llm = FakeLlm()
    private var clock = 1_000L
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private suspend fun controller(): KitchenChatController {
        val repo = KitchenRepository(store) { clock++ }
        val brain = KitchenBrain(llm, repo, { id ->
            val drafts = RepoDraftStore(repo, id)
            KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { emptyList() }, drafts, catalog)
        }, { emptyList() })
        return KitchenChatController(repo.newConversation(), brain, repo, { emptyList() }, { LookupResult.Failed("atrapa") }, scope)
    }

    @Test fun `surowa odpowiedz z pustym reply i ignored - pozycja w szkicu, brak Pominiete, jedno wywolanie modelu`() = runBlocking {
        val c = controller()
        llm.reply("""{"reply":"","actions":[],"ignored":["kakao Deco Moreno"]}""")
        c.send("kakao Deco Moreno", askAi = true); c.join()
        val ev = c.state.value.evaluation!!
        assertEquals(1, ev.lines.size); assertTrue(ev.lines.single().needsAmount)
        val text = c.state.value.messages.last().text
        assertFalse(text, text.contains("Pominięte"))
        assertTrue(c.state.value.lastIgnored.isEmpty())
        assertTrue(text, text.contains("bez ilości") && text.contains("Podaj ilość"))
        assertEquals("faza 2 modelu pominięta: tylko wywołanie fazy 1", 0, llm.finalCalls.size)
        assertEquals(1, llm.chatCalls.size)
    }

    @Test fun `ignorowany fragment, ktorego kod nie dodal, zostaje pominiety z powodem`() = runBlocking {
        val c = controller()
        llm.reply("""{"reply":"","actions":[],"ignored":["umyłeś już łazienkę?"]}""")
        c.send("umyłeś już łazienkę?"); c.join()
        assertEquals(listOf("umyłeś już łazienkę?"), c.state.value.lastIgnored)
    }

    @Test fun `dropCovered - tylko fragmenty w pelni pokryte nazwa dodanej pozycji`() {
        assertEquals(emptyList<String>(), IgnoredGuard.dropCovered(listOf("Toxic Waste"), listOf("Toxic Waste Sour Candy")))
        assertEquals(listOf("Toxic Waste", "mama dzwoniła"), IgnoredGuard.dropCovered(listOf("Toxic Waste", "mama dzwoniła"), emptyList()))
        assertEquals(listOf("mama dzwoniła"), IgnoredGuard.dropCovered(listOf("Toxic Waste", "mama dzwoniła"), listOf("Toxic Waste")))
        assertEquals(listOf("Toxic Waste Mega"), IgnoredGuard.dropCovered(listOf("Toxic Waste Mega"), listOf("Toxic Waste")))
    }

    @Test fun `prompt mowi, ze samo slowo produktu bez ilosci to skladnik BEZ ILOSCI`() {
        val p = KitchenPrompts.system(emptyList())
        assertTrue(p, p.contains("składnik BEZ ILOŚCI") && p.contains("NIE wpisuj tego do „ignored”"))
    }
}
