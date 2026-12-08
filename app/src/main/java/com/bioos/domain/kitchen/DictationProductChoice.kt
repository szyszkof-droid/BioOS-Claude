package com.bioos.domain.kitchen

import com.bioos.domain.dishes.GenericVariants
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.Qualifiers
import com.bioos.domain.products.UsageStat

object DictationProductChoice {
    data class Suggestion(val product: ProductData, val reason: String)

    private val percent = Regex("""\d+(?:[.,]\d+)?\s*%""")
    private val neutral = setOf("uht", "pasteryzowane", "pasteryzowany", "pasteryzowana")

    private fun key(name: String, brand: String = ""): List<String> {
        val brandWords = PolishText.tokens(brand)
        return PolishText.tokens(name.replace(percent, " ")).filterNot { it in neutral || it in brandWords }.map(PolishText::canon)
    }

    fun choose(phrase: String, products: List<ProductData>, usage: Map<Long, UsageStat>,
               exclusions: List<FoodExclusion>): Suggestion? {
        val query = key(phrase)
        if (query.isEmpty()) return null
        val qualifiers = Qualifiers.parse(phrase)
        val equivalent = products.filter { p ->
            val brand = p.brand.orEmpty()
            val requested = key(phrase, brand)
            val name = key(p.name, brand)
            val matches = name == requested || (requested == listOf("masl") && name in listOf(listOf("masl", "extr"), listOf("masl", "ekstr")))
            p.qualityNote == null && !p.portionBased && !p.isUnconfirmedAiEstimate &&
                requested.isNotEmpty() && matches && Qualifiers.satisfies(qualifiers, p) &&
                ExclusionFilter.matchProduct(p, exclusions) == null
        }.distinctBy { it.barcode ?: "${it.name}|${it.brand}|${it.id}" }
        equivalent.filter { it.id in usage }.maxByOrNull { usage.getValue(it.id).lastMs }?.let {
            return Suggestion(it, "Ostatnio używany produkt")
        }
        return equivalent.takeIf { it.isNotEmpty() }?.let { Suggestion(GenericVariants.middle(it), "Wariant do sprawdzenia") }
    }
}
