package com.bioos.domain.ingredients

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaAsset
import com.bioos.domain.products.UsdaSourceInfo
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.math.sqrt

/**
 * ZBIÓR KONTROLNY (zamrożony): 296 składników z 21 przepisów (16 PL + 5 EN), których słownik i leksykon nie widziały przy tworzeniu; poprawny produkt ustalony ręcznie według kryteriów kulinarnych
 * i opisów USDA (nie według słownika). Plik `gold/control_set.tsv` jest chroniony skrótem SHA-256 (stała [FROZEN_SHA256], zapis w CLAUDE.md); zmiana tylko przez `gold/CHANGES.md` z uzasadnieniem.
 * Ocena jak w złotym zbiorze: `must` na nazwie, aliasach i opisie, `forbid` TYLKO na nazwie i opisie; `must` = „-” oznacza brak sensownego produktu (każde „pewne” jest błędem).
 * Test jest POMIAREM (drukuje metryki i przedziały Wilsona), nie bramką jakości: poza zgodnością skrótu nic nie asertuje.
 */
class ControlSetTest {
    companion object { const val FROZEN_SHA256 = "061bb2c924080652fa344dab104767e6d5041b7e2dd4d5ea92957878fddc2a52" }

    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val usdaFull by lazy { UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) }
    private val dict by lazy { IngredientDict.parse(File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).asSequence()) }
    private val plBase: List<ProductData> by lazy {
        val f = File("../tools/out/off_pl_v2.tsv.gz")
        if (!f.exists()) emptyList() else { val out = ArrayList<ProductData>(); GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> out += p.toProductData() }) }; out }
    }

    private class Row(val recipe: String, val lang: String, val phrase: String, val must: List<List<String>>?, val forbid: List<String>)

    private val file = File("src/test/resources/gold/control_set.tsv")
    private val rows: List<Row> by lazy {
        file.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l ->
            val c = l.split('\t')
            val must = c[3].trim()
            Row(c[0], c[1], c[2], if (must == "-") null else must.split('|').map { alt -> alt.split('+').map { PolishText.fold(it) } }, c.getOrElse(4) { "" }.split('|').filter { it.isNotEmpty() }.map { PolishText.fold(it) })
        }
    }

    private fun allNames(p: ProductData) = " " + PolishText.fold((listOf(p.name) + p.aliases + listOfNotNull(UsdaSourceInfo.description(p))).joinToString(" | ")) + " "
    private fun ownNames(p: ProductData) = " " + PolishText.fold(p.name + " | " + (UsdaSourceInfo.description(p) ?: "")) + " "
    private fun matches(r: Row, p: ProductData): Boolean = r.must != null && r.must.any { alt -> alt.all { it in allNames(p) } } && r.forbid.none { it in ownNames(p) }

    /** Dolna i górna granica przedziału ufności Wilsona 95%. */
    private fun wilson(k: Int, n: Int): Pair<Double, Double> {
        if (n == 0) return 0.0 to 1.0
        val z = 1.96; val p = k.toDouble() / n; val d = 1 + z * z / n
        val c = p + z * z / (2 * n); val m = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n))
        return ((c - m) / d).coerceAtLeast(0.0) to ((c + m) / d).coerceAtMost(1.0)
    }
    private fun pct(x: Double) = "%.1f%%".format(100 * x)
    private fun ci(k: Int, n: Int) = wilson(k, n).let { "${pct(if (n == 0) 0.0 else k.toDouble() / n)} [${pct(it.first)}–${pct(it.second)}]" }

    @Test fun `zbior kontrolny jest zamrozony`() {
        val bytes = file.readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("Zbiór kontrolny zmieniony: zaktualizuj FROZEN_SHA256 i CLAUDE.md WYŁĄCZNIE razem z wpisem w gold/CHANGES.md (aktualny skrót: $hash)", FROZEN_SHA256, hash)
    }

    @Test fun `pomiar na zbiorze kontrolnym`() {
        assumeTrue("brak bazy PL", plBase.isNotEmpty())
        val rec = IngredientRecognizer(morph)
        val idx = rec.index(IngredientDict.catalog(usdaFull, dict, refs = UsdaTestData.refs) + plBase, IngredientDict.chooseGroups(dict))
        class T { var sure = 0; var wrong = 0; var chooseHit = 0; var chooseMiss = 0; var unkOk = 0; var unkMiss = 0; val n get() = sure + chooseHit + chooseMiss + unkOk + unkMiss }
        val by = mapOf("PL" to T(), "EN" to T(), "RAZEM" to T())
        val errors = ArrayList<String>(); val misses = ArrayList<String>()
        for (r in rows) {
            val t = listOf(by.getValue(r.lang), by.getValue("RAZEM"))
            when (val d = idx.decide(r.phrase)) {
                is Decision.Sure -> t.forEach { it.sure++ }.also { if (!matches(r, d.product)) { t.forEach { it.wrong++ }; errors += "${r.lang} '${r.phrase}' (${r.recipe}) → ${d.product.name} [${d.product.source} #${d.product.id}] || MUST ${r.must?.joinToString(" | ") { it.joinToString("+") }} || FORBID ${r.forbid.joinToString("|")}" } }
                is Decision.Choose -> if (r.must != null && d.options.any { matches(r, it) }) t.forEach { it.chooseHit++ } else { t.forEach { it.chooseMiss++ }; if (r.must != null) misses += "DO WYBORU bez trafienia: ${r.lang} '${r.phrase}' → ${d.options.joinToString { it.name }}" }
                Decision.Unknown -> if (r.must == null) t.forEach { it.unkOk++ } else { t.forEach { it.unkMiss++ }; misses += "NIEZNANE: ${r.lang} '${r.phrase}'" }
            }
        }
        println("ZBIÓR KONTROLNY 1 (zamrożony, 296 wierszy; OFICJALNY wynik pierwszego pomiaru: błędne auto 4,9% [2,8–8,3%] wśród pewnych, zapis w CHANGES.md; poniżej pomiar ROZWOJOWY po poprawkach słownika i klas przymiotników), parametry domyślne ${MatchParams()}:")
        for ((k, t) in by) println("  $k: N=${t.n}; pewne ${t.sure} (błędne ${t.wrong}: ${ci(t.wrong, t.sure)} wśród pewnych, ${ci(t.wrong, t.n)} wśród wszystkich); " +
            "pewne poprawne ${t.sure - t.wrong} (${ci(t.sure - t.wrong, t.n)}); do wyboru z trafieniem ${t.chooseHit}, bez trafienia ${t.chooseMiss}; nieznane ${t.unkOk + t.unkMiss} (z tego poprawnie nieznane ${t.unkOk}, strata ${t.unkMiss}) → ${ci(t.unkOk + t.unkMiss, t.n)} wszystkich nieznanych")
        errors.forEach { println("BŁĄD AUTO: $it") }
        misses.forEach { println(it) }
    }
}
