package com.bioos.domain.kitchen

import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zgłoszenie z czatu Kuchni: „szklanka coli”, „szklanka mleka”, „jajka M 2 szt”, „2 łyżki pieprzu” nie mogą być ignorowane ani szukane razem z jednostką. */
class MeasureAndIgnoredTest {
    private val cola = Kit.product(30, "Cola", n = Nutrients100(42.0, 0.0, 0.0, 10.6))
    private val milk = Kit.product(31, "Mleko UHT 3,2%", n = Nutrients100(60.0, 3.2, 3.2, 4.8))
    private val pepper = Kit.product(32, "Pieprz czarny mielony", n = Nutrients100(251.0, 10.0, 3.3, 64.0))
    private fun env() = Kit.Env().also { it.catalog.products += listOf(cola, milk, pepper) }

    // ---------- rozbicie nazwy ----------
    @Test fun `jednostki w kazdej formie znikaja z nazwy`() {
        assertEquals("pieprzu", ProductPhrase.split("łyżki pieprzu").name)
        assertEquals("pieprzu", ProductPhrase.split("łyżek pieprzu").name)
        assertEquals("coli", ProductPhrase.split("szklanka coli").name)
        assertEquals("mleka", ProductPhrase.split("szklanki mleka").name)
        assertEquals("pieprzu", ProductPhrase.split("2 łyżeczki pieprzu").name)
        assertEquals("cukru", ProductPhrase.split("szczypta cukru").name)
        assertEquals("łyżki", ProductPhrase.split("łyżki pieprzu").unitOnly)      // liczba mnoga bez liczby → pytanie o liczbę
        assertEquals("1 szklanka", ProductPhrase.split("szklanka coli").measure)  // pojedyncza forma = jedna
        assertNull(ProductPhrase.split("łyżki pieprzu").measure)
        assertEquals("2 łyżki", ProductPhrase.split("2 łyżki pieprzu").measure)
    }

    @Test fun `rozmiar jaja - PL i EN, rozne porzadki`() {
        for (p in listOf("jajka M 2 szt", "2 jajka M", "jajka rozmiar M 2", "jajka m")) {
            val s = ProductPhrase.split(p)
            assertEquals(p, "jajka", s.name); assertEquals(p, EggSize.US_LARGE, s.eggSize)
        }
        assertEquals("2 szt", ProductPhrase.split("jajka M 2 szt").measure)
        val en = ProductPhrase.split("eggs large 2")
        assertEquals("eggs", en.name); assertEquals(EggSize.US_LARGE, en.eggSize); assertEquals("2", en.measure)
        assertEquals(EggSize.US_XL, ProductPhrase.split("jajka L").eggSize)
        assertEquals(EggSize.US_MEDIUM, ProductPhrase.split("jajka S").eggSize)
        assertNull(ProductPhrase.split("mleko M").eggSize)                                   // litera rozmiaru tylko przy jajku
    }

    // ---------- gęstości płynów ----------
    @Test fun `gestosci plynow z zalozeniem`() {
        assertEquals(1.04, LiquidDensity.of("Cola")!!.gPerMl, 0.0)
        assertEquals(1.03, LiquidDensity.of("Mleko UHT 3,2%")!!.gPerMl, 0.0)
        assertEquals(1.05, LiquidDensity.of("sok jabłkowy")!!.gPerMl, 0.0)
        assertEquals(0.92, LiquidDensity.of("olej rzepakowy")!!.gPerMl, 0.0)
        assertEquals(1.4, LiquidDensity.of("miód")!!.gPerMl, 0.0)
        assertEquals(1.0, LiquidDensity.of("woda")!!.gPerMl, 0.0)
        assertEquals(1.04, LiquidDensity.of("coli")!!.gPerMl, 0.0); assertEquals(1.03, LiquidDensity.of("mleka")!!.gPerMl, 0.0); assertEquals(1.0, LiquidDensity.of("wody")!!.gPerMl, 0.0)   // formy odmienione
        assertNull(LiquidDensity.of("mąka"))                                                  // brak danych = brak założenia
        assertNull(LiquidDensity.of("mleko kokosowe"))
    }

    // ---------- wykonawca ----------
    @Test fun `szklanka coli - 250 ml razy 1,04 g na ml z oznaczeniem zalozenia`() = runBlocking {
        val e = env()
        val r = e.executor.execute(ToolCall.AddIngredient("szklanka coli", Quantity())) as ToolResult.Ok
        assertEquals(260.0, e.drafts.draft.ingredients.single().grams, 0.5)
        assertTrue(r.message, "założenie" in r.message && "!" in r.message)
    }

    @Test fun `szklanka mleka - 250 ml razy 1,03`() = runBlocking {
        val e = env()
        e.executor.execute(ToolCall.AddIngredient("szklanka mleka UHT", Quantity()))
        assertEquals(257.5, e.drafts.draft.ingredients.single().grams, 0.5)
    }

    @Test fun `jajka M 2 szt - waga z danych USDA, przyblizenie oznaczone`() = runBlocking {
        val e = env()
        val r = e.executor.execute(ToolCall.AddIngredient("jajka M 2 szt", Quantity())) as ToolResult.Ok
        assertEquals(100.0, e.drafts.draft.ingredients.single().grams, 1e-9)               // M ≈ US large 50 g × 2
        assertTrue(r.message, "przybliżone" in r.message && "!" in r.message)
        val e2 = env()
        e2.executor.execute(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0, eggSize = EggSize.US_XL)))
        assertEquals(112.0, e2.drafts.draft.ingredients.single().grams, 1e-9)
    }

    @Test fun `2 lyzki pieprzu - szuka pieprzu, nie lyzek pieprzu, gramy z miary albo pytanie bez gestosci`() = runBlocking {
        val e = env()
        val r = e.executor.execute(ToolCall.AddIngredient("łyżki pieprzu", Quantity())) as ToolResult.NeedAmount     // jednostka bez liczby: pytanie, produkt rozpoznany
        assertTrue(r.message, "Ile łyżki" in r.message || "Ile" in r.message)
        assertEquals("Pieprz czarny mielony", e.drafts.draft.ingredients.single().name)
        val e2 = env()
        val r2 = e2.executor.execute(ToolCall.AddIngredient("2 łyżki pieprzu", Quantity()))
        // pieprz czarny mielony ma wagę łyżki w tablicy referencyjnej (6,9 g/łyżkę → 13,8 g z oznaczeniem „!”)
        assertTrue(r2.message, (r2 is ToolResult.Ok && "!" in r2.message) || (r2 is ToolResult.NeedAmount && "podaj gramy" in r2.message))
        assertEquals(13.8, e2.drafts.draft.ingredients.single().grams, 1e-6)
    }

    // ---------- „zignorowane” ----------
    @Test fun `skladnik z ilosci nie moze byc zignorowany - wraca jako polecenie, rozmowa zostaje`() {
        val g = IgnoredGuard.reclassify(listOf("jajka m 2 szt", "szklanka coli", "szklanka mleka", "umyłeś już łazienkę?", "dobra, jedziemy"))
        assertEquals(listOf("jajka", "coli", "mleka"), g.recovered.map { it.product })
        assertEquals(EggSize.US_LARGE, g.recovered[0].quantity.eggSize); assertEquals(2.0, g.recovered[0].quantity.pieces!!, 0.0)
        assertEquals(listOf("umyłeś już łazienkę?", "dobra, jedziemy"), g.ignored)
    }

    @Test fun `import przepisu - nazwa skladnika bez jednostek w kazdej formie`() {
        for ((line, expected) in listOf("2 łyżki pieprzu" to "pieprzu", "3 łyżek cukru" to "cukru", "1 szklanka mleka" to "mleka", "2 szklanki mąki" to "mąki", "szczypta soli" to "soli", "1 puszka kukurydzy" to "kukurydzy z puszki" /* decyzja 88: opakowanie puszka to STAN produktu (pomidory z puszki ≠ świeże), nie tylko jednostka */, "2 jajka M" to "jajka")) {
            val n = com.bioos.domain.dishes.IngredientLine.nameOf(line)
            assertTrue("$line → „$n”", n.equals(expected, ignoreCase = true) || (expected == "jajka" && n.lowercase().startsWith("jajka")))
        }
    }

    @Test fun `z puszki i w puszce to stan, nie ilosc - zostaja w nazwie`() {
        assertEquals("pomidory z puszki", ProductPhrase.split("pomidory z puszki").name)
        assertEquals("ciecierzyca w puszce", ProductPhrase.split("ciecierzyca w puszce").name)
        assertEquals("kukurydzy", ProductPhrase.split("puszka kukurydzy").name)            // „puszka kukurydzy” = jedna puszka (ilość)
    }
}
