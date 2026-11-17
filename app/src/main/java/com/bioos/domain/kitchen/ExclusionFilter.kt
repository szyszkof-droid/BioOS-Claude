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

    /** Pierwsze pasujące wykluczenie dla zbioru słów, albo null. */
    fun match(texts: List<String>, exclusions: List<FoodExclusion>): FoodExclusion? {
        if (exclusions.isEmpty()) return null
        val tokens = texts.flatMap { PolishText.tokens(it) }.distinct()
        if (tokens.isEmpty()) return null
        return exclusions.firstOrNull { ex ->
            val termTokens = PolishText.tokens(ex.term)
            termTokens.isNotEmpty() && termTokens.all { t -> tokens.any { c -> ProductSearch.tokenScore(t, c) >= MIN_SCORE } }
        }
    }

    fun matchProduct(p: ProductData, exclusions: List<FoodExclusion>): FoodExclusion? =
        match(listOf(p.name, p.brand.orEmpty()) + p.aliases, exclusions)

    fun matchName(name: String, exclusions: List<FoodExclusion>): FoodExclusion? = match(listOf(name), exclusions)

    fun message(name: String, ex: FoodExclusion): String =
        "„$name” jest na Twojej liście wykluczeń (${ex.kind}: ${ex.term}) — nie dodaję tego do szkicu."
}
