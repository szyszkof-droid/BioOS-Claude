package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaAsset
import java.io.File

/** Wspólne dane testowe: prawdziwy asset USDA i słownik z `src/main/assets`. */
object UsdaTestData {
    val foods by lazy { UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) }
    val dict by lazy { IngredientDict.parse(File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).asSequence()) }
    fun catalog(): List<ProductData> = IngredientDict.catalog(foods, dict)
    fun chooseGroups(): Map<String, List<Long>> = IngredientDict.chooseGroups(dict)
}
