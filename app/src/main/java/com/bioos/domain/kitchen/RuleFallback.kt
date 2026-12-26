package com.bioos.domain.kitchen

/** Wynik reguł z kodu: polecenia dodania składników i fragmenty, których reguły nie rozumieją (nic nie jest zgadywane). */
data class FallbackPlan(val calls: List<ToolCall.AddIngredient>, val ignored: List<String>)

/**
 * Zapasowa ścieżka bez modelu (gdy odpowiedź AI jest nie do odczytania nawet po ponowieniu): rozpoznaje WYŁĄCZNIE listę składników
 * z ilością — „200 g serka wiejskiego Piątnica, 10 g kakao, 100 g masła, 2 jajka”. Wszystko inne trafia do „zignorowanych”.
 * „ml” jest pomijane (gęstość nieznana — nie przeliczamy na gramy).
 */
object RuleFallback {
    private val SPLIT = Regex("""\s*(?:\s+oraz\s+|\s+i\s+(?=\d))\s*""")
    private val ITEM = Regex(
        """^(?:dodaj(?:ę|e)?|dorzuć|dorzucam|wrzucam|do\s+garnka|jeszcze)?\s*(\d+(?:[.,]\d+)?)\s*(g|gr|gram\w*|dag|kg|ml|l|szt\.?|sztuk\w*)?\s+(?:z\s+)?(.+?)[.!?]*$""",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): FallbackPlan {
        val calls = mutableListOf<ToolCall.AddIngredient>()
        val ignored = mutableListOf<String>()
        for (raw in IngredientDictation.normalizeFractions(text).split(IngredientDictation.listSeparator).flatMap { it.split(SPLIT) }) {
            val seg = raw.trim().trimEnd('.', '!')
            if (seg.isEmpty()) continue
            if (IngredientDictation.invalidExpression(seg) || IngredientDictation.conflictingAmounts(seg)) {
                ignored += seg
                continue
            }
            val m = ITEM.find(seg)
            if (m == null) { ignored += seg; continue }
            val num = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            val unit = m.groupValues[2].lowercase()
            val phrase = m.groupValues[3].trim()
            if (num == null || num <= 0.0 || phrase.isEmpty()) { ignored += seg; continue }
            val q = when {
                unit == "g" || unit == "gr" || unit.startsWith("gram") -> Quantity(grams = num)
                unit == "dag" -> Quantity(grams = num * 10)
                unit == "kg" -> Quantity(grams = num * 1000)
                unit == "ml" || unit == "l" -> { ignored += "$seg (płyny w ml/l — podaj w gramach)"; continue }
                unit.startsWith("szt") || unit.startsWith("sztuk") || unit.isEmpty() -> Quantity(pieces = num)
                else -> { ignored += seg; continue }
            }
            calls += ToolCall.AddIngredient(phrase, q)
        }
        return FallbackPlan(calls, ignored)
    }
}
