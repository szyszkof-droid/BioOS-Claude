package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText

/** Normalizacja formy liczby przed podziałem zdania na składniki. */
internal object SpokenAmounts {
    private val comma = Regex("""(?<![\d.,])(\d+)[ \t]*,[ \t]*(?=\d)""")
    private val beforePercent = Regex("""(?<=\d)[ \t]+(?=%)""")
    private val fraction = Regex(
        """(?i)(?<![\p{L}\d])(jedn[aąe]|dwie|dwa|trzy|cztery|pi[ęe][ćc]|sze[śs][ćc]|siedem|\d+)\s+(trzeci[aeą]|trzecich|czwart[aeą]|czwartych|pi[ąa]t[aeą]|pi[ąa]tych|[óo]sm[aeą]|[óo]smych)(?![\p{L}\d])"""
    )
    private val clock = Regex(
        """(?i)(^|[;,\n]\s*)o\s+(?:godz(?:inie|\.)?\s*)?(?:[01]?\d|2[0-3])(?::[0-5]\d)?\s*,?\s+(?=(?:zjad[łl]|wypi[łl]|jad[łl]|spo[żz]y[łl])(?:em|am)\b)"""
    )
    private val soft = Regex(
        """(?i)(^|[;,\n]\s*|\s+(?:oraz|i)\s+)(?:(?:zjad[łl]|wypi[łl]|jad[łl]|spo[żz]y[łl])(?:em|am)\s+|(?:daj|dodaj|dorzu[ćc])\s+)?(?:oko[łl]o|ok\.?|mniej wi[ęe]cej|ze)\s+(?=${IngredientDictation.NUMBER}(?!\p{L}))"""
    )
    private val foodVerb = Regex("""(?i)(^|[;,\n]\s*|\s+(?:i|oraz)\s+)daj\s+(?=${IngredientDictation.NUMBER}(?!\p{L}))""")

    // Nazwy mieszanek mogą zawierać liczebnik i nazwę grupy surowców.
    // Samodzielna miara w następnym fragmencie nadal rozpoczyna składnik.
    private val blend = Regex("""(?i)^\d+\s+(?:ziaren|zb[oó][zż]|nasion|z[iI][oó][łl]|owoc[oó]w|warzyw|bakalii|orzech[oó]w|smak[oó]w)(?!\p{L})""")
    fun inBlend(text: String) = blend.containsMatchIn(text)

    fun numeric(raw: String): String {
        val compact = beforePercent.replace(comma.replace(raw) { it.groupValues[1] + "," }, "")
        return fraction.replace(compact) { m ->
            val n = PolishNumberWords.normalize(PolishText.fold(m.groupValues[1])).toIntOrNull() ?: return@replace m.value
            val d = when (PolishText.fold(m.groupValues[2]).take(3)) {
                "trz" -> 3
                "czw" -> 4
                "pia" -> 5
                else -> 8
            }
            if (n in 1 until d) "$n/$d" else m.value
        }
    }

    fun meal(raw: String): String {
        val withoutClock = clock.replace(numeric(raw)) { it.groupValues[1] }
        val clean = soft.replace(withoutClock) { it.groupValues[1] }
        return foodVerb.replace(clean) { it.groupValues[1] }
    }
}
