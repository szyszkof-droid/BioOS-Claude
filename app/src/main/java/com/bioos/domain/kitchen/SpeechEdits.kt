package com.bioos.domain.kitchen

/**
 * Poprawki i usunięcia z mowy rozpoznawane W KODZIE (przed modelem), bo model mylił je z dodaniem (pomiar C01: „nie, to było mleko 2%” → nowe dodanie).
 *  - „usuń X” / „skasuj X” / „wyrzuć X” → [Remove] (X dopasowuje do pozycji szkicu wykonawca narzędzi: nazwa, marka i polskie aliasy produktu);
 *  - „nie, to było X” / „miało być X” / „chodziło o X” / „poprawka: X” → [ReplaceLast]: zamiana OSTATNIEJ pozycji szkicu na X; gdy X nie ma ilości, zostaje ilość poprzedniej pozycji;
 *    gdy ma („nie, to było trzy jajka”) — poprzednia pozycja jest usuwana, a X idzie do zwykłego dodawania.
 * Inne wypowiedzi: null (zwykła tura z asystentem).
 */
sealed interface SpeechEdit {
    data class Remove(val target: String) : SpeechEdit
    data class ReplaceLast(val phrase: String, val hasQuantity: Boolean) : SpeechEdit
}

object SpeechEdits {
    private val REMOVE = Regex("^(?:nie[,.]?\\s+)?(?:prosz[ęe]\\s+)?(?:usuń|usun|usuńmy|skasuj|wyrzuć|wyrzuc|wywal|skreśl|skresl)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val REPLACE = Regex("^(?:nie[,.]?\\s+)(?:to\\s+)?(?:było|bylo|miało\\s+być|mialo\\s+byc|chodziło\\s+o|chodzilo\\s+o)\\s+(.+)$|^(?:poprawka|korekta)[:,]?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val NUMBER_WORD = Regex("(?i)(?<![\\p{L}])(jeden|jedna|jedno|dwa|dwie|dwóch|trzy|trzech|cztery|czterech|pięć|pięciu|sześć|siedem|osiem|dziewięć|dziesięć|pół|połowa|sto|dwieście|trzysta|czterysta|pięćset|kilka)(?![\\p{L}])")

    private fun clean(s: String) = s.trim().trimEnd('.', '!', '?', ',', ';').trim().removeSuffix("ze szkicu").removeSuffix("z listy").trim()

    fun parse(text: String): SpeechEdit? {
        val t = text.trim().trimEnd('.', '!', '?').trim()
        if (t.isEmpty()) return null
        REMOVE.matchEntire(t)?.let { m -> clean(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return SpeechEdit.Remove(it) } }
        REPLACE.matchEntire(t)?.let { m ->
            val phrase = clean(m.groupValues[1].ifEmpty { m.groupValues[2] })
            if (phrase.isNotEmpty()) { val core = withoutPercents(phrase); return SpeechEdit.ReplaceLast(phrase, hasQuantity = core.any { it.isDigit() } || NUMBER_WORD.containsMatchIn(core)) }
        }
        return null
    }

    /** Procent tłuszczu to wariant produktu, nie ilość: „mleko 2%”, „mleko dwa procent”, „3,2 proc.” — te liczby nie liczą się jako ilość. */
    private fun withoutPercents(phrase: String): String =
        phrase.replace(Regex("(?i)\\b[\\p{L}\\d]+(?:[.,]\\d+)?\\s*(?:%|proc(?:ent\\w*|\\.)?)"), " ")
}
