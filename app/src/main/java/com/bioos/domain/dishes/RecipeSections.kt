package com.bioos.domain.dishes

/** Łącz wiersze z nagłówkami po tekście źródłowym łącznie z miarą. Kolejność
 * odpowiedzi ani sama nazwa produktu nie identyfikują powtórzonego składnika. */
internal class RecipeSections(source: String?) {
    private val byLine = mutableMapOf<String, MutableSet<String?>>()
    val warnings = linkedSetOf<String>()

    init {
        var section: String? = null
        source?.lineSequence()?.forEach { raw ->
            val line = clean(raw)
            when {
                line.isEmpty() -> Unit
                general(line) -> section = null
                heading(line) -> section = title(line)
                else -> byLine.getOrPut(key(line)) { mutableSetOf() }.add(section)
            }
        }
    }

    fun resolve(line: String?, claimed: String?): String? {
        val label = claimed?.let(::title)
        val variants = line?.let { byLine[key(clean(it))] }.orEmpty()
        if (variants.size > 1) {
            warnings += "Wiersz „${line?.take(80)}” występuje w kilku częściach. Sprawdź jego przeznaczenie."
            return null
        }
        val original = variants.singleOrNull() ?: return label
        if (label != null && !original.equals(label, ignoreCase = true)) {
            warnings += "Dla „${line?.take(80)}” przywrócono część z oryginału. Sprawdź podział."
        }
        return original
    }

    companion object {
        private val spaces = Regex("""\s+""")
        private val headers = setOf("składniki", "skladniki", "ingredients", "lista składników", "wykonanie", "kroki",
            "instructions", "directions", "sposób przygotowania", "przygotowanie")
        private fun clean(raw: String) = raw.trim().trimStart('•', '*', '#', '–', ' ').removePrefix("- ").trim()
        private fun title(line: String) = line.trim().trimEnd(':').trim().take(80).takeIf { it.isNotBlank() && it.none(Char::isISOControl) }
        private fun key(line: String) = line.trim().lowercase().replace(spaces, " ")
        private fun general(line: String) = key(line.trimEnd(':')) in headers
        private fun heading(line: String) = line.endsWith(':') && line.any(Char::isLetter) && !QuantityParser.parse(line).hasAmount
        fun combined(group: String?, purpose: String?) = listOfNotNull(group, purpose).distinct().joinToString(" · ").ifBlank { null }

        fun structured(lines: List<String>): List<ParsedIngredient> = buildList {
            var group: String? = null
            for (raw in lines) {
                val line = clean(raw)
                when {
                    line.isBlank() -> continue
                    general(line) -> group = null
                    heading(line) -> group = title(line)
                    else -> addAll(RecipeParser.ingredientsOf(line).map { it.copy(role = combined(group, it.role)) })
                }
            }
        }
    }
}
