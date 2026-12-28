package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText

/** Conservative paste import for line-oriented recipes. No network or translation. */
object LocalRecipe {
    private val ingredientHeader = Regex("""(?:lista skladnikow|skladniki)(?: na .+)?""")
    private val method = Regex("""(?:(?:sposob )?przygotowani[ae]|wykonanie|instrukcj[ae]|sposob wykonania|pieczenie|gotowanie)""")
    private val footer = Regex("""(?:wskazowki|przechowywanie|wartosci? odzywcz[ae]|komentarze|zobacz (?:tez|takze)|porady|podobne przepisy)(?:\s*:.*)?""")
    private val number = Regex("""^(?:krok\s*)?\d{1,3}[.):]\s+""", RegexOption.IGNORE_CASE)
    private val section = Regex("""(?:(?:na )?(?:ciasto|spod|farsz|nadzienie|krem|masa|sos|polewa|dekoracja|marynata|dodatki)|dodatkowo)""")
    private val abbreviatedGlass = Regex("""(?i)(?<=\d)\s*szkl\.(?!\p{L})""")

    fun parse(text: String): ParsedRecipe? {
        val lines = RecipeText.clean(text).text.lineSequence().map { it.trim().trimStart('#', '•', '*', '–', ' ').trim() }
            .filter { it.isNotBlank() }.toList()
        fun key(line: String) = PolishText.fold(line.trimEnd(':').trim())
        // Dopiero metoda po liście składników zamyka tę listę. Spis treści może wymieniać oba nagłówki.
        fun beginsIngredients(line: String): Boolean {
            if (ingredientHeader.matches(key(line))) return true
            // Wklejenie z HTML może skleić ostatnie zdanie wstępu z nagłówkiem.
            // W środku zdania sama wzmianka o składnikach nie otwiera listy.
            if (!line.endsWith(':')) return false
            val boundary = line.lastIndexOfAny(charArrayOf('.', '!', '?', '…'))
            if (boundary < 0 || !line[boundary + 1].isWhitespace()) return false
            return ingredientHeader.matches(key(line.substring(boundary + 1).trim()))
        }
        val start = lines.indices.firstOrNull { index ->
            beginsIngredients(lines[index]) && lines.getOrNull(index + 1)?.let {
                !method.matches(key(it)) && !ingredientHeader.matches(key(it))
            } == true
        } ?: return null
        val end = (start + 1 until lines.size).firstOrNull { method.matches(key(lines[it])) } ?: return null
        if (end <= start + 1) return null
        val title = lines.take(start).firstOrNull {
            it.length <= 160 && !method.matches(key(it)) && !ingredientHeader.matches(key(it)) && !footer.matches(key(it))
        } ?: "Przepis"
        val ingredients = mutableListOf<ParsedIngredient>()
        var group: String? = null
        for (raw in lines.subList(start + 1, end)) {
            val line = raw.removePrefix("- ").trim()
            if (section.matches(key(line)) || line.endsWith(':') && line.none(Char::isDigit)) {
                group = line.trimEnd(':').trim()
                continue
            }
            if (footer.matches(key(line)) || ingredientHeader.matches(key(line))) return null
            val normalized = line.replace(abbreviatedGlass, " szklanki").replace(" - ", " ")
            val parts = RecipeParser.ingredientsOf(normalized)
            if (parts.isEmpty() || parts.any { it.name.none(Char::isLetter) }) return null
            ingredients += parts.map {
                it.copy(sourceFragment = line, role = listOfNotNull(group, it.role).joinToString(" · ").ifBlank { null })
            }
        }
        val steps = lines.drop(end + 1).takeWhile { !footer.matches(PolishText.fold(it)) }
            .filterNot { method.matches(key(it)) }.map { it.replaceFirst(number, "").trim() }.filter { it.isNotBlank() }
        if (steps.isEmpty() || ingredients.isEmpty() || ingredients.none { it.qty.hasAmount }) return null
        return ParsedRecipe(
            title, RecipeText.portionsFrom(lines.take(start + 1).joinToString("\n")), null,
            ingredients, steps, emptyList(), originalText = text,
            warnings = listOf("Import lokalny. Przed zapisem sprawdź podział składników, ilości i kroki.")
        )
    }
}
