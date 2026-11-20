package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaAsset
import java.io.File

/** Wspólne dane testowe: prawdziwy asset USDA i słownik z `src/main/assets`. */
object UsdaTestData {
    val foods by lazy { UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) }
    val dict by lazy { IngredientDict.parse(File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).asSequence()) }
    val refs by lazy {
        fun r(n: String, src: String) = RefFoodAsset.parse(File("src/main/assets/$n").readLines(Charsets.UTF_8).asSequence(), src)
        r("matvare_foods.tsv", com.bioos.domain.products.ProductSource.MATVARE) + r("ciqual_foods.tsv", com.bioos.domain.products.ProductSource.CIQUAL)
    }
    /** Indeks jak w aplikacji: katalog + grupy „do wyboru” + jawne wpisy domyślne i przyprawy ze słownika. */
    fun index(rec: IngredientRecognizer) = rec.index(catalog(), chooseGroups(), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict))
    fun catalog(): List<ProductData> = IngredientDict.catalog(foods, dict, refs = refs)
    fun chooseGroups(): Map<String, List<Long>> = IngredientDict.chooseGroups(dict)
}
