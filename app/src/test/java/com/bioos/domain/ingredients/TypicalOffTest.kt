package com.bioos.domain.ingredients

import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * „Typowy produkt z OFF” (decyzja użytkownika 2026-11-23): fraza w pełni określona = pewne z „!” i proweniencją; fraza ogólna = do wyboru z wariantami, które mają rekord;
 * kategorie bez rekordu (twaróg chudy/tłusty, śmietana 36%, mleko 0,5%) NIGDY „pewne” i NIGDY obcy produkt (cottage cheese, kvarg, sour cream…) — komunikat „brak danych”.
 */
class TypicalOffTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val typical = TypicalOffAsset.parse(File("src/main/assets/typical_off.tsv").readLines(Charsets.UTF_8).asSequence())
    private val idx by lazy { IngredientRecognizer(morph).index(UsdaTestData.catalog(), UsdaTestData.chooseGroups(), null, IngredientDict.defaults(UsdaTestData.dict), IngredientDict.spiceIds(UsdaTestData.dict), typical) }

    private fun sure(phrase: String): ProductData {
        val d = idx.decide(phrase)
        assertTrue("'$phrase' powinno być pewne (typowe), jest $d", d is Decision.Sure && d.product.source == ProductSource.OFF_TYPICAL)
        return (d as Decision.Sure).product
    }
    private val foreign = Regex("cottage|quark|kvarg|curd|farmer|sour cream|heavy|whipping|lettr|nonfat|skim", RegexOption.IGNORE_CASE)
    private fun assertNoSubstitute(phrase: String) {
        val d = idx.decide(phrase)
        assertFalse("'$phrase' nie może być pewne: $d", d is Decision.Sure)
        if (d is Decision.Choose) {
            assertTrue("'$phrase': komunikat „brak danych” wymagany: ${d.note}", d.note?.contains("Brak danych") == true)
            assertTrue("'$phrase': opcje bez typowego i bez obcego produktu: ${d.options.map { it.name }}", d.options.none { it.source == ProductSource.OFF_TYPICAL || foreign.containsMatchIn(it.name) })
        }
    }

    @Test fun `twarog polltlusty jest pewny z proweniencja`() {
        val p = sure("twaróg półtłusty")
        assertTrue(p.name.contains("półtłusty", true) && p.name.endsWith("!")); assertFalse(p.confirmed)
        assertTrue(p.qualityNote!!, p.qualityNote!!.contains("typowa wartość z 28 produktów OFF") && p.qualityNote!!.contains("112–120") && p.qualityNote!!.endsWith("!"))
        assertEquals(117.5, p.nutrients.kcal, 0.01)
    }

    @Test fun `twarog bez tluszczu to wybor z wariantow z rekordem i komunikatem`() {
        val d = idx.decide("twaróg") as Decision.Choose
        assertTrue(d.options.all { it.source == ProductSource.OFF_TYPICAL } && d.options.any { it.name.contains("półtłusty", true) })
        assertTrue("chudy i tłusty bez rekordu nie są oferowane: ${d.options.map { it.name }}", d.options.none { it.name.contains("chudy", true) || (it.name.contains("tłusty", true) && !it.name.contains("półtłusty", true)) })
        assertTrue(d.note!!, d.note!!.contains("chudy") && d.note!!.contains("brak danych"))
    }

    @Test fun `twarog chudy i tlusty to brak danych bez obcego produktu`() { assertNoSubstitute("twaróg chudy"); assertNoSubstitute("twaróg tłusty"); assertNoSubstitute("chudy twaróg") }

    @Test fun `smietana 12 18 30 pewne, 36 brak danych, sama smietana to wybor`() {
        assertEquals(135.0, sure("śmietana 12%").nutrients.kcal, 1.0); assertEquals(189.0, sure("śmietana 18%").nutrients.kcal, 1.0); assertEquals(292.0, sure("śmietana 30%").nutrients.kcal, 1.0)
        assertNoSubstitute("śmietana 36%")
        val d = idx.decide("śmietana") as Decision.Choose
        assertEquals(3, d.options.size); assertTrue(d.options.all { it.source == ProductSource.OFF_TYPICAL }); assertTrue(d.note!!, d.note!!.contains("36%"))
    }

    @Test fun `mleko 1,5 2 3,2 pewne, 0,5 brak danych, samo mleko to wybor`() {
        assertEquals(50.0, sure("mleko 2%").nutrients.kcal, 1.0); assertEquals(60.0, sure("mleko 3,2%").nutrients.kcal, 1.0); assertEquals(44.0, sure("mleko 1,5%").nutrients.kcal, 1.0)
        assertNoSubstitute("mleko 0,5%")
        val d = idx.decide("mleko") as Decision.Choose
        assertEquals(3, d.options.size); assertTrue(d.options.all { it.source == ProductSource.OFF_TYPICAL }); assertTrue(d.note!!, d.note!!.contains("0,5%"))
    }

    @Test fun `kefir maslo ser zolty chleb zytni sa pewne z oznaczeniem`() {
        for (f in listOf("kefir", "masło", "ser żółty", "chleb żytni")) { val p = sure(f); assertTrue("$f: ${p.name}", p.name.endsWith("!") && !p.confirmed && p.qualityNote!!.startsWith("typowa wartość z")) }
    }

    @Test fun `maslanka kielbasa parowki tylko do wyboru`() {
        for (f in listOf("maślanka", "kiełbasa", "parówki")) {
            val d = idx.decide(f)
            assertFalse("'$f' nie może być pewne: $d", d is Decision.Sure)
            if (d is Decision.Choose) assertTrue(d.options.none { it.source == ProductSource.OFF_TYPICAL })
        }
    }

    @Test fun `rekordy w assecie spelniaja zasady N, rozrzutu i spojnosci`() {
        assertNotNull(typical.snapshotDate.takeIf { it.isNotBlank() })
        for (r in typical.records) when (r.mode) {
            TypicalRecord.MODE_ESTIMATE -> {
                assertTrue("${r.id}: N=${r.n}", r.n >= TypicalSet.MIN_N)
                assertTrue("${r.id}: mediana poza p25–p75", r.kcal!! >= r.kcalP25!! - 0.5 && r.kcal <= r.kcalP75!! + 0.5)
                assertTrue("${r.id}: rozrzut > 25% powinien dać tryb choose", (r.kcalP75!! - r.kcalP25!!) / r.kcal!! <= 0.25 + 1e-9)
                assertTrue("${r.id}: niespójna energia", DataQuality.atwaterConsistent(typical.product(r)!!.nutrients))
            }
            TypicalRecord.MODE_MISSING -> assertTrue("${r.id}: N=${r.n}", r.n < TypicalSet.MIN_N && r.kcal == null)
            TypicalRecord.MODE_CHOOSE -> assertTrue(r.id, r.kcal != null)
        }
        assertTrue(typical.records.any { it.id == "twarog_chudy" && it.mode == TypicalRecord.MODE_MISSING })
    }
}
