package com.bioos.domain.dishes

import com.bioos.data.dishes.ExecutorIngredientMatcher
import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.RecipeImportResult
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wklejony przepis: czyszczenie przypisów/linków, ilości odczytywane KODEM (gramy, ml, miary domowe, zakresy, szczypta, opcjonalnie), porcje z „na ok. 8-10 sztuk”. */
class RecipeQuantityTest {
    // ---------- czyszczenie tekstu ----------
    @Test fun `przypisy i linki markdown wycinane, pierwszy URL jako zrodlo`() {
        val raw = "Naleśniki [[1](https://example.pl/nalesniki)] są proste.[2] Więcej: [blog](https://inny.pl/x) oraz https://trzeci.pl/y.\n2 jajka [[3](https://example.pl/jaja)]"
        val c = RecipeText.clean(raw)
        assertEquals("https://example.pl/nalesniki", c.sourceUrl)
        assertFalse(c.text, c.text.contains("http")); assertFalse(c.text, c.text.contains("[")); assertFalse(c.text, c.text.contains("]("))
        assertTrue(c.text, c.text.contains("Naleśniki")); assertTrue(c.text, c.text.contains("blog")); assertTrue(c.text, c.text.contains("2 jajka"))
        assertNull(RecipeText.clean("sam tekst bez linków").sourceUrl)
    }

    @Test fun `porcje z na ok 8-10 sztuk to dolna wartosc, czas nie jest porcjami`() {
        assertEquals(8, RecipeText.portionsFrom("Z tej ilości wychodzi na ok. 8-10 sztuk."))
        assertEquals(4, RecipeText.portionsFrom("Przepis na 4 porcje"))
        assertEquals(6, RecipeText.portionsFrom("na 6-8 naleśników"))
        assertNull(RecipeText.portionsFrom("Smaż na 2-3 minuty z każdej strony"))
        assertNull(RecipeText.portionsFrom("Piec na 180 stopni"))
        assertNull(RecipeText.portionsFrom("brak informacji"))
    }

    // ---------- odczyt ilości z linii ----------
    @Test fun `gramy i ml wprost maja pierwszenstwo, ok i kg obslugiwane`() {
        assertEquals(140.0, QuantityParser.parse("mąka pszenna - ok. 140 g").grams!!, 0.0)
        assertEquals(1500.0, QuantityParser.parse("1,5 kg ziemniaków").grams!!, 0.0)
        assertEquals(250.0, QuantityParser.parse("mleko 250 ml").ml!!, 0.0)
        assertEquals(500.0, QuantityParser.parse("0,5 l wody").ml!!, 0.0)
        // gramy w nawiasie przy miarze domowej wygrywają z miarą
        val q = QuantityParser.parse("1 łyżka cukru (12 g)")
        assertEquals(12.0, q.grams!!, 0.0); assertNull(q.house)
    }

    @Test fun `zakres bierze srodek i jest oznaczony`() {
        val q = QuantityParser.parse("woda 175-200 ml")
        assertEquals(187.5, q.ml!!, 0.0); assertTrue(q.range)
        val g = QuantityParser.parse("200–250 g mąki"); assertEquals(225.0, g.grams!!, 0.0); assertTrue(g.range)
    }

    @Test fun `miary domowe i sztuki`() {
        val oil = QuantityParser.parse("3 łyżki oleju lub masła")
        assertEquals(HouseUnit.TBSP, oil.house); assertEquals(3.0, oil.houseCount!!, 0.0)
        assertEquals(HouseUnit.TSP, QuantityParser.parse("łyżeczka proszku do pieczenia").house)
        assertEquals(1.0, QuantityParser.parse("łyżeczka proszku do pieczenia").houseCount!!, 0.0)
        assertEquals(HouseUnit.GLASS, QuantityParser.parse("1 szklanka mleka").house)
        assertEquals(0.5, QuantityParser.parse("pół szklanki mleka").houseCount!!, 0.0)
        assertEquals(2.0, QuantityParser.parse("2 duże jajka").pieces!!, 0.0)
        assertNull(QuantityParser.parse("2 duże jajka").grams)
    }

    @Test fun `szczypta i do smaku to mala ilosc, opcjonalnie to flaga`() {
        assertTrue(QuantityParser.parse("szczypta soli").smallAmount)
        assertTrue(QuantityParser.parse("pieprz do smaku").toTaste)
        val o = QuantityParser.parse("opcjonalnie 1 łyżka cukru")
        assertTrue(o.optional); assertEquals(HouseUnit.TBSP, o.house)
        assertFalse(QuantityParser.parse("1 łyżka cukru").optional)
        assertFalse(QuantityParser.parse("sól").hasAmount)
    }

    // ---------- przeliczenie na gramy z danych produktu ----------
    private fun prod(name: String, tbsp: Double? = null, tsp: Double? = null, cup: Double? = null, density: Double? = null) =
        ProductData(1, name, null, null, emptyList(), Nutrients100(100.0, 1.0, 1.0, 1.0), "USDA", true, tbspG = tbsp, tspG = tsp, cupG = cup, densityGPerMl = density)

    @Test fun `przeliczenia - miara USDA, gestosc z danych, brak danych = 1 g na ml z wykrzyknikiem`() {
        val oil = prod("Olej", tbsp = 13.5, density = 0.91)
        QuantityResolver.grams(QuantityParser.parse("3 łyżki oleju"), oil)!!.let { assertEquals(40.5, it.grams, 1e-9); assertFalse(it.warn) }
        QuantityResolver.grams(QuantityParser.parse("100 ml oleju"), oil)!!.let { assertEquals(91.0, it.grams, 1e-9); assertFalse(it.warn) }
        val flour = prod("Mąka", cup = 125.0, density = 125.0 / 236.588)
        QuantityResolver.grams(QuantityParser.parse("szklanka mąki"), flour)!!.let { assertEquals(125.0 * 250.0 / 236.588, it.grams, 1e-9) }
        // brak miary łyżki, jest gęstość → ml × gęstość (łyżka = 15 ml)
        QuantityResolver.grams(QuantityParser.parse("2 łyżki mąki"), flour)!!.let { assertEquals(30.0 * 125.0 / 236.588, it.grams, 1e-9) }
        // brak gęstości i miar w danych: NIE zgadujemy (dawniej 1 g/ml dawało +90% dla mąki, +690% dla szpinaku) — brak gramów, użytkownik wpisuje je sam
        val none = prod("Mleko")
        assertNull(QuantityResolver.grams(QuantityParser.parse("250 ml mleka"), none))
        assertNull(QuantityResolver.grams(QuantityParser.parse("szklanka mąki"), none))
        // zakres → środek, oznaczony (gęstość z danych)
        val water = prod("Woda", density = 1.0)
        QuantityResolver.grams(QuantityParser.parse("woda 175-200 ml"), water)!!.let { assertEquals(187.5, it.grams, 1e-9); assertTrue(it.warn) }
        // szczypta → mała stała, zawsze „!”
        QuantityResolver.grams(QuantityParser.parse("szczypta soli"), none)!!.let { assertEquals(RecipeQtyParams.PINCH_G, it.grams, 0.0); assertTrue(it.warn) }
        assertEquals(RecipeQtyParams.TO_TASTE_G, QuantityResolver.grams(QuantityParser.parse("pieprz do smaku"), none)!!.grams, 0.0)
        assertNull(QuantityResolver.grams(QuantityParser.parse("sól"), none))
    }

    // ---------- cały przepis (naleśniki) jako fikstura ----------
    private val pancakes = """Naleśniki
Składniki:
- mąka pszenna - ok. 140 g
- mleko - 250 ml
- woda - 175-200 ml
- 2 duże jajka
- 3 łyżki oleju lub masła
- szczypta soli
- opcjonalnie 1 łyżka cukru
Przygotowanie: Wymieszaj składniki na gładkie ciasto. Smaż na patelni po 2-3 minuty z każdej strony. Z tej ilości wychodzi na ok. 8-10 sztuk."""

    private fun model(vararg lines: Triple<String, String, String>): String {
        val ing = lines.joinToString(",") { (n, t, extra) -> "{\"nazwa\":\"$n\",\"tekst\":\"$t\"$extra}" }
        return "{\"nazwa\":\"Naleśniki\",\"porcje\":4,\"czas_min\":30,\"skladniki\":[$ing],\"kroki\":[\"Wymieszaj.\",\"Usmaż.\"],\"tagi\":[\"śniadanie\"]}"
    }

    @Test fun `naleśniki - wszystkie ilosci z tekstu bez brak ilosci, zrodlo i porcje`() = runBlocking {
        val flour = Kit.product(101, "Mąka pszenna", n = Nutrients100(364.0, 10.0, 1.0, 76.0), aliases = listOf("mąka")).copy(cupG = 125.0, densityGPerMl = 125.0 / 236.588)
        val milk = Kit.product(102, "Mleko 2%", n = Nutrients100(50.0, 3.4, 2.0, 4.8), aliases = listOf("mleko")).copy(densityGPerMl = 1.03)
        val water = Kit.product(103, "Woda", n = Nutrients100(0.0, 0.0, 0.0, 0.0), aliases = listOf("woda")).copy(densityGPerMl = 1.0)
        val eggs = Kit.product(104, "Jajka", n = Kit.egg, aliases = listOf("jajko", "jajka"), piece = 50.0)
        val oil = Kit.product(105, "Olej rzepakowy", n = Nutrients100(884.0, 0.0, 100.0, 0.0), aliases = listOf("olej")).copy(tbspG = 13.6, densityGPerMl = 0.92)
        val salt = Kit.product(106, "Sól", n = Nutrients100(0.0, 0.0, 0.0, 0.0)).copy(tspG = 6.0, densityGPerMl = 1.2)
        val sugar = Kit.product(107, "Cukier", n = Nutrients100(387.0, 0.0, 0.0, 100.0)).copy(tbspG = 12.6, densityGPerMl = 0.85)
        val all = listOf(flour, milk, water, eggs, oil, salt, sugar)
        val reply = model(
            Triple("mąka pszenna", "mąka pszenna - ok. 140 g", ",\"gramy\":140"),
            Triple("mleko", "mleko - 250 ml", ",\"gramy\":250"),         // model przeliczył sam — kod ma pierwszeństwo (ml z tekstu + gęstość)
            Triple("woda", "woda - 175-200 ml", ""),
            Triple("jajka", "2 duże jajka", ",\"sztuki\":2"),
            Triple("olej", "3 łyżki oleju lub masła", ""),
            Triple("sól", "szczypta soli", ""),
            Triple("cukier", "opcjonalnie 1 łyżka cukru", ",\"opcjonalny\":true")
        )
        val svc = RecipeImportService(KitchenLlm { _, p ->
            assertFalse(p, p.contains("http")); Result.success(reply)
        }, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList())); e.executor to e.drafts }, { all }))
        val withLinks = "Naleśniki [[1](https://example.pl/n)]\n" + pancakes.substringAfter("\n")
        val d = (svc.structure(withLinks) as RecipeImportResult.Draft).draft
        assertEquals("https://example.pl/n", d.recipe.source)
        assertEquals(8, d.recipe.portions)                                   // „na ok. 8-10 sztuk” → dolna wartość, nadpisuje porcje od modelu
        val by = d.lines.associateBy { it.parsedName }
        assertTrue(d.lines.none { it.status == LineStatus.NO_AMOUNT }); assertTrue(d.problems.toString(), d.problems.isEmpty())
        assertEquals(140.0, by.getValue("mąka pszenna").grams!!, 0.0)                    // (a) gramy z tekstu
        assertEquals(250.0 * 1.03, by.getValue("mleko").grams!!, 1e-9)                   // (c) ml × gęstość z danych (nie 250 od modelu)
        assertEquals(187.5, by.getValue("woda").grams!!, 1e-9); assertEquals(LineStatus.APPROX, by.getValue("woda").status)   // (d) zakres: środek, do poprawy
        assertEquals(100.0, by.getValue("jajka").grams!!, 0.0)                           // 2 szt. × 50 g
        assertEquals(3 * 13.6, by.getValue("olej").grams!!, 1e-9)                        // (b) łyżki z miary USDA
        assertEquals(RecipeQtyParams.PINCH_G, by.getValue("sól").grams!!, 0.0); assertEquals(LineStatus.APPROX, by.getValue("sól").status)   // (e)
        assertTrue(by.getValue("cukier").optional); assertEquals(12.6, by.getValue("cukier").grams!!, 1e-9)                     // (f)
        // (f) opcjonalne domyślnie poza sumami i zapisem
        val spec = RecipeImportService.specOf("Naleśniki", d.recipe.portions, RecipeMeta(emptyList(), null, "", emptyList(), DishOrigin.PASTE), d.lines)
        assertEquals(6, spec.ingredients.size); assertTrue(spec.ingredients.none { it.name.contains("Cukier") })
        assertNotNull(by["cukier"])
    }
}

class LongPasteTest {
    @Test fun `bardzo dlugi tekst - czyszczenie dziala, do AI idzie nie wiecej niz limit`() {
        val long = buildString { repeat(600) { append("Krok $it: wymieszaj [[${it}](https://example.pl/$it)] składniki i smaż 2-3 minuty.\n") } }
        assertTrue(long.length > RecipePrompts.MAX_TEXT)
        val c = RecipeText.clean(long)
        assertEquals("https://example.pl/0", c.sourceUrl)
        assertFalse(c.text.contains("http"))
        assertTrue(RecipePrompts.user(c.text).length <= RecipePrompts.MAX_TEXT + 40)
    }
}
