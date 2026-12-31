package com.bioos.domain.products

/** Normalizacja polskiego tekstu do porównań: małe litery, bez ogonków i interpunkcji, prosty stemming końcówek. */
object PolishText {
    private val DIACRITICS = mapOf(
        'ą' to 'a', 'ć' to 'c', 'ę' to 'e', 'ł' to 'l', 'ń' to 'n', 'ó' to 'o', 'ś' to 's', 'ź' to 'z', 'ż' to 'z'
    )

    private val NON_ALNUM = Regex("""[^a-z0-9]+""")
    private val NON_POLISH_ALNUM = Regex("""[^a-ząćęłńóśźż0-9]+""")
    private val QUANTITY = Regex("""^\d+(g|kg|ml|l|dag)?$""")

    /** Dłuższe końcówki najpierw. Usuwamy tylko, gdy zostaje ≥ 3 znaki rdzenia. */
    private val SUFFIXES = listOf(
        "iego", "ego", "emu", "ami", "ach", "owi", "iej", "ich", "ych", "ymi", "imi", "ow", "ej", "em", "om", "ie", "ia", "ym", "im", "ka"
    )

    fun fold(text: String): String = buildString(text.length) {
        for (ch in text.lowercase()) append(DIACRITICS[ch] ?: ch)
    }

    /** Słowa znormalizowane; liczby z jednostką ("200g", "100") odpadają — gramatura nie jest częścią nazwy. */
    fun tokens(text: String): List<String> =
        fold(text).split(NON_ALNUM).filter { it.isNotEmpty() && !QUANTITY.matches(it) }

    internal fun originalTokens(text: String): List<String> =
        text.lowercase().split(NON_POLISH_ALNUM).filter { it.isNotEmpty() && !QUANTITY.matches(it) }

    /** Skleja powtórzone litery („decomorreno” → „decomoreno”, „mleeko” → „mleko”) — tolerancja na podwójne/pojedyncze litery w nazwach i markach. */
    fun collapseDoubles(token: String): String = buildString(token.length) { for (c in token) if (isEmpty() || last() != c) append(c) }

    /** Postać porównawcza słowa: bez podwojonych liter, potem rdzeń. Używana w wyszukiwaniu i w indeksie bazy PL. */
    fun canon(token: String): String = stem(collapseDoubles(token))

    /** Prosty rdzeń: "serka"/"serek" → "serk", "wiejskiego" → "wiejsk". Nie jest to pełny stemmer — tylko tolerancja na odmianę. */
    fun stem(token: String): String {
        var t = token
        if (t.length > 5) {
            SUFFIXES.firstOrNull { t.endsWith(it) && t.length - it.length >= 3 }?.let { t = t.removeSuffix(it) }
        }
        if (t.length > 4 && t.endsWith("ek")) t = t.dropLast(2) + "k"
        if (t.length > 4 && t.last() in "aeiouy") t = t.dropLast(1)
        return t
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prevPrev = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = minOf(best, prevPrev[j - 2] + 1)
                }
                cur[j] = best
            }
            val tmp = prevPrev
            prevPrev = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }
}
