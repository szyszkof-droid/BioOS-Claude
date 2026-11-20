package com.bioos.domain.dishes

/**
 * Alternatywy w nazwie składnika: „olej lub roztopione masło”, „masło albo margaryna”, „oil or melted butter”, „masło/olej”. To dwa RÓŻNE produkty do wyboru,
 * a nie jeden produkt z połączonej nazwy — pierwsza alternatywa jest domyślna, reszta to propozycje do zamiany jednym stuknięciem.
 */
object Alternatives {
    private val SPLIT = Regex("""\s+(?:lub|albo|or)\s+|(?<=\p{L})\s*/\s*(?=\p{L})""", RegexOption.IGNORE_CASE)

    /** Rozdziela nazwę na alternatywy (≥ 2 niepuste części z literami); inaczej zwraca listę z samą nazwą. Części bez liter (np. „3,2%”) nie są alternatywami. */
    fun split(name: String): List<String> {
        val parts = name.split(SPLIT).map { it.trim().trim(',', ';', '.').trim() }.filter { it.length >= 2 && it.any(Char::isLetter) }.distinct()
        return if (parts.size >= 2) parts else listOf(name.trim())
    }

    /** Czy nazwa jest ZŁOŻONA z alternatyw („olej lub roztopione masło”, „masło/olej”) — taka nazwa nie może być produktem ani być dopasowywana. */
    fun isComposite(name: String): Boolean = split(name).size >= 2

    /** Składnik z rozdzieloną nazwą: [ParsedIngredient.name] = pierwsza alternatywa, reszta w [ParsedIngredient.alternatives]. */
    fun apply(p: ParsedIngredient): ParsedIngredient {
        val parts = split(p.name)
        return if (parts.size < 2) p else p.copy(name = parts.first(), alternatives = parts.drop(1))
    }
}
