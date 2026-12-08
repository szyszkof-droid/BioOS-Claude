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
import java.util.Random
import java.util.zip.GZIPInputStream

/**
 * ZBIÓR KONTROLNY 2 (zamrożony, 310 wierszy z 22 NOWYCH przepisów: 16 PL kwestiasmaku, 6 EN recipetineats; żaden nie należy do 21 przepisów zbioru 1). MIERZONY RAZ (po poprawkach słownika i klas przymiotników),
 * potem staje się zbiorem ROZWOJOWYM. Ocena: `must` na nazwie, aliasach i opisie; `forbid` TYLKO na nazwie i opisie, dopasowanie po CAŁYCH SŁOWACH (poprawka względem zbioru 1, ustalona przed pomiarem).
 * Wiersze z jednego przepisu są zależne, więc przedział ufności liczony bootstrapem PO PRZEPISACH (nie Wilsonem na wierszach).
 */
class ControlSet2Test {
    companion object { const val FROZEN_SHA256 = "79063e764e00af40463002738250968223724b0c0a479cbab8e5e5c6085bb011" }

    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val plBase: List<ProductData> by lazy {
        val f = com.bioos.domain.ingredients.TestPlFile.file()
        if (!f.exists()) emptyList() else { val out = ArrayList<ProductData>(); GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> out += p.toProductData() }) }; out }
    }

    private class Row(val recipe: String, val lang: String, val phrase: String, val must: List<List<String>>?, val forbid: List<Regex>)
    private val file = File("src/test/resources/gold/control_set_2.tsv")
    private val rows: List<Row> by lazy {
        file.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l ->
            val c = l.split('\t'); val must = c[3].trim()
            Row(c[0], c[1], c[2], if (must == "-") null else must.split('|').map { alt -> alt.split('+').map { PolishText.fold(it) } },
                c.getOrElse(4) { "" }.split('|').map { PolishText.fold(it).trim() }.filter { it.isNotEmpty() }.map { Regex("(?<![a-z0-9])" + Regex.escape(it) + "(?![a-z0-9])") })
        }
    }

    private fun allNames(p: ProductData) = " " + PolishText.fold((listOf(p.name) + p.aliases + listOfNotNull(UsdaSourceInfo.description(p))).joinToString(" | ")) + " "
    private fun ownNames(p: ProductData) = " " + PolishText.fold(p.name + " | " + (UsdaSourceInfo.description(p) ?: "")) + " "
    private fun matches(r: Row, p: ProductData): Boolean = r.must != null && r.must.any { alt -> alt.all { it in allNames(p) } } && r.forbid.none { it.containsMatchIn(ownNames(p)) }
    private fun pct(x: Double) = "%.1f%%".format(100 * x)

    @Test fun `zbior kontrolny 2 jest zamrozony`() {
        val bytes = file.readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("Zbiór kontrolny 2 zmieniony: aktualny skrót $hash (zmiany tylko przez gold/CHANGES.md)", FROZEN_SHA256, hash)
    }

    @Test fun `pomiar na zbiorze kontrolnym 2`() {
        assumeTrue("brak bazy PL", plBase.isNotEmpty())
        val dict = UsdaTestData.dict
        val idx = IngredientRecognizer(morph).index(IngredientDict.catalog(UsdaTestData.foods, dict, refs = UsdaTestData.refs) + plBase, IngredientDict.chooseGroups(dict), typical = UsdaTestData.typical)
        data class Out(val r: Row, val kind: String, val detail: String)   // kind: SURE_OK, SURE_WRONG, CHOOSE_HIT, CHOOSE_MISS, UNK_OK, UNK_MISS
        val outs = rows.map { r ->
            when (val d = idx.decide(r.phrase)) {
                is Decision.Sure -> if (matches(r, d.product)) Out(r, "SURE_OK", "${d.product.name} [${d.product.source}]") else Out(r, "SURE_WRONG", "${d.product.name} [${d.product.source} #${d.product.id}] || MUST ${r.must?.joinToString(" | ") { it.joinToString("+") }} || FORBID ${r.forbid.joinToString("|") { it.pattern }}")
                is Decision.Choose -> if (r.must != null && d.options.any { matches(r, it) }) Out(r, "CHOOSE_HIT", d.options.joinToString { it.name }) else Out(r, if (r.must == null) "CHOOSE_NONE" else "CHOOSE_MISS", d.options.joinToString { it.name })
                Decision.Unknown -> Out(r, if (r.must == null) "UNK_OK" else "UNK_MISS", "")
            }
        }
        fun cnt(k: String, l: String? = null) = outs.count { it.kind == k && (l == null || it.r.lang == l) }
        fun block(l: String?): String {
            val n = outs.count { l == null || it.r.lang == l }
            val sure = cnt("SURE_OK", l) + cnt("SURE_WRONG", l)
            return "N=$n; pewne $sure (poprawne ${cnt("SURE_OK", l)}, BŁĘDNE ${cnt("SURE_WRONG", l)} = ${if (sure == 0) "0" else pct(cnt("SURE_WRONG", l).toDouble() / sure)} wśród pewnych); " +
                "do wyboru z trafieniem ${cnt("CHOOSE_HIT", l)} (${pct(cnt("CHOOSE_HIT", l).toDouble() / n)}), do wyboru bez trafienia ${cnt("CHOOSE_MISS", l)}, do wyboru przy braku produktu ${cnt("CHOOSE_NONE", l)}; " +
                "nieznane ${cnt("UNK_OK", l) + cnt("UNK_MISS", l)} (${pct((cnt("UNK_OK", l) + cnt("UNK_MISS", l)).toDouble() / n)}; z tego bez produktu w USDA/PL i poprawnie nieznane ${cnt("UNK_OK", l)}); pewne poprawne ${pct(cnt("SURE_OK", l).toDouble() / n)} wszystkich"
        }
        // bootstrap po przepisach
        val byRecipe = outs.groupBy { it.r.recipe }.values.toList(); val rnd = Random(20261120)
        val rates = ArrayList<Double>(); val sureShare = ArrayList<Double>()
        repeat(10_000) {
            var sure = 0; var wrong = 0; var n = 0
            repeat(byRecipe.size) { val g = byRecipe[rnd.nextInt(byRecipe.size)]; n += g.size; g.forEach { o -> if (o.kind == "SURE_OK") sure++ else if (o.kind == "SURE_WRONG") { sure++; wrong++ } } }
            if (sure > 0) rates += wrong.toDouble() / sure; sureShare += sure.toDouble() / n
        }
        rates.sort()
        println("ZBIÓR KONTROLNY 2 (zamrożony; 310 wierszy z 22 przepisów; pomiar JEDNORAZOWY), parametry ${MatchParams()}:")
        println("  RAZEM: ${block(null)}")
        println("  PL: ${block("PL")}")
        println("  EN: ${block("EN")}")
        println("  bootstrap po przepisach (10 000): błędne wśród pewnych 95% przedział [${pct(rates[(rates.size * 0.025).toInt()])}–${pct(rates[(rates.size * 0.975).toInt()])}], mediana ${pct(rates[rates.size / 2])}")
        outs.filter { it.kind == "SURE_WRONG" }.forEach { println("BŁĄD AUTO: ${it.r.lang} '${it.r.phrase}' (${it.r.recipe}) → ${it.detail}") }
        outs.filter { it.kind == "CHOOSE_MISS" }.forEach { println("DO WYBORU BEZ TRAFIENIA: ${it.r.lang} '${it.r.phrase}' → ${it.detail}") }
        outs.filter { it.kind == "UNK_MISS" }.forEach { println("NIEZNANE: ${it.r.lang} '${it.r.phrase}'") }
    }
}
