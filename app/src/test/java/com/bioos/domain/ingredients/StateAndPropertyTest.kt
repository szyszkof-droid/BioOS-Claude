package com.bioos.domain.ingredients

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import java.util.zip.GZIPInputStream

/**
 * (1) Stan/forma jako TWARDY WARUNEK: kandydat ze stanem niewymienionym we frazie nie jest „pewny”, gdy istnieje wariant tej samej pozycji z innym stanem.
 * (2) Własności: usunięcie polskich znaków nigdy nie zmienia produktu po cichu; zdrobnienia kulinarne zachowują się jak formy podstawowe; literówki (fuzzy) nigdy nie dają auto.
 */
class StateAndPropertyTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val plBase: List<ProductData> by lazy {
        val f = com.bioos.domain.ingredients.TestPlFile.file()
        if (!f.exists()) emptyList() else { val out = ArrayList<ProductData>(); GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> out += p.toProductData() }) }; out }
    }
    private val usdaOnly by lazy { IngredientRecognizer(morph).index(UsdaTestData.catalog(), UsdaTestData.chooseGroups()) }
    private val universe by lazy { IngredientRecognizer(morph).index(UsdaTestData.catalog() + plBase, UsdaTestData.chooseGroups()) }

    private fun d(s: String, idx: IngredientRecognizer.Index = usdaOnly) = idx.decide(s)
    private fun describe(x: Decision) = when (x) { is Decision.Sure -> "S:" + x.product.name; is Decision.Choose -> "C:" + x.options.joinToString { it.name }; Decision.Unknown -> "U" }
    private fun strip(s: String) = PolishText.fold(s)

    // ---------- (1) stan/forma ----------
    private fun assertChoose(phrase: String, vararg mustContain: String) {
        val x = d(phrase)
        assertTrue("'$phrase' powinno być „do wyboru”, jest ${describe(x)}", x is Decision.Choose)
        val names = (x as Decision.Choose).options.joinToString(" | ") { it.name }.lowercase()
        for (m in mustContain) assertTrue("'$phrase': wśród opcji brak '$m': $names", m in names)
    }

    @Test fun `ciecierzyca soczewica fasola bez stanu sa do wyboru`() { assertChoose("ciecierzyca", "raw", "canned"); assertChoose("soczewica", "raw", "cooked"); assertChoose("fasola", "raw", "canned") }
    @Test fun `oliwki bez koloru i formy sa do wyboru`() = assertChoose("oliwki", "olives, ripe", "olives, pickled")
    @Test fun `kakao bez stanu jest do wyboru`() = assertChoose("kakao", "cocoa")
    @Test fun `smietana bez tluszczu jest do wyboru`() = assertChoose("śmietana", "cream")
    @Test fun `maslo bez soli jest do wyboru`() = assertChoose("masło", "butter, salted", "without salt")
    @Test fun `margaryna nie trafia w maslo`() { val x = d("margaryna"); if (x is Decision.Sure) assertTrue(describe(x), x.product.name.contains("margarine", true)) }

    @Test fun `jawny stan we frazie pozwala na pewne dopasowanie`() {
        assertTrue(describe(d("ciecierzyca w puszce")), (d("ciecierzyca w puszce") as? Decision.Sure)?.product?.name?.contains("canned", true) == true)
        assertTrue(describe(d("masło niesolone")), (d("masło niesolone") as? Decision.Sure)?.product?.name?.contains("without salt", true) == true)
        assertTrue(describe(d("oliwki zielone")), (d("oliwki zielone") as? Decision.Sure)?.product?.name?.contains("green", true) == true)
    }

    // ---------- (2) usunięcie polskich znaków ----------
    private fun phrases(): List<String> {
        val out = ArrayList<String>()
        fun add(f: String, col: Int) = File("src/test/resources/gold/$f").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.forEach { out += it.split('\t')[col] }
        add("gold_60.tsv", 0); add("control_set.tsv", 2); add("control_set_2.tsv", 2)
        return out.distinct()
    }

    @Test fun `usuniecie polskich znakow nie zmienia produktu po cichu`() {
        assumeTrue("brak bazy PL", plBase.isNotEmpty())
        val violations = ArrayList<String>(); var withDiacritics = 0
        for (p in phrases()) {
            val s = strip(p); if (s == p.lowercase()) continue
            withDiacritics++
            val a = d(p, universe); val b = d(s, universe)
            if (b is Decision.Sure && (a !is Decision.Sure || a.product.name != b.product.name)) violations += "'$p' → ${describe(a)}   vs   '$s' → ${describe(b)}"
        }
        println("fraz z polskimi znakami: $withDiacritics; naruszeń: ${violations.size}"); violations.forEach { println("  NARUSZENIE: $it") }
        assertTrue("usunięcie ogonków zmieniło produkt na „pewny”: $violations", violations.isEmpty())
    }

    @Test fun `znane kolizje ogonkow nie daja auto`() {
        for (w in listOf("maki", "mak", "lac", "sos")) { val x = d(w); if (w == "maki") assertTrue("'maki' nie może być pewne: ${describe(x)}", x !is Decision.Sure) }
        assertTrue(morph.foldCollision("maki")); assertTrue(!morph.foldCollision("mąki"))
    }

    // ---------- zdrobnienia ----------
    @Test fun `zdrobnienia kulinarne zachowuja sie jak formy podstawowe`() {
        val pairs = listOf("pomidorki" to "pomidory", "ogóreczki" to "ogórki", "ziemniaczki" to "ziemniaki", "buraczki" to "buraki", "jajeczka" to "jajka", "cebulka" to "cebula", "marcheweczki" to "marchewki", "masełko" to "masło", "chlebek" to "chleb", "mleczko" to "mleko")
        val bad = pairs.filter { (dim, base) -> val a = d(dim); val b = d(base); describe(a) != describe(b) }.map { (dim, base) -> "$dim → ${describe(d(dim))} ≠ $base → ${describe(d(base))}" }
        assertTrue("zdrobnienia zachowują się inaczej niż formy podstawowe: $bad", bad.isEmpty())
    }

    @Test fun `papryczka nie jest zdrobnieniem papryki`() {
        val a = d("papryczka"); val b = d("papryka")
        if (a is Decision.Sure && b is Decision.Sure) assertTrue(a.product.name != b.product.name)
    }

    // ---------- fuzzy nigdy nie daje auto ----------
    @Test fun `literowki nigdy nie daja pewnego przypisania`() {
        val rnd = Random(20261121); val aliases = UsdaTestData.catalog().flatMap { it.aliases }.filter { it.length in 6..24 && ' ' !in it }.distinct().shuffled(rnd).take(400)
        val bad = ArrayList<String>(); var tested = 0
        for (a in aliases) {
            val i = 2 + rnd.nextInt(a.length - 4); val typo = a.removeRange(i, i + 1)                         // usunięcie jednej litery w środku słowa
            if (morph.known(typo) || typo.lowercase() == a.lowercase()) continue                              // typo będące prawdziwym słowem to nie literówka
            val rn = IngredientRecognizer(morph); if (rn.normalize(typo, true) == rn.normalize(a, true)) continue   // po normalizacji (np. angielska liczba mnoga „imps” → „imp”) to ta sama forma, nie literówka
            tested++
            val x = d(typo); if (x is Decision.Sure) bad += "$a → '$typo' → ${describe(x)}"
        }
        println("literówek przetestowanych: $tested, auto: ${bad.size}"); bad.take(10).forEach { println("  AUTO Z LITERÓWKĄ: $it") }
        assertEquals("literówki dały auto: $bad", 0, bad.size)
    }
}
