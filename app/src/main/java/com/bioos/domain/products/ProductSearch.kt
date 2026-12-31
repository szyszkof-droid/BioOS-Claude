package com.bioos.domain.products

data class ProductHit(val product: ProductData, val score: Double)

/**
 * Wyszukiwanie produktów po nazwie, marce i aliasach, odporne na polskie końcówki, brak ogonków i literówki
 * ("serek wiejski piątnica", "kakao deco morena"). Czysta funkcja — bez Androida, bez bazy.
 */
object ProductSearch {
    private const val MIN_TOKEN_SCORE = 0.6
    /** Przymiotniki rozmiaru/świeżości, które nie wybierają produktu („duże jajka” = „jajka”); pomijane w zapytaniu, jeśli zostaje inne słowo. */
    private val SOFT_WORDS = setOf("duze", "duzy", "duza", "duzych", "male", "maly", "mala", "srednie", "sredni", "swieze", "swiezy", "swieza")
    private val STOP_WORDS = setOf("do", "z", "ze", "na", "w", "we", "i", "oraz", "lub", "albo", "po", "bez", "dla", "od", "u", "o", "a")
    /** Słowa zapytania od tej długości mogą być dopasowane do SKLEJONYCH sąsiednich słów kandydata. */
    private const val JOIN_MIN_LEN = 6

    /** Podobieństwo dwóch słów 0..1 (0 = brak dopasowania). */
    fun tokenScore(queryToken: String, candidateToken: String): Double {
        val q = PolishText.canon(queryToken)
        val c = PolishText.canon(candidateToken)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (q == c) return 1.0
        if (q.take(2) == c.take(2) && sameWord(queryToken, candidateToken)) return 1.0
        // stem() pozostawia czteroliterowe formy krótkich rzeczowników („ryżu”, „soku”, „sera”).
        if (candidateToken.length == 3 && queryToken.length == 4 && queryToken.last() in "ua" &&
            queryToken.dropLast(1) == candidateToken) return 1.0
        // użytkownik jeszcze pisze ("pia" → "piatnica"); krótkie przedrostki nie liczą się
        if (q.length >= 3 && c.startsWith(q)) return 0.85
        val maxLen = maxOf(q.length, c.length)
        // literówki tylko w słowach od 4 znaków (krótszy rdzeń + 1 edycja to fałszywe trafienia: „społem” → „spol” ≈ „sol” → „Sól kuchenna”)
        val allowed = if (minOf(q.length, c.length) < 4) 0 else when { maxLen <= 3 -> 0; maxLen <= 6 -> 1; else -> 2 }
        val d = PolishText.levenshtein(q, c)
        return if (d <= allowed) 0.8 - 0.1 * d else 0.0
    }

    private fun keywords(all: List<String>) = all.filter { it !in STOP_WORDS }.let { tokens ->
        tokens.filter { it !in SOFT_WORDS }.ifEmpty { tokens }
    }

    // Przy wyborze nie skracamy słowa o „ka” ani nie sklejamy powtórzonych liter jak przy wyszukiwaniu.
    // Uznajemy zgodność form fleksyjnych, np. „serka”/„serek”, „ryżu”/„ryż”, „wiejskiego”/„wiejski”.
    private val inflections = listOf("iego", "ego", "emu", "ami", "ach", "owi", "iej", "ich", "ych", "ymi", "imi", "ow", "ej", "em", "om", "ym", "im")

    private fun forms(word: String): Set<String> = buildSet {
        add(word)
        if (word.length > 3 && word.last() in "aeiouy") add(word.dropLast(1))
        // Ruchome e (ogórek/ogórka, marchew/marchwi) i zmiękczenia (łosoś/łososia).
        if (word.length > 4 && word[word.lastIndex - 1] == 'e' && word.last() !in "aeiouy") {
            add(word.dropLast(2) + word.last())
            if (word.endsWith("ier")) add(word.dropLast(3) + "r")
        }
        if (word.length > 5 && word.endsWith("ia")) add(word.dropLast(2))
        // Narzędnik po k/g zachowuje spółgłoskę, np. mleko – mlekiem, twaróg – twarogiem.
        if (word.length >= 6 && (word.endsWith("kiem") || word.endsWith("giem"))) add(word.dropLast(3))
        for (suffix in inflections) {
            if (word.endsWith(suffix) && word.length - suffix.length >= 3) add(word.dropLast(suffix.length))
        }
    }

    internal fun sameWord(a: String, b: String): Boolean {
        val first = PolishText.fold(a)
        val second = PolishText.fold(b)
        if (first == second) return true
        // Dla trzyznakowej nazwy nie łączymy usunięcia końcówki z utratą znaków
        // diakrytycznych. Bez tego np. „mąka” traciłaby zarówno „ą”, jak i „a”.
        if (minOf(a.length, b.length) == 3 && a.take(3) != b.take(3)) return false
        return forms(first).any(forms(second)::contains)
    }

    /**
     * Dowód tożsamości niezależny od rankingu. Całe zapytanie musi pasować do jednej nazwy,
     * etykiety lub aliasu i ewentualnie marki. Sama marka, prefiks i odległość edycyjna nie wystarczą.
     */
    internal fun compatible(query: String, product: ProductData): Boolean {
        if (CompositeGuard.isComposite(query, product)) return false
        return compatibleWithIndex(query, product)
    }

    // Indeks odrzuca złożone dania przed adopcją. Po adopcji źródło może wskazywać pamięć OFF.
    internal fun compatibleWithIndex(query: String, product: ProductData): Boolean {
        if (!Qualifiers.satisfies(Qualifiers.parse(query), product)) return false
        return listOfNotNull(product.name, product.polishLabel).none {
            CompositeGuard.descriptionOnly(query, it) || Qualifiers.conflictingVariant(query, it)
        }
    }

    fun identifies(query: String, product: ProductData): Boolean {
        if (!compatible(query, product)) return false
        val all = PolishText.originalTokens(query)
        val words = all.filter { it !in STOP_WORDS }
        val required = words.filter { PolishText.fold(it) !in SOFT_WORDS }.ifEmpty { words }
        if (required.isEmpty()) return false
        val brand = PolishText.originalTokens(product.brand.orEmpty())
        val cutW = all.none { it == "w" || it == "we" }
        val cutDo = "do" !in all
        return (listOfNotNull(product.name, product.polishLabel) + product.aliases).any { label ->
            if (CompositeGuard.descriptionOnly(query, label)) return@any false
            val name = headNoun(PolishText.originalTokens(label), cutW, cutDo)
            val missing = required.filterNot { token -> name.any { sameWord(token, it) } }
            missing.size < required.size && missing.all { token -> brand.any { sameWord(token, it) } }
        }
    }

    /** Wyniki od najlepszego; pusty tekst zwraca pustą listę. Przy ≥ 3 słowach wolno jednego nie trafić. */
    fun search(query: String, products: List<ProductData>, limit: Int = 30, strict: Boolean = false): List<ProductHit> {
        // spójniki i przyimki („do”, „z”, „na”…) nie wybierają produktu: „proszek do pieczenia” nie może pasować do „mieszanka nasion do pieczywa” przez samo „do”
        val all = PolishText.tokens(query)
        val qTokens = keywords(all).ifEmpty { all }
        if (qTokens.isEmpty()) return emptyList()
        // zapytanie, w którym sam użytkownik użył „w” („sardynki w oleju”), dopasowuje całą nazwę; inaczej słowa po „w” w nazwie produktu to dopowiedzenie (nie rzeczownik główny)
        val queryHasW = all.any { it == "w" || it == "we" }
        // to samo dla „do”: „przyprawa do kurczaka” w zapytaniu dopasowuje całą nazwę; samo „kurczak” nie trafia w przeznaczenie („Przyprawa do kurczaka”, „Mleko do kawy”)
        val queryHasDo = all.any { it == "do" }
        val allowedMisses = if (qTokens.size >= 3 && !strict) 1 else 0
        val hits = ArrayList<ProductHit>()
        for (p in products) {
            // nazwa złożona z alternatyw („olej lub roztopione masło”) nie jest produktem: nigdy nie jest dopasowywana
            if (com.bioos.domain.dishes.Alternatives.isComposite(p.name)) continue
            // słowa po polach (nazwa, polska etykieta, marka, aliasy); sklejone sąsiednie słowa pozwalają znaleźć „decomoreno” w „Deco Moreno”
            val nameTokens = headNoun(PolishText.tokens(p.name), cutW = !queryHasW, cutDo = !queryHasDo)
            val polishTokens = p.polishLabel?.let { headNoun(PolishText.tokens(it), cutW = !queryHasW, cutDo = !queryHasDo) }.orEmpty()
            val brandTokens = PolishText.tokens(p.brand.orEmpty())
            val aliasFields = p.aliases.map { PolishText.tokens(it) }
            val nonBrandFields = listOf(nameTokens, polishTokens) + aliasFields
            val fields = listOf(brandTokens) + nonBrandFields
            val cTokens = fields.flatten().distinct()
            if (cTokens.isEmpty()) continue
            val cJoined = fields.flatMap { f -> f.zipWithNext { a, b -> a + b } }
            val cAll = cTokens + cJoined
            val scores = DoubleArray(qTokens.size) { i -> val q = qTokens[i]; (if (q.length >= JOIN_MIN_LEN) cAll else cTokens).maxOf { tokenScore(q, it) } }
            // zapytanie rozdzielone, a w bazie jedno słowo („deco moreno” ↔ „DecoMorreno”): para sąsiednich słów zaliczona razem
            for (i in 0 until qTokens.size - 1) {
                val joined = qTokens[i] + qTokens[i + 1]
                val js = cTokens.maxOf { tokenScore(joined, it) }
                if (js >= MIN_TOKEN_SCORE && js > maxOf(scores[i], scores[i + 1])) { scores[i] = js; scores[i + 1] = js }
            }
            var total = 0.0
            var misses = 0
            for (s in scores) if (s >= MIN_TOKEN_SCORE) total += s else misses++
            if (misses > allowedMisses || misses == qTokens.size) continue
            var score = total / qTokens.size
            if (VariantRank.isUnrequestedClarifiedButter(qTokens, p)) score -= 0.15
            // dopasowanie WYŁĄCZNIE po marce (np. „Krupnik” marki „Pan Pomidor” dla zapytania „pomidor”) przegrywa z dopasowaniem nazwy produktu
            if (brandTokens.isNotEmpty()) {
                val nonBrandTokens = nonBrandFields.flatten().distinct()
                val nonBrandAll = nonBrandTokens + nonBrandFields.flatMap { f -> f.zipWithNext { a, b -> a + b } }
                val anyNonBrand = nonBrandTokens.isNotEmpty() && qTokens.any { q ->
                    (if (q.length >= JOIN_MIN_LEN) nonBrandAll else nonBrandTokens).maxOf { tokenScore(q, it) } >= MIN_TOKEN_SCORE
                }
                if (!anyNonBrand) score -= 0.25
            }
            // dokładna nazwa (po normalizacji) wygrywa; potwierdzone przed niepotwierdzonymi
            if (PolishText.tokens(p.name) == qTokens || p.polishLabel?.let { PolishText.tokens(it) == qTokens } == true) score += 0.2
            else if (nameTokens.firstOrNull() == qTokens.firstOrNull() && qTokens.size == 1 ||
                polishTokens.firstOrNull() == qTokens.firstOrNull() && qTokens.size == 1) score += 0.08
            if (!p.confirmed) score -= 0.05
            if (p.qualityNote != null) score -= 0.1   // wartości odbiegające od typowych (baza PL) zawsze za zwykłymi wariantami tej samej nazwy
            hits += ProductHit(p, score)
        }
        return hits.sortedWith(compareByDescending<ProductHit> { it.score }.thenBy { it.product.name.length }).take(limit)
    }

    /**
     * Rzeczownik główny nazwy: słowa od „w”/„we” (poza pierwszym) to dopowiedzenie („Szprot w oleju roślinnym” → „szprot”), a od „do” — przeznaczenie
     * („Przyprawa do kurczaka” → „przyprawa”, „Sos do makaronu” → „sos”). [cutW] / [cutDo] = false, gdy zapytanie samo używa tego przyimka.
     */
    internal fun headNoun(tokens: List<String>, cutW: Boolean = true, cutDo: Boolean = true): List<String> {
        val i = tokens.indexOfFirst { (cutW && (it == "w" || it == "we")) || (cutDo && it == "do") }
        return if (i > 0) tokens.subList(0, i) else tokens
    }

    /** Rozbija zapytanie po przecinku na osobne frazy (np. „twaróg, masło, jajko” → ["twaróg", "masło", "jajko"]). */
    fun splitCommaQueries(raw: String): List<String> =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Wyszukiwanie obsługujące wiele fraz rozdzielonych przecinkiem (np. „twaróg, masło, jajko”):
     * dla pojedynczej frazy działa identycznie jak [search], a dla wielu fraz po przecinku zwraca połączone
     * trafienia pasujące do poszczególnych składników (bez duplikatów).
     */
    fun searchMulti(query: String, products: List<ProductData>, limit: Int = 30, strict: Boolean = false): List<ProductHit> {
        val terms = splitCommaQueries(query).filter { it.length >= 2 }
        if (terms.size <= 1) return search(terms.firstOrNull() ?: query, products, limit, strict)
        val perTermLimit = maxOf(8, limit / terms.size)
        val seen = HashSet<String>()
        val combined = ArrayList<ProductHit>()
        for (term in terms) {
            for (hit in search(term, products, perTermLimit, strict)) {
                val p = hit.product
                val key = "${p.barcode.orEmpty()}|${p.id}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"
                if (seen.add(key)) combined += hit
            }
        }
        return combined.take(limit)
    }

    /** Dokładny kod kreskowy (lokalnie). */
    fun byBarcode(raw: String, products: List<ProductData>): ProductData? {
        val code = Ean.clean(raw)
        return products.firstOrNull { it.barcode == code }
    }
}
