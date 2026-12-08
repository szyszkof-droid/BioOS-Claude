package com.bioos.domain.products

/**
 * Pełny USDA FoodData Central SR Legacy (kwiecień 2018, domena publiczna) jako zwarty asset `usda_sr_legacy.tsv` zbudowany offline skryptem `tools/build_usda_asset.py`.
 * Telefon nie pobiera ani nie parsuje 36 MB CSV: czyta gotowy plik (ok. 1,2 MB). Puste pole = brak danych w pliku (NIE zero).
 */
data class UsdaFood(
    val fdcId: Long, val categoryId: Int, val category: String, val description: String, val commonNames: List<String>,
    val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double,
    val fiberG: Double?, val sodiumMg: Double?, val potassiumMg: Double?, val magnesiumMg: Double?, val zincMg: Double?, val seleniumMcg: Double?, val vitaminDIu: Double?,
    val calciumMg: Double?, val ironMg: Double?, val phosphorusMg: Double?, val vitaminCMg: Double?, val vitaminEMg: Double?, val folateDfeMcg: Double?, val b12Mcg: Double?,
    val cupG: Double?, val tbspG: Double?, val tspG: Double?, val portions: List<Pair<String, Double>>
) {
    /** Kategorie nieogólne (gotowe dania sieciowe, żywność dla niemowląt…): w wynikach ukryte domyślnie, nie usunięte; przełącznik „pokaż też”. */
    val generic: Boolean get() = category !in UsdaAsset.NON_GENERIC
}

object UsdaAsset {
    const val SOURCE = "USDA FoodData Central, SR Legacy (wydanie kwiecień 2018), domena publiczna (CC0 1.0)"
    /** Atrybucja sugerowana przez USDA (prośba, nie wymóg; strona fdc.nal.usda.gov deklaruje domenę publiczną i CC0 1.0) — pokazywana w „O aplikacji” i w nagłówku assetu. */
    const val ATTRIBUTION = "U.S. Department of Agriculture, Agricultural Research Service, Beltsville Human Nutrition Research Center, FoodData Central"
    val NON_GENERIC = setOf("Baby Foods", "Fast Foods", "Restaurant Foods", "American Indian/Alaska Native Foods", "Meals, Entrees, and Side Dishes")

    fun parse(lines: Sequence<String>): List<UsdaFood> = parseWithRows(lines).map { it.first }

    /** Jak [parse], ale z oryginalnym wierszem assetu przy każdej pozycji (do zapisu w tabeli referencyjnej `usda_food`). */
    fun parseWithRows(lines: Sequence<String>): List<Pair<UsdaFood, String>> {
        val cats = HashMap<Int, String>(); val out = ArrayList<Pair<UsdaFood, String>>()
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#cat\t")) { val c = line.split('\t'); c.getOrNull(1)?.toIntOrNull()?.let { id -> cats[id] = c.getOrElse(2) { "" } }; continue }
            if (line.startsWith("#")) continue
            parseRow(line, cats)?.let { out += it to line }
        }
        return out
    }

    /** Jeden wiersz assetu → pozycja; null, gdy wiersz jest niekompletny (brak kcal/białka/tłuszczu/węglowodanów — nie zgadujemy). [categories]: id → nazwa. */
    fun parseRow(line: String, categories: Map<Int, String>): UsdaFood? {
        val c = line.split('\t')
        if (c.size < 22) return null
        fun d(i: Int) = FastNumber.double(c.getOrNull(i))
        val kcal = d(4) ?: return null; val p = d(5) ?: return null; val f = d(6) ?: return null; val ch = d(7) ?: return null
        val household = (c.getOrNull(22) ?: "").split(';').mapNotNull { kv -> kv.split('=').takeIf { it.size == 2 }?.let { it[0] to FastNumber.double(it[1]) } }.toMap()
        val portions = (c.getOrNull(23) ?: "").split('|').mapNotNull { kv -> kv.split('=').takeIf { it.size == 2 }?.let { s -> FastNumber.double(s[1])?.let { s[0] to it } } }
        val cat = c[1].toIntOrNull() ?: 0
        return UsdaFood(
            fdcId = c[0].toLongOrNull() ?: return null, categoryId = cat, category = categories[cat] ?: "?", description = c[2], commonNames = c[3].split('|').filter { it.isNotBlank() },
            kcal = kcal, proteinG = p, fatG = f, carbsG = ch, fiberG = d(8), sodiumMg = d(9), potassiumMg = d(10), magnesiumMg = d(11), zincMg = d(12), seleniumMcg = d(13), vitaminDIu = d(14),
            calciumMg = d(15), ironMg = d(16), phosphorusMg = d(17), vitaminCMg = d(18), vitaminEMg = d(19), folateDfeMcg = d(20), b12Mcg = d(21),
            cupG = household["cup"], tbspG = household["tbsp"], tspG = household["tsp"], portions = portions
        )
    }
}
