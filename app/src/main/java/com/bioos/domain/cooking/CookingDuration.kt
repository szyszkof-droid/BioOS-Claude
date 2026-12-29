package com.bioos.domain.cooking

import com.bioos.domain.kitchen.PolishNumberWords
import com.bioos.domain.products.PolishText

/** Ten sam zapis czasu dla mowy i podpowiedzi przepisu. Wskazówka dotyczy jednej czynności. */
internal object CookingDuration {
    private const val NUMBER = """\d+(?:[.,]\d+)?"""
    private const val UNIT = """godzin(?:a|e|y)?|godz|h|kwadrans(?:a|e|y|ow)?|minut(?:a|e|y)?|min|sekund(?:a|e|y)?|sek|s"""
    private val expression = Regex(
        """(?<![\p{L}\d.,])(?:($NUMBER)(?:\s*[-–—]\s*($NUMBER))?\s*)?($UNIT)(?![\p{L}\d])"""
    )
    private val join = Regex("""\s*(?:,|i|oraz)?\s*""")
    private val mix = Regex("""\b(godzine|godzina|minuta|minute)\s+i\s+pol\b""")
    private val gap = Regex("""(?<=\d),\s+(?=\d)""")

    fun minutes(raw: String, command: Boolean): Double? {
        val folded = PolishText.fold(raw).replace(gap, ",")
            .replace(Regex("""\b(godz|min|sek)\.(?=\s|$)"""), "$1")
            .replace(Regex("""(?<=\p{L})[,;](?=\s)"""), " ")
            .replace(mix) { "1.5 " + it.groupValues[1] }
        val text = PolishNumberWords.normalizeKeepingWords(folded).trim().trimEnd('.', '!')
        if (command) text.toDoubleOrNull()?.let { return it.takeIf { value -> value > 0 && value <= 1440 } }
        var end = -1
        var scale = Double.POSITIVE_INFINITY
        var total = 0.0
        for (m in expression.findAll(text)) {
            val unit = m.groupValues[3]
            val rawValue = m.groupValues[2].ifEmpty { m.groupValues[1] }
            val value = if (rawValue.isNotEmpty()) rawValue.replace(',', '.').toDoubleOrNull() ?: return null
                else if (unit in setOf("godzina", "godzine", "godziny", "kwadrans", "minuta", "minute", "sekunda", "sekunde")) 1.0
                else continue
            val multiplier = when {
                unit == "h" || unit.startsWith("godz") -> 60.0
                unit.startsWith("kwadrans") -> 15.0
                unit.startsWith("min") -> 1.0
                else -> 1.0 / 60.0
            }
            if (end < 0 && command && m.range.first != 0) return null
            if (end >= 0 && (multiplier >= scale || !join.matches(text.substring(end, m.range.first)))) break
            total += value * multiplier
            scale = multiplier
            end = m.range.last + 1
        }
        if (command && end != text.length) return null
        return total.takeIf { it.isFinite() && it > 0 && (command || it <= 1440) }
    }
}
