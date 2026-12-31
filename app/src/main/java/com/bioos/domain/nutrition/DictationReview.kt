package com.bioos.domain.nutrition

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.MeasureOutcome
import com.bioos.domain.kitchen.MeasureResolver
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductSearch

/** Non-destructive hints. The transcript remains the source until the user accepts a proposal. */
internal object DictationReview {
    data class Split(val text: String, val product: String, val fused: String)

    private val protected = Regex("""(?i)%|(?<!\p{L})(?:bez|nie|zamiast|procent\p{L}*|minus)(?!\p{L})""")
    private val fraction = Regex("""(?i)^(p[oóu][łl])(\p{L}{4,})(?=$|\s+(?:i|oraz)\s)""")
    private val joined = Regex("""(?i)^(?:(?:\d+|${IngredientDictation.ONES})\s+)?(\p{L}{4,})(i)(?=\s+(?:\d+|${IngredientDictation.ONES})\s+(?:(?:g|kg|ml|l)\s+)?(?!(?:kg|ml)(?!\p{L}))\p{L}{2,})""")

    fun propose(utterance: String): Split? {
        val text = utterance.trim()
        if (protected.containsMatchIn(text)) return null
        fraction.find(text)?.let {
            val name = it.groupValues[2]
            return Split("pół " + text.drop(it.groupValues[1].length), name, it.value)
        }
        joined.find(text)?.let {
            val name = it.groupValues[1]
            return Split(text.replaceRange(it.range, it.value.dropLast(1) + " i"), name, name + "i")
        }
        return null
    }

    /** Require independent lexical evidence for the split. Never substitute a similar brand. */
    fun supports(proposal: Split, matched: List<EditableMenuIngredient>): Boolean {
        val first = matched.firstOrNull() ?: return false
        val products = listOfNotNull(first.product) + first.localCandidates
        val name = PolishText.fold(proposal.product)
        return products.any { card ->
            ProductSearch.identifies(proposal.product, card) &&
                (listOfNotNull(card.name, card.polishLabel) + card.aliases).any {
                    PolishText.fold(it.substringBefore(',').trim()) == name
                }
        }
    }

    // Two or more digits in a count warrant a separate check before saving a dictated meal.
    // The acknowledgement refers to this exact row, never to its reusable list position.
    fun needsCountCheck(row: EditableMenuIngredient): Boolean {
        if (row.manualGrams || !row.isDbMatched) return false
        val quantity = QuantityParser.parse(row.rawText)
        return quantity.grams == null && (quantity.pieces ?: 0.0) >= 10.0
    }

    fun conversionNote(row: EditableMenuIngredient): String? {
        if (row.manualGrams) return null
        AiMenuIngredients.servingFactor(row.rawText)?.let { factor ->
            return "To $factor × masa całej porcji. Podaj masę zjedzonej części w gramach."
        }
        val product = row.product ?: return null
        val grams = row.parsedGrams ?: return null
        val quantity = QuantityParser.parse(row.rawText)
        if (quantity.grams != null) return null
        val count = quantity.pieces
        if (count != null && count > 0) {
            val each = AiMenuIngredients.formatGrams(grams / count)
            return "Przyjęto około $each g na jednostkę. Czy masa zgadza się z Twoją porcją?"
        }
        if (quantity.house == null && quantity.ml == null) return null
        val result = MeasureResolver.resolve(row.rawText, product, AiMenuIngredients.searchQueryFor(row.rawText))
        val note = (result as? MeasureOutcome.Grams)?.takeIf { kotlin.math.abs(it.grams - grams) < 0.1 }?.note
        return listOfNotNull(note, "Sprawdź przeliczenie objętości na gramy.").joinToString(" ")
    }

    fun problems(rows: List<EditableMenuIngredient>, accepted: Map<Int, EditableMenuIngredient> = emptyMap()) =
        rows.indices.filter {
            val row = rows[it]
            if (row.isDbMatched) needsCountCheck(row) && accepted[row.id] !== row
            else row.product != null || row.rawText.isNotBlank() || row.conflict != null
        }

    fun replaceIfCurrent(
        rows: List<EditableMenuIngredient>, original: EditableMenuIngredient, replacement: EditableMenuIngredient
    ) = rows.map { row ->
        if (row !== original) row
        else replacement.copy(id = row.id).let {
            if (row.needsScopeConfirmation) it.requireScopeChoice() else it
        }
    }
}
