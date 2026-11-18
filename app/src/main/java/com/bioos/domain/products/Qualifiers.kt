package com.bioos.domain.products

/** Stan produktu: surowy / ugotowany / na twardo / smażony / pieczony / grillowany. */
enum class CookState { RAW, COOKED, HARD_BOILED, FRIED, BAKED, GRILLED }

/**
 * Kwalifikatory zapytania: słowa stanu („ugotowane”, „na twardo”, „smażone”, „pieczone”, „surowe”) i zawartość tłuszczu („2%”).
 * Zapytanie z kwalifikatorem wymaga pasującego wariantu — gdy w danym źródle go nie ma, drabina idzie dalej (inne źródło), a dopiero na końcu pytamy o wersję zbliżoną.
 */
object Qualifiers {
    data class Query(val state: CookState?, val fatPercents: Set<String>) {
        val isEmpty: Boolean get() = state == null && fatPercents.isEmpty()
    }

    private fun words(text: String): List<String> = PolishText.fold(text).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** Stan wskazany w tekście (polskie i angielskie słowa z opisów USDA); najbardziej szczegółowy wygrywa: na twardo > smażone > pieczone > grillowane > ugotowane > surowe. */
    fun stateIn(text: String): CookState? {
        val folded = PolishText.fold(text)
        val w = words(text)
        fun any(vararg prefixes: String) = w.any { t -> prefixes.any { t.startsWith(it) } }
        return when {
            "na twardo" in folded || (w.contains("hard") && w.contains("boiled")) -> CookState.HARD_BOILED
            any("smaz", "sadzon", "fried") -> CookState.FRIED
            any("piecz", "roasted", "baked") -> CookState.BAKED
            any("grill", "broiled") -> CookState.GRILLED
            any("ugotow", "gotowan", "gotowany", "cooked", "boiled") -> CookState.COOKED
            any("surow", "raw") -> CookState.RAW
            else -> null
        }
    }

    fun parse(query: String): Query {
        val fat = Regex("(\\d+(?:[.,]\\d+)?)\\s*%").findAll(query).map { it.groupValues[1].replace(',', '.').removeSuffix(".0") }.toSet()
        return Query(stateIn(query), fat)
    }

    /** Stan produktu z nazwy i aliasów (opisy USDA po angielsku też są aliasami). null = nie podano. */
    fun stateOf(p: ProductData): CookState? = stateIn(p.name) ?: stateIn(p.aliases.joinToString(" "))

    private fun fatsOf(p: ProductData): Set<String> =
        Regex("(\\d+(?:[.,]\\d+)?)\\s*%").findAll(p.name).map { it.groupValues[1].replace(',', '.').removeSuffix(".0") }.toSet()

    /** Czy stan produktu spełnia stan z zapytania. „Ugotowane” przyjmuje też „na twardo”; „surowe” przyjmuje produkt bez podanego stanu. */
    fun stateMatches(want: CookState, have: CookState?): Boolean = when (want) {
        CookState.RAW -> have == null || have == CookState.RAW
        CookState.COOKED -> have == CookState.COOKED || have == CookState.HARD_BOILED
        CookState.HARD_BOILED -> have == CookState.HARD_BOILED || have == CookState.COOKED
        CookState.FRIED, CookState.BAKED, CookState.GRILLED -> have == want
    }

    /** Czy [p] spełnia wszystkie kwalifikatory [q] (stan, tłuszcz %). Puste zapytanie = każdy produkt. */
    fun satisfies(q: Query, p: ProductData): Boolean {
        if (q.isEmpty) return true
        q.state?.let { if (!stateMatches(it, stateOf(p))) return false }
        if (q.fatPercents.isNotEmpty() && fatsOf(p).none { it in q.fatPercents }) return false
        return true
    }
}
