package com.bioos.domain.products

/**
 * Dopasowanie MARKI z zapytania do marki produktu (tolerancja na odmianę, literówki, podwójne litery oraz łączenie/rozdzielanie słów:
 * „deco moreno” ↔ „DecoMorreno”). Ocena dopasowania w drabinie: marka > nazwa > źródło — gdy w zapytaniu jest marka,
 * produkt z tą marką (np. z bazy PL) wygrywa z ogólnym produktem bez marki (np. z bazy startowej USDA).
 */
object BrandMatch {
    private const val MIN_SCORE = 0.8

    fun matches(query: String, p: ProductData): Boolean {
        val brandTokens = PolishText.tokens(p.brand.orEmpty())
        if (brandTokens.isEmpty()) return false
        val q = PolishText.tokens(query)
        val qAll = q + q.zipWithNext { a, b -> a + b }
        val joinedBrand = brandTokens.joinToString("")
        return brandTokens.all { b -> qAll.any { it.length >= 3 && ProductSearch.tokenScore(it, b) >= MIN_SCORE } } ||
            qAll.any { it.length >= 3 && ProductSearch.tokenScore(it, joinedBrand) >= MIN_SCORE }
    }
}
