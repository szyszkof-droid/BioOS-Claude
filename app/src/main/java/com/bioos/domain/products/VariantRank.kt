package com.bioos.domain.products

/**
 * Wybór najbardziej TYPOWEGO wariantu tego samego produktu (np. „Serek wiejski” Piątnica: naturalny, lekki, bez laktozy, z dodatkami, smakowe).
 * Zasada: bez dopisków typu light / z dodatkami / smakowe, chyba że użytkownik je wpisał (słowa z zapytania nie są „dopiskami”).
 * Klucz typowości: (dopiski-kwalifikatory, dodatkowe słowa inne niż „naturalny/klasyczny”, wszystkie dodatkowe słowa) — mniejszy = bardziej typowy.
 */
object VariantRank {
    private val QUALIFIER_WORDS = setOf(
        "light", "lekki", "lekka", "lekkie", "lite", "fit", "zero", "bez", "z", "ze", "o", "w", "smaku", "smakowy", "smakowa", "smakowe",
        "dodatkami", "dodatkiem", "protein", "high", "mini", "maxi", "xxl", "xl", "duzy", "duza", "pitny", "pitna", "bio", "eko", "organic", "vege", "vegan"
    )
    private val QUALIFIER_PREFIXES = listOf(
        "smak", "klarowan", "trusk", "malin", "wanil", "czekol", "brzoskw", "owoc", "ziol", "wysokobial", "niskotl", "odtluszcz", "obniz", "szczypior",
        "jablk", "jagod", "gruszk", "ananas", "poziomk", "kawow", "karmel", "miod", "orzech", "sezam", "cebul", "czosn", "pomidor", "papryk", "bananow", "tluszcz", "zawartosc", "proc", "suszon", "kandyzowan", "liofilizowan"
    )
    private val NATURAL_PREFIXES = listOf("natural", "klasyczn", "tradycyjn", "zwykl", "oryginaln", "original", "podstawow")

    fun isQualifier(token: String): Boolean = token in QUALIFIER_WORDS || QUALIFIER_PREFIXES.any { token.startsWith(it) }
    fun isUnrequestedClarifiedButter(query: List<String>, p: ProductData): Boolean =
        query.any { PolishText.canon(it) == "masl" } && query.none { it.startsWith("klarowan") || it == "ghee" } &&
            PolishText.tokens(p.name).any { it.startsWith("klarowan") || it == "ghee" }
    private fun isNatural(token: String) = NATURAL_PREFIXES.any { token.startsWith(it) }

    /** Mniejszy = bardziej typowy: najpierw liczba dopisków-kwalifikatorów, potem dodatkowe słowa inne niż „naturalny/klasyczny”, na końcu wszystkie dodatkowe słowa. */
    data class Key(val qualifiers: Int, val otherExtras: Int, val totalExtras: Int) : Comparable<Key> {
        override fun compareTo(other: Key): Int = compareValuesBy(this, other, { it.qualifiers }, { it.otherExtras }, { it.totalExtras })
    }

    /** Słowa nazwy, których użytkownik NIE wpisał (po tolerancji na odmianę i literówki) — tylko one liczą się jako dopiski. */
    private fun extras(p: ProductData, queryTokens: List<String>): List<String> =
        PolishText.tokens(p.name).filter { t -> queryTokens.none { q -> ProductSearch.tokenScore(q, t) >= 0.6 } }

    fun key(p: ProductData, queryTokens: List<String>): Key {
        val ex = extras(p, queryTokens)
        return Key(ex.count { isQualifier(it) }, ex.count { !isNatural(it) }, ex.size)
    }

    /**
     * Najbardziej typowy wariant z [candidates] (kolejność = kolejność źródła) albo null, gdy nie da się rozstrzygnąć (kilka RÓŻNYCH produktów o tym samym kluczu).
     * Wpisy o tej samej nazwie (duplikaty różnych marek/źródeł) to jeden produkt — wygrywa pierwszy z kolejności źródła.
     */
    fun pickTypical(query: String, candidates: List<ProductData>): ProductData? {
        if (candidates.isEmpty()) return null
        val q = PolishText.tokens(query)
        val keyed = candidates.map { it to key(it, q) }
        val best = keyed.minOf { it.second }
        val top = keyed.filter { it.second == best }.map { it.first }
        val distinct = top.map { PolishText.fold(it.name).replace(Regex("\\s+"), " ").trim() }.distinct()
        return if (distinct.size == 1) top.first() else null
    }

    /** Samo rdzeń nazwy (bez marki) — do szukania wariantów w WSZYSTKICH źródłach, także innych marek i bazy startowej. */
    fun familyQuery(p: ProductData): String = coreNameTokens(p).joinToString(" ")

    /** Zapytanie opisujące „rodzinę” produktu (rdzeń nazwy bez dopisków + marka) — do wyszukania pozostałych wariantów. */
    fun coreQuery(p: ProductData): String {
        val name = PolishText.tokens(p.name)
        val core = name.filterNot { isQualifier(it) || isNatural(it) }.ifEmpty { name }.take(2)
        return (core + PolishText.tokens(p.brand.orEmpty())).joinToString(" ")
    }

    /** Słowa nazwy bez dopisków (rdzeń „rodziny” produktu), np. „serek wiejski”. */
    private fun coreNameTokens(p: ProductData): List<String> {
        val name = PolishText.tokens(p.name)
        return name.filterNot { isQualifier(it) || isNatural(it) }.ifEmpty { name }.take(2)
    }

    /**
     * Pozostałe warianty (bez [current]): ta sama „rodzina” (wszystkie słowa rdzenia nazwy muszą wystąpić), najpierw tej samej marki, potem od najbardziej typowych;
     * duplikaty (ta sama nazwa i marka) scalone.
     */
    fun otherVariants(current: ProductData, found: List<ProductData>, limit: Int = 8): List<ProductData> {
        // wariant = rodzaj produktu (nazwa + marka); wpisy o tej samej nazwie i marce (różne kody) to jedna pozycja listy
        // pełna nazwa (z liczbami: „Mleko 2%” ≠ „Mleko 3,2%”) i marka — różnią się tylko RÓŻNE warianty, a wpisy o tej samej nazwie i marce to jedna pozycja
        fun id(p: ProductData) = PolishText.fold(p.name).replace(Regex("\\s+"), " ").trim() + "|" + PolishText.fold(p.brand.orEmpty()).trim()
        val core = coreNameTokens(current)
        val q = PolishText.tokens(coreQuery(current))
        val brand = PolishText.tokens(current.brand.orEmpty())
        fun sameBrand(p: ProductData) = brand.isNotEmpty() && PolishText.tokens(p.brand.orEmpty()).any { b -> brand.any { it == b } }
        // rodzina = wszystkie słowa rdzenia występują (prawie dosłownie: „milk” ≠ „Milka”) ORAZ nazwa zaczyna się od słowa głównego („Milk, whole…” nie obejmuje „Whole Almonds Milk Chocolate”)
        fun sameFamily(p: ProductData): Boolean {
            val t = PolishText.tokens(p.name)
            return core.isNotEmpty() && t.isNotEmpty() && ProductSearch.tokenScore(core.first(), t.first()) >= 0.95 && core.all { c -> t.any { ProductSearch.tokenScore(c, it) >= 0.95 } }
        }
        return found.filter { sameFamily(it) && id(it) != id(current) && (it.id == 0L || it.id != current.id) }.distinctBy { id(it) }
            .sortedWith(compareBy({ if (sameBrand(it)) 0 else 1 }, { key(it, q) }, { it.name.length })).take(limit)
    }
}
