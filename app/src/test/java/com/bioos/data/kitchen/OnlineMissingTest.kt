package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V2-3b: drabina wyszukiwania w rozmowie, karta brakujących produktów, produkty z internetu „do potwierdzenia”. */
class OnlineMissingTest {
    private val web = Nutrients100(98.0, 11.0, 4.0, 3.5)
    private fun webProduct(name: String, brand: String? = null, kcal: Double = 98.0) =
        Kit.product(0, name, brand, Nutrients100(kcal, 11.0, 4.0, 3.5), confirmed = false)

    private class Fixture(var exclusions: List<FoodExclusion> = emptyList()) {
        val store = FakeKitchenStore()
        val catalog = Kit.FakeCatalog()
        val writer = Kit.FakeWriter()
        val diary = Kit.FakeDiary()
        val llm = FakeLlm()
        var lookup: suspend (String) -> LookupResult = { LookupResult.Failed("atrapa") }
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long) = KitchenChatController(id, brain(), repo(), { exclusions }, { lookup(it) }, scope)
    }

    private fun act(tool: String, args: String) = "{\"tool\":\"$tool\",\"args\":$args}"
    private fun json(vararg actions: String) = "{\"reply\":\"Dodaję.\",\"actions\":[${actions.joinToString(",")}],\"ignored\":[]}"
    private fun add(name: String, g: Int) = act("dodaj_skladnik", "{\"produkt\":\"$name\",\"gramy\":$g}")

    // ---------- executor: drabina ----------

    @Test fun `przelacznik wylaczony - produkt nieznany, zadne zapytanie nie wychodzi`() = runBlocking {
        val env = Kit.Env()
        val r = env.executor.execute(ToolCall.AddIngredient("cottage", Quantity(grams = 100.0)))
        assertTrue(r is ToolResult.UnknownProduct && r.addedAsUnknown)
        assertTrue(env.catalog.searched.isEmpty())
    }

    @Test fun `wlasny produkt wygrywa - internet nie jest pytany`() = runBlocking {
        val env = Kit.Env(); env.catalog.online = true
        env.executor.execute(ToolCall.AddIngredient("serek wiejski naturalny", Quantity(grams = 100.0)))
        assertTrue(env.catalog.searched.isEmpty())
        assertEquals(4L, env.drafts.draft.ingredients.single().productId)
    }

    @Test fun `jedno trafienie w internecie - zapis jako do potwierdzenia i dodanie ze znacznikiem`() = runBlocking {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.webResults["cottage"] = OnlineLookup.Hits(listOf(webProduct("Cottage cheese", "Hochland")), "Dane: Open Food Facts")
        val r = env.executor.execute(ToolCall.AddIngredient("cottage", Quantity(grams = 200.0)))
        assertTrue(r.toString(), r is ToolResult.Ok && "DO POTWIERDZENIA" in r.message)
        val line = env.drafts.draft.ingredients.single()
        val saved = env.catalog.products.first { it.id == line.productId }
        assertFalse(saved.confirmed); assertEquals("OFF", saved.source); assertEquals(200.0, line.grams, 0.0)
    }

    @Test fun `kilka trafien w internecie - pytanie z kandydatami, nic nie dodano i nic nie zapisano`() = runBlocking {
        val env = Kit.Env(); env.catalog.online = true
        val before = env.catalog.products.size
        env.catalog.webResults["cottage"] = OnlineLookup.Hits(listOf(webProduct("Cottage A", "X"), webProduct("Cottage B", "Y")), "Dane: Open Food Facts")
        val r = env.executor.execute(ToolCall.AddIngredient("cottage", Quantity(grams = 200.0)))
        assertTrue(r is ToolResult.AmbiguousOnline && r.candidates.size == 2)
        assertTrue(env.drafts.draft.ingredients.isEmpty()); assertEquals(before, env.catalog.products.size)
    }

    @Test fun `limit zapytan lub blad sieci - skladnik zostaje nieznany z informacja`() = runBlocking {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.webResults["cottage"] = OnlineLookup.RateLimited(42)
        val r = env.executor.execute(ToolCall.AddIngredient("cottage", Quantity(grams = 100.0))) as ToolResult.UnknownProduct
        assertTrue(r.addedAsUnknown && "42 s" in r.message)
        env.catalog.webResults["jogurt x"] = OnlineLookup.Failed("Brak połączenia z Open Food Facts (timeout).")
        val r2 = env.executor.execute(ToolCall.AddIngredient("jogurt x", Quantity(grams = 100.0))) as ToolResult.UnknownProduct
        assertTrue("timeout" in r2.message)
        assertEquals(2, env.drafts.draft.ingredients.size)
    }

    @Test fun `wyniki z internetu przechodza przez filtr wykluczen`() = runBlocking {
        val env = Kit.Env(exclusions = listOf(FoodExclusion("alergia", "orzech"))); env.catalog.online = true
        env.catalog.webResults["krem"] = OnlineLookup.Hits(listOf(webProduct("Krem orzechowy")), "Dane: Open Food Facts")
        val before = env.catalog.products.size
        val r = env.executor.execute(ToolCall.AddIngredient("krem", Quantity(grams = 50.0)))
        assertTrue(r.toString(), r is ToolResult.UnknownProduct)
        assertEquals(before, env.catalog.products.size) // wykluczony produkt nie został nawet zapisany
    }

    @Test fun `przypisanie produktu do nieznanego skladnika zachowuje gramature i nie nadpisuje istniejacego`() = runBlocking {
        val env = Kit.Env()
        env.executor.execute(ToolCall.AddIngredient("coś", Quantity(grams = 120.0)))
        val ok = env.executor.execute(ToolCall.AssignProduct(1, 2L, "coś"))
        assertTrue(ok is ToolResult.Ok)
        assertEquals(2L to 120.0, env.drafts.draft.ingredients.single().let { it.productId to it.grams })
        assertTrue(env.executor.execute(ToolCall.AssignProduct(1, 3L, "coś")) is ToolResult.Rejected) // ma już produkt
        env.executor.execute(ToolCall.AddIngredient("inne", Quantity(grams = 10.0)))
        assertTrue(env.executor.execute(ToolCall.AssignProduct(2, 3L, "zła nazwa")) is ToolResult.Rejected) // szkic się zmienił
    }

    // ---------- kontroler: jedna karta, jedno podsumowanie ----------

    @Test fun `kilka brakujacych produktow - jedna linia w odpowiedzi i brak osobnych pytan`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("kefir x", 100), add("ryż", 100)))
        c.send("200 g cottage, 100 g kefiru, 100 g ryżu"); c.join()
        val s = c.state.value
        val reply = s.messages.last { it.role == ChatRole.ASSISTANT }.text
        assertTrue(reply, "Brakuje w bazie (2): cottage, kefir x" in reply)
        assertFalse(reply, "Zeskanuj kod" in reply)
        assertTrue(s.questions.none { it is Question.Unknown })
        assertEquals(listOf("cottage", "kefir x"), s.missing.map { it.name })
    }

    @Test fun `Szukaj w internecie - jedno trafienie przypisane, kilka to pytanie, brak to nieznany, jedno podsumowanie`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("kefir x", 100), add("skyr x", 150)))
        c.send("x"); c.join()
        f.catalog.online = true
        f.catalog.webResults["cottage"] = OnlineLookup.Hits(listOf(webProduct("Cottage cheese", "Hochland")), "Dane: Open Food Facts")
        f.catalog.webResults["kefir x"] = OnlineLookup.Hits(listOf(webProduct("Kefir A", "A", 50.0), webProduct("Kefir B", "B", 60.0)), "Dane: Open Food Facts")
        c.searchMissing()
        val s = c.state.value
        assertEquals(listOf("cottage", "kefir x", "skyr x"), f.catalog.searched)
        assertEquals(listOf("kefir x", "skyr x"), s.missing.map { it.name })
        val q = s.questions.single() as Question.ChooseOnline
        assertEquals("kefir x", q.name); assertEquals(2, q.candidates.size)
        val summary = s.messages.last().text
        assertTrue(summary, "DO POTWIERDZENIA" in summary && "Cottage cheese" in summary && "Nie znaleziono: skyr x" in summary && "Open Food Facts" in summary)
        assertEquals(1, s.messages.count { it.text.startsWith("Wyszukiwanie brakujących") })
        // szkic zaktualizowany bez kolejnego zapytania do AI; produkt z internetu oznaczony w szkicu
        assertEquals(1, s.unconfirmed.size); assertFalse(s.evaluation!!.calculation!!.allProductsConfirmed)
        assertFalse(s.canSaveMeal)
    }

    @Test fun `wybor kandydata z internetu przypisuje go do skladnika jako do potwierdzenia, potem jedno stuknieciem potwierdzenie`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("kefir x", 100))); c.send("x"); c.join()
        f.catalog.online = true
        f.catalog.webResults["kefir x"] = OnlineLookup.Hits(listOf(webProduct("Kefir A", "A", 50.0), webProduct("Kefir B", "B", 60.0)), "Dane: Open Food Facts")
        c.searchMissing()
        val q = c.state.value.questions.single() as Question.ChooseOnline
        c.chooseOnline(q, q.candidates.first { it.name == "Kefir B" })
        val s = c.state.value
        assertTrue(s.missing.isEmpty() && s.questions.isEmpty())
        assertEquals(100.0, s.draft.ingredients.single().grams, 0.0)
        assertEquals("Kefir B", s.evaluation!!.lines.single().product!!.name)
        assertEquals(1, s.unconfirmed.size); assertTrue(s.canSaveMeal) // kompletny, ale z ostrzeżeniem „do potwierdzenia”
        c.confirmProduct(s.unconfirmed.single().product!!.id)
        assertTrue(c.state.value.unconfirmed.isEmpty()); assertTrue(c.state.value.evaluation!!.calculation!!.allProductsConfirmed)
    }

    @Test fun `pierwsze uzycie - pytamy o zgode i nic nie wysylamy, zgoda uruchamia szukanie`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x"); c.join()
        f.catalog.online = null
        f.catalog.webResults["cottage"] = OnlineLookup.Hits(listOf(webProduct("Cottage cheese")), "Dane: Open Food Facts")
        c.searchMissing()
        assertTrue(c.state.value.askOnline); assertTrue(f.catalog.searched.isEmpty())
        c.setOnline(true)
        assertFalse(c.state.value.askOnline); assertEquals(listOf("cottage"), f.catalog.searched)
        assertTrue(c.state.value.missing.isEmpty())
    }

    @Test fun `odmowa zgody i wylaczony przelacznik - nic nie wychodzi do internetu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x"); c.join()
        f.catalog.online = null
        c.searchMissing(); c.setOnline(false)
        c.searchMissing()
        assertTrue(f.catalog.searched.isEmpty())
        assertEquals(false, f.catalog.online)
        assertTrue(c.state.value.notices.any { "wyłączone" in it.text })
        assertEquals(1, c.state.value.missing.size) // nadal brakuje — można skanować/dodać ręcznie/pominąć
    }

    @Test fun `limit zapytan w trakcie - przetworzone zostaja, reszta z komunikatem i czasem`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("kefir x", 100))); c.send("x"); c.join()
        f.catalog.online = true
        f.catalog.webResults["cottage"] = OnlineLookup.Hits(listOf(webProduct("Cottage cheese")), "Dane: Open Food Facts")
        f.catalog.webResults["kefir x"] = OnlineLookup.RateLimited(30)
        c.searchMissing()
        val s = c.state.value
        assertEquals(listOf("kefir x"), s.missing.map { it.name })
        assertTrue(s.messages.last().text.contains("30 s")); assertTrue(s.notices.any { "30 s" in it.text })
    }

    @Test fun `blad sieci - komunikat z przyczyna, skladniki zostaja nieznane`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x"); c.join()
        f.catalog.online = true
        f.catalog.webResults["cottage"] = OnlineLookup.Failed("Brak połączenia z Open Food Facts (timeout).")
        c.searchMissing()
        assertTrue(c.state.value.messages.last().text.contains("timeout"))
        assertEquals(1, c.state.value.missing.size); assertNull(c.state.value.error)
    }

    // ---------- skaner i pomijanie na karcie ----------

    @Test fun `skan dla brakujacego skladnika - znaleziony produkt trafia do tego skladnika z zachowana gramatura`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x"); c.join()
        val p: ProductData = f.catalog.products.first { it.id == 4L }
        f.lookup = { LookupResult.Local(p) }
        c.scanForLine(1, "cottage"); c.onScanned("5900820000011")
        assertTrue(c.state.value.missing.isEmpty())
        assertEquals(4L to 200.0, c.state.value.draft.ingredients.single().let { it.productId to it.grams })
        assertNull(c.state.value.scanPrompt)
    }

    @Test fun `skan nieznanego kodu dla skladnika - komunikat, skladnik zostaje, mozna dodac recznie`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x"); c.join()
        f.lookup = { LookupResult.NotFound("5900820000011") }
        c.scanForLine(1, "cottage"); c.onScanned("5900820000011")
        assertEquals(1, c.state.value.missing.size)
        assertTrue(c.state.value.notices.any { "ręcznie" in it.text })
    }

    @Test fun `Pomin usuwa brakujacy skladnik ze szkicu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("ryż", 100))); c.send("x"); c.join()
        c.removeIngredient(1)
        assertTrue(c.state.value.missing.isEmpty()); assertEquals(1, c.state.value.draft.ingredients.size)
        assertTrue(c.state.value.canSaveMeal)
    }

    @Test fun `sumy zaznaczaja produkty do potwierdzenia`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.catalog.products += Kit.product(20, "Produkt z sieci", n = web, confirmed = false)
        f.llm.reply(json(add("produkt z sieci", 100))); c.send("x"); c.join()
        assertFalse(c.state.value.evaluation!!.calculation!!.allProductsConfirmed)
        assertEquals(1, c.state.value.unconfirmed.size)
    }
}
