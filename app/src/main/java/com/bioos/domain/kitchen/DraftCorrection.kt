package com.bioos.domain.kitchen

import com.bioos.domain.ingredients.QuantityGrammar
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch

/** Polecenia odnoszące się do istniejącego stanu. Nierozstrzygnięte nigdy nie są listą zakupów. */
internal sealed interface DraftCorrection {
    data class Clarify(val message: String) : DraftCorrection
    data class Change(val product: String, val previous: Double, val grams: Double) : DraftCorrection {
        fun applyTo(draft: KitchenDraft, cards: Map<Long, ProductData>): KitchenDraft? {
            val lines = draft.ingredients
            val index = lines.indices.singleOrNull { i ->
                val card = cards[lines[i].productId] ?: return@singleOrNull false
                ProductSearch.identifies(product, card)
            } ?: return null
            val line = lines[index]
            if (kotlin.math.abs(line.grams - previous) > 0.000001 || !line.grams.isFinite() ||
                cards[line.productId]?.portionBased != false || PendingState.key(line.name) in draft.pendingQuantities) return null
            return draft.copy(ingredients = lines.mapIndexed { i, item ->
                if (i == index) item.copy(grams = grams) else item
            })
        }
    }

    companion object {
        private val history = Regex("""^(?:wroc do|przywroc|cofnij do) (?:poprzedni\w*|wczesniejsz\w*) (?:ilos\w*|wag\w*|gramatur\w*)\b""")
        private val veto = Regex("""\bnie\s+(?:(?:chce|chcemy|wolno|nalezy|trzeba)\s+)?(?:usuwaj|usun|skreslaj|skresl|kasuj|skasuj|wywalaj|wyrzucaj|wyrzuc|zmieniaj|zmien|zamieniaj|zamien|podmieniaj|podmien|zapisuj|zapisz|wyczysc|czysc|przeliczaj|przelicz)\b""")
        private val contrast = Regex("""^nie\s+(.+?)\s*,?\s+(?:tylko|lecz|a)\s+(.+)$""", RegexOption.IGNORE_CASE)
        private val mass = Regex("""(\d+(?:[.,]\d+)?)\s*(kg|dag|dkg|g|(?:kilo|deka)?gram(?:y|ow|a)?)?(?:\s+(.+))?""")
        private val spaces = Regex("""\s+""")
        private val unsure = Clarify("Podaj nazwę składnika i jego nową masę z jednostką. Nie zmieniono szkicu.")

        private fun side(s: String): List<String>? {
            val value = PolishNumberWords.normalizeKeepingWords(s.trim().trimEnd(','))
            val match = mass.matchEntire(PolishText.fold(value)) ?: return null
            return match.groupValues.toMutableList().apply {
                match.groups[3]?.let { this[3] = value.substring(it.range) }
            }
        }

        fun parse(text: String): DraftCorrection? {
            val t = text.trim().trimEnd('.', '!').replace(spaces, " ")
            val folded = PolishText.fold(t)
            if (history.containsMatchIn(folded)) {
                return Clarify("Nie mam pewnej historii ilości tego składnika. Podaj poprzednią masę z jednostką.")
            }
            if (veto.containsMatchIn(folded)) {
                return Clarify("Nic nie usuwam ani nie zapisuję. Aby cofnąć wpis, sprawdź go w dzienniku i wybierz Cofnij.")
            }
            val m = contrast.matchEntire(t) ?: return null
            val old = side(m.groupValues[1]) ?: return unsure
            val new = side(m.groupValues[2]) ?: return unsure
            val product = listOf(old[3], new[3]).filter(String::isNotBlank).distinct().singleOrNull() ?: return unsure
            if (product.any(Char::isDigit)) return unsure
            fun grams(part: List<String>, other: List<String>): Double? {
                val unit = part[2].ifBlank { other[2] }
                if (unit.isEmpty()) return null
                return QuantityGrammar.parse(part[1] + " " + unit).grams?.takeIf {
                    it.isFinite() && it > 0 && it <= DefaultKitchenToolExecutor.MAX_GRAMS
                }
            }
            return Change(product, grams(old, new) ?: return unsure, grams(new, old) ?: return unsure)
        }
    }
}
