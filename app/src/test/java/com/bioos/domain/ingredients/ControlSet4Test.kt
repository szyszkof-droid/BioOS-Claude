package com.bioos.domain.ingredients

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Random
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * ZBIÓR KONTROLNY 4 (decyzja użytkownika 2026-11-23): 316 pozycji z 25 przepisów z 6 serwisów (PL: poprostupycha.com.pl, smakowitaekipa.pl, mojegotowanie.pl; EN: budgetbytes.com, bbcgoodfood.com, minimalistbaker.com),
 * PL 57%. Etykieta każdej pozycji = JAWNA LISTA DOPUSZCZONYCH ID ze wszystkich źródeł (USDA SR `U:`, Matvaretabellen `M:`, CIQUAL `C:`, OFF PL v3 `O:` (EAN), rekordy typowe `T:`), wygenerowana z klasy ZAMIERZONEGO składnika linii
 * PRZED pomiarem i bez patrzenia na predykcje (`zbior4\labels_*.py`). Fraza = wynik deterministycznego parsera importu z linku (`RecipeParser.ingredientsOf`), więc pomiar obejmuje CAŁY tor linia → fraza → rozpoznawacz.
 * Mierzony JEDEN RAZ (potem zbiór jest rozwojowy). Katalog: SR + Matvaretabellen + CIQUAL + OFF PL v3 (ze znacznikami jakości) + rekordy typowe, BEZ FNDDS/Foundation, wiring jak w aplikacji.
 */
class ControlSet4Test {
    companion object { const val FROZEN_SHA256 = "27a6bd16fe58a1c60cf5bc3c2af5142da5b67fa8514ac93375b57fa5176de6df" }

    private val file = File("src/test/resources/gold/control_set_4.tsv")
    /** BIOOS_LIVE_PHRASES=1: frazy liczone na żywo obecnym ekstraktorem (`RecipeParser.ingredientsOf`) zamiast zamrożonych z pliku; wynik do podkatalogu `live` (wynik zbioru 3 jest rozwojowy, nie nadpisuje oficjalnego). */
    private val live = TestLab.current.option("BIOOS_LIVE_PHRASES") == "1"
    private val outDir by lazy { TestLab.current.reports("control-4") }
    private fun livePhrase(line: String, frozen: String): String = RecipeParser.ingredientsOf(line).takeIf { it.size == 1 }?.first()?.name ?: frozen
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }

    private class Row(val n: Int, val recipe: String, val lang: String, val service: String, val line: String, val phrase: String, val cls: String, val expectedN: Int, val allowed: Set<String>)

    private val rows: List<Row> by lazy {
        file.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l ->
            val c = l.split('\t'); Row(c[0].toInt(), c[1], c[2], c[3], c[5], if (live) livePhrase(c[5], c[6]) else c[6], c[8], c[9].toInt(), c.getOrElse(10) { "" }.split('|').filter { it.isNotEmpty() }.toSet())
        }
    }

    private fun idOf(p: ProductData): String = when (p.source) {
        ProductSource.USDA -> "U:${p.id}"
        ProductSource.MATVARE -> { val x = p.id - 10_000_000_000L; "M:%02d.%03d".format(x / 1000, x % 1000) }
        ProductSource.CIQUAL -> "C:${p.id - 20_000_000_000L}"
        ProductSource.OFF -> "O:${p.barcode}"
        ProductSource.OFF_TYPICAL -> "T:${p.barcode?.removePrefix("typical:")}"
        else -> "?:${p.id}"
    }

    private fun wilson(k: Int, n: Int): String {
        if (n == 0) return "—"; val z = 1.96; val p = k.toDouble() / n; val d = 1 + z * z / n
        val c = (p + z * z / (2 * n)) / d; val h = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d
        return "%.1f%% [%.1f–%.1f%%]".format(100 * p, 100 * max(0.0, c - h), 100 * min(1.0, c + h))
    }

    @Test fun `zbior kontrolny 4 jest zamrozony`() {
        val bytes = file.readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("Zbiór kontrolny 4 zmieniony: aktualny skrót $hash (zmiany tylko przez gold/CHANGES.md)", FROZEN_SHA256, hash)
    }

    @Test fun `pomiar na zbiorze kontrolnym 4`() {
        val plFile = File("../tools/out/off_pl_v3.tsv.gz"); assumeTrue("brak bazy PL v3", plFile.exists())
        val pl = ArrayList<ProductData>(); GZIPInputStream(plFile.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> pl += p.toProductData() }) }
        val dict = UsdaTestData.dict
        val idx = IngredientRecognizer(morph).index(UsdaTestData.catalog() + pl, IngredientDict.chooseGroups(dict), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), UsdaTestData.typical)
        check(UsdaTestData.typical.records.isNotEmpty()) { "warstwa typowa musi być włączona (BIOOS_NO_TYPICAL nie ustawiać)" }

        data class Out(val r: Row, val kind: String, val detail: String, val sureId: String?)
        val outs = rows.map { r ->
            val noProduct = r.allowed.isEmpty()
            when (val d = idx.decide(r.phrase)) {
                is Decision.Sure -> { val id = idOf(d.product); if (!noProduct && id in r.allowed) Out(r, "SURE_OK", d.product.name, id) else Out(r, "SURE_WRONG", d.product.name + " [" + d.product.source + " " + id + "]", id) }
                is Decision.Choose -> if (noProduct) Out(r, "CHOOSE_NONE", d.options.joinToString { it.name }, null) else if (d.options.any { idOf(it) in r.allowed }) Out(r, "CHOOSE_HIT", d.options.joinToString { it.name }, null) else Out(r, "CHOOSE_MISS", d.options.joinToString { it.name }, null)
                Decision.Unknown -> if (noProduct) Out(r, "UNK_OK", "", null) else Out(r, "UNK_MISS", "", null)
            }
        }
        fun cnt(k: String, f: (Row) -> Boolean = { true }) = outs.count { it.kind == k && f(it.r) }
        val sb = StringBuilder()
        fun block(title: String, f: (Row) -> Boolean) {
            val n = outs.count { f(it.r) }; val ok = cnt("SURE_OK", f); val bad = cnt("SURE_WRONG", f); val sure = ok + bad
            val hit = cnt("CHOOSE_HIT", f); val miss = cnt("CHOOSE_MISS", f); val none = cnt("CHOOSE_NONE", f); val unk = cnt("UNK_OK", f) + cnt("UNK_MISS", f)
            sb.append("  $title: N=$n; pewne $sure (poprawne $ok, BŁĘDNE $bad = ${wilson(bad, sure)} wśród pewnych, ${wilson(bad, n)} wśród wszystkich); pewne poprawne ${wilson(ok, n)}; do wyboru z trafieniem $hit (${wilson(hit, n)}), bez trafienia $miss, przy braku produktu $none; nieznane $unk (${wilson(unk, n)}; z tego poprawnie nieznane ${cnt("UNK_OK", f)})\n")
        }
        sb.append("ZBIÓR KONTROLNY 4 (zamrożony, SHA-256 ${FROZEN_SHA256.take(8)}…; pomiar JEDNORAZOWY; katalog: SR + Matvaretabellen + CIQUAL + OFF PL v3 + typowe, bez FNDDS/Foundation)\n")
        block("RAZEM", { true }); block("PL", { it.lang == "PL" }); block("EN", { it.lang == "EN" })
        for (s in rows.map { it.service }.distinct()) block("  serwis $s", { it.service == s })
        val byRecipe = outs.groupBy { it.r.recipe }.values.toList(); val rnd = Random(20261124); val rates = ArrayList<Double>()
        repeat(10_000) { var sure = 0; var wrong = 0; repeat(byRecipe.size) { val g = byRecipe[rnd.nextInt(byRecipe.size)]; g.forEach { o -> if (o.kind == "SURE_OK") sure++ else if (o.kind == "SURE_WRONG") { sure++; wrong++ } } }; if (sure > 0) rates += wrong.toDouble() / sure }
        rates.sort(); sb.append("  błędne auto wśród pewnych, bootstrap po przepisach (${byRecipe.size}): %.1f%% [%.1f–%.1f%%]\n".format(100 * rates[rates.size / 2], 100 * rates[(rates.size * 0.025).toInt()], 100 * rates[(rates.size * 0.975).toInt()]))

        // KOMPLETNOŚĆ EKSTRAKCJI: linie → pozycje; artefakty w frazie (ceny, nawiasy, gwiazdki); pozycje o pustym/jednowyrazowym modyfikatorze; linie z >1 oczekiwanym składnikiem
        val lines = rows.map { it.recipe + "#" + it.line }.distinct().size
        val artifact = Regex("""[$)(*]|\bof\b|^\s*\d""", RegexOption.IGNORE_CASE)
        val artRows = outs.filter { artifact.containsMatchIn(it.r.phrase) }
        val incomplete = rows.filter { it.expectedN > 1 }
        sb.append("KOMPLETNOŚĆ EKSTRAKCJI (parser importu z linku, bez AI): linii ${lines} → pozycji ${rows.size}; linie z więcej niż jednym składnikiem, z których wyciągnięto mniej: ${incomplete.size} (wiersze ${incomplete.joinToString { it.n.toString() }}); frazy z artefaktami (cena, nawias, „of”, liczba na początku): ${artRows.size} (EN ${artRows.count { it.r.lang == "EN" }}, PL ${artRows.count { it.r.lang == "PL" }})\n")
        val cleanN = outs.size - artRows.size
        sb.append("  frazy czyste: pewne błędne ${outs.count { it.kind == "SURE_WRONG" && it !in artRows }}/${outs.count { (it.kind == "SURE_OK" || it.kind == "SURE_WRONG") && it !in artRows }}, nieznane ${outs.count { (it.kind == "UNK_MISS" || it.kind == "UNK_OK") && it !in artRows }}/$cleanN; frazy z artefaktami: pewne błędne ${artRows.count { it.kind == "SURE_WRONG" }}/${artRows.count { it.kind == "SURE_OK" || it.kind == "SURE_WRONG" }}, nieznane ${artRows.count { it.kind == "UNK_MISS" || it.kind == "UNK_OK" }}/${artRows.size}\n")
        val success = outs.count { it.kind == "SURE_OK" || it.kind == "CHOOSE_HIT" || it.kind == "UNK_OK" || it.kind == "CHOOSE_NONE" }
        sb.append("  wynik całego toru (pewne poprawne + do wyboru z trafieniem + poprawny brak): $success z ${outs.size} = ${wilson(success, outs.size)}\n")
        println(sb)
        outDir.mkdirs(); File(outDir, "wynik_zbior4.txt").writeNew(sb.toString(), Charsets.UTF_8)
        // spory: WSZYSTKIE pewne rozbieżności (do arkusza użytkownika; max 25 najpierw)
        val disputes = outs.filter { it.kind == "SURE_WRONG" }
        File(outDir, "spory_zbior4.tsv").writeNew("TAK/NIE (czy decyzja jest poprawna)\twiersz\tjezyk\tlinia\tfraza\tdecyzja\tklasa etykiety\n" + disputes.joinToString("\n") { "\t${it.r.n}\t${it.r.lang}\t${it.r.line.replace('\t', ' ')}\t${it.r.phrase}\t${it.detail}\t${it.r.cls}" } + "\n", Charsets.UTF_8)
        File(outDir, "wszystkie_decyzje_zbior4.tsv").writeNew("wiersz\tjezyk\tfraza\tklasa\twynik\tdecyzja\n" + outs.joinToString("\n") { "${it.r.n}\t${it.r.lang}\t${it.r.phrase}\t${it.r.cls}\t${it.kind}\t${it.detail}" } + "\n", Charsets.UTF_8)
    }
}
