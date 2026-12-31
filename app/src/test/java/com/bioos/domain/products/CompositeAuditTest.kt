package com.bioos.domain.products

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.ingredients.TestPlFile
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * NARZĘDZIE (nie asercje): audyt reguły [CompositeGuard] bez zmiany reguł. Uruchamiane przez `tools/composite_audit.py` (zmienna BIOOS_COMPOSITE_AUDIT = ścieżka pliku wynikowego).
 * (1) próbka 30 z `tools/lexicon/composite_sample30.tsv` (nazwa, marka, fraza) → odrzucony/przyjęty; (2) cała baza PL: ile produktów odrzuca reguła dla którejś jednowyrazowej frazy z ich nazwy.
 */
class CompositeAuditTest {
    @Test fun audit() {
        val outPath = TestLab.current.option("BIOOS_COMPOSITE_AUDIT")?.takeIf { it.isNotBlank() }
        assumeTrue("audyt uruchamia tools/composite_audit.py", outPath != null)
        val sb = StringBuilder()
        fun off(name: String, brand: String?) = ProductData(id = 1, name = name, brand = brand?.ifBlank { null }, barcode = "590", nutrients = Nutrients100(100.0, 5.0, 5.0, 5.0), source = ProductSource.OFF, confirmed = false)
        val sample = File("../tools/lexicon/composite_sample30.tsv").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { it.split('\t') }
        var rejected = 0
        val lines = sample.map { (n, b, q) ->
            val why = CompositeGuard.explain(q, off(n, b))
            if (why != null) rejected++
            (if (why != null) "ODRZUCONY «$n» (fraza „$q”) → $why" else "przyjęty   «$n» (fraza „$q”)")
        }
        sb.appendLine("PRÓBKA ${sample.size}: odrzucanych $rejected, przyjętych ${sample.size - rejected}")
        lines.forEach { sb.appendLine(it) }
        val f = TestPlFile.file()
        if (f.exists()) {
            val base = ArrayList<ProductData>()
            GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> base += p.toProductData() }) }
            var rej = 0
            for (p in base) {
                val words = PolishText.tokens(p.name).filter { it.length >= 3 }.distinct()
                if (words.any { CompositeGuard.isComposite(it, p) }) rej++
            }
            sb.appendLine("BAZA PL (${f.name}): ${base.size} produktów, odrzucanych dla którejś jednowyrazowej frazy z nazwy: $rej (${"%.1f".format(100.0 * rej / base.size)}%)")
        } else sb.appendLine("BAZA PL: brak pliku ${f.path}")
        File(outPath!!).writeNew(sb.toString(), Charsets.UTF_8)
    }
}
