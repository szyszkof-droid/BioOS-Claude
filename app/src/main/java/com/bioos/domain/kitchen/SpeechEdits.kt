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
    data class Replace(val target: String, val replacement: String, val hasQuantity: Boolean) : SpeechEdit
}

object SpeechEdits {
    private val REMOVE = Regex("""^(?:nie[,.]?\s+)?(?:prosz[ęe]\s+)?(?:usuń|usun|usuńmy|skasuj|wyrzuć|wyrzuc|wywal|skreśl|skresl)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val SWAP = Regex("""^(?:nie[,.]?\s+)?(?:prosz[ęe]\s+)?(?:zamień|zamien|podmień|podmien|zmień|zmien)\s+(.+?)\s+na\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val INSTEAD = Regex("""^(?:nie[,.]?\s+)?(?:prosz[ęe]\s+)?zamiast\s+(.+?)\s+(?:daj|dodaj|użyj|uzyj|weź|wez|wrzuć|wrzuc|wstaw|wpisz)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val REPLACE = Regex("""^(?:nie[,.]?\s+)(?:to\s+)?(?:było|bylo|miało\s+być|mialo\s+byc|chodziło\s+o|chodzilo\s+o)\s+(.+)$|^(?:poprawka|korekta)[:,]?\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val NUMBER_WORD = Regex("""(?i)(?<![\p{L}])(jeden|jedna|jedno|dwa|dwie|dwóch|trzy|trzech|cztery|czterech|pięć|pięciu|sześć|siedem|osiem|dziewięć|dziesięć|pół|połowa|sto|dwieście|trzysta|czterysta|pięćset|kilka)(?![\p{L}])""")
    private val MEASURE_WORD = Regex("""(?i)(?<![\p{L}])(szklank[aąęi]|łyżk[aąęi]|lyzk[aąęi]|łyżeczk[aąęi]|lyzeczk[aąęi]|garść|garsc|szczypt[aąę]|plasterek|plastry|plastrów|kromk[aąęi])(?![\p{L}])""")
    private val META_TARGET = Regex("""^(?:ilość|ilosc|wagę|wage|gramaturę|gramature|nazwę|nazwe|porcje|porcji)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)
    private val ONLY_AMOUNT = Regex("""(?i)^[\s\d.,]*(?:(?:pół|połowa|jeden|jedna|jedno|dwa|dwie|trzy|cztery|pięć|sześć|siedem|osiem|dziewięć|dziesięć|sto|dwieście|trzysta|czterysta|pięćset|kilka|gram\p{L}*|g|dag|dkg|kg|ml|mililitr\p{L}*|litr\p{L}*|l|sztuk\p{L}*|szt|szklank\p{L}*|łyżk\p{L}*|lyzk\p{L}*|łyżeczk\p{L}*|lyzeczk\p{L}*|plaster\p{L}*|plastr\p{L}*|kromk\p{L}*)[\s.,]*)+$""")

    private fun clean(s: String) = s.trim().trimEnd('.', '!', '?', ',', ';').trim().removeSuffix("ze szkicu").removeSuffix("z listy").trim()

    private fun hasQuantity(phrase: String): Boolean {
        val core = withoutPercents(phrase)
        return core.any { it.isDigit() } || NUMBER_WORD.containsMatchIn(core) || MEASURE_WORD.containsMatchIn(core)
    }

    private fun isOnlyAmount(phrase: String): Boolean = ONLY_AMOUNT.matches(phrase.trim())

    fun parse(text: String): SpeechEdit? {
        val t = text.trim().trimEnd('.', '!', '?').trim()
        if (t.isEmpty()) return null
        (SWAP.matchEntire(t) ?: INSTEAD.matchEntire(t))?.let { m ->
            val target = clean(m.groupValues[1])
            val replacement = clean(m.groupValues[2])
            if (target.isNotEmpty() && replacement.isNotEmpty() && !META_TARGET.containsMatchIn(target) && !isOnlyAmount(replacement)) {
                return SpeechEdit.Replace(target, replacement, hasQuantity(replacement))
            }
        }
        REMOVE.matchEntire(t)?.let { m -> clean(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return SpeechEdit.Remove(it) } }
        REPLACE.matchEntire(t)?.let { m ->
            val phrase = clean(m.groupValues[1].ifEmpty { m.groupValues[2] })
            if (phrase.isNotEmpty()) return SpeechEdit.ReplaceLast(phrase, hasQuantity = hasQuantity(phrase))
        }
        return null
    }

    /** Procent tłuszczu to wariant produktu, nie ilość: „mleko 2%”, „mleko dwa procent”, „3,2 proc.” — te liczby nie liczą się jako ilość. */
    private fun withoutPercents(phrase: String): String =
        phrase.replace(Regex("""(?i)\b[\p{L}\d]+(?:[.,]\d+)?\s*(?:%|proc(?:ent\w*|\.)?)"""), " ")
}
