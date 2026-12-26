package com.bioos.domain.ingredients

import com.bioos.TestLab
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaAsset
import java.io.File

/** Wspólne dane testowe: prawdziwy asset USDA i słownik z `src/main/assets`. */
object UsdaTestData {
    /** SR Legacy + (tylko pomiar) dodatkowe zasoby USDA z `BIOOS_EXTRA_USDA` (sciezki rozdzielone srednikiem; format jak usda_sr_legacy.tsv) — ocena FNDDS/Foundation przed decyzja o dolaczeniu. */
    val foods by lazy {
        UsdaAsset.parse(File("src/main/assets/usda_sr_legacy.tsv").readLines(Charsets.UTF_8).asSequence()) +
            (TestLab.current.option("BIOOS_EXTRA_USDA") ?: "").split(';').filter { it.isNotBlank() }.flatMap { UsdaAsset.parse(File(it).readLines(Charsets.UTF_8).asSequence()) }
    }
    val dict by lazy { IngredientDict.parse(File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).asSequence()) }
    val refs by lazy {
        fun r(n: String, src: String) = RefFoodAsset.parse(File("src/main/assets/$n").readLines(Charsets.UTF_8).asSequence(), src)
        r("matvare_foods.tsv", com.bioos.domain.products.ProductSource.MATVARE) + r("ciqual_foods.tsv", com.bioos.domain.products.ProductSource.CIQUAL)
    }
    /** Indeks jak w aplikacji: katalog + grupy „do wyboru” + jawne wpisy domyślne i przyprawy ze słownika. */
    /** Rekordy typowy produkt z OFF z assetu (jak w aplikacji); zmienna srodowiskowa BIOOS_NO_TYPICAL=1 wylacza warstwe (pomiar przed/po). */
    val typical: TypicalSet by lazy {
        if (TestLab.current.option("BIOOS_NO_TYPICAL") == "1") TypicalSet.EMPTY else TypicalOffAsset.parse(File("src/main/assets/typical_off.tsv").readLines(Charsets.UTF_8).asSequence())
    }
    fun index(rec: IngredientRecognizer) = rec.index(catalog(), chooseGroups(), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), typical)
    fun catalog(): List<ProductData> = IngredientDict.catalog(foods, dict, refs = refs)
    fun chooseGroups(): Map<String, List<Long>> = IngredientDict.chooseGroups(dict)
}
