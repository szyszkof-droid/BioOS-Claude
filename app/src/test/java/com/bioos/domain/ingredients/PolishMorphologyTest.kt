package com.bioos.domain.ingredients

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** Leksykon fleksji PL (z PoliMorf): wymagane odmiany, jednoznaczność lematu w kuchni, ogonki i wielkość liter, pokrycie słownictwa z bazy. */
class PolishMorphologyTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv.gz").inputStream().use { l -> File("src/main/assets/words_pl.txt.gz").inputStream().use { w -> PolishMorphology.fromGzip(l, w) } } }

    private fun assertLemma(lemma: String, vararg forms: String) { for (f in forms) assertEquals("$f -> $lemma", lemma, morph.lemmaKey(f)) }

    @Test fun `wymagane przemiany`() {
        assertLemma("puder", "puder", "pudru", "pudrem", "pudrze", "Puder", "PUDRU")
        assertLemma("maslo", "masło", "masła", "maśle", "masłem", "masłu", "masla")
        assertLemma("maka", "mąka", "mąki", "mące", "mąkę", "mąką", "maka", "makę")
        assertLemma("ogorek", "ogórek", "ogórka", "ogórkiem", "ogórki", "ogórków", "ogorki")
        assertLemma("drozdze", "drożdże", "drożdży", "drożdżami", "drozdzy")
        assertLemma("jajko", "jajko", "jajka", "jajek", "jajkiem", "jajkach", "jajku")
        assertLemma("bialko", "białko", "białka", "białek", "białku", "bialka")
        assertLemma("zoltko", "żółtko", "żółtka", "żółtek", "żółtku")
    }

    @Test fun `typowe skladniki w dopelniaczu i narzedniku`() {
        assertLemma("cukier", "cukru", "cukrem")
        assertLemma("mleko", "mleka", "mlekiem", "mleku")
        assertLemma("smietanka", "śmietanki", "śmietankę", "śmietanką")
        assertLemma("czosnek", "czosnku", "czosnkiem")
        assertLemma("cebula", "cebuli", "cebulę", "cebule")
        assertLemma("olej", "oleju", "olejem")
        assertLemma("sol", "soli", "sól")
        assertLemma("pszenny", "pszennej", "pszennego", "pszenną")
        assertLemma("ziemniaczany", "ziemniaczanej", "ziemniaczaną")
        assertLemma("proszek", "proszku", "proszkiem")
    }

    @Test fun `jednoznaczny lemat dla slow z wieloma lematami`() {
        assertEquals("bialko", morph.lemmaKey("białek")); assertEquals("bialko", morph.lemmaKey("białka"))
        assertEquals("sol", morph.lemmaKey("soli"))
    }

    @Test fun `slowo spoza leksykonu nie jest zgadywane`() {
        assertFalse(morph.known("xyzzykwarg")); assertEquals("xyzzykwarg", morph.lemmaKey("Xyzzykwarg"))
        assertTrue(morph.lemmas("xyzzykwarg").isEmpty())
    }

    @Test fun `generowanie form lematu`() {
        val f = morph.forms("masło")
        assertTrue(f.toString(), setOf("maslo", "masla", "masle", "maslem", "maslu", "masel").all { it in f })
        assertTrue(morph.forms("mąka").containsAll(setOf("maka", "maki", "mace", "make", "maka", "mak")))
    }

    @Test fun `pokrycie slownictwa z nazw produktow bazy PL`() {
        val f = File("../tools/out/off_pl_v2.tsv.gz")
        org.junit.Assume.assumeTrue("brak ${f.absolutePath}", f.exists())
        val freq = HashMap<String, Int>()
        GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).useLines { ls -> ls.drop(1).forEach { l -> l.split('\t').getOrNull(1)?.let { n -> Regex("[^\\W\\d_]{3,}").findAll(n.lowercase()).forEach { w -> freq.merge(w.value, 1, Int::plus) } } } }
        val frequent = freq.filter { it.value >= 20 }.keys
        val known = frequent.count { morph.known(it) }
        // niezbadane słowa to głównie angielskie i obce nazwy produktów (chocolate, with, skyr, whey…), a nie polskie słowa
        println("pokrycie leksykonu: $known z ${frequent.size} słów występujących >= 20 razy w nazwach produktów PL (${100 * known / frequent.size}%)")
        assertTrue("pokrycie ${100 * known / frequent.size}%", known * 100 / frequent.size >= 50)
        val polishWords = listOf("mleko", "mleka", "ser", "sera", "serek", "jogurt", "jogurtu", "czekolada", "czekolady", "masło", "mąka", "mąki", "cukier", "cukru", "ryż", "ryżu", "kasza", "kaszy", "orzechy", "orzechów", "owsiane", "pszenna", "naturalny", "naturalne", "kakao", "olej", "oliwa", "oliwa")
        assertTrue(polishWords.filter { !morph.known(it) }.toString(), polishWords.all { morph.known(it) })
    }

    // ---------- fleksja spoza leksykonu (odwrócone końcówki; akceptowany tylko znany kandydat) ----------
    /** Pary (lemat, forma) z pełnego leksykonu; do testu „ukrywamy” formy i zostawiamy tylko lematy. */
    private fun lexiconPairs(): List<Pair<String, String>> =
        File("src/main/assets/lexicon_pl.tsv.gz").inputStream().use { s -> GZIPInputStream(s).bufferedReader(Charsets.UTF_8).readLines().map { l -> l.split('	').let { it[1] to it[0] } } }

    @Test fun `wlasnosc - odmiany znanych lematow sa sprowadzane do lematu albo zostaja bez zmian, prawie nigdy do innego slowa`() {
        val pairs = lexiconPairs()
        val byLemma = pairs.groupBy({ it.first }, { it.second })
        // poprawny lemat formy = KTÓRYKOLWIEK z jej lematów w pełnym leksykonie (forma „adwokatowi” to i przymiotnik, i celownik od „adwokat”)
        val truth = pairs.groupBy({ com.bioos.domain.products.PolishText.fold(it.second) }, { com.bioos.domain.products.PolishText.fold(it.first) }).mapValues { it.value.toSet() }
        val lemmas = byLemma.filter { it.value.size >= 5 }.keys.toList()
        // słownik testowy: znane są TYLKO lematy (formy odmienione są „nieznane” i muszą zostać zgadnięte przez końcówki)
        val onlyLemmas = PolishMorphology(lemmas.associate { it to listOf(it) }, lemmas)
        var recovered = 0; var wrong = 0; var none = 0; val wrongSamples = ArrayList<String>()
        for (l in lemmas) for (f in byLemma.getValue(l)) {
            if (com.bioos.domain.products.PolishText.fold(f) == com.bioos.domain.products.PolishText.fold(l)) continue
            if (onlyLemmas.known(f)) continue                       // forma zbiegła się z innym lematem: tu nie testujemy
            val g = onlyLemmas.guess(f)
            when { g == null -> none++; g in truth.getValue(com.bioos.domain.products.PolishText.fold(f)) -> recovered++; else -> { wrong++; if (wrongSamples.size < 15) wrongSamples += "$f→$g (oczek. $l)" } }
        }
        val total = recovered + wrong + none
        val precision = recovered.toDouble() / (recovered + wrong); val recall = recovered.toDouble() / total
        println("FLEKSJA spoza leksykonu: lematów ${lemmas.size}, odmian $total, odzyskane ${100 * recall}%, błędne ${100.0 * wrong / total}% (precyzja ${100 * precision}%), bez zgadywania ${100.0 * none / total}%; błędy: $wrongSamples")
        assertTrue("precyzja $precision", precision >= 0.96)
        assertTrue("recall $recall", recall >= 0.55)
    }

    @Test fun `slowo nieznane bez znanego kandydata zostaje jak jest`() {
        assertEquals("xqzvbnmok", morph.lemmaKey("xqzvbnmok"))
        assertEquals("brakslowa", morph.lemmaKey("brakslowa"))
        assertEquals(null, morph.guess("zzzzzzzy"))
    }

    @Test fun `odmiany z przemianami spoza leksykonu`() {
        val m = PolishMorphology(mapOf("mąka" to listOf("mąka"), "ogórek" to listOf("ogórek"), "kapusta" to listOf("kapusta"), "ryba" to listOf("ryba")), listOf("mąka", "ogórek", "kapusta", "ryba"))
        assertEquals("maka", m.lemmaKey("mące")); assertEquals("ogorek", m.lemmaKey("ogórków")); assertEquals("ogorek", m.lemmaKey("ogórka"))
        assertEquals("kapusta", m.lemmaKey("kapuście")); assertEquals("ryba", m.lemmaKey("rybie")); assertEquals("ryba", m.lemmaKey("rybami"))
    }
}
