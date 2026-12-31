package com.bioos.spike

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.dishes.RecipeParser
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * NARZĘDZIE zbioru kontrolnego 3 (nie test jakości): wyciąga frazy składników z linii przepisów TYM SAMYM deterministycznym parserem co import z linku (`RecipeParser.ingredientsOf`, bez AI i bez rozpoznawacza),
 * zapisuje je do `zbior3\set3_phrases.tsv` oraz raport kompletności ekstrakcji (linie → pozycje, ilości odczytane kodem). Wejście: `set3_lines.tsv` (poza repo; pomijany, gdy brak pliku).
 */
class Set3ExtractTest {
    /** BIOOS_SET=4: ten sam ekstraktor dla zbioru 4 (`zbior4\set4_lines.tsv` → `set4_phrases.tsv`). */
    private val set = TestLab.current.option("BIOOS_SET") ?: "3"
    private val dir by lazy { TestLab.current.input("zbior$set") }

    @Test fun `ekstrakcja fraz zbioru 3`() {
        val inp = File(dir, "set${set}_lines.tsv"); assumeTrue("brak set${set}_lines.tsv", inp.exists())
        val rows = inp.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { it.split('\t') }
        val out = StringBuilder("recipe\tlang\tservice\tline_no\tline\tphrase\talternatives\tgrams\tpieces\tmeasure\toptional\trole\n")
        var lines = 0; var items = 0; var noItem = 0; var withQty = 0; var blank = 0; var multi = 0
        val perLang = HashMap<String, IntArray>()           // lang -> [linie, pozycje, z ilością, bez pozycji]
        for (r in rows) {
            val recipe = r[0]; val lang = r[1]; val service = r[2]; val lineNo = r[4]; val line = r[5]
            lines++
            val ps = RecipeParser.ingredientsOf(line)
            val c = perLang.getOrPut(lang) { IntArray(4) }; c[0]++
            if (ps.isEmpty()) { noItem++; c[3]++ }
            if (ps.size > 1) multi++
            for (p in ps) {
                items++; c[1]++
                if (p.name.isBlank()) blank++
                val q = p.qty; val hasQty = p.grams != null || p.pieces != null || q.grams != null || q.ml != null || q.house != null || q.pieces != null || q.smallAmount || q.toTaste
                if (hasQty) { withQty++; c[2]++ }
                out.append("$recipe\t$lang\t$service\t$lineNo\t${line.replace('\t', ' ')}\t${p.name}\t${p.alternatives.joinToString("|")}\t${p.grams ?: ""}\t${p.pieces ?: ""}\t${p.qty.house?.let { h -> "${p.qty.houseCount ?: ""} $h" } ?: p.qty.ml?.let { m -> "$m ml" } ?: p.qty.grams?.let { g -> "$g g" } ?: ""}\t${p.optional}\t${p.role ?: ""}\n")
            }
        }
        File(TestLab.current.reports("set"), "set${set}_phrases.tsv").writeNew(out.toString(), Charsets.UTF_8)
        println("EKSTRAKCJA: linii $lines → pozycji $items (linii bez pozycji $noItem, linii dających > 1 pozycję $multi, puste nazwy $blank, pozycji z odczytaną ilością $withQty = ${"%.0f".format(100.0 * withQty / maxOf(1, items))}%)")
        for ((l, c) in perLang) println("  $l: linii ${c[0]}, pozycji ${c[1]}, z ilością ${c[2]}, linii bez pozycji ${c[3]}")
    }
}
