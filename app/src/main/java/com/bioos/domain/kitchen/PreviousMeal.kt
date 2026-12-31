package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.LogAdd
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch

/** Lokalny podgląd jednego wpisu. Każdy warunek musi wskazywać dokładnie jedną pozycję. */
internal data class PreviousMeal(val meal: MealType, private val modifiers: String) {
    fun adjust(original: List<IngredientRef>, cards: Map<Long, ProductData>,
               exclusions: List<FoodExclusion>): List<IngredientRef>? {
        if (original.size !in 1..LogAdd.MAX_INGREDIENTS) return null
        val products = original.map { item ->
            val card = cards[item.productId] ?: return null
            if (card.name != item.name || card.portionBased || !item.grams.isFinite() || item.grams <= 0.0) return null
            card
        }
        val adjusted = mutableMapOf<Int, Double>()
        if (modifiers.isNotEmpty()) for (clause in modifiers.split(separator)) {
            val command = operation.matchEntire(clause.trim()) ?: return null
            val query = command.groupValues[2].trim()
            if (query.any(Char::isDigit)) return null
            val index = products.indices.singleOrNull { ProductSearch.identifies(query, products[it]) } ?: return null
            if (index in adjusted) return null
            val multiplier = when (command.groupValues[1]) {
                "bez" -> 0.0
                "z polowa", "z pol" -> 0.5
                "z cwiartka" -> 0.25
                else -> return null
            }
            adjusted[index] = if (multiplier == 0.0) 0.0 else {
                val piece = products[index].pieceWeightG ?: return null
                if (piece != original[index].grams) return null
                multiplier * piece
            }
        }
        return original.mapIndexedNotNull { i, item ->
            val amount = adjusted[i] ?: item.grams
            if (amount == 0.0) return@mapIndexedNotNull null
            if (ExclusionFilter.matchProduct(products[i], exclusions) != null) return null
            item.copy(grams = amount)
        }.takeIf { it.isNotEmpty() }
    }

    companion object {
        private val whitespace = Regex("\\s+")
        private val prefix = Regex("""^(?:powtorz |skopiuj |przywroc )?(?:(wczorajsz[aey]) )?(drugie sniadanie|sniadanie|obiad|kolacj[ae]|przekask[ae])( z wczoraj)?(?: (.*))?$""")
        private val separator = Regex("""\s*(?:,\s*(?:i |oraz )?|\s+(?:i|oraz)\s+)""")
        private val operation = Regex("""(bez|z polowa|z pol|z cwiartka) (.+)""")
        fun parse(text: String): PreviousMeal? {
            val cleaned = PolishText.fold(text.trim().trimEnd('.', '!')).replace(whitespace, " ")
            val match = prefix.matchEntire(cleaned) ?: return null
            val (before, meal, after, tail) = match.destructured
            if (before.isEmpty() && after.isEmpty()) return null
            val type = when (meal) {
                "drugie sniadanie" -> MealType.SECOND_BREAKFAST
                "sniadanie" -> MealType.BREAKFAST
                "obiad" -> MealType.LUNCH
                "kolacja", "kolacje" -> MealType.DINNER
                else -> MealType.SNACK
            }
            return PreviousMeal(type, tail)
        }
    }
}
