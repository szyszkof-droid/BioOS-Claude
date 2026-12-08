package com.bioos.domain.dishes

/**
 * Alternatywy w nazwie składnika: „olej lub roztopione masło”, „masło albo margaryna”, „oil or melted butter”, „masło/olej”. To dwa RÓŻNE produkty do wyboru,
 * a nie jeden produkt z połączonej nazwy — pierwsza alternatywa jest domyślna, reszta to propozycje do zamiany jednym stuknięciem.
 */
object Alternatives {
    private val SPLIT = Regex("""\s+(?:lub|albo|or)\s+(?!(?:więcej|wiecej|mniej)\b)|(?<=\p{L})\s*/\s*(?=\p{L})""", RegexOption.IGNORE_CASE)

    /** Rozdziela nazwę na alternatywy (≥ 2 niepuste części z literami); inaczej zwraca listę z samą nazwą. Części bez liter (np. „3,2%”) nie są alternatywami. */
    fun split(name: String): List<String> {
        val parts = name.split(SPLIT).map { it.trim().trim(',', ';', '.').trim() }.filter { it.length >= 2 && it.any(Char::isLetter) }.distinct()
        return if (parts.size >= 2) parts else listOf(name.trim())
    }

    /** Odczyt wyborów z zapisanej miary, także gdy starszy import zachował tylko nazwę wybranego produktu. */
    fun ingredientOptions(text: String): List<String> =
        split(text).takeIf { it.size > 1 }?.map(IngredientLine::nameOf)?.takeIf { choices ->
            choices.all { choice -> choice.split(' ').any { word ->
                word.any(Char::isLetter) && com.bioos.domain.products.PolishText.fold(word) !in IngredientLine.UNITS
            } }
        }.orEmpty()

    /** Czy nazwa jest ZŁOŻONA z alternatyw („olej lub roztopione masło”, „masło/olej”) — taka nazwa nie może być produktem ani być dopasowywana. */
    fun isComposite(name: String): Boolean = split(name).size >= 2

    /** Składnik z rozdzieloną nazwą: [ParsedIngredient.name] = pierwsza alternatywa, reszta w [ParsedIngredient.alternatives]. */
    fun apply(p: ParsedIngredient): ParsedIngredient {
        val named = split(p.name)
        val fromMeasure = if (named.size < 2) ingredientOptions(p.text.orEmpty()) else emptyList()
        val parts = when {
            named.size >= 2 -> named
            fromMeasure.size >= 2 && fromMeasure.first().startsWith(p.name, ignoreCase = true) -> listOf(p.name) + fromMeasure.drop(1)
            else -> fromMeasure
        }
        return if (parts.size < 2) p else p.copy(name = parts.first(), alternatives = parts.drop(1))
    }
}
