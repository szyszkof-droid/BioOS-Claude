package com.bioos.data.kitchen

import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FinalReply
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.KitchenPrompts
import com.bioos.domain.kitchen.PieceWeightOutcome
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunitySearch
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PieceWeightParse
import com.bioos.domain.products.PieceWeightParser
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pętla narzędzi (faza 2: wyniki wracają do modelu), blok „Z aplikacji”, deterministyczne wyniki wyszukiwania, waga sztuki z szacunku AI. */
class ToolLoopAndSearchTest {
    private fun act(tool: String, args: String) = "{\"tool\":\"$tool\",\"args\":$args}"
    private fun json(vararg a: String) = "{\"reply\":\"Dodaję wszystko, gotowe.\",\"actions\":[${a.joinToString(",")}],\"ignored\":[]}"
    private fun add(name: String, g: Int) = act("dodaj_skladnik", "{\"produkt\":\"$name\",\"gramy\":$g}")
    private fun addPieces(name: String, n: Int) = act("dodaj_skladnik", "{\"produkt\":\"$name\",\"sztuki\":$n}")

    private class World(products: MutableList<ProductData> = Kit.catalogProducts()) {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(products); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long) = KitchenChatController(id, brain(), repo(), { emptyList() }, { com.bioos.data.products.LookupResult.Failed("atrapa") }, scope)
    }

    // ================= (1) dwie fazy =================

    @Test fun `brak wagi sztuki - koncowa odpowiedz nie moze twierdzic ze dodano, jest zastapiona wynikiem z kodu`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(addPieces("jajka", 2)))
        w.llm.reply("Dodałem 2 jajka do szkicu.")                         // model „kłamie” po wykonaniu narzędzia
        val r = brain.send(id, "2 jajka")
        assertTrue(w.llm.finalCalls.single().second.contains("NIE DODANO — brak wagi sztuki"))   // wynik wrócił do modelu
        assertFalse(r.assistantText, "Dodałem" in r.assistantText || "Dodaję wszystko" in r.assistantText)
        assertTrue(r.assistantText, "Ile gramów waży jedna sztuka" in r.assistantText)
        assertTrue(w.catalog.pieceAsked.isNotEmpty() && r.actions.single().result is ToolResult.NeedPieceWeight)
    }

    @Test fun `brak produktu - koncowa odpowiedz twierdzaca dodanie jest odrzucona, uczciwa zostaje`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(add("zupełnienieznany", 100))); w.llm.reply("Dodano zupełnienieznany do szkicu.")
        val bad = brain.send(id, "x")
        assertFalse(bad.assistantText, "Dodano zupełnienieznany" in bad.assistantText)
        assertTrue(bad.assistantText, "Nie znaleziono (1): zupełnienieznany" in bad.assistantText)
        w.llm.reply(json(add("kolejnyzupelnienieznany", 100))); w.llm.reply("Nie dodałem go — nie ma go w żadnej bazie.")
        val ok = brain.send(id, "y")
        assertTrue(ok.assistantText, ok.assistantText.startsWith("Nie dodałem go"))
    }

    @Test fun `wiele wynikow - koncowa odpowiedz nie moze twierdzic ze dodano`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(add("mleko", 200))); w.llm.reply("Dodałem mleko.")
        val r = brain.send(id, "200 g mleka")
        assertTrue(w.llm.finalCalls.single().second.contains("kilka pasujących"))
        assertFalse(r.assistantText, "Dodałem mleko" in r.assistantText)
        assertTrue(w.store.let { true })
    }

    @Test fun `gdy dodano jednoznacznie - koncowa odpowiedz sklada KOD (bezosobowo, z wartosciami z bazy), bez drugiego wywolania modelu`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(add("ryż", 100)))
        val r = brain.send(id, "100 g ryżu")
        assertTrue(r.assistantText, r.assistantText.startsWith("Dodano do szkicu: Ryż."))
        assertTrue(r.assistantText, "100 g — 360 kcal, B 7 g, T 1 g, W 80 g" in r.assistantText)
        assertFalse("Dodaję wszystko" in r.assistantText)
        assertEquals("jedno wywołanie modelu", 1, r.rawResponses.size)
    }

    @Test fun `przy watpliwosciach koncowa odpowiedz nadal od modelu (druga faza)`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(act("dodaj_skladnik", "{\"produkt\":\"ryż\"}"))); w.llm.reply("Ryż jest w szkicu, brakuje ilości.")
        val r = brain.send(id, "ryż")
        assertTrue(r.assistantText, r.assistantText.startsWith("Ryż jest w szkicu, brakuje ilości."))
        assertEquals(2, r.rawResponses.size)
    }

    @Test fun `bez narzedzi nie ma drugiej fazy, odpowiedz z fazy 1 jest pokazana`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply("{\"reply\":\"Dziś 3 posiłki.\",\"actions\":[],\"ignored\":[]}")
        val r = brain.send(id, "co dziś?")
        assertEquals("Dziś 3 posiłki.", r.assistantText); assertTrue(w.llm.finalCalls.isEmpty())
    }

    @Test fun `blad drugiej fazy nie psuje tury - narzedzia wykonane, raport z kodu`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(add("ryż", 100))); w.llm.fail("timeout")
        val r = brain.send(id, "100 g ryżu")
        assertNull(r.error); assertTrue(r.assistantText, "Dodano 1 składnik" in r.assistantText)
    }

    @Test fun `koncowa odpowiedz przechodzi przez NumberGuard`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(act("dodaj_skladnik", "{\"produkt\":\"ryż\"}"))); w.llm.reply("Ryż w szkicu. To około 450 kcal.")   // niejednoznaczny wynik → model
        val r = brain.send(id, "ryż")
        assertFalse("450" in r.assistantText); assertEquals(1, r.numbersRemoved)
    }

    @Test fun `prompt koncowy zawiera statusy wynikow narzedzi`() {
        assertEquals("NIE DODANO — brak wagi sztuki, użytkownik poda ją w aplikacji", KitchenPrompts.statusOf(ToolResult.NeedPieceWeight("m", Kit.product(1, "x", n = Nutrients100(1.0, 0.0, 0.0, 0.0)))))
        assertTrue(KitchenPrompts.statusOf(ToolResult.UnknownProduct("m", "x", addedAsUnknown = false)).startsWith("NIE ZNALEZIONO (nic nie dodano)"))
        assertTrue(KitchenPrompts.statusOf(ToolResult.Ok("m", draftChanged = true)).startsWith("WYKONANO"))
        assertTrue(FinalReply.claimsAdded("Dodałem ryż.") && !FinalReply.claimsAdded("Nie dodałem ryżu.") && !FinalReply.claimsAdded("Brakuje wagi sztuki."))
        assertEquals("Tekst", FinalReply.clean("{\"reply\":\"Tekst\"}"))
    }

    // ================= (4) blok „Z aplikacji” =================

    @Test fun `pytanie bez zmian - brak bloku, a zignorowane tylko z prawdziwych danych, nigdy puste nic`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply("{\"reply\":\"Jasne.\",\"actions\":[],\"ignored\":[]}")
        assertEquals("Jasne.", brain.send(id, "a?").assistantText)
        w.llm.reply("{\"reply\":\"Jasne.\",\"actions\":[],\"ignored\":[\"umyłeś łazienkę?\"]}")
        val t = brain.send(id, "b").assistantText
        assertTrue(t, t.contains("Z aplikacji:") && t.contains("Pominięte (to nie jest składnik z ilością — rozmowa/komentarz): „umyłeś łazienkę?”") && !t.contains("nic"))
    }

    @Test fun `wyszukiwanie samo nie tworzy bloku z aplikacji - wynik pokazuje lista`() = runBlocking {
        val w = World(); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(json(act("szukaj_produktu", "{\"zapytanie\":\"mleko\"}"))); w.llm.reply("Lista poniżej.")
        val r = brain.send(id, "pokaż mleko")
        assertFalse(r.assistantText, "Z aplikacji" in r.assistantText)
        assertTrue(r.actions.single().result is ToolResult.SearchResults)
    }

    // ================= (2) wyniki wyszukiwania =================

    private val real: List<CommunityProduct> by lazy {
        val out = mutableListOf<CommunityProduct>()
        checkNotNull(javaClass.getResourceAsStream("/offpl/real_pl.tsv")).bufferedReader().use { OffPlParser.parse(it.lineSequence(), { p -> out += p }) }
        out
    }
    private val store = object : CommunityStore {
        override suspend fun count() = real.size
        override suspend fun importedAtMs(): Long? = null
        override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> {
            fun m(p: CommunityProduct, all: Boolean): Boolean { val t = p.indexTerms().split(' '); val f = queryTerms.map { q -> t.any { it.startsWith(q) } }; return if (all) f.all { it } else f.any { it } }
            val and = real.filter { m(it, true) }
            return (if (and.isNotEmpty() || queryTerms.size < 2) and else real.filter { m(it, false) }).take(limit)
        }
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
    }
    private val salt = ProductData(1, "Sól kuchenna", null, null, listOf("sól", "Salt, table"), Nutrients100(0.0, 0.0, 0.0, 0.0), ProductSource.USDA, true)

    private fun env(): Kit.Env {
        val e = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf(salt)))
        e.catalog.communityFn = { q -> CommunitySearch.search(store, q) }
        e.catalog.communityAllFn = { q, n -> CommunitySearch.search(store, q, n) }
        e.catalog.knownBrands += listOf("Społem", "Piątnica")
        return e
    }

    @Test fun `Spolem nie daje Soli kuchennej - to byl falszywy trafienie rozmytego dopasowania (spol ~ sol)`() {
        assertTrue(ProductSearch.search("Społem", listOf(salt)).isEmpty())
        assertTrue(ProductSearch.search("sol", listOf(salt)).isNotEmpty())                  // prawdziwa sól nadal znajdowana
        assertTrue(ProductSearch.search("sól kuchenna", listOf(salt)).isNotEmpty())
    }

    @Test fun `produkty marki Spolem - lista ze wszystkich zrodel z marka, bez Soli, z paginacja po 8`() = runBlocking {
        val e = env()
        val r = e.executor.execute(ToolCall.SearchProduct("Społem")) as ToolResult.SearchResults
        assertEquals("Społem", r.brand)
        assertTrue(r.items.size >= 20)                                                     // wszystkie wiersze marki z pliku (Społem i Społem Kielce)
        assertTrue(r.items.all { com.bioos.domain.products.PolishText.fold(it.product.brand ?: "").contains("spolem") })
        assertTrue(r.items.none { it.product.name.contains("Sól") })
        assertTrue(r.items.all { it.originLabel == "baza PL" })
        assertTrue(r.message, "Produkty marki Społem" in r.message)
        val panel = SearchPanel(r.query, r.brand, r.items)
        assertEquals(8, panel.visible.size); assertTrue(panel.hasMore)
        val p3 = panel.copy(shown = panel.shown + SearchPanel.PAGE * 2)
        assertEquals(r.items.size.coerceAtMost(24), p3.visible.size)
        assertTrue(panel.title.startsWith("Produkty marki Społem ("))
    }

    @Test fun `wyszukiwanie produktu - do 8 trafien z marka, nazwa, kcal i zrodlem, zawsze z marka w nazwie wyswietlanej`() = runBlocking {
        val e = env()
        val r = e.executor.execute(ToolCall.SearchProduct("serek wiejski")) as ToolResult.SearchResults
        assertTrue(r.items.size in 1..8); assertNull(r.brand)
        assertTrue(r.items.any { it.product.displayName.contains("Piątnica") })
        assertTrue(r.items.all { it.product.nutrients.kcal > 0 && it.originLabel.isNotBlank() })
        assertTrue(e.drafts.draft.ingredients.isEmpty())                                   // wyszukiwanie niczego nie dodaje
    }

    @Test fun `Dodaj z listy wynikow - zapis z bazy PL jako do potwierdzenia i skladnik z ilosci`() = runBlocking {
        val w = World(mutableListOf(salt)); w.catalog.communityFn = { q -> CommunitySearch.search(store, q) }
        w.catalog.communityAllFn = { q, n -> CommunitySearch.search(store, q, n) }; w.catalog.knownBrands += "Społem"
        val c = w.controller(w.conversation())
        w.llm.reply(json(act("szukaj_produktu", "{\"zapytanie\":\"Społem\"}"))); w.llm.reply("Lista poniżej."); c.send("pokaż produkty marki Społem"); c.join()
        val panel = c.state.value.searchPanel!!
        assertEquals("Społem", panel.brand)
        val pick = panel.items.first { it.product.name.contains("Majonez", true) }.product
        c.addFromSearch(pick, "abc"); assertTrue(c.state.value.draft.ingredients.isEmpty())   // zła ilość: komunikat, nic nie dodane
        c.addFromSearch(pick, "50")
        val line = c.state.value.draft.ingredients.single()
        assertEquals(50.0, line.grams, 0.0)
        val saved = w.catalog.products.first { it.id == line.productId }
        assertFalse(saved.confirmed); assertEquals(pick.barcode, saved.barcode)
        c.showMoreResults(); assertEquals(16, c.state.value.searchPanel!!.shown)
        c.closeResults(); assertNull(c.state.value.searchPanel)
    }

    // ================= (3) waga sztuki =================

    private fun chestnuts(weight: Double? = null) =
        Kit.product(40, "Kasztany jadalne", n = Nutrients100(213.0, 2.0, 2.3, 46.0), piece = weight)

    @Test fun `kasztany jadalne 2 sztuki - szacunek AI wagi sztuki zamiast pytania, zapis ze znacznikiem`() = runBlocking {
        val w = World(mutableListOf(chestnuts())); val c = w.controller(w.conversation())
        w.catalog.pieceResults["kasztany jadalne"] = PieceWeightOutcome.Estimated(20.0, chestnuts(20.0))
        w.llm.reply(json(addPieces("kasztany jadalne", 2))); w.llm.reply("Kasztany w szkicu."); c.send("2 sztuki kasztanów jadalnych", askAi = true); c.join()
        val s = c.state.value
        assertEquals(40.0, s.draft.ingredients.single().grams, 0.0)
        assertTrue(s.questions.isEmpty())                                                  // żadnego pytania o wagę
        val p = w.catalog.products.first { it.id == 40L }
        assertEquals(20.0, p.pieceWeightG!!, 0.0); assertTrue(p.pieceWeightAi)
        val note = s.lastActions.single().message
        assertTrue(note, "ok. 20 g/szt (szacunek AI) !" in note)
    }

    @Test fun `waga z szacunku AI - popraw jednym stukniem zdejmuje znacznik, potwierdz tez`() = runBlocking {
        val w = World(mutableListOf(chestnuts())); val c = w.controller(w.conversation())
        w.catalog.pieceResults["kasztany jadalne"] = PieceWeightOutcome.Estimated(20.0, chestnuts(20.0))
        w.llm.reply(json(addPieces("kasztany jadalne", 2))); w.llm.reply("ok"); c.send("x", askAi = true); c.join()
        c.setPieceWeight(40, null)                       // potwierdź
        assertEquals(20.0, w.catalog.products.first { it.id == 40L }.pieceWeightG!!, 0.0); assertFalse(w.catalog.products.first { it.id == 40L }.pieceWeightAi)
        w.catalog.products[0] = w.catalog.products[0].copy(pieceWeightAi = true)
        c.setPieceWeight(40, "25")                       // popraw
        assertEquals(25.0, w.catalog.products.first { it.id == 40L }.pieceWeightG!!, 0.0); assertFalse(w.catalog.products.first { it.id == 40L }.pieceWeightAi)
        c.setPieceWeight(40, "abc") ; assertTrue(c.state.value.notices.last().text.contains("Podaj wagę"))
    }

    @Test fun `kolejnosc wagi - reczna lub domyslna USDA przed szacunkiem AI, AI nie jest pytane`() = runBlocking {
        val w = World(mutableListOf(chestnuts(weight = 18.0))); val c = w.controller(w.conversation())
        w.catalog.pieceResults["kasztany jadalne"] = PieceWeightOutcome.Estimated(99.0, chestnuts(99.0))
        w.llm.reply(json(addPieces("kasztany jadalne", 2))); w.llm.reply("ok"); c.send("x", askAi = true); c.join()
        assertEquals(36.0, c.state.value.draft.ingredients.single().grams, 0.0)
        assertTrue(w.catalog.pieceAsked.isEmpty())
    }

    @Test fun `szacunek wagi sie nie powiodl - dopiero wtedy pytanie, a nic nie jest dodane`() = runBlocking {
        for (outcome in listOf<PieceWeightOutcome>(PieceWeightOutcome.Off, PieceWeightOutcome.Failed("poza zakresem"))) {
            val w = World(mutableListOf(chestnuts())); val c = w.controller(w.conversation())
            w.catalog.pieceResults["kasztany jadalne"] = outcome
            w.llm.reply(json(addPieces("kasztany jadalne", 2))); w.llm.reply("Dodano kasztany."); c.send("x", askAi = true); c.join()
            assertTrue(c.state.value.questions.single() is Question.PieceWeight)
            assertTrue(c.state.value.draft.ingredients.isEmpty())
            assertFalse("Dodano kasztany" in c.state.value.messages.last().text)
        }
    }

    @Test fun `parser wagi sztuki - zakresy i odpowiedzi nieczytelne`() {
        assertEquals(20.0, (PieceWeightParser.parse("{\"gramy_na_sztuke\":20,\"pewnosc\":\"srednia\"}") as PieceWeightParse.Ok).grams, 0.0)
        assertTrue(PieceWeightParser.parse("{\"gramy_na_sztuke\":0}") is PieceWeightParse.Bad)
        assertTrue(PieceWeightParser.parse("{\"gramy_na_sztuke\":5000}") is PieceWeightParse.Bad)
        assertTrue(PieceWeightParser.parse("{\"gramy_na_sztuke\":-3}") is PieceWeightParse.Bad)
        assertTrue(PieceWeightParser.parse("{\"nieznany\":true}") is PieceWeightParse.Bad)
        assertTrue(PieceWeightParser.parse("nie wiem") is PieceWeightParse.Bad)
        assertEquals(12.5, (PieceWeightParser.parse("Wynik: {\"gramy_na_sztuke\": 12.46}") as PieceWeightParse.Ok).grams, 0.0)
    }
}
