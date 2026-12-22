package com.bioos.domain.dishes

import com.bioos.data.dishes.ExecutorIngredientMatcher
import com.bioos.data.dishes.LinkImportResult
import com.bioos.data.dishes.PageFetcher
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.dishes.RecipeLinkService
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** Import z linku — wyłącznie fikstury, bez sieci: JSON-LD (obiekt, @graph, tablica), instrukcje, czasy ISO, yield, serwisy społecznościowe, limity. */
class RecipeLinkTest {
    private fun page(vararg ld: String, body: String = "<html><body><p>x</p></body></html>") =
        "<html><head>" + ld.joinToString("") { "<script type=\"application/ld+json\">$it</script>" } + "</head>" + body + "</html>"

    private val single = """{"@context":"https://schema.org","@type":"Recipe","name":"Naleśniki &amp; spółka","recipeYield":"8-10 sztuk","prepTime":"PT15M","cookTime":"PT20M",
        "recipeIngredient":["140 g mąki pszennej","250 ml mleka","2 jajka","3 łyżki oleju","szczypta soli"],
        "recipeInstructions":"Wymieszaj składniki.\nSmaż na patelni."}"""

    @Test fun `JSON-LD pojedynczy obiekt - nazwa, skladniki, kroki z tekstu, porcje i czas`() {
        val r = JsonLdRecipe.find(page(single))!!
        assertEquals("Naleśniki & spółka", r.name)
        assertEquals(5, r.ingredients.size); assertEquals("140 g mąki pszennej", r.ingredients[0])
        assertEquals(listOf("Wymieszaj składniki.", "Smaż na patelni."), r.steps)
        assertEquals(8, r.portions); assertEquals(35, r.minutes)          // prep + cook
    }

    @Test fun `JSON-LD w graph, w tablicy i z typem jako tablica`() {
        val graph = """{"@context":"https://schema.org","@graph":[{"@type":"WebSite","name":"Blog"},{"@type":["Recipe","NewsArticle"],"name":"Zupa","recipeIngredient":["1 l wody"],"recipeInstructions":[{"@type":"HowToStep","text":"Zagotuj."}]}]}"""
        assertEquals("Zupa", JsonLdRecipe.find(page(graph))!!.name)
        val arr = """[{"@type":"BreadcrumbList"},{"@type":"Recipe","name":"Sałatka","recipeIngredient":["2 pomidory"]}]"""
        assertEquals("Sałatka", JsonLdRecipe.find(page(arr))!!.name)
        // pierwszy blok bez przepisu, drugi z przepisem
        assertEquals("Naleśniki & spółka", JsonLdRecipe.find(page("""{"@type":"Organization"}""", single))!!.name)
        assertNull(JsonLdRecipe.find(page("""{"@type":"Organization"}""")))
        assertNull(JsonLdRecipe.find(page("to nie jest json")))
        assertNull(JsonLdRecipe.find(page("""{"@type":"Recipe","name":"Bez składników"}""")))
    }

    @Test fun `instrukcje - HowToStep, HowToSection i zwykly tekst`() {
        val ld = """{"@type":"Recipe","name":"Ciasto","recipeIngredient":["200 g cukru"],"recipeInstructions":[
            {"@type":"HowToSection","name":"Ciasto","itemListElement":[{"@type":"HowToStep","text":"Wymieszaj &amp; odstaw."},{"@type":"HowToStep","name":"Dodaj mąkę."}]},
            {"@type":"HowToSection","name":"Piecz","itemListElement":[{"@type":"HowToStep","text":"Piecz 40 minut."}]},
            "Podawaj <b>ciepłe</b>."]}"""
        assertEquals(listOf("Wymieszaj & odstaw.", "Dodaj mąkę.", "Piecz 40 minut.", "Podawaj ciepłe."), JsonLdRecipe.find(page(ld))!!.steps)
        val numbered = """{"@type":"Recipe","name":"X","recipeIngredient":["1 jajko"],"recipeInstructions":"1. Rozbij.\n2. Usmaż."}"""
        assertEquals(listOf("Rozbij.", "Usmaż."), JsonLdRecipe.find(page(numbered))!!.steps)
    }

    @Test fun `czasy ISO 8601`() {
        assertEquals(90, IsoDuration.minutes("PT1H30M")); assertEquals(45, IsoDuration.minutes("P0DT45M")); assertEquals(90, IsoDuration.minutes("PT90M"))
        assertEquals(15, IsoDuration.minutes("pt15m")); assertEquals(1440, IsoDuration.minutes("P1D"))
        assertNull(IsoDuration.minutes("PT0M")); assertNull(IsoDuration.minutes("15 minut")); assertNull(IsoDuration.minutes(null))
        val total = """{"@type":"Recipe","name":"X","recipeIngredient":["1 jajko"],"totalTime":"PT50M","prepTime":"PT10M","cookTime":"PT10M"}"""
        assertEquals(50, JsonLdRecipe.find(page(total))!!.minutes)               // totalTime ma pierwszeństwo
    }

    @Test fun `yield jako liczba, tekst, zakres i tablica`() {
        fun y(v: String) = JsonLdRecipe.find(page("""{"@type":"Recipe","name":"X","recipeIngredient":["1 jajko"],"recipeYield":$v}"""))!!.portions
        assertEquals(4, y("4")); assertEquals(4, y("\"4 servings\"")); assertEquals(8, y("\"8-10 sztuk\"")); assertEquals(6, y("[\"6\",\"6 porcji\"]")); assertEquals(12, y("\"Makes 12 pancakes\""))
        assertNull(y("\"kilka\"")); assertNull(y("200"))
    }

    // ---------- adres, serwisy społecznościowe, limity ----------
    @Test fun `adres z udostepnienia, https i serwisy spolecznosciowe`() {
        assertEquals("https://example.pl/przepis", LinkPolicy.firstUrl("Zobacz przepis: https://example.pl/przepis."))
        assertTrue(LinkPolicy.check("https://example.pl/p") is LinkCheck.Ok)
        assertTrue((LinkPolicy.check("http://example.pl/p") as LinkCheck.Rejected).message.contains("https"))
        assertTrue((LinkPolicy.check("brak adresu") as LinkCheck.Rejected).message.contains("adres"))
        for (u in listOf("https://www.instagram.com/reel/x", "https://vm.tiktok.com/abc", "https://m.facebook.com/story", "https://fb.watch/x", "https://x.com/u/status/1", "https://l.instagram.com/?u=1")) {
            val r = LinkPolicy.check(u) as LinkCheck.Rejected
            assertTrue(u, r.message.contains("Wklej opis lub tekst przepisu"))
        }
        assertFalse(LinkPolicy.isSocial("https://notinstagram.com/x")); assertFalse(LinkPolicy.isSocial("https://example.pl/facebook.com"))
        assertTrue(LinkPolicy.looksLikeLogin("https://example.com/login?next=/r")); assertFalse(LinkPolicy.looksLikeLogin("https://example.com/przepis/nalesniki"))
    }

    @Test fun `limit rozmiaru i kodowanie`() {
        assertEquals(1000, BoundedRead.read(ByteArrayInputStream(ByteArray(1000)))!!.size)
        assertEquals(PageLimits.MAX_BYTES, BoundedRead.read(ByteArrayInputStream(ByteArray(PageLimits.MAX_BYTES)))!!.size)
        assertNull(BoundedRead.read(ByteArrayInputStream(ByteArray(PageLimits.MAX_BYTES + 1))))
        assertNull(BoundedRead.read(ByteArrayInputStream(ByteArray(5000)), max = 4999))
        val latin = "<meta charset=\"iso-8859-2\">zażółć".toByteArray(charset("iso-8859-2"))
        assertTrue(BoundedRead.decode(latin, null).contains("zażółć"))
        assertTrue(BoundedRead.decode("zażółć".toByteArray(), "utf-8").contains("zażółć"))
    }

    @Test fun `nazwa skladnika z linii`() {
        assertEquals("mąki pszennej", IngredientLine.nameOf("140 g mąki pszennej"))
        assertEquals("all-purpose flour", IngredientLine.nameOf("1 1/2 cups all-purpose flour, sifted"))
        assertEquals("jajka", IngredientLine.nameOf("2 duże jajka"))
        assertEquals("soli", IngredientLine.nameOf("szczypta soli"))
        assertEquals("butter", IngredientLine.nameOf("1 stick (113 g) butter"))
    }

    @Test fun `tekst strony - bez skryptow i stopek, z encjami`() {
        val html = "<html><head><script>var x=1;</script></head><body><nav>MENU</nav><article>" + "<h1>Zupa &amp; chleb</h1><p>Składniki: 2 marchewki</p>".repeat(20) + "</article><footer>STOPKA</footer></body></html>"
        val t = PageText.extract(html)
        assertTrue(t.contains("Zupa & chleb")); assertFalse(t.contains("MENU")); assertFalse(t.contains("STOPKA")); assertFalse(t.contains("var x"))
    }

    @Test fun `dlugi wpis blogowy - przepis za dlugim wstepem nie jest uciety, tytul zostaje, okno od naglowka skladnikow`() {
        assertEquals(30_000, PageLimits.MAX_PAGE_TEXT)
        // ok. 85 tys. znaków wstępu (zdanie „Składniki …” we wstępie to nie nagłówek), potem właściwy przepis
        val intro = "<p>Składniki oraz szczegółowy przepis podaję poniżej, najpierw trochę historii.</p>" +
            (1..900).joinToString("") { "<p>To jest akapit wstępu numer $it o wakacjach, pogodzie i historii tego dania w naszej rodzinie.</p>" }
        val recipe = "<h2>Składniki (na 8 porcji):</h2><ul><li>1 kg twarogu</li><li>5 jajek</li><li>200 g cukru</li></ul>" +
            "<h2>Przygotowanie</h2><p>Zmiksuj twaróg z cukrem i jajkami.</p><p>Piecz 60 minut w 170°C.</p>"
        val t = PageText.extract("<html><body><article><h1>Sernik babci Zosi</h1>$intro$recipe</article></body></html>")
        assertTrue(t.length.toString(), t.length <= PageLimits.MAX_PAGE_TEXT)
        assertTrue(t.take(80), t.startsWith("Sernik babci Zosi"))                 // początek strony z tytułem zostaje
        assertTrue(t.contains("Składniki (na 8 porcji):")); assertTrue(t.contains("1 kg twarogu")); assertTrue(t.contains("Piecz 60 minut w 170°C."))
        assertFalse(t.contains("akapit wstępu numer 300 "))                         // środek wstępu pominięty
        // krótka strona i strona bez nagłówka składników: jak dotąd (cały tekst / początek do limitu)
        val short = PageText.fit("Tytuł\nSkładniki\n1 jajko")
        assertEquals("Tytuł\nSkładniki\n1 jajko", short)
        val noHeader = "x".repeat(40_000)
        assertEquals(PageLimits.MAX_PAGE_TEXT, PageText.fit(noHeader).length)
    }

    @Test fun `B22 - naglowek Skladniki w spisie tresci przed dlugim wstepem - okno od wlasciwej sekcji skladnikow i przygotowania`() {
        val toc = "<p>Przejdź do przepisu</p><ul><li>Składniki</li><li>Przygotowanie</li><li>Wskazówki</li></ul>"
        val intro = (1..900).joinToString("") { "<p>To jest akapit wstępu numer $it o wakacjach, pogodzie i historii tego dania w naszej rodzinie.</p>" }
        val recipe = "<h2>Składniki</h2><ul><li>500 g mąki pszennej</li><li>250 ml mleka</li><li>2 jajka</li><li>25 g drożdży</li></ul>" +
            "<h2>Przygotowanie</h2><p>Wymieszaj mąkę z drożdżami i mlekiem.</p><p>Piecz 40 minut w 180°C.</p>"
        val t = PageText.extract("<html><body><article><h1>Drożdżówki babci</h1>$toc$intro$recipe</article></body></html>")
        assertTrue(t.length.toString(), t.length <= PageLimits.MAX_PAGE_TEXT)
        assertTrue(t.take(80), t.startsWith("Drożdżówki babci"))
        assertTrue(t.contains("500 g mąki pszennej")); assertTrue(t.contains("25 g drożdży"))
        assertTrue(t.contains("Piecz 40 minut w 180°C."))
        assertFalse(t.contains("akapit wstępu numer 300 "))
    }

    // ---------- serwis (atrapa pobierania, atrapa modelu) ----------
    private class Fetcher(val result: FetchResult, val log: MutableList<String> = mutableListOf()) : PageFetcher {
        override suspend fun fetch(url: String): FetchResult { log += url; return result }
    }

    private fun service(fetch: FetchResult, model: String? = null, seen: MutableList<String> = mutableListOf(), fetcherLog: MutableList<String> = mutableListOf()): RecipeLinkService {
        val flour = Kit.product(101, "Mąka pszenna", n = Nutrients100(364.0, 10.0, 1.0, 76.0), aliases = listOf("mąka")).copy(cupG = 125.0, densityGPerMl = 0.53)
        val milk = Kit.product(102, "Mleko 2%", n = Nutrients100(50.0, 3.4, 2.0, 4.8), aliases = listOf("mleko")).copy(densityGPerMl = 1.03)
        val eggs = Kit.product(104, "Jajka", n = Kit.egg, aliases = listOf("jajko", "jajka"), piece = 50.0)
        val oil = Kit.product(105, "Olej rzepakowy", n = Nutrients100(884.0, 0.0, 100.0, 0.0), aliases = listOf("olej")).copy(tbspG = 13.6, densityGPerMl = 0.92)
        val salt = Kit.product(106, "Sól", n = Nutrients100(0.0, 0.0, 0.0, 0.0), aliases = listOf("sól", "soli")).copy(tspG = 6.0)
        val all = listOf(flour, milk, eggs, oil, salt)
        val llm = KitchenLlm { s, p -> seen += p; model?.let { Result.success(it) } ?: Result.failure(IllegalStateException("atrapa: AI nie powinno być wołane")) }
        val imp = RecipeImportService(llm, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList())); e.executor to e.drafts }, { all }))
        return RecipeLinkService(Fetcher(fetch, fetcherLog), imp)
    }

    @Test fun `link z JSON-LD - podglad bez AI, ilosci tym samym parserem, zrodlo zachowane`() = runBlocking {
        val seen = mutableListOf<String>()
        val r = service(FetchResult.Ok(page(single), "https://example.pl/nalesniki"), seen = seen).fetchAndParse("Zobacz: https://example.pl/nalesniki") as LinkImportResult.Draft
        assertTrue("do AI nic nie idzie", seen.isEmpty())
        val d = r.draft
        assertEquals("https://example.pl/nalesniki", d.recipe.source); assertEquals(8, d.recipe.portions); assertEquals(35, d.recipe.prepMinutes)
        assertEquals(RecipeLinkService.VIA_JSONLD, d.via); assertEquals(2, d.recipe.steps.size)
        val g = d.lines.map { it.grams }; assertTrue(d.lines.joinToString { "${it.parsedName}:${it.status}:${it.grams}" }, g.all { it != null })
        assertEquals(140.0, g[0]!!, 0.0); assertEquals(250 * 1.03, g[1]!!, 1e-9); assertEquals(100.0, g[2]!!, 0.0); assertEquals(3 * 13.6, g[3]!!, 1e-9)
        assertEquals(RecipeQtyParams.PINCH_G, g[4]!!, 0.0)
        assertTrue(d.problems.toString(), d.problems.isEmpty())
    }

    @Test fun `link bez JSON-LD - najpierw pytanie o AI, potem porzadkowanie, zrodlo = adres strony`() = runBlocking {
        val long = "<html><body><article>" + "<p>Naleśniki: 2 jajka, 250 ml mleka, 140 g mąki. Smaż po 2 minuty z każdej strony.</p>".repeat(8) + "</article></body></html>"
        val seen = mutableListOf<String>()
        val model = "{\"nazwa\":\"Naleśniki\",\"porcje\":4,\"skladniki\":[{\"nazwa\":\"jajka\",\"tekst\":\"2 jajka\"}],\"kroki\":[\"Usmaż.\"],\"tagi\":[]}"
        val svc = service(FetchResult.Ok(long, "https://example.pl/x"), model, seen)
        val first = svc.fetchAndParse("https://example.pl/x")
        assertTrue(first is LinkImportResult.NeedsAi); assertTrue("przed zgodą nic nie idzie do AI", seen.isEmpty())
        val done = svc.confirmAi(first as LinkImportResult.NeedsAi) as LinkImportResult.Draft
        assertEquals(1, seen.size); assertEquals("https://example.pl/x", done.draft.recipe.source); assertEquals(RecipeLinkService.VIA_AI, done.draft.via)
    }

    @Test fun `link z JSON-LD po angielsku - pytanie o tlumaczenie przez AI`() = runBlocking {
        val en = """{"@type":"Recipe","name":"Banana bread","recipeIngredient":["2 cups flour","3 large bananas","1 tsp salt"],"recipeInstructions":["Preheat the oven to 350°F and mix the flour with the bananas until smooth.","Bake for 55 minutes until golden brown on top."]}"""
        val r = service(FetchResult.Ok(page(en), "https://example.com/b"), seen = mutableListOf()).fetchAndParse("https://example.com/b")
        assertTrue(r is LinkImportResult.NeedsAi); assertTrue((r as LinkImportResult.NeedsAi).text.contains("Ingredients:"))
    }

    @Test fun `bledy sa jawne - spoleczne, http, brak sieci, brak przepisu, zalogowanie`() = runBlocking {
        val log = mutableListOf<String>()
        fun fail(input: String, f: FetchResult) = (runBlocking { service(f, fetcherLog = log).fetchAndParse(input) } as LinkImportResult.Failed).message
        assertTrue(fail("https://www.instagram.com/reel/abc", FetchResult.Ok("", "x")).contains("Wklej opis lub tekst przepisu"))
        assertTrue("serwis społecznościowy nie jest pobierany", log.isEmpty())
        assertTrue(fail("http://example.pl/p", FetchResult.Ok("", "x")).contains("https")); assertTrue(log.isEmpty())
        assertTrue(fail("https://example.pl/p", FetchResult.Failed("Brak połączenia z internetem")).contains("Brak połączenia"))
        assertEquals(RecipeLinkService.NO_RECIPE, fail("https://example.pl/p", FetchResult.Ok("<html><body>krótko</body></html>", "https://example.pl/p")))
        assertNotNull(log.firstOrNull())
    }
}
