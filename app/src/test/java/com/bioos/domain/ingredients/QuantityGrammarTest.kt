package com.bioos.domain.ingredients

import com.bioos.domain.dishes.HouseUnit
import com.bioos.domain.dishes.UnitConv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Gramatyka ilości: przykłady z raportu z prawdziwych przepisów + testy własności (generowane liczby w wielu zapisach × jednostki). Krótkie linie, bez całych treści. */
class QuantityGrammarTest {
    private fun q(line: String) = QuantityGrammar.parse(line)

    // ---------- przykłady z błędów ----------
    @Test fun `liczby mieszane PL i EN`() {
        for (l in listOf("2 i 1/2 szklanki mąki", "2 1/2 szklanki mąki", "2½ szklanki mąki", "dwie i pół szklanki mąki", "2,5 szklanki mąki", "2.5 szklanki mąki"))
            assertEquals(l, 2.5, q(l).houseCount!!, 1e-9)
        assertEquals(2.25, q("2 and 1/4 teaspoons Platinum Yeast or any instant yeast").houseCount!!, 1e-9)
        assertEquals(HouseUnit.TSP, q("2 and 1/4 teaspoons yeast").house)
        assertEquals(1.5, q("półtorej szklanki mleka").houseCount!!, 1e-9)
        assertEquals(1.5, q("1 ½ cups milk").houseCount!!, 1e-9)
        assertEquals(0.5, q("pół szklanki mleka").houseCount!!, 1e-9)
        assertEquals(0.25, q("1/4 Szklanka Gorąca woda").houseCount!!, 1e-9)
    }

    @Test fun `format N Jednostka Nazwa z wielkiej litery`() {
        assertEquals(300.0, q("300 Gram Cukier").grams!!, 1e-9)
        assertEquals(400.0, q("0.4 Litr Mleko").ml!!, 1e-9)
        assertEquals(350.0, q("350 Mililitry Śmietanka Kremówka 30%").ml!!, 1e-9)
        assertEquals(HouseUnit.TSP, q("1 Łyżeczka Cukier wanilinowy WINIARY").house)
        assertEquals(2.0, q("2 Łyżki Cukier puder").houseCount!!, 1e-9)
        assertEquals(6.0, q("6 Sztuki Białka z dużych jajek").pieces!!, 1e-9)
        assertEquals(1.0, q("1 Sztuka Żółtko").pieces!!, 1e-9)
        assertTrue(q("1 Szczypta Sól").smallAmount)
        assertTrue(q("1 Trochę Owoce (do dekoracji)").smallAmount)
        assertEquals(PieceUnit.PACK, q("1 opakowanie Budyń o smaku waniliowym").pieceUnit)
    }

    @Test fun `mnozniki, pojemniki z waga w nawiasie, wagi alternatywne`() {
        assertEquals(800.0, q("2 x 400 g pomidorów").grams!!, 1e-9)
        assertEquals(14 * UnitConv.OZ_G, q("1 (14-oz) can tomatoes").grams!!, 1e-6)
        assertEquals(2 * 15 * UnitConv.OZ_G, q("2 cans (15 ounce) black beans, (drained and rinsed)").grams!!, 1e-6)
        assertEquals(15 * UnitConv.OZ_G, q("1 can (15 ounce) Chipotles en adobo, (2 chilies and 2 tablespoons Chipotle sauce)").grams!!, 1e-6)
        assertEquals(200.0, q("1 large onion (about 200 g)").grams!!, 1e-9); assertTrue(q("1 large onion (about 200 g)").approx)
        assertEquals(240.0, q("1 cup (240 ml) milk").ml!!, 1e-9)
        assertEquals(344.0, q("2 and 3/4 cups (344g) all-purpose flour (spooned & leveled), plus more as needed").grams!!, 1e-9)
        assertEquals(113.0, q("4 ounces (113g) full-fat block cream cheese").grams!!, 1e-9)    // metryczna waga wygrywa z uncjami
        assertEquals(1.0, q("1 can fire-roasted tomatoes").pieces!!, 1e-9); assertEquals(PieceUnit.CAN, q("1 can fire-roasted tomatoes").pieceUnit)
    }

    @Test fun `zakresy z roznymi separatorami`() {
        for (l in listOf("8-10 łyżek mąki", "8–10 łyżek mąki", "8 do 10 łyżek mąki", "8 to 10 tablespoons flour")) { assertEquals(l, 9.0, q(l).houseCount!!, 1e-9); assertTrue(l, q(l).range) }
        assertEquals(187.5, q("woda 175-200 ml").ml!!, 1e-9)
        assertEquals(3.5 * UnitConv.LB_G, q("3-4 pounds chuck roast, (cut into 1-inch pieces.)").grams!!, 1e-6)
    }

    @Test fun `jednostki objetosci i wagi imperialne`() {
        assertEquals(946.353, q("1 quart beef stock or water").ml!!, 1e-6)
        assertEquals(473.176, q("1 pint cream").ml!!, 1e-6)
        assertEquals(3785.41, q("1 gallon water").ml!!, 1e-6)
        assertEquals(2 * UnitConv.FL_OZ_ML, q("2 fl oz brandy").ml!!, 1e-6)
        assertEquals(UnitConv.STICK_BUTTER_OZ * UnitConv.OZ_G, q("1 stick butter, melted").grams!!, 1e-6)
        assertEquals(0.5 * UnitConv.LB_G, q("1/2 pound red, pinto, or kidney beans (soaked overnight)").grams!!, 1e-6)
        assertEquals(226.8, q("8 oz cottage cheese").grams!!, 0.05)
    }

    @Test fun `sztuki z jednostkami i slowa przyblizenia`() {
        assertEquals(PieceUnit.CLOVE, q("4 ząbki czosnku").pieceUnit); assertEquals(4.0, q("4 ząbki czosnku").pieces!!, 0.0)
        assertEquals(PieceUnit.CLOVE, q("4 cloves garlic - minced").pieceUnit)
        assertEquals(PieceUnit.SLICE, q("2 plastry sera").pieceUnit)
        assertEquals(PieceUnit.BUNCH, q("1 pęczek pietruszki").pieceUnit)
        assertEquals(PieceUnit.LEAF, q("2 liście laurowe").pieceUnit); assertEquals(PieceUnit.LEAF, q("2 bay leaves").pieceUnit)
        assertEquals(PieceUnit.HANDFUL, q("garść rodzynek").pieceUnit)
        assertEquals(PieceUnit.STALK, q("2 stalks celery - small dice").pieceUnit)
        assertEquals(0.5, q("pół kostki masła").pieces!!, 1e-9)
        for (l in listOf("około 200 g mąki", "ok. 200 g mąki", "about 200 g flour", "approximately 200 g flour", "~200 g flour")) assertEquals(l, 200.0, q(l).grams!!, 1e-9)
        for (l in listOf("około 200 g mąki", "ok. 200 g mąki", "about 200 g flour")) assertTrue(l, q(l).approx)
        assertEquals(15.0, q("heaping tablespoon sugar").houseCount!! * 15.0, 1e-9)
    }

    @Test fun `male ilosci i do smaku`() {
        assertTrue(q("szczypta soli").smallAmount); assertTrue(q("a pinch of salt").smallAmount); assertTrue(q("1 dash hot sauce").smallAmount)
        assertTrue(q("pieprz do smaku").toTaste); assertTrue(q("salt to taste").toTaste)
    }

    // ---------- NIGDY domyslne 1: brak liczby w linii = brak ilosci ----------
    @Test fun `linie bez ilosci nie dostaja zadnej ilosci`() {
        for (l in listOf("sól", "mąka pszenna", "cilantro leaves, (finelychopped)", "avocado, (cut into cubes)", "pico de gallo", "posypka czekoladowa", "trufle (gotowe lub domowe)", "Shredded cheddar cheese",
            "Scallions", "Sour cream", "Tortilla chips", "Hot sauce", "śmietanka 36% lub 30%", "2% milk", "shredded cheddar cheese", "pomidory (z puszki)"))
            assertFalse(l, q(l).hasAmount)
        assertNull(q("avocado").pieces)
    }

    // ---------- testy wlasnosci ----------
    private data class U(val word: String, val grams: Double? = null, val ml: Double? = null)
    private val units = listOf(
        U("g", grams = 1.0), U("gram", grams = 1.0), U("gramów", grams = 1.0), U("kg", grams = 1000.0), U("dag", grams = 10.0), U("oz", grams = UnitConv.OZ_G), U("ounces", grams = UnitConv.OZ_G),
        U("lb", grams = UnitConv.LB_G), U("pounds", grams = UnitConv.LB_G), U("ml", ml = 1.0), U("l", ml = 1000.0), U("litra", ml = 1000.0), U("dl", ml = 100.0), U("quarts", ml = 946.353), U("pints", ml = 473.176)
    )

    private fun formats(n: Int, d: Int, r: Random): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        val frac = (1..7).map { it to (it + 1 + r.nextInt(6)) }.filter { (a, b) -> a < b }[r.nextInt(5)]
        val fv = frac.first.toDouble() / frac.second
        out += "$n" to n.toDouble()
        out += "$n,$d" to "$n.$d".toDouble(); out += "$n.$d" to "$n.$d".toDouble()
        out += "${frac.first}/${frac.second}" to fv
        out += "$n ${frac.first}/${frac.second}" to n + fv
        out += "$n i ${frac.first}/${frac.second}" to n + fv
        out += "$n and ${frac.first}/${frac.second}" to n + fv
        out += "$n½" to n + 0.5; out += "$n ½" to n + 0.5; out += "½" to 0.5
        out += "$n-${n + 3}" to n + 1.5
        out += "$n–${n + 3}" to n + 1.5
        out += "$n do ${n + 3}" to n + 1.5
        out += "$n to ${n + 3}" to n + 1.5
        return out
    }

    @Test fun `wlasnosc - kazdy zapis liczby x kazda jednostka daje te sama ilosc`() {
        val r = Random(20261120)
        var checked = 0
        repeat(300) {
            val n = 1 + r.nextInt(900); val d = 1 + r.nextInt(9)
            for ((text, value) in formats(n, d, r)) {
                val u = units[r.nextInt(units.size)]
                val line = "$text ${u.word} produkt"
                val got = q(line)
                val expected = value * (u.grams ?: u.ml!!)
                val actual = (if (u.grams != null) got.grams else got.ml)
                assertTrue("$line -> $got", actual != null)
                assertEquals(line, expected, actual!!, expected * 1e-9 + 1e-6)
                checked++
            }
        }
        assertTrue(checked > 3000)
    }

    @Test fun `wlasnosc - miary domowe i mnozniki`() {
        val r = Random(7)
        val houses = listOf("szklanka" to HouseUnit.GLASS, "szklanki" to HouseUnit.GLASS, "łyżki" to HouseUnit.TBSP, "łyżeczki" to HouseUnit.TSP, "cups" to HouseUnit.CUP, "tbsp" to HouseUnit.TBSP, "tsp" to HouseUnit.TSP, "tablespoons" to HouseUnit.TBSP)
        repeat(500) {
            val n = 1 + r.nextInt(20); val (w, h) = houses[r.nextInt(houses.size)]
            val g = q("$n $w mąki"); assertEquals(h, g.house); assertEquals(n.toDouble(), g.houseCount!!, 1e-9)
            val m = q("$n x ${n * 10} g sera"); assertEquals(n * n * 10.0, m.grams!!, 1e-9)
        }
    }

    @Test fun `wlasnosc - nazwa bez cyfr i bez jednostek nigdy nie ma ilosci`() {
        val names = listOf("cukier", "mąka pszenna typ", "olej rzepakowy", "masło", "bay leaves", "ground cumin", "kasza gryczana", "fresh basil", "pomidory", "dried oregano", "sól kuchenna", "serek wiejski")
        val r = Random(3)
        repeat(300) {
            val l = listOf(names[r.nextInt(names.size)], names[r.nextInt(names.size)]).joinToString(" ") + (if (r.nextBoolean()) ", (finely chopped)" else "")
            assertFalse(l, q(l).hasAmount)
        }
    }
}
