package com.bioos.domain.kitchen

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductLadder
import com.bioos.domain.products.VariantRank

sealed class Resolution {
    data class Resolved(val product: ProductData) : Resolution()
    /** Kilka podobnie dobrych trafień — asystent PYTA, który produkt. */
    data class Ambiguous(val candidates: List<ProductData>) : Resolution()
    /** Brak w bazie — „nieznany”, bez zgadywania (podpowiedź: skan kodu albo etykieta). */
    object Unknown : Resolution()
    data class Excluded(val name: String, val exclusion: FoodExclusion) : Resolution()
}

/** Zamiana nazwy z rozmowy na produkt z bazy użytkownika, z filtrem wykluczeń z Profilu. */
object ProductResolver {
    /** Różnica ocen, od której zwycięzca jest „wyraźny” i nie pytamy. */
    const val CLEAR_WIN_MARGIN = 0.15
    const val MAX_CANDIDATES = 5

    fun resolve(query: String, products: List<ProductData>, exclusions: List<FoodExclusion>): Resolution {
        ExclusionFilter.matchName(query, exclusions)?.let { return Resolution.Excluded(query, it) }
        // Poziom z samymi podobnymi nazwami nie zasłania dokładnego dopasowania w następnym źródle.
        val hits = ProductLadder.searchLocal(query, products, limit = 8, forAutoPick = true)?.hits ?: return Resolution.Unknown
        val allowed = hits.filter { ExclusionFilter.matchProduct(it.product, exclusions) == null }
        if (allowed.isEmpty()) return Resolution.Excluded(hits.first().product.displayName, ExclusionFilter.matchProduct(hits.first().product, exclusions)!!)
        val top = allowed.first()
        if (allowed.size == 1 || top.score - allowed[1].score >= CLEAR_WIN_MARGIN) return Resolution.Resolved(top.product)
        val tied = allowed.filter { top.score - it.score < CLEAR_WIN_MARGIN }.map { it.product }
        // warianty tego samego produktu (np. serek wiejski naturalny / light / z dodatkami): najbardziej typowy wygrywa bez pytania
        VariantRank.pickTypical(query, tied)?.let { return Resolution.Resolved(it) }
        return Resolution.Ambiguous(tied.take(MAX_CANDIDATES))
    }
}
