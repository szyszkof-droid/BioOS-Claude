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
