package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.BrandMerge
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ParsedCall
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.about.BuildInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Marka rozdzielona przez model od produktu nie jest osobnym składnikiem; pytanie o produkt marki; pasek podsumowania; „co sprawdzono”; informacja o wersji. */
class BrandMergeTest {
    private val serek = ProductData(20, "Serek wiejski", "Piątnica", null, emptyList(), Nutrients100(97.0, 11.0, 4.0, 3.0), ProductSource.OFF, false)

    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long) = KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope)
    }

    private fun json(vararg a: String) = "{\"reply\":\"Dodaję.\",\"actions\":[${a.joinToString(",")}],\"ignored\":[]}"
    private fun add(name: String, g: Int) = "{\"tool\":\"dodaj_skladnik\",\"args\":{\"produkt\":\"$name\",\"gramy\":$g}}"

    private fun fixture(): Fixture = Fixture().also { it.catalog.products += serek; it.catalog.knownBrands += listOf("Piątnica", "Bakoma", "DecoMorreno") }

    // ---------- scalanie ----------
    @Test fun `model zwraca dwa skladniki serek wiejski i piatnica - marka dolaczona do sasiada, jeden skladnik`() = runBlocking {
        val f = fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski", 200), add("piątnica", 200))); c.send("200 g serka wiejskiego Piątnica", askAi = true); c.join()
        val s = c.state.value
        val line = s.draft.ingredients.single()
        assertEquals(200.0, line.grams, 0.0)
        assertEquals("Piątnica", f.catalog.products.first { it.id == line.productId }.brand)   // jeden składnik z marką, nie osobny „piątnica”
        assertTrue(s.missing.isEmpty() && s.questions.isEmpty())
        val reply = s.messages.last().text
        assertFalse(reply, "piątnica” w bazie" in reply || "Nie mam produktu" in reply || "Nie znaleziono" in reply)
    }

    @Test fun `kolejnosc odwrotna - marka przed produktem`() = runBlocking {
        val f = fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("piątnica", 200), add("serek wiejski", 200))); c.send("x", askAi = true); c.join()
        val line = c.state.value.draft.ingredients.single()
        assertEquals("Piątnica", f.catalog.products.first { it.id == line.productId }.brand)
    }

    @Test fun `sama marka bez sasiada - pytanie o produkt marki, bez komunikatu o skanowaniu, nic nie dodane`() = runBlocking {
        val f = fixture(); val c = f.controller(f.conversation())
        f.catalog.communityResults["piątnica"] = listOf(Kit.product(0, "Serek wiejski", "Piątnica", Nutrients100(97.0, 11.0, 4.0, 3.0), confirmed = false), Kit.product(0, "Skyr naturalny", "Piątnica", Nutrients100(63.0, 11.0, 0.2, 4.0), confirmed = false))
        f.llm.reply(json(add("piątnica", 200))); c.send("x", askAi = true); c.join()
        val s = c.state.value
        val q = s.questions.single() as Question.BrandOnly
        assertTrue(q.text, q.text.startsWith("Który produkt marki Piątnica?"))
        assertEquals(listOf("Serek wiejski", "Skyr naturalny"), q.suggestions)
        assertFalse(q.text.contains("zeskanuj", ignoreCase = true))
        assertTrue(s.draft.ingredients.isEmpty() && s.missing.isEmpty())
        // odpowiedź: składnik „<nazwa> <marka>” z zachowaną ilością (200 g)
        c.answerBrand(q, "serek wiejski")
        val line = c.state.value.draft.ingredients.single()
        assertEquals(200.0, line.grams, 0.0); assertEquals("Piątnica", f.catalog.products.first { it.id == line.productId }.brand)
        assertTrue(c.state.value.questions.isEmpty())
    }

    @Test fun `sasiad ma juz marke - nie scalamy, marka pyta o produkt`() = runBlocking {
        val f = fixture(); val c = f.controller(f.conversation())
        f.catalog.products += Kit.product(30, "Jogurt naturalny", "Bakoma", Nutrients100(60.0, 4.0, 3.0, 5.0))
        f.llm.reply(json(add("jogurt bakoma", 150), add("piątnica", 100))); c.send("x", askAi = true); c.join()
        assertEquals(listOf(30L), c.state.value.draft.ingredients.map { it.productId })
        assertTrue(c.state.value.questions.single() is Question.BrandOnly)
    }

    @Test fun `zwykly skladnik niebedacy marka nie jest ruszany, odpowiedz bez nazwy jest odrzucona`() = runBlocking {
        val f = fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("ryż", 100), add("masło", 10))); c.send("x", askAi = true); c.join()
        assertEquals(2, c.state.value.draft.ingredients.size)
        f.llm.reply(json(add("piątnica", 50))); c.send("y", askAi = true); c.join()
        val q = c.state.value.questions.single() as Question.BrandOnly
        c.answerBrand(q, " ")
        assertTrue(c.state.value.notices.last().text.contains("Wpisz nazwę")); assertEquals(1, c.state.value.questions.size)
    }

    @Test fun `scalanie na poziomie wywolan - ilosc marki gdy sasiad nie ma ilosci, brak scalania bez znanej marki`() = runBlocking {
        val f = fixture()
        fun ok(name: String, q: Quantity) = ParsedCall.Ok(ToolCall.AddIngredient(name, q))
        val merged = BrandMerge.merge(listOf(ok("serek wiejski", Quantity()), ok("piątnica", Quantity(grams = 120.0))), f.catalog)
        val one = (merged.single() as ParsedCall.Ok).call as ToolCall.AddIngredient
        assertEquals("serek wiejski piątnica", one.product); assertEquals(120.0, one.quantity.grams!!, 0.0)
        val untouched = BrandMerge.merge(listOf(ok("serek wiejski", Quantity(grams = 100.0)), ok("nieznanamarka", Quantity(grams = 100.0))), f.catalog)
        assertEquals(2, untouched.size)
    }

    @Test fun `indeks marek - tolerancja pisowni DecoMorreno`() = runBlocking {
        val f = fixture()
        assertTrue(f.catalog.isKnownBrand("deco moreno")); assertTrue(f.catalog.isKnownBrand("piątnicy")); assertFalse(f.catalog.isKnownBrand("serek wiejski"))
        assertTrue(f.catalog.mentionsKnownBrand("kakao deco moreno")); assertFalse(f.catalog.mentionsKnownBrand("kakao"))
    }

    // ---------- „co sprawdzono” ----------
    @Test fun `brak wyniku - najpierw co sprawdzono, bez podpowiedzi skanowania w tekscie`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.catalog.communityCountValue = 24319; f.catalog.online = true
        f.llm.reply(json(add("zupełnienieznany", 100))); c.send("x", askAi = true); c.join()
        val reply = c.state.value.messages.last().text
        assertTrue(reply, "Nie znaleziono (1): zupełnienieznany. Szukano w: Twoje produkty i bazę startową, bazę PL, internet." in reply)
        assertFalse(reply, reply.contains("Zeskanuj", ignoreCase = true) && !reply.contains("akcje"))
        assertEquals(listOf("Twoje produkty i bazę startową", "bazę PL", "internet"), c.state.value.checkedSources)
    }

    @Test fun `bez bazy PL i internetu - lista zrodel jest krotsza i prawdziwa`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("zupełnienieznany", 100))); c.send("x", askAi = true); c.join()
        assertEquals(listOf("Twoje produkty i bazę startową"), c.state.value.checkedSources)
    }

    @Test fun `szacunek AI odrzucony jest wymieniony wsrod sprawdzonych zrodel`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.catalog.aiResults["zupełnienieznany"] = AiEstimateOutcome.Inconsistent("niespójne")
        f.llm.reply(json(add("zupełnienieznany", 100))); c.send("x", askAi = true); c.join()
        assertTrue("szacunek AI" in c.state.value.checkedSources)
    }

    // ---------- pasek podsumowania szkicu ----------
    @Test fun `pasek - pusty szkic nie ma paska, potem liczba skladnikow, kcal, wykrzyknik AI i braki`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        c.refresh(); assertNull(c.state.value.summaryBar)
        f.catalog.aiResults["skyr x"] = AiEstimateOutcome.Estimated(Kit.product(0, "Skyr x", n = Nutrients100(63.0, 11.0, 0.2, 4.0), confirmed = false))
        f.llm.reply(json(add("ryż", 100), add("skyr x", 100), add("zupełnienieznany", 50))); c.send("x", askAi = true); c.join()
        val bar = c.state.value.summaryBar!!
        assertEquals(3, bar.ingredients); assertEquals(1, bar.aiEstimates); assertEquals(1, bar.missing); assertTrue(bar.partial)
        val t = bar.text()
        assertTrue(t, t.startsWith("Szkic: 3 skł.") && "kcal" in t && "! szacunek AI" in t && "brak: 1" in t && "ok." in t)
    }

    @Test fun `pasek - pelny szkic bez zastrzezen to tylko liczba skladnikow i kcal`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("ryż", 100), add("jajka", 100))); c.send("x", askAi = true); c.join()
        val t = c.state.value.summaryBar!!.text()
        assertEquals("Szkic: 2 skł. • 500 kcal", t)
    }

    // ---------- O aplikacji ----------
    @Test fun `informacja o wersji - jedna linia z wersja, commitem, data i schematem bazy`() {
        val info = BuildInfo("5.0.0-BIOGem-PRO", "a2250aa+zmiany", "2026-11-17 19:30", 23)
        assertEquals("5.0.0-BIOGem-PRO • a2250aa+zmiany • 2026-11-17 19:30 • baza v23", info.oneLine())
    }
}
