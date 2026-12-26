package com.bioos.domain.products

/** Automatyczny wybór najlepszego trafienia (nazwa + marka) bez pytania; pytamy tylko, gdy wynik jest niejednoznaczny. */
sealed class Pick {
    data class One(val product: ProductData) : Pick()
    /** Co najmniej dwa różne produkty dopasowane identycznie dobrze — dopiero wtedy pytamy użytkownika. */
    data class Ambiguous(val candidates: List<ProductData>) : Pick()
    object None : Pick()
}

object AutoPick {
    /** Różnica ocen, od której zwycięzca jest wyraźny. */
    const val CLEAR_MARGIN = 0.02
    const val MAX_CANDIDATES = 5

    /**
     * [candidates] w kolejności źródła (np. produkty z Polski najpierw). Ocena = [ProductSearch] względem zapytania (nazwa + marka); przy remisie rozstrzyga
     * kolejność źródła, więc remis dotyczy tylko produktów o IDENTYCZNEJ ocenie i różnych nazwach (albo markach) — wtedy [Pick.Ambiguous].
     */
    fun best(query: String, candidates0: List<ProductData>, medianOfSameName: Boolean = false, allowStateMatch: Boolean = false): Pick {
        if (candidates0.isEmpty()) return Pick.None
        // złożone danie z bazy społeczności nie odpowiada frazie z jednym składnikiem („jajka pieczone” ≠ „Pieczony bekon, sałata, jajko”): odpada, drabina idzie dalej (internet, szacunek AI z „!”)
        val candidates = candidates0.filter { ProductSearch.compatible(query, it) }
        if (candidates.isEmpty()) return Pick.None
        // kwalifikatory zapytania (stan, tłuszcz %): kandydat bez pasującego wariantu nie jest „najlepszy” — wynik None pozwala drabinie iść do następnego źródła
        val qual = Qualifiers.parse(query)
        // zapytanie BEZ stanu („jajko”, „ryż”): wersje przetworzone (smażone, ugotowane…) przegrywają z surową/bez stanu, jeśli taka jest wśród kandydatów
        val ranked = ProductSearch.search(query, candidates, limit = candidates.size)
            .filter { qual.isEmpty || Qualifiers.satisfies(qual, it.product) }
        val eligible = ranked.filter { ProductSearch.identifies(query, it.product) }.ifEmpty {
            // Tylko dla Kuchni. Krótsza nazwa ze stanem musi być aliasem tej samej
            // reguły słownika. Sam zgodny stan nie pozwala zgubić odmiany lub marki.
            if (!allowStateMatch || qual.state == null) emptyList()
            else {
                val words = PolishText.tokens(query)
                val aliases = UsdaNameMap.rules.filter { rule ->
                    (rule.aliases + rule.name).any { PolishText.tokens(it) == words }
                }.flatMap { it.aliases }.filter { Qualifiers.stateIn(it) == qual.state }.map(PolishText::tokens)
                ranked.filter { hit ->
                    val name = PolishText.tokens(hit.product.name)
                    aliases.any { alias ->
                        name.take(alias.size) == alias &&
                            (name.size == alias.size || Qualifiers.stateIn(name.drop(alias.size).joinToString(" ")) != null)
                    }
                }
            }
        }
        val hits = Qualifiers.typical(query, eligible) { it.product }
        if (hits.isEmpty()) return Pick.None
        val top = hits.first()
        // remis rozstrzyga kolejność źródła (np. produkty z Polski i najczęściej skanowane są pierwsze)
        val tied = hits.filter { top.score - it.score < CLEAR_MARGIN }.map { it.product }.sortedBy { c -> candidates.indexOfFirst { it === c } }
        if (tied.size == 1) return Pick.One(tied.first())
        // ta sama nazwa u różnych marek = ten sam rodzaj produktu → bierzemy pierwszy z kolejności źródła (oznaczony do sprawdzenia)
        val names = tied.map { PolishText.fold(it.name).replace(Regex("\\s+"), " ").trim() }.distinct()
        if (names.size == 1) {
            // import przepisu: ten sam produkt generyczny z internetu/bazy społeczności u wielu marek (np. „Twaróg”) — wariant ze ŚRODKOWĄ kalorycznością zamiast arbitralnie pierwszego (czat: kolejność źródła)
            if (medianOfSameName && tied.size >= 2 && tied.all { it.source == ProductSource.OFF }) return Pick.One(com.bioos.domain.dishes.GenericVariants.middle(tied))
            return Pick.One(tied.first())
        }
        // marka podana w zapytaniu rozstrzyga
        val qTokens = PolishText.tokens(query).toSet()
        val byBrand = tied.filter { p -> p.brand?.let { b -> PolishText.tokens(b).any { it in qTokens } } == true }
        if (byBrand.size == 1) return Pick.One(byBrand.first())
        // warianty tego samego produktu: najbardziej typowy (bez light / z dodatkami / smakowych, chyba że wpisane); inaczej pytamy
        VariantRank.pickTypical(query, tied)?.let { return Pick.One(it) }
        return Pick.Ambiguous(tied.take(MAX_CANDIDATES))
    }
}
