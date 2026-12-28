package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch

/** Wykluczenie z Profilu: [kind] to „alergia” / „nie jem” / „nie lubię”; [term] — wpisane hasło. */
data class FoodExclusion(val kind: String, val term: String)

/**
 * Twarde filtry żywieniowe w KODZIE (przed i po modelu): produkt albo nazwa podana przez użytkownika/model, która pasuje do wykluczenia,
 * nie trafia do szkicu. Dopasowanie po słowach z tolerancją odmiany i literówki (np. „orzechy” ≈ „orzechowe”) — przy alergii wolimy
 * zablokować za dużo niż za mało.
 */
object ExclusionFilter {
    private const val MIN_SCORE = 0.7

    /** Wynik dotyczy podanego opisu, nie potwierdza bezpieczeństwa produktu. */
    sealed interface Assessment {
        data class Conflict(val rule: FoodExclusion) : Assessment
        data object Unknown : Assessment
        data object ListedIngredients : Assessment
    }

    // Sygnały językowe do ostrzegania. Brak trafienia nie potwierdza braku alergenu.
    private val dairy = listOf("mlek", "mlecz", "smietan", "jogurt", "kefir", "sery", "serek",
        "serk", "sera", "serem", "serwat", "twar", "skyr", "maslank", "kazein", "mozzarell")
    private val groups = mapOf(
        "gluten" to listOf("pszenn", "pszenic", "jeczmien", "zytn", "zyto", "orkisz", "bulgur", "kuskus", "semolin"),
        "nabial" to dairy, "mleko" to dairy, "laktoza" to dairy,
        "orzechy" to listOf("migd", "nerkowc", "pistac", "pekan", "makadam", "arachid", "fistasz"),
        "ryby" to listOf("losos", "dorsz", "pstrag", "sledz", "tuncz", "makrel", "halibut", "szprotk", "sardyn", "mintaj"),
        "soja" to listOf("soj", "tofu", "tempeh", "edamame"),
        "jajka" to listOf("jaj", "zoltko", "zoltk"),
        "mieso" to listOf("wieprz", "wolow", "kurcza", "indyk", "drobi", "szynk", "boczek", "boczk", "kielbas")
    )

    private fun group(token: String) = when (token) {
        "mleka", "mlekiem" -> "mleko"
        "glutenu" -> "gluten"
        "orzech", "orzechow" -> "orzechy"
        "ryba", "ryb" -> "ryby"
        "jajko", "jaja", "jajo" -> "jajka"
        "laktozy" -> "laktoza"
        else -> token
    }

    private fun signal(words: List<String>, terms: List<String>, expand: Boolean): Boolean {
        if (terms.isEmpty()) return false
        val key = terms.singleOrNull()?.let(::group)
        val roots = if (expand) groups[key].orEmpty() else emptyList()
        return terms.all { term ->
            words.indices.any { i ->
                val word = words[i]
                val claim = i > 0 && words[i - 1] in setOf("bez", "without")
                val lactoseFree = key == "laktoza" && words.drop(i + 1).take(2) == listOf("bez", "laktozy")
                !claim && !lactoseFree && (
                    word == term || roots.any { word.startsWith(it) } ||
                    (word == "ser" && roots == dairy) ||
                    (term.length >= 4 && word.length >= 3 && ProductSearch.tokenScore(term, word) >= MIN_SCORE) ||
                    (term.length <= 3 && PolishText.canon(term) == PolishText.canon(word))
                )
            }
        }
    }

    fun match(texts: List<String>, exclusions: List<FoodExclusion>): FoodExclusion? {
        if (exclusions.isEmpty()) return null
        val tokens = texts.map(PolishText::tokens)
        return exclusions.firstOrNull { ex ->
            val terms = PolishText.tokens(ex.term)
            val expand = ex.kind == "alergia" || terms.singleOrNull() !in setOf("mleko", "mleka")
            tokens.any { signal(it, terms, expand) }
        }
    }

    fun assess(title: String, ingredients: String?, exclusions: List<FoodExclusion>): Assessment {
        match(listOfNotNull(title, ingredients), exclusions)?.let { return Assessment.Conflict(it) }
        if (ingredients.isNullOrBlank() || PolishText.tokens(ingredients).isEmpty()) return Assessment.Unknown
        return Assessment.ListedIngredients
    }

    fun canSuggest(title: String, ingredients: String?, exclusions: List<FoodExclusion>) =
        exclusions.isEmpty() || assess(title, ingredients, exclusions) == Assessment.ListedIngredients

    fun warning(ex: FoodExclusion) =
        "Możliwy konflikt z profilem (${ex.kind} · ${ex.term}). Sprawdź skład na etykiecie."

    fun matchProduct(p: ProductData, exclusions: List<FoodExclusion>): FoodExclusion? =
        match(listOf(p.name, p.brand.orEmpty()) + p.aliases, exclusions)

    fun matchName(name: String, exclusions: List<FoodExclusion>): FoodExclusion? = match(listOf(name), exclusions)

    fun message(name: String, ex: FoodExclusion): String =
        "„$name” jest na Twojej liście wykluczeń (${ex.kind}: ${ex.term}) — nie dodaję tego do szkicu."
}
