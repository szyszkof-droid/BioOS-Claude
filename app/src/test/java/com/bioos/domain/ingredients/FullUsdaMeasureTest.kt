package com.bioos.domain.ingredients

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaAsset
import com.bioos.domain.products.UsdaFood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Asset pełnego USDA SR Legacy (`usda_sr_legacy.tsv`): poprawność parsowania i wpływ na rozpoznawanie fraz angielskich (nazwa_en z modelu).
 * Metryki (pewne / do wyboru / nieznane) na zbiorze złotym są drukowane; bramki: 0 błędnych automatycznych przypisań w spójności opisów.
 */
class FullUsdaMeasureTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    val foods: List<UsdaFood> by lazy { UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) }

    private fun product(f: UsdaFood) = ProductData(f.fdcId, f.description, null, null, f.commonNames, Nutrients100(f.kcal, f.proteinG, f.fatG, f.carbsG), ProductSource.USDA, confirmed = true)

    private val goldEn: List<String> by lazy {
        File("src/test/resources/gold/gold_60.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.split('\t') }.filter { it[1] == "EN" }.map { it[0] }
    }

    @Test fun `asset ma cala baze i kompletne makro`() {
        assertEquals(7793, foods.size)
        assertTrue(foods.all { it.kcal >= 0 && it.proteinG >= 0 && it.fatG >= 0 && it.carbsG >= 0 })
        assertEquals(1012, foods.count { !it.generic })
        val egg = foods.first { it.description == "Egg, whole, raw, fresh" }
        assertEquals(143.0, egg.kcal, 0.5)
    }

    @Test fun `wplyw pelnego USDA na rozpoznawanie fraz angielskich`() {
        val rec = IngredientRecognizer(morph)
        val sets = listOf("wszystkie 7793" to foods, "bez nieogólnych (6781)" to foods.filter { it.generic })
        for ((label, set) in sets) {
            val idx = rec.index(set.map(::product))
            var sure = 0; var choose = 0; var unknown = 0
            for (p in goldEn) when (idx.decide(p)) { is Decision.Sure -> sure++; is Decision.Choose -> choose++; Decision.Unknown -> { unknown++; if (label.startsWith("wszystkie")) println("  nieznane: $p") } }
            var selfSure = 0; var selfWrong = 0
            for (f in set) { val d = idx.decide(f.description); if (d is Decision.Sure) { selfSure++; if (rec.typeKey(d.product.name) != rec.typeKey(f.description)) selfWrong++ } }
            println("USDA $label: złoty EN (${goldEn.size}): pewne $sure, do wyboru $choose, nieznane $unknown; spójność wszystkich opisów: pewne $selfSure z ${set.size}, błędne $selfWrong")
            assertEquals(0, selfWrong)
        }
    }
}
