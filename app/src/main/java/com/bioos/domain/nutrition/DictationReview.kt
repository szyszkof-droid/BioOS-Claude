package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductSearch

/** Non-destructive hints. The transcript remains the source until the user accepts a proposal. */
internal object DictationReview {
    data class Split(val text: String, val product: String, val fused: String)

    private val protected = Regex("""(?iu)%|(?<!\p{L})(?:bez|nie|zamiast|procent\p{L}*|minus)(?!\p{L})""")
    private val fraction = Regex("""(?iu)^(p[oóu][łl])(\p{L}{4,})(?=$|\s+(?:i|oraz)\s)""")
    private val joined = Regex("""(?iu)^(?:(?:\d+|${IngredientDictation.ONES})\s+)?(\p{L}{4,})(i)(?=\s+(?:\d+|${IngredientDictation.ONES})\s+(?:(?:g|kg|ml|l)\s+)?(?!(?:kg|ml)(?!\p{L}))\p{L}{2,})""")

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

    fun problems(rows: List<EditableMenuIngredient>) = rows.indices.filter {
        val row = rows[it]
        !row.isDbMatched && (row.product != null || row.rawText.isNotBlank() || row.conflict != null)
    }

    fun replaceIfCurrent(
        rows: List<EditableMenuIngredient>, original: EditableMenuIngredient, replacement: EditableMenuIngredient
    ) = rows.map { if (it === original) replacement.copy(id = it.id) else it }
}
