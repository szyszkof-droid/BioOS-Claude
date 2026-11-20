package com.bioos.domain.dishes

/**
 * Dwie ilości w jednej linii: „8-10 łyżek mąki … +2-3 łyżki do podsypania przy formowaniu”. Rozdzielamy na składnik główny i osobną pozycję
 * „do podsypania” (opcjonalną, domyślnie poza sumami). Tylko gdy po „+” jest ilość i cel „do …” — inne plusy zostają bez zmian.
 */
object ExtraQuantity {
    data class Split(val main: String, val extra: String, val role: String)

    private val PLUS = Regex("""\s\+\s*(?=\d)""")
    private val PURPOSE = Regex("""(?<!\p{L})do\s+(\p{L}{4,})""", RegexOption.IGNORE_CASE)

    fun split(line: String?): Split? {
        if (line.isNullOrBlank()) return null
        val m = PLUS.find(line) ?: return null
        val tail = line.substring(m.range.last + 1).trim()
        val purpose = PURPOSE.find(tail) ?: return null
        val main = line.substring(0, m.range.first).trim().trimEnd(',', ';')
        if (main.isBlank() || tail.isBlank()) return null
        return Split(main, tail, "do " + purpose.groupValues[1].lowercase())
    }
}

/**
 * „sól, pieprz” / „sól i pieprz”: jedna linia bez ilości, a dwa różne składniki. Bez rozdzielenia dostawał produkt tylko pierwszy (drugi znikał z dopasowania).
 * Dzielimy WYŁĄCZNIE linie bez cyfr i bez ilości, części 1–2-wyrazowe, najwyżej 3 części; „lub/albo” to alternatywy ([Alternatives]), nie to.
 */
object Companions {
    private val SEP = Regex("""\s*,\s*|\s+(?:i|oraz)\s+""", RegexOption.IGNORE_CASE)

    fun parts(text: String): List<String>? {
        val t = text.trim().trim('.', ';')
        if (t.isEmpty() || t.any { it.isDigit() } || t.contains('(') || t.contains(':')) return null
        if (Regex("""(?i)\b(lub|albo|or)\b""").containsMatchIn(t)) return null
        val p = SEP.split(t).map { it.trim() }.filter { it.isNotEmpty() }
        if (p.size !in 2..3 || p.any { it.split(' ').size > 2 || it.length < 3 }) return null
        // „mąka, przesiana” to składnik z opisem przygotowania, nie dwa składniki: imiesłowy (-ana, -ony, -ęte…) wykluczone
        if (p.any { Regex("""(?i)(an[aey]|on[aey]|ęt[aey])$""").containsMatchIn(it) }) return null
        return p
    }
}
