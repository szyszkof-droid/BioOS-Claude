package com.bioos.domain.ingredients

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.Csv
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaNameMap
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * POMIAR (nie bramka jakości): wpływ pełnego USDA SR Legacy na rozpoznawanie. Działa tylko, gdy rozpakowane pliki USDA leżą poza repozytorium
 * (C:\Gry\BioOS-eval\usda-full\x\...); bez nich test jest pomijany. Nazwy w USDA są wyłącznie angielskie, więc pomiar dotyczy fraz angielskich ("nazwa_en" z modelu).
 */
class FullUsdaMeasureTest {
    private val dir = File("C:/Gry/BioOS-eval/usda-full/x/FoodData_Central_sr_legacy_food_csv_2018-04")
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val degraded = setOf("Baby Foods", "Fast Foods", "Restaurant Foods", "American Indian/Alaska Native Foods", "Meals, Entrees, and Side Dishes")

    private fun rows(name: String): List<Map<String, String>> {
        val lines = File(dir, name).readLines(Charsets.UTF_8)
        val head = Csv.parseLine(lines[0])
        return lines.drop(1).filter { it.isNotBlank() }.map { l -> Csv.parseLine(l).let { c -> head.indices.associate { head[it] to c.getOrElse(it) { "" } } } }
    }

    private fun full(): List<Pair<ProductData, String>> {
        val cat = rows("food_category.csv").associate { it["id"]!! to it["description"]!! }
        return rows("food.csv").map { r ->
            ProductData(0, r["description"]!!, null, null, emptyList(), Nutrients100(1.0, 0.0, 0.0, 0.0), ProductSource.USDA, confirmed = true) to (cat[r["food_category_id"]] ?: "?")
        }
    }

    private val goldEn: List<String> by lazy {
        File("src/test/resources/gold/gold_60.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.split('\t') }.filter { it[1] == "EN" }.map { it[0] }
    }

    @Test fun `pomiar pelnego USDA`() {
        assumeTrue("brak plików USDA poza repozytorium", File(dir, "food.csv").exists())
        val all = full()
        println("USDA PEŁNE: ${all.size} pozycji; do zdegradowania: ${all.count { it.second in degraded }} (${degraded.joinToString()})")
        val starter = UsdaNameMap.rules.map { r -> ProductData(0, r.description, null, null, listOf(r.name) + r.aliases, Nutrients100(1.0, 0.0, 0.0, 0.0), ProductSource.USDA, confirmed = true) }
        val rec = IngredientRecognizer(morph)
        for ((label, set) in listOf("startowe (102)" to starter, "pełne" to all.map { it.first }, "pełne bez zdegradowanych" to all.filter { it.second !in degraded }.map { it.first })) {
            val t0 = System.nanoTime(); val idx = rec.index(set); val tIdx = (System.nanoTime() - t0) / 1_000_000
            var sure = 0; var choose = 0; var unknown = 0
            val t1 = System.nanoTime()
            for (p in goldEn) when (idx.decide(p)) { is Decision.Sure -> sure++; is Decision.Choose -> choose++; Decision.Unknown -> unknown++ }
            val tQ = (System.nanoTime() - t1) / 1_000_000
            // spójność: opis jako fraza -> ten sam produkt?
            var self = 0; var selfSure = 0; var selfWrong = 0
            for (p in set.take(2000)) { self++; val d = idx.decide(p.name); if (d is Decision.Sure) { selfSure++; if (rec.typeKey(d.product.name) != rec.typeKey(p.name)) selfWrong++ } }
            println("  $label: indeks ${tIdx} ms; złoty EN (${goldEn.size}): pewne $sure, do wyboru $choose, nieznane $unknown (${tQ} ms); spójność opisów (2000): pewne $selfSure, błędne $selfWrong")
        }
    }
}
