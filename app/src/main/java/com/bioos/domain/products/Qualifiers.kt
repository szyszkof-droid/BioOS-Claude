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
            any("smaz", "usmaz", "sadzon", "fried") -> CookState.FRIED
            // „prażona, sucha” / „dry roasted” (kasza, nasiona) to zwykły produkt handlowy, nie danie pieczone — bez stanu
            any("piecz", "roasted", "baked") && !(w.contains("dry") || any("such")) -> CookState.BAKED
            any("grill", "broiled") -> CookState.GRILLED
            any("ugotow", "gotowan", "gotowany", "cooked", "boiled") -> CookState.COOKED
            any("surow", "raw") -> CookState.RAW
            else -> null
        }
    }

    private val dryForms = setOf("suchy", "sucha", "suche", "suchego", "suchej", "suchych", "suchym")

    fun parse(query: String): Query {
        val fat = Regex("(\\d+(?:[.,]\\d+)?)\\s*%").findAll(query).map { it.groupValues[1].replace(',', '.').removeSuffix(".0") }.toSet()
        // Waga produktu na sucho wyklucza ugotowany wariant. Nie zmieniaj stanu kart
        // typu „prażona, sucha” ani słów o podobnym początku (np. sucharki).
        val state = stateIn(query) ?: CookState.RAW.takeIf { words(query).any(dryForms::contains) }
        return Query(state, fat)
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

    private val kindChanges = listOf("orzechow", "migdalow", "kokosow", "sojow", "owsian", "ryzow",
        "roslinn", "wegansk", "skondensowan", "zageszczon", "proszk", "klarowan", "bezlaktoz", "bezgluten",
        "wanilin", "wanili", "aromatyzowan", "panierowan", "granulowan")
    private val grated = setOf("tarty", "tarta", "tarte", "tartej", "tartego", "crumbs", "grated")
    private val negative = setOf("bez", "without")
    private val positive = setOf("z", "ze", "with")

    // „Bez dodatku” opisuje sposób produkcji. Nie potwierdza braku składnika.
    // Modyfikator dotyczy całej listy aż do kolejnego „z” lub „bez”.
    private data class Attribute(val word: String, val addedOnly: Boolean) {
        fun matches(other: Attribute): Boolean =
            addedOnly == other.addedOnly && ProductSearch.sameWord(word, other.word)
    }

    private fun attributes(words: List<String>, markers: Set<String>) = buildList {
        var inScope = false
        var addedOnly = false
        for (word in words) {
            when {
                word in negative || word in positive -> {
                    inScope = word in markers
                    addedOnly = false
                }
                !inScope || word in setOf("i", "oraz", "and") -> continue
                word in setOf("dodatku", "dodatkiem", "added") -> addedOnly = true
                else -> add(Attribute(word, addedOnly))
            }
        }
    }

    internal enum class Evidence { CONFIRMED, UNVERIFIED, CONTRADICTED }

    /** A missing ingredient declaration is no evidence for or against its presence. */
    internal fun exclusionEvidence(query: String, product: ProductData): Evidence {
        val wanted = attributes(PolishText.tokens(query), negative)
        if (wanted.isEmpty()) return Evidence.CONFIRMED
        val labels = listOfNotNull(product.name, product.polishLabel).map(PolishText::tokens)
        val absent = labels.flatMap { attributes(it, negative) }
        val present = labels.flatMap { words ->
            words.takeWhile { it !in negative } + attributes(words, positive).map { it.word }
        }
        fun sameFamily(want: String, word: String): Boolean {
            if (ProductSearch.sameWord(want, word)) return true
            val stem = want.removeSuffix("ow").removeSuffix("ek").trimEnd('a', 'u', 'y', 'i')
            if (stem.length < 3 || !word.startsWith(stem)) return false
            val suffix = word.removePrefix(stem)
            return suffix in setOf("ko", "ka", "ek", "kiem") ||
                listOf("eczn", "ow", "n", "an").any { suffix.startsWith(it) && suffix.drop(it.length) in setOf("a", "y", "e", "i") }
        }
        if (wanted.any { want -> present.any { sameFamily(want.word, it) } }) return Evidence.CONTRADICTED
        return if (wanted.all { want -> absent.any(want::matches) }) Evidence.CONFIRMED
        else Evidence.UNVERIFIED
    }

    internal fun conflictingVariant(query: String, label: String): Boolean {
        val q = PolishText.tokens(query)
        val name = PolishText.tokens(label)
        // Samo pominięcie „bez” przy tokenizacji odwraca znaczenie całego warunku.
        val absent = attributes(name, negative)
        val present = attributes(name, positive)
        val excluded = attributes(q, negative)
        if (excluded.any { want -> absent.none(want::matches) ||
                present.any { ProductSearch.sameWord(want.word, it.word) } }) return true
        if (attributes(q, positive).any { want -> absent.any { ProductSearch.sameWord(want.word, it.word) } }) return true
        if (name.size < 2) return false
        // „… z [surowca]” oraz przymiotniki utworzone od surowca/smaku
        // doprecyzowują rodzaj. Sama zgodność pierwszego rzeczownika nie wystarcza.
        if (name[1] in positive && name.size >= 3 && q.none { it in positive } && q.any { ProductSearch.sameWord(it, name.first()) }) {
            // Oddziel pochodzenie (dopełniacz) od cechy produktu wyrażonej narzędnikiem.
            val modifier = PolishText.originalTokens(label).getOrNull(2).orEmpty()
            if (!modifier.endsWith('ą') && !modifier.endsWith("ami")) return true
        }
        return name.any { word ->
            val derived = word.length > 4 && word.endsWith("owe") && stateIn(word) == null
            if (word in grated && q.none { it in grated }) return true
            (derived || kindChanges.any(word::startsWith)) && q.none { ProductSearch.sameWord(it, word) }
        }
    }

    private val EGG_PARTS = setOf("bialko", "zoltko")

    /**
     * Typowość: (a) „jajko/jajka” = całe jajko — białko i żółtko tylko gdy wpisane; (b) samo „woda” = zwykła woda (bez marki), nie woda marki;
     * (c) zapytanie bez stanu: surowe/bez stanu przed przetworzonymi (smażone, ugotowane…). Zawęża listę tylko wtedy, gdy zostaje co najmniej jeden element.
     */
    fun <T> typical(query: String, items: List<T>, product: (T) -> ProductData): List<T> {
        var list = items
        val q = PolishText.tokens(query)
        if (q.none { it in EGG_PARTS }) {
            val whole = list.filter { x -> val t = PolishText.tokens(product(x).name); !(t.any { it.startsWith("jaj") } && t.any { it in EGG_PARTS }) }
            if (whole.isNotEmpty()) list = whole
        }
        if (q.size == 1 && (q[0] == "woda" || q[0] == "wody")) {
            val plain = list.filter { x -> val p = product(x); p.brand.isNullOrBlank() && PolishText.tokens(p.name).firstOrNull() == "woda" }
            if (plain.isNotEmpty()) list = plain
        }
        if (parse(query).state == null) {
            val raw = list.filter { x -> stateOf(product(x)).let { it == null || it == CookState.RAW } }
            if (raw.isNotEmpty()) list = raw
        }
        return list
    }
}
