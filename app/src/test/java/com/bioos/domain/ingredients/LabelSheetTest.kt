package com.bioos.domain.ingredients

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaSourceInfo
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import java.util.zip.GZIPInputStream

/**
 * Generator ARKUSZA ETYKIET do niezależnej oceny przez użytkownika (TSV, bez wyrażeń regularnych): wszystkie „błędne auto” obu zbiorów, 40 losowych „pewnych poprawnych” i 15 „nieznanych”
 * (sprawdzenie etykiet „brak produktu”). Zawsze tworzy nowy plik w katalogu raportów.
 * Wynik arkusza wyznacza skorygowany wskaźnik — do tego czasu NIE raportujemy żadnego skorygowanego wyniku jako ustalonego.
 */
class LabelSheetTest {
    companion object { const val SEED = 20261121L }
    private val OUT by lazy { File(TestLab.current.reports("labels"), "arkusz_etykiet.tsv") }

    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val plBase: List<ProductData> by lazy {
        val f = com.bioos.domain.ingredients.TestPlFile.file()
        if (!f.exists()) emptyList() else { val out = ArrayList<ProductData>(); GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> out += p.toProductData() }) }; out }
    }

    private class Row(val set: String, val nr: Int, val recipe: String, val phrase: String, val mustRaw: String, val forbidRaw: String, val wholeWord: Boolean) {
        val must: List<List<String>>? = mustRaw.trim().takeIf { it != "-" }?.split('|')?.map { alt -> alt.split('+').map { PolishText.fold(it) } }
        val forbidWords: List<String> = forbidRaw.split('|').map { PolishText.fold(it).trim() }.filter { it.isNotEmpty() }
        private val forbidRegex = forbidWords.map { Regex("(?<![a-z0-9])" + Regex.escape(it) + "(?![a-z0-9])") }
        fun expectedPlain(): String = if (must == null) "BRAK PRODUKTU w bazach (każde automatyczne przypisanie = błąd)"
            else "dopuszczone, jeśli nazwa/alias/opis zawiera: " + must.joinToString("  ALBO  ") { it.joinToString(" ORAZ ") } + (if (forbidWords.isEmpty()) "" else "; niedopuszczone (w nazwie/opisie): " + forbidWords.joinToString(", "))
        fun matches(p: ProductData, allNames: String, ownNames: String): Boolean {
            if (must == null) return false
            val ok = must.any { alt -> alt.all { it in allNames } }
            val bad = if (wholeWord) forbidRegex.any { it.containsMatchIn(ownNames) } else forbidWords.any { it in ownNames }
            return ok && !bad
        }
    }

    private fun load(file: String, set: String, whole: Boolean) = File("src/test/resources/gold/$file").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.mapIndexed { i, l ->
        val c = l.split('\t'); Row(set, i + 1, c[0], c[2], c[3], c.getOrElse(4) { "" }, whole)
    }
    private fun allNames(p: ProductData) = " " + PolishText.fold((listOf(p.name) + p.aliases + listOfNotNull(UsdaSourceInfo.description(p))).joinToString(" | ")) + " "
    private fun ownNames(p: ProductData) = " " + PolishText.fold(p.name + " | " + (UsdaSourceInfo.description(p) ?: "")) + " "
    private fun describe(p: ProductData) = (p.name + (p.brand?.let { " [$it]" } ?: "")).replace('\t', ' ') + " — " + "%.0f kcal/100 g".format(p.nutrients.kcal) + " (${p.source})"

    // 12 oficjalnych „błędów” zbioru 1 (pomiar z commitu 265c7c0, słownik sprzed poprawek): fraza | przepis → przypisany produkt (kcal z assetu USDA po nazwie)
    private val officialSet1 = listOf(
        Triple("twarogu", "pl05-pierogi-ruskie", "Cheese, cottage, creamed, with fruit"), Triple("ziemniaków", "pl05-pierogi-ruskie", "Potatoes, flesh and skin, raw"),
        Triple("ziemniaki", "pl06-salatka-jarzynowa", "Potatoes, flesh and skin, raw"), Triple("majonezu", "pl06-salatka-jarzynowa", "Salad dressing, mayonnaise, regular"),
        Triple("ziemniaki", "pl11-zapiekanka-pasterska", "Potatoes, flesh and skin, raw"), Triple("piersi z kurczaka", "pl13-curry-z-kurczaka", "Chicken, broilers or fryers, breast, meat and skin, raw"),
        Triple("cynamonu", "pl13-curry-z-kurczaka", "Spices, cinnamon, ground"), Triple("mleka kokosowego", "pl13-curry-z-kurczaka", "Nuts, coconut milk, canned (liquid expressed from grated meat and water)"),
        Triple("świeżej żurawiny", "pl16-tort-zimowy", "Cranberries, dried, sweetened (Includes foods for USDA's Food Distribution Program)"), Triple("cinnamon", "en3-banana-bread", "Spices, cinnamon, ground"),
        Triple("chicken breast", "en5-chicken-fried-rice", "Chicken, broiler or fryers, breast, skinless, boneless, meat only, raw"), Triple("bacon", "en5-chicken-fried-rice", "Pork, fresh, belly, raw")
    )

    @Test fun `arkusz etykiet`() {
        assumeTrue("brak katalogu arkusza", OUT.parentFile.isDirectory); assumeTrue("brak bazy PL", plBase.isNotEmpty())
        assumeTrue("arkusz już istnieje — nie nadpisujemy pliku, który użytkownik wypełnia (usuń go ręcznie, by wygenerować od nowa)", !OUT.exists())
        val dict = UsdaTestData.dict
        val idx = IngredientRecognizer(morph).index(IngredientDict.catalog(UsdaTestData.foods, dict, refs = UsdaTestData.refs) + plBase, IngredientDict.chooseGroups(dict))
        val kcalByName = UsdaTestData.foods.associate { it.description to it.kcal }
        val set1 = load("control_set.tsv", "zbiór 1", false); val set2 = load("control_set_2.tsv", "zbiór 2", true)
        class Rec(val r: Row, val d: Decision, val ok: Boolean)
        val recs2 = set2.map { r -> val d = idx.decide(r.phrase); Rec(r, d, d is Decision.Sure && r.matches(d.product, allNames(d.product), ownNames(d.product))) }
        val recs1 = set1.map { r -> val d = idx.decide(r.phrase); Rec(r, d, d is Decision.Sure && r.matches(d.product, allNames(d.product), ownNames(d.product))) }
        val wrong2 = recs2.filter { it.d is Decision.Sure && !it.ok }
        println("ARKUSZ: błędnych auto zbioru 2 przy aktualnym słowniku: ${wrong2.size} (oficjalnie przy pomiarze: 15)")

        val lines = ArrayList<String>()
        fun line(set: String, nr: Int, ctx: String, phrase: String, assigned: String, expected: String, tag: String) = lines.add(listOf(set, nr, ctx, phrase, assigned, expected, "", tag).joinToString("\t"))
        // 12 „błędnych” zbioru 1 (oficjalnych)
        for ((phrase, recipe, product) in officialSet1) {
            val row = set1.first { it.phrase == phrase && it.recipe == recipe }
            val kcal = kcalByName[product]?.let { "%.0f kcal/100 g".format(it) } ?: "kcal: patrz USDA"
            line("zbiór 1", row.nr, row.recipe, row.phrase, "$product — $kcal (USDA)", row.expectedPlain(), "błędne auto (oficjalne)")
        }
        // 15 „błędnych” zbioru 2
        for (x in wrong2) line("zbiór 2", x.r.nr, x.r.recipe, x.r.phrase, describe((x.d as Decision.Sure).product), x.r.expectedPlain(), "błędne auto (oficjalne)")
        // 40 losowych „pewnych poprawnych” z obu zbiorów (seed zapisany)
        val rnd = Random(SEED)
        val okPool = (recs1 + recs2).filter { it.d is Decision.Sure && it.ok }
        val ok40 = okPool.shuffled(rnd).take(40).sortedWith(compareBy({ it.r.set }, { it.r.nr }))
        for (x in ok40) line(x.r.set, x.r.nr, x.r.recipe, x.r.phrase, describe((x.d as Decision.Sure).product), x.r.expectedPlain(), "pewne poprawne (losowe, seed $SEED)")
        // 15 „nieznanych”: najpierw wszystkie z etykietą „brak produktu”, reszta losowo spośród pozostałych nieznanych
        val unk = (recs1 + recs2).filter { it.d === Decision.Unknown }
        val noProduct = unk.filter { it.r.must == null }
        val rest = unk.filter { it.r.must != null }.shuffled(Random(SEED + 1)).take(15 - noProduct.size.coerceAtMost(15))
        for (x in (noProduct.take(15) + rest).take(15)) line(x.r.set, x.r.nr, x.r.recipe, x.r.phrase, "(nieznane — brak przypisania)", x.r.expectedPlain(), if (x.r.must == null) "nieznane: etykieta „brak produktu”" else "nieznane: etykieta zakłada produkt")
        OUT.writeNew("zbiór\tnr wiersza\tkontekst (przepis)\tfraza\tprzypisany produkt (pełna nazwa, kcal)\tetykieta oczekiwana\tOCENA (OK/BŁĄD)\tuwagi / typ wiersza\n" + lines.joinToString("\n") + "\n", Charsets.UTF_8)
        println("ARKUSZ: ${lines.size} wierszy → $OUT (seed $SEED; pewnych poprawnych w puli: ${okPool.size}; nieznanych: ${unk.size}, z etykietą „brak produktu”: ${noProduct.size})")
    }
}
