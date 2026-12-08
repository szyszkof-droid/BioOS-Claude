package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Matvaretabellen/CIQUAL w rozpoznawaczu: „pewne” tylko przez alias ze słownika albo dokładną angielską nazwę; stan/forma i „do wyboru” bez zmian. */
class RefSourcesTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val idx by lazy { UsdaTestData.index(IngredientRecognizer(morph)) }
    private fun sureName(s: String): String? = (idx.decide(s) as? Decision.Sure)?.product?.let { it.source + ":" + it.name }

    @Test fun `wszystkie pozycje assetow maja nazwe angielska`() {
        for (f in listOf("matvare_foods.tsv", "ciqual_foods.tsv")) {
            val rows = File("src/main/assets/$f").readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }
            assertTrue(f, rows.isNotEmpty() && rows.all { it.split('\t')[2].isNotBlank() })
        }
    }

    @Test fun `alias ze slownika daje pewne z Matvaretabellen`() {
        assertEquals("MATVARE:Cheese, Mascarpone", sureName("mascarpone"))
        assertEquals("MATVARE:Cheese, Ricotta", sureName("ricotta"))
        assertEquals("MATVARE:Potato starch", sureName("skrobia ziemniaczana"))
        assertEquals("MATVARE:Spelt flour", sureName("mąka orkiszowa"))
        assertEquals("MATVARE:Rye flour", sureName("mąka żytnia"))
        // kefir i śmietana 18% przejęły rekordy „typowy produkt z OFF” (decyzja 76): pewne z „!”, nie z Matvaretabellen
        assertTrue(sureName("kefir")!!, sureName("kefir")!!.startsWith("OFF_TYPICAL:"))
        assertTrue(sureName("śmietana 18%")!!, sureName("śmietana 18%")!!.startsWith("OFF_TYPICAL:"))
    }

    @Test fun `bez wpisu w slowniku i bez dokladnej nazwy najwyzej do wyboru - nigdy pewne z obcego zrodla`() {
        for (phrase in listOf("egg whites", "egg yolks", "large egg, at room temperature", "rye flour whole", "cooked millet")) {
            val d = idx.decide(phrase)
            val bad = d is Decision.Sure && (d.product.source == ProductSource.MATVARE || d.product.source == ProductSource.CIQUAL)
            assertFalse("$phrase → $d", bad)
        }
    }

    @Test fun `grupy do wyboru - jogurt grecki i twarog bez domyslnej pozycji, z podpisem inny produkt`() {
        val g = idx.decide("jogurt grecki") as Decision.Choose
        assertTrue(g.options.size >= 2)
        // twaróg: mapowania na cottage cheese/kvarg usunięte (obcy produkt); sama fraza = „do wyboru” tylko z wariantami, które mają rekord typowy OFF (decyzja 76)
        val t = idx.decide("twaróg") as Decision.Choose
        assertTrue(t.options.isNotEmpty() && t.options.all { it.source == ProductSource.OFF_TYPICAL })
        assertTrue(t.note!!.contains("brak danych"))
    }

    @Test fun `mapowania odrzucone nie istnieja w slowniku`() {
        val dict = File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).filter { it.startsWith("M:") }
        for (id in listOf("05.445", "01.188")) assertTrue("$id nie powinno byc w slowniku", dict.none { it.startsWith("M:$id\t") })       // mąka kokosowa (Kokosmel), feta kozia
        for (a in listOf("maślanka", "śmietana 12%", "śmietana 30%", "mąka kokosowa")) assertTrue(a, dict.none { l -> l.split('\t')[1].split('|').contains(a) })
    }

    @Test fun `produkt z Matvaretabellen niesie wartosci z pliku, brak = null, witamina D w IU`() {
        val m = UsdaTestData.refs.first { it.source == ProductSource.MATVARE && it.id == "01.263" }
        val p = RefFoodAsset.toProduct(m)
        assertEquals(m.kcal, p.nutrients.kcal, 0.0001)
        assertEquals(m.vitDUg?.times(40.0), p.nutrients.vitaminDIu)
        assertTrue(p.confirmed)
    }

    @Test fun `poprawki z arkusza slownika - zeberka, drozdze, boczek, ciecierzyca w puszce, maka migdalowa`() {
        assertTrue(sureName("żeberka wołowe")!!, sureName("żeberka wołowe")!!.contains("separable lean and fat"))       // z tłuszczem (nie „lean only”)
        assertTrue(idx.decide("drożdże") is Decision.Choose)                                                           // świeże vs suche
        assertTrue(idx.decide("boczek wieprzowy") is Decision.Choose)                                                  // surowy vs wędzony/bekon
        assertTrue(sureName("boczek surowy")!!.contains("belly"))
        assertTrue(sureName("ciecierzyca w puszce")!!, sureName("ciecierzyca w puszce")!!.contains("canned"))
        assertEquals("MATVARE:Almond flour", sureName("mąka migdałowa"))                                               // nie całe migdały
    }

    @Test fun `przyprawy - jawny wpis domyslny z wykrzyknikiem, skladniki o duzym wplywie nigdy domyslnie`() {
        val p = idx.decide("pieprz"); assertTrue(p.toString(), p is Decision.Sure && p.isDefault && p.product.name.contains("black", true))
        val w = idx.decide("pieprz biały"); assertTrue(w.toString(), w is Decision.Sure && !w.isDefault && w.product.name.contains("white", true))
        val b = idx.decide("pieprz czarny"); assertTrue(b.toString(), b is Decision.Sure && b.product.name.contains("black", true))
        for (phrase in listOf("oliwki", "kakao", "olej")) assertTrue("$phrase musi zostać do wyboru: ${idx.decide(phrase)}", idx.decide(phrase) is Decision.Choose)
        // masło: decyzja użytkownika 2026-11-23 — fraza w pełni określona = „typowy produkt z OFF”, pewne z „!” i proweniencją (nie domyślny wybór słownika)
        val butter = idx.decide("masło"); assertTrue("masło: $butter", butter is Decision.Sure && !butter.isDefault && butter.product.source == ProductSource.OFF_TYPICAL && butter.product.name.endsWith("!"))
    }
}
