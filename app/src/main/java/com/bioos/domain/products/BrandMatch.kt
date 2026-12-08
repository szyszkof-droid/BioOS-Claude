package com.bioos.domain.products

/**
 * Dopasowanie MARKI z zapytania do marki produktu (tolerancja na odmianę, literówki, podwójne litery oraz łączenie/rozdzielanie słów:
 * „deco moreno” ↔ „DecoMorreno”). Ocena dopasowania w drabinie: marka > nazwa > źródło — gdy w zapytaniu jest marka,
 * produkt z tą marką (np. z bazy PL) wygrywa z ogólnym produktem bez marki (np. z bazy startowej USDA).
 */
object BrandMatch {
    private const val MIN_SCORE = 0.8

    private fun canonJoin(text: String) = PolishText.tokens(text).joinToString("") { PolishText.collapseDoubles(it) }

    /** Tekst to WYŁĄCZNIE marka produktu [p] (np. „piątnica”, „deco moreno” ↔ „DecoMorreno”) — bez żadnych innych słów. */
    fun isExactBrand(text: String, p: ProductData): Boolean {
        val b = canonJoin(p.brand.orEmpty()); val t = canonJoin(text)
        if (b.length < 3 || t.isEmpty()) return false
        return b == t || ProductSearch.tokenScore(t, b) >= 0.9
    }

    /** Tekst należy do „rodziny” marki produktu: wszystkie słowa tekstu są słowami marki („Społem” ↔ „Społem Kielce”, „Społem”). Do list „produkty marki X”. */
    fun inBrandFamily(text: String, p: ProductData): Boolean {
        val brand = PolishText.tokens(p.brand.orEmpty()); val t = PolishText.tokens(text)
        if (brand.isEmpty() || t.isEmpty()) return false
        return t.all { w -> w.length >= 3 && brand.any { ProductSearch.tokenScore(w, it) >= MIN_SCORE } } || isExactBrand(text, p)
    }

    /**
     * Jak [matches], ale słowa zapytania, które są słowami nazwy już znalezionych produktów ([explainedBy], np. „słonecznika” z „Pestki słonecznika”), nie mogą
     * „być marką” (inaczej „słonecznika” pasuje rozmytym dopasowaniem do marki „Słoneczny ogród” i składnik zamienia się w paprykę konserwową).
     */
    fun matchesBeyond(query: String, p: ProductData, explainedBy: List<ProductData>): Boolean {
        val known = explainedBy.flatMap { PolishText.tokens(it.name) + it.aliases.flatMap { a -> PolishText.tokens(a) } }.toSet()
        val rest = PolishText.tokens(query).filter { t -> known.none { k -> k == t || ProductSearch.tokenScore(t, k) >= 0.9 } }
        if (rest.isEmpty()) return false
        return matches(rest.joinToString(" "), p)
    }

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
