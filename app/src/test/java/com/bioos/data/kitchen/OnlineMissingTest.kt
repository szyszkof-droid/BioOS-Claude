package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.AddOrigin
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

/** Automatyczna drabina w czacie bez pytań: własne/start → baza społeczności PL → internet → szacunek AI → pytanie tylko gdy nic / niejednoznacznie. */
class OnlineMissingTest {
    private val ok = Nutrients100(98.0, 11.0, 4.0, 3.5)
    private fun item(name: String, brand: String? = null, kcal: Double = 98.0) = Kit.product(0, name, brand, Nutrients100(kcal, 11.0, 4.0, 3.5), confirmed = false)
    private fun web(vararg p: ProductData) = OnlineLookup.Hits(p.toList(), "Dane: Open Food Facts")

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
    private fun addTo(env: Kit.Env, name: String, g: Double = 100.0) = runBlocking { env.executor.execute(ToolCall.AddIngredient(name, Quantity(grams = g))) }

    // ---------- kolejność drabiny ----------

    @Test fun `wlasny produkt wygrywa - zadne dalsze zrodlo nie jest pytane`() {
        val env = Kit.Env(); env.catalog.online = true
        addTo(env, "serek wiejski naturalny")
        assertTrue("internet i AI nie są pytane (lokalna baza PL tylko sprawdza, czy w zapytaniu jest marka)", env.catalog.searched.isEmpty() && env.catalog.aiAsked.isEmpty())
        assertEquals(4L, env.drafts.draft.ingredients.single().productId)
    }

    @Test fun `kolejnosc - baza spolecznosci PL, potem internet, potem szacunek AI, pierwszy poziom z trafieniem konczy szukanie`() {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.communityResults["cottage"] = listOf(item("Cottage cheese", "Piątnica"))
        env.catalog.webResults["cottage"] = web(item("Cottage web"))
        val r = addTo(env, "cottage") as ToolResult.Ok
        assertEquals(AddOrigin.COMMUNITY, r.origin)
        assertTrue("internet i AI nie były pytane", env.catalog.searched.isEmpty() && env.catalog.aiAsked.isEmpty())

        val env2 = Kit.Env(); env2.catalog.online = true
        env2.catalog.webResults["kefir"] = web(item("Kefir naturalny"))
        env2.catalog.aiResults["kefir"] = AiEstimateOutcome.Estimated(item("Kefir AI"))
        assertEquals(AddOrigin.WEB, (addTo(env2, "kefir") as ToolResult.Ok).origin)
        assertEquals(listOf("kefir"), env2.catalog.communitySearched); assertTrue(env2.catalog.aiAsked.isEmpty())

        val env3 = Kit.Env(); env3.catalog.online = true
        env3.catalog.aiResults["skyr"] = AiEstimateOutcome.Estimated(item("Skyr", "Piątnica"))
        assertEquals(AddOrigin.AI_ESTIMATE, (addTo(env3, "skyr") as ToolResult.Ok).origin)
        assertEquals(listOf("skyr"), env3.catalog.communitySearched); assertEquals(listOf("skyr"), env3.catalog.searched)
    }

    @Test fun `przelacznik wylaczony - internet pominiety, baza PL i szacunek AI dzialaja`() {
        val env = Kit.Env()
        env.catalog.webResults["skyr"] = web(item("Skyr web"))
        env.catalog.aiResults["skyr"] = AiEstimateOutcome.Estimated(item("Skyr"))
        assertEquals(AddOrigin.AI_ESTIMATE, (addTo(env, "skyr") as ToolResult.Ok).origin)
        assertTrue(env.catalog.searched.isEmpty())
    }

    // ---------- automatyczny wybór bez pytania ----------

    @Test fun `wiele podobnych trafien - wybrane najlepsze dopasowanie bez pytania, oznaczone do sprawdzenia`() {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.webResults["cottage cheese"] = web(item("Cottage cheese", "Hochland"), item("Cottage cheese", "Mlekovita"), item("Serek cottage lekki z ziołami"))
        val r = addTo(env, "cottage cheese") as ToolResult.Ok
        val line = env.drafts.draft.ingredients.single()
        val saved = env.catalog.products.first { it.id == line.productId }
        assertEquals("Cottage cheese", saved.name); assertFalse(saved.confirmed); assertEquals(AddOrigin.WEB, r.origin)
        assertTrue(r.message.contains("DO POTWIERDZENIA"))
    }

    @Test fun `marka w zapytaniu rozstrzyga remis, niejednoznaczny wynik daje pytanie`() {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.webResults["cottage"] = web(item("Cottage Alfa", "Hochland"), item("Cottage Beta", "Mlekovita"))
        val q = addTo(env, "cottage")
        assertTrue(q.toString(), q is ToolResult.AmbiguousOnline && q.candidates.size == 2)
        assertTrue(env.drafts.draft.ingredients.all { it.productId == null })   // co najwyżej linia „do wyboru”, bez produktu
        val env2 = Kit.Env(); env2.catalog.online = true
        env2.catalog.webResults["cottage mlekovita"] = web(item("Cottage Alfa", "Hochland"), item("Cottage Beta", "Mlekovita"))
        addTo(env2, "cottage mlekovita")
        val chosen = env2.catalog.products.first { it.id == env2.drafts.draft.ingredients.single().productId }
        assertEquals("Cottage Beta", chosen.name)
    }

    @Test fun `limit zapytan i blad sieci - skladnik zostaje nieznany z informacja`() {
        val env = Kit.Env(); env.catalog.online = true
        env.catalog.webResults["cottage"] = OnlineLookup.RateLimited(42)
        val r = addTo(env, "cottage") as ToolResult.UnknownProduct
        assertTrue(r.addedAsUnknown && "42 s" in r.message)
        env.catalog.webResults["jogurt x"] = OnlineLookup.Failed("Brak połączenia z Open Food Facts (timeout).")
        assertTrue("timeout" in (addTo(env, "jogurt x") as ToolResult.UnknownProduct).message)
    }

    @Test fun `wyniki z baz zewnetrznych przechodza przez filtr wykluczen`() {
        val env = Kit.Env(exclusions = listOf(FoodExclusion("alergia", "orzech"))); env.catalog.online = true
        env.catalog.communityResults["krem"] = listOf(item("Krem orzechowy"))
        val before = env.catalog.products.size
        assertTrue(addTo(env, "krem") is ToolResult.UnknownProduct)
        assertEquals(before, env.catalog.products.size)
    }

    // ---------- szacunek AI: walidacja, oznaczenia ----------

    @Test fun `niespojny szacunek AI jest odrzucony, nic nie zapisano, skladnik nieznany z powodem`() {
        val env = Kit.Env()
        env.catalog.aiResults["skyr"] = AiEstimateOutcome.Inconsistent("niespójne: 500 kcal, a z makroskładników wychodzi ok. 120 kcal")
        val before = env.catalog.products.size
        val r = addTo(env, "skyr") as ToolResult.UnknownProduct
        assertTrue(r.addedAsUnknown && "Szacunek AI odrzucony" in r.message && "niespójne" in r.message)
        assertEquals(before, env.catalog.products.size)
    }

    @Test fun `szacunek AI - produkt ze zrodlem AI_ESTIMATE, do potwierdzenia, ! w szkicu i adnotacja w sumach`() = runBlocking {
        val env = Kit.Env()
        env.catalog.aiResults["skyr"] = AiEstimateOutcome.Estimated(item("Skyr"))
        addTo(env, "skyr", 150.0)
        val p = env.catalog.products.last()
        assertEquals("AI_ESTIMATE", p.source); assertTrue(p.isUnconfirmedAiEstimate)
        val ev = com.bioos.domain.kitchen.DraftEvaluator.evaluate(env.drafts.draft, env.catalog.products.associateBy { it.id }, emptyList())
        assertEquals(listOf("Skyr"), ev.aiEstimateNames)
        val req = env.executor.execute(ToolCall.SaveMeal(com.bioos.domain.dishes.MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(req.message, "zawiera szacunki AI !" in req.message)
        env.catalog.confirmProduct(p.id)
        val ev2 = com.bioos.domain.kitchen.DraftEvaluator.evaluate(env.drafts.draft, env.catalog.products.associateBy { it.id }, emptyList())
        assertTrue(ev2.aiEstimateNames.isEmpty())
    }

    // ---------- kontroler: jedno zdanie, brak pytań ----------

    @Test fun `podsumowanie jednym zdaniem z pochodzeniem skladnikow`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.catalog.online = true
        f.catalog.communityResults["kasza x"] = listOf(item("Kasza x"))
        f.catalog.webResults["kefir x"] = web(item("Kefir x"))
        f.catalog.aiResults["skyr x"] = AiEstimateOutcome.Estimated(item("Skyr x"))
        f.llm.reply(json(add("ryż", 100), add("serek wiejski naturalny", 200), add("kasza x", 50), add("kefir x", 100), add("skyr x", 150)))
        c.send("x", askAi = true); c.join()
        val reply = c.state.value.messages.last { it.role == ChatRole.ASSISTANT }.text
        assertTrue(reply, "Dodano 5 składników (2 z bazy, 1 z bazy społeczności PL, 1 z internetu, 1 szacunek AI !) — do sprawdzenia." in reply)
        assertTrue(c.state.value.questions.isEmpty() && c.state.value.missing.isEmpty())
        assertEquals(1, reply.lines().count { it.startsWith("• Dodano") })
    }

    @Test fun `kilka brakujacych - jedna linia o braku i karta tylko gdy naprawde nic nie wyszlo`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("kefir x", 100), add("ryż", 100)))
        c.send("x", askAi = true); c.join()
        val s = c.state.value
        val reply = s.messages.last { it.role == ChatRole.ASSISTANT }.text
        assertTrue(reply, "Nie znaleziono (2): cottage, kefir x" in reply)
        assertTrue(s.questions.none { it is Question.Unknown })
        assertEquals(listOf("cottage", "kefir x"), s.missing.map { it.name })
    }

    @Test fun `wlaczenie szukania w internecie z dowolnego miejsca dokancza wiszace skladniki bez ponownego pisania`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("kefir x", 100))); c.send("x", askAi = true); c.join()
        assertEquals(2, c.state.value.missing.size)
        f.catalog.webResults["cottage"] = web(item("Cottage cheese"))
        f.catalog.webResults["kefir x"] = web(item("Kefir x"))
        f.catalog.online = true // np. przełącznik w Ustawieniach albo na ekranie Produkty
        val s = c.state.value
        assertTrue(s.missing.isEmpty())
        assertEquals(listOf(200.0, 100.0), s.draft.ingredients.map { it.grams })
        assertTrue(s.messages.last().text.contains("Dodano 2 składniki (2 z internetu)"))
        assertEquals(2, s.unconfirmed.size)
    }

    @Test fun `pierwsze uzycie - pytamy o zgode i nic nie wysylamy`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x", askAi = true); c.join()
        f.catalog.online = null
        c.searchMissing()
        assertTrue(c.state.value.askOnline); assertTrue(f.catalog.searched.isEmpty())
        f.catalog.webResults["cottage"] = web(item("Cottage cheese"))
        c.setOnline(true)
        assertFalse(c.state.value.askOnline); assertTrue(c.state.value.missing.isEmpty())
    }

    @Test fun `odmowa zgody - szukanie bez internetu, komunikat i mozliwosc ponowienia`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x", askAi = true); c.join()
        f.catalog.online = null
        c.setOnline(false)
        c.searchMissing()
        assertTrue(f.catalog.searched.isEmpty())
        assertEquals(1, c.state.value.missing.size)
        assertTrue(c.state.value.messages.last().text.contains("Szukanie w internecie jest wyłączone"))
    }

    @Test fun `niejednoznaczny wynik przy szukaniu - pytanie z kandydatami, wybor przypisuje do skladnika jako do potwierdzenia`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("kefir", 100))); c.send("x", askAi = true); c.join()
        f.catalog.online = null; f.catalog.webResults["kefir"] = web(item("Kefir A", "A", 50.0), item("Kefir B", "B", 60.0))
        f.catalog.online = true
        val q = c.state.value.questions.single() as Question.ChooseOnline
        c.chooseOnline(q, q.candidates.first { it.name == "Kefir B" })
        val s = c.state.value
        assertTrue(s.missing.isEmpty() && s.questions.isEmpty())
        assertEquals(100.0, s.draft.ingredients.single().grams, 0.0)
        assertEquals(1, s.unconfirmed.size); assertTrue(s.canSaveMeal)
        c.confirmProduct(s.unconfirmed.single().product!!.id)
        assertTrue(c.state.value.unconfirmed.isEmpty())
    }

    @Test fun `skan dla brakujacego skladnika - znaleziony produkt trafia do tego skladnika z zachowana gramatura`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x", askAi = true); c.join()
        val p: ProductData = f.catalog.products.first { it.id == 4L }
        f.lookup = { LookupResult.Local(p) }
        c.scanForLine(1, "cottage"); c.onScanned("5900820000011")
        assertTrue(c.state.value.missing.isEmpty())
        assertEquals(4L to 200.0, c.state.value.draft.ingredients.single().let { it.productId to it.grams })
        assertNull(c.state.value.scanPrompt)
    }

    @Test fun `skan nieznanego kodu dla skladnika - komunikat, skladnik zostaje`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200))); c.send("x", askAi = true); c.join()
        f.lookup = { LookupResult.NotFound("5900820000011") }
        c.scanForLine(1, "cottage"); c.onScanned("5900820000011")
        assertEquals(1, c.state.value.missing.size)
        assertTrue(c.state.value.notices.any { "ręcznie" in it.text })
    }

    @Test fun `Pomin usuwa brakujacy skladnik, sumy z adnotacja gdy sa produkty do potwierdzenia`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json(add("cottage", 200), add("ryż", 100))); c.send("x", askAi = true); c.join()
        c.removeIngredient(1)
        assertTrue(c.state.value.missing.isEmpty()); assertTrue(c.state.value.canSaveMeal)
        f.catalog.products += Kit.product(20, "Produkt z sieci", n = ok, confirmed = false)
        f.llm.reply(json(add("produkt z sieci", 100))); c.send("y", askAi = true); c.join()
        assertFalse(c.state.value.evaluation!!.calculation!!.allProductsConfirmed)
    }
}
