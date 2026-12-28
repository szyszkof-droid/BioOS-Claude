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
    data class Replace(val target: String, val replacement: String, val hasQuantity: Boolean,
                       val preserve: String? = null) : SpeechEdit
    /** „zwiększ porcje ×2”, „podwój porcje”, „pomnóż porcje razy 2” ([factor]) albo „przelicz na 4 porcje” ([portions]) — skalowanie szkicu, nie produkt. */
    data class ScalePortions(val factor: Double?, val portions: Int?) : SpeechEdit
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

    private val source = Regex("""(?i)\s+(?:ze? (?:tego )?szkicu|z (?:tej )?listy(?: składników)?)$""")
    private val protect = Regex("""(?i)^(.+?)\s*,?\s+(?:ale|lecz|i)\s+nie\s+(?:usuwaj|kasuj|skre[śs]laj|wyrzucaj)\s+(.+)$""")
    private fun clean(s: String) = s.trim().trimEnd('.', '!', '?', ',', ';').trim().replace(source, "").trim()

    private fun hasQuantity(phrase: String): Boolean {
        val core = withoutPercents(phrase)
        return core.any { it.isDigit() } || NUMBER_WORD.containsMatchIn(core) || MEASURE_WORD.containsMatchIn(core)
    }

    private fun isOnlyAmount(phrase: String): Boolean = ONLY_AMOUNT.matches(phrase.trim())

    private const val SCALE_TARGET = """(?:porcj\p{L}*|ilo[śs][ćc]\p{L}*|sk[łl]adnik\p{L}*|przepis\p{L}*|szkic\p{L}*|wszystko)"""
    private val SCALE_FACTOR = Regex("""^(?:prosz[ęe]\s+)?(?:zwiększ|zwieksz|pomnóż|pomnoz|przemnóż|przemnoz|przelicz|zmniejsz)\s+$SCALE_TARGET\s*(?:razy|x|×|\*)\s*(\d+(?:[.,]\d+)?)$""", RegexOption.IGNORE_CASE)
    private val SCALE_ADVERB = Regex("""^(?:prosz[ęe]\s+)?(?:zwiększ|zwieksz|zmniejsz|pomnóż|pomnoz)\s+$SCALE_TARGET\s+(dwukrotnie|trzykrotnie|czterokrotnie)$""", RegexOption.IGNORE_CASE)
    private val SCALE_WORD = Regex("""^(?:prosz[ęe]\s+)?(podwój|podwoj|potrój|potroj)(?:\s+$SCALE_TARGET)?$""", RegexOption.IGNORE_CASE)
    private val SCALE_HALF = Regex("""^(?:prosz[ęe]\s+)?(?:zmniejsz|podziel)\s+$SCALE_TARGET\s+(?:o\s+połowę|o\s+polowe|na\s+pół|na\s+pol|przez\s+(?:2|dwa))$""", RegexOption.IGNORE_CASE)
    private val SCALE_TO = Regex("""^(?:prosz[ęe]\s+)?(?:przelicz|zmień|zmien|ustaw|zrób|zrob)\s+(?:(?:przepis|sk[łl]adniki|szkic|porcje)\s+)?(?:na|do)\s+(\d{1,2})\s+porcj\p{L}*$""", RegexOption.IGNORE_CASE)

    /** Polecenie skalowania porcji (rozpoznane W KODZIE, przed dodawaniem produktów). */
    private fun scale(t: String): SpeechEdit.ScalePortions? {
        fun scaled(factor: Double): SpeechEdit.ScalePortions {
            val divide = t.split(' ').any { it.equals("zmniejsz", ignoreCase = true) }
            return SpeechEdit.ScalePortions(if (divide) 1.0 / factor else factor, null)
        }
        SCALE_FACTOR.matchEntire(t)?.let { m ->
            m.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.let { return scaled(it) }
        }
        SCALE_ADVERB.matchEntire(t)?.let { m ->
            return scaled(when (m.groupValues[1].lowercase()) { "dwukrotnie" -> 2.0; "trzykrotnie" -> 3.0; else -> 4.0 })
        }
        SCALE_WORD.matchEntire(t)?.let { m -> return SpeechEdit.ScalePortions(if (m.groupValues[1].lowercase().startsWith("podw")) 2.0 else 3.0, null) }
        if (SCALE_HALF.matches(t)) return SpeechEdit.ScalePortions(0.5, null)
        SCALE_TO.matchEntire(t)?.let { m -> m.groupValues[1].toIntOrNull()?.takeIf { it > 0 }?.let { return SpeechEdit.ScalePortions(null, it) } }
        return null
    }

    fun parse(text: String): SpeechEdit? {
        val raw = text.trim().trimEnd('.', '!', '?').trim()
        val protection = protect.matchEntire(raw)
        val t = protection?.groupValues?.get(1)?.trimEnd(',') ?: raw
        if (t.isEmpty() || DraftCorrection.parse(t) != null) return null
        if (protection != null && !SWAP.matches(t) && !INSTEAD.matches(t)) return null
        scale(t)?.let { return it }
        (SWAP.matchEntire(t) ?: INSTEAD.matchEntire(t))?.let { m ->
            val target = clean(m.groupValues[1])
            val replacement = clean(m.groupValues[2])
            if (target.isNotEmpty() && replacement.isNotEmpty() && !META_TARGET.containsMatchIn(target) && !isOnlyAmount(replacement)) {
                return SpeechEdit.Replace(target, replacement, hasQuantity(replacement),
                    protection?.groupValues?.get(2)?.let(::clean))
            }
        }
        REMOVE.matchEntire(t)?.let { m -> clean(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return SpeechEdit.Remove(it) } }
        REPLACE.matchEntire(t)?.let { m ->
            // „Poprawka 150” zmienia ilość przez IngredientDictation, także przed kolejnym składnikiem.
            if (IngredientDictation.parse(t).leadingFix != null) return null
            val phrase = clean(m.groupValues[1].ifEmpty { m.groupValues[2] })
            if (phrase.isNotEmpty()) return SpeechEdit.ReplaceLast(phrase, hasQuantity = hasQuantity(phrase))
        }
        return null
    }

    /** Procent tłuszczu to wariant produktu, nie ilość: „mleko 2%”, „mleko dwa procent”, „3,2 proc.” — te liczby nie liczą się jako ilość. */
    private fun withoutPercents(phrase: String): String =
        phrase.replace(Regex("""(?i)\b[\p{L}\d]+(?:[.,]\d+)?\s*(?:%|proc(?:ent\w*|\.)?)"""), " ")
}
