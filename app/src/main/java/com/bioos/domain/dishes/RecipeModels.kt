package com.bioos.domain.dishes

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Składnik PRZEPISU: miara z przepisu („2 łyżki słonecznika”) + gramatura z danych w nawiasie („≈ 20 g”; „!” przy szacunku) + odwołanie do produktu.
 * [grams] = 0 gdy gramatury nie znamy (pozycja „do uzupełnienia”). Dania mają tylko gramy, ml i porcje — miary żyją wyłącznie w przepisach.
 */
data class RecipeIngredient(
    val productId: Long?,
    val name: String,
    val grams: Double,
    val measure: String? = null,
    /** Gramy z szacunku (miara domowa bez wagi w danych, zakres, „szczypta”): oznaczane „!”. */
    val estimated: Boolean = false,
    val optional: Boolean = false,
    /** Opcjonalny składnik wliczany do sum / do dania (przełącznik); zwykły składnik = true. */
    val included: Boolean = true,
    /** Rola dodatkowej pozycji („do podsypania”). */
    val role: String? = null,
    /** Fragment tekstu źródłowego, z którego pochodzi składnik. */
    val source: String? = null
) {
    val active: Boolean get() = !optional || included
    fun ref() = IngredientRef(productId, name, grams)

    /** „2 łyżki słonecznika (≈ 20 g)”, „250 g twarogu”, bez miary: „Twaróg 250 g”; „!” przy szacunku, „bez gramatury” gdy nieznana. */
    fun display(): String {
        val g = if (grams > 0.0) "${fmt(grams)} g" else null
        val label = measure?.takeIf { it.isNotBlank() }
        val core = when {
            label != null && g != null -> if (isPlainGrams(label)) label else "$label (≈ $g)"
            label != null -> "$label (brak gramatury)"
            g != null -> "$name $g"
            else -> "$name (brak gramatury)"
        }
        return core + (if (estimated) " !" else "") + (role?.let { " — $it" } ?: "") + (if (optional) " (opcjonalnie)" else "")
    }

    private fun isPlainGrams(m: String) = Regex("""^\s*[\d.,/\s-]+\s*(g|gram\w*|dag|kg)\b.*""", RegexOption.IGNORE_CASE).matches(m)

    private fun fmt(v: Double) = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
}

/** Zapis składników przepisu w `recipes.ingredientsJson` — rozszerzenie formatu dań (`productId`, `name`, `grams`), więc dania z krokami kopiują się bez zmian. */
object RecipeIngredientsJson {
    fun encode(list: List<RecipeIngredient>): String = JSONArray().also { arr ->
        list.forEach { r ->
            arr.put(JSONObject().put("productId", r.productId ?: JSONObject.NULL).put("name", r.name).put("grams", r.grams).apply {
                r.measure?.let { put("measure", it) }
                if (r.estimated) put("est", true)
                if (r.optional) put("opt", true)
                if (!r.included) put("inc", false)
                r.role?.let { put("role", it) }
                r.source?.let { put("src", it) }
            })
        }
    }.toString()

    fun decode(json: String?): List<RecipeIngredient> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                RecipeIngredient(
                    productId = if (o.isNull("productId")) null else o.getLong("productId"),
                    name = o.getString("name"), grams = o.optDouble("grams", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    measure = o.optString("measure").takeIf { it.isNotEmpty() }, estimated = o.optBoolean("est", false),
                    optional = o.optBoolean("opt", false), included = o.optBoolean("inc", true),
                    role = o.optString("role").takeIf { it.isNotEmpty() }, source = o.optString("src").takeIf { it.isNotEmpty() }
                )
            }
        }.getOrDefault(emptyList())
    }
}

object RecipeStatus { const val READY = "READY"; const val DRAFT = "DRAFT" }

/** Przepis do wyświetlenia na liście. [isDraft] = szkic importu (jeszcze nie zapisany przyciskiem „Zapisz”). */
data class RecipeCard(
    val id: Long, val name: String, val ingredients: List<RecipeIngredient>, val steps: List<String>, val prepMinutes: Int?, val tempC: Int?,
    val portions: Int?, val pieces: Int?, val sourceUrl: String?, val notes: String, val tags: List<String>, val origin: String,
    val favorite: Boolean, val lastUsedAtMs: Long?, val lastOpenedAtMs: Long?, val isDraft: Boolean, val updatedAtMs: Long
) {
    /** Do trybu gotowania i Kuchni: z produktem i gramaturą. */
    val hasIngredients: Boolean get() = ingredients.isNotEmpty()
    val yieldText: String? get() = when {
        pieces != null -> "$pieces szt."
        portions != null -> com.bioos.domain.format.PolishNumbers.portions(portions)
        else -> null
    }
}

/** Zapis przepisu (z formularza, importu albo Kuchni). */
data class RecipeWrite(
    val name: String, val ingredients: List<RecipeIngredient>, val steps: List<String>, val prepMinutes: Int? = null, val tempC: Int? = null,
    val portions: Int? = null, val pieces: Int? = null, val sourceUrl: String? = null, val notes: String = "", val tags: List<String> = emptyList(),
    val origin: String = DishOrigin.MANUAL, val status: String = RecipeStatus.READY
)

/** Wyszukiwanie i sortowanie listy przepisów (nazwa, tag, składnik; ulubione; ostatnio otwierane). */
object RecipeLibrary {
    fun apply(cards: List<RecipeCard>, query: String, favoritesOnly: Boolean): List<RecipeCard> {
        val q = com.bioos.domain.products.PolishText.fold(query.trim())
        return cards.filter { c ->
            (!favoritesOnly || c.favorite) && (q.isEmpty() ||
                com.bioos.domain.products.PolishText.fold(c.name).contains(q) || c.tags.any { com.bioos.domain.products.PolishText.fold(it).contains(q) } ||
                c.ingredients.any { com.bioos.domain.products.PolishText.fold(it.name).contains(q) })
        }.sortedWith(compareByDescending<RecipeCard> { it.isDraft }.thenByDescending { maxOf(it.lastOpenedAtMs ?: 0L, it.lastUsedAtMs ?: 0L, it.updatedAtMs) })
    }
}

/** Wynik „Zrobiłem”: z czego powstaje danie. Wystarczy jedna z wartości; waga w g albo objętość w ml (traktowana jak g, 1 g/ml), liczba sztuk/porcji. */
data class RecipeYield(val weightG: Double? = null, val volumeMl: Double? = null, val count: Int? = null) {
    fun validate(): String? = when {
        weightG == null && volumeMl == null && count == null -> "Podaj wagę (g), objętość (ml) albo liczbę sztuk/porcji."
        weightG != null && (!weightG.isFinite() || weightG <= 0.0) -> "Waga musi być większa od 0."
        volumeMl != null && (!volumeMl.isFinite() || volumeMl <= 0.0) -> "Objętość musi być większa od 0."
        count != null && count !in 1..200 -> "Liczba sztuk/porcji: od 1 do 200."
        else -> null
    }
    /** Waga gotowego dania w gramach: podana waga albo ml jako gramy (przybliżenie 1 g/ml). */
    val cookedWeightG: Double? get() = weightG ?: volumeMl
    val volumeApproximate: Boolean get() = weightG == null && volumeMl != null
}
