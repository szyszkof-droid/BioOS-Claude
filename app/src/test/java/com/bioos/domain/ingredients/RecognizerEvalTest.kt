package com.bioos.domain.ingredients

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaNameMap
import com.bioos.domain.products.UsdaSourceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Pomiar rozpoznawania składników na CAŁYCH danych: zbiór złoty (60 fraz zatwierdzonych przez użytkownika, 30 strojeniowych + 30 kontrolnych), test spójności na całej bazie PL (24 tys.) i USDA,
 * pary mylone, odmiany. Metryka: BŁĘDNE AUTOMATYCZNE PRZYPISANIE (Sure do produktu innego rodzaju). Progi: złoty < 1% (cel 0), pary mylone 0.
 */
class RecognizerEvalTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }

    private val usda: List<ProductData> by lazy {
        UsdaNameMap.rules.map { r -> ProductData(0, r.name, null, null, r.aliases, Nutrients100(1.0, 0.0, 0.0, 0.0), ProductSource.USDA, confirmed = true) }
    }
    private val plBase: List<ProductData> by lazy {
        val f = File("../tools/out/off_pl_v2.tsv.gz")
        if (!f.exists()) emptyList() else {
            val out = ArrayList<ProductData>()
            GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> out += p.toProductData() }) }
            out
        }
    }
    private val usdaFull: List<com.bioos.domain.products.UsdaFood> by lazy { com.bioos.domain.products.UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) }
    private val dict: List<DictEntry> by lazy { IngredientDict.parse(File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).asSequence()) }
    /** Kandydaci jak w aplikacji: pełne USDA (kategorie ogólne) z aliasami ze słownika + polska baza społeczności. */
    private val universe: List<ProductData> by lazy { IngredientDict.catalog(usdaFull, dict, refs = UsdaTestData.refs) + plBase }

    private fun recognizer(p: MatchParams = MatchParams()) = IngredientRecognizer(morph, p) { UsdaSourceInfo.description(it)?.let { d -> listOf(d) }.orEmpty() }
    private val indexCache = HashMap<MatchParams, IngredientRecognizer.Index>()
    private val recCache = HashMap<MatchParams, IngredientRecognizer>()
    private fun index(p: MatchParams): IngredientRecognizer.Index = indexCache.getOrPut(p) { recCache.getOrPut(p) { recognizer(p) }.index(universe, IngredientDict.chooseGroups(dict)) }

    private fun allNames(p: ProductData) = " " + PolishText.fold((listOf(p.name) + p.aliases + listOfNotNull(UsdaSourceInfo.description(p))).joinToString(" | ")) + " "

    // ---------- zbiór złoty ----------
    private class Gold(val phrase: String, val lang: String, val must: List<List<String>>, val forbid: List<String>)

    private val gold: List<Gold> by lazy {
        File("src/test/resources/gold/gold_60.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { l ->
            val c = l.split('\t')
            Gold(c[0], c[1], c[2].split('|').map { alt -> alt.split('+').map { PolishText.fold(it) } }, c.getOrElse(3) { "" }.split('|').filter { it.isNotBlank() }.map { PolishText.fold(it) })
        }
    }

    private fun goldWrong(g: Gold, d: Decision): Boolean {
        if (d !is Decision.Sure) return false
        val names = allNames(d.product)
        val okMust = g.must.any { alt -> alt.all { it in names } }
        val ownNames = " " + PolishText.fold(d.product.name + " | " + (UsdaSourceInfo.description(d.product) ?: "")) + " "   // zakazy: tylko nazwa i opis pozycji, nie aliasy (rejestr zmian: gold/CHANGES.md)
        val bad = g.forbid.any { it in ownNames }
        return !okMust || bad
    }

    private class Tally(var sure: Int = 0, var wrong: Int = 0, var choose: Int = 0, var unknown: Int = 0) {
        val total get() = sure + choose + unknown
        override fun toString() = "pewne $sure (błędne $wrong), do wyboru $choose, nieznane $unknown z $total"
    }

    private fun evalGold(p: MatchParams, split: Int?): Tally {
        val t = Tally(); val idx = index(p)
        gold.forEachIndexed { i, g ->
            if (split != null && i % 2 != split) return@forEachIndexed
            when (val d = idx.decide(g.phrase)) {
                is Decision.Sure -> { t.sure++; if (goldWrong(g, d)) { t.wrong++; println("ZŁOTY BŁĄD: '${g.phrase}' → ${d.product.name} (${d.product.source})") } }
                is Decision.Choose -> t.choose++
                Decision.Unknown -> t.unknown++
            }
        }
        return t
    }

    /** Nazwa jako fraza: przecinki rozdzielające człony → spacje, przecinek dziesiętny → kropka (zapytanie przed przecinkiem jest obcinane jako „opis”). */
    private fun san(n: String) = n.replace(Regex("""(?<=\d),(?=\d)"""), ".").replace(Regex("""[,;]\s*"""), " ")
    private fun sameKind(rec: IngredientRecognizer, p: ProductData, key: String) =
        (listOf(p.name) + p.aliases + listOfNotNull(UsdaSourceInfo.description(p))).any { rec.typeKey(san(it)) == key }

    // ---------- spójność na całej bazie: nazwa produktu jako fraza ----------
    private fun evalBase(p: MatchParams, products: List<ProductData>, split: Int?, perturb: (String, Int) -> String = { n, _ -> n }): Tally {
        val rec = recCache.getOrPut(p) { recognizer(p) }; val idx = index(p); val t = Tally()
        for ((i, prod) in products.withIndex()) {
            val h = prod.name.hashCode().let { if (it < 0) -it else it }
            if (split != null && h % 2 != split) continue
            val q = perturb(san(prod.name), i)
            val key = rec.typeKey(san(prod.name))
            when (val d = idx.decide(q)) {
                is Decision.Sure -> { t.sure++; if (!sameKind(rec, d.product, key)) { t.wrong++; if (t.wrong <= 8) println("BAZA BŁĄD: '$q' → ${d.product.name} (oczekiwano rodzaju $key)") } }
                is Decision.Choose -> t.choose++
                Decision.Unknown -> t.unknown++
            }
        }
        return t
    }

    @Test fun `kalibracja progow na czesci strojeniowej i wynik na kontrolnej`() {
        assumeTrue("brak bazy PL", plBase.isNotEmpty())
        val grid = listOf(0, 1, 2).flatMap { es -> listOf(0, 1, 2).map { ad -> MatchParams(maxExtrasSure = es, ambiguityDelta = ad) } }
        println("KALIBRACJA (część STROJENIOWA: złoty 30 fraz + połowa produktów bazy PL i USDA jako frazy):")
        var chosen: MatchParams? = null; var chosenWrong = Int.MAX_VALUE; var chosenRate = 2.0
        for (p in grid) {
            val g = evalGold(p, 0); val b = evalBase(p, universe, 0)
            val wrong = g.wrong + b.wrong; val auto = g.sure + b.sure; val rate = if (auto == 0) 0.0 else wrong.toDouble() / auto
            println("  extrasSure=${p.maxExtrasSure} delta=${p.ambiguityDelta}: złoty[$g] baza[$b] błędne auto: ${"%.3f".format(100 * rate)}%")
            val usable = g.wrong == 0 && rate < 0.01
            val cost = (g.choose + g.unknown + b.choose + b.unknown).toDouble() / (g.total + b.total)
            if (usable && (wrong < chosenWrong || wrong == chosenWrong && cost < chosenRate)) { chosen = p; chosenWrong = wrong; chosenRate = cost }
        }
        println("WYBRANE (najpierw min. błędnych auto, potem min. „do wyboru/nieznane”; wymóg: < 1% i 0 w złotym strojeniowym): $chosen")
        val c = chosen ?: MatchParams()
        val gc = evalGold(c, 1); val bc = evalBase(c, universe, 1)
        println("WYNIK NA CZĘŚCI KONTROLNEJ: złoty[$gc] baza[$bc]")
        assertTrue("złoty kontrolny: błędne auto ${gc.wrong}", gc.wrong == 0)
        assertTrue("baza kontrolna: błędne auto ${bc.wrong} z ${bc.sure}", bc.sure == 0 || bc.wrong.toDouble() / bc.sure < 0.01)
    }

    @Test fun `domyslne parametry - zloty zbior w calosci i usda`() {
        val p = MatchParams()
        val g = evalGold(p, null)
        println("ZŁOTY (60) przy domyślnych parametrach: $g")
        assertTrue("złoty: błędne auto ${g.wrong}", g.wrong == 0)
        val u = evalBase(p, usda, null)
        println("USDA jako frazy: $u")
        assertEquals(0, u.wrong)
    }

    @Test fun `odmiany nazw produktow USDA nie zmieniaja rodzaju`() {
        val rec = recognizer(); val idx = index(MatchParams())
        var wrong = 0; var tested = 0
        for (p in usda) {
            val tokens = p.name.split(' ')
            val first = tokens.firstOrNull() ?: continue
            val forms = morph.forms(morph.lemmaKey(first)).filter { it.length >= 3 }.take(6)
            for (f in forms) {
                val q = (listOf(f) + tokens.drop(1)).joinToString(" ")
                val d = idx.decide(q); tested++
                if (d is Decision.Sure && !sameKind(rec, d.product, rec.typeKey(san(p.name)))) { wrong++; println("ODMIANA BŁĄD: '$q' → ${d.product.name}") }
            }
        }
        println("odmiany: $tested fraz, błędne auto $wrong")
        assertEquals(0, wrong)
    }

    // ---------- pary mylone (generowane ze skanu baz) ----------
    @Test fun `pary mylone - fraza nie zwraca pewnie produktu innego rzeczownika`() {
        assumeTrue("brak bazy PL", plBase.isNotEmpty())
        val rec = recognizer(); val idx = index(MatchParams())
        // rzeczowniki główne z nazw produktów
        val heads = universe.mapNotNull { p -> rec.normalize(p.name, false).firstOrNull { morph.isNoun(it) == true } }.groupingBy { it }.eachCount().filter { it.value >= 3 && it.key.length >= 4 }.keys.sorted()
        fun lev(a: String, b: String): Int = com.bioos.domain.products.PolishText.levenshtein(a, b)
        var pairs = 0; var violations = 0
        val synonymOf = mapOf("jaje" to "jajko", "marchewka" to "marchew")   // synonimy sprawdzone ręcznie: to ten sam produkt, więc przypisanie jest poprawne
        val byPrefix = heads.groupBy { it.take(3) }
        for (a in heads) for (b in byPrefix[a.take(3)].orEmpty()) {
            if (a >= b || lev(a, b) > 2) continue
            pairs++
            for ((x, y) in listOf(a to b, b to a)) {
                val d = idx.decide(x)
                if (d is Decision.Sure) {
                    val toks = (listOf(d.product.name) + d.product.aliases).flatMap { rec.normalize(it, false) }
                    if (x !in toks && synonymOf[x]?.let { s -> PolishText.fold(d.product.name).contains(s) } != true) { violations++; println("PARA MYLONA: '$x' → ${d.product.name} (pomylone z '$y')") }
                }
            }
        }
        println("pary mylone: $pairs par rzeczowników, naruszeń $violations")
        assertTrue("pary mylone: $pairs", pairs > 50)
        assertEquals(0, violations)
    }

    @Test fun `przypadki z testu 6 przepisow nie sa przypisywane blednie`() {
        val idx = index(MatchParams())
        val known = listOf("masła" to listOf("masala", "gram"), "chuck roast" to listOf("karkowka", "pork"), "black beans" to listOf("tunczyk"), "allspice" to listOf("chilli", "papryka"),
            "cilantro leaves" to listOf("sledz"), "pico de gallo" to listOf("chips"), "żółta cebula" to listOf("zoltko"), "olej roślinny" to listOf("szprot", "sardynk"), "chili w proszku" to listOf("groszek"))
        for ((q, bad) in known) { val d = idx.decide(q); if (d is Decision.Sure) { val n = " " + PolishText.fold(d.product.name + " | " + (UsdaSourceInfo.description(d.product) ?: "")) + " "; assertTrue("$q → ${d.product.name}", bad.none { it in n }) } }
    }
}
