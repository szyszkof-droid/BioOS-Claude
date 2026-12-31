package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.UsdaNameMap

/** Conservative hints for translation review. Unknown nouns never certify or reject a translation. */
internal object IngredientAnchors {
    private val boundary = Regex("""(?i)[,;:.!?()\d]|\s+(?:i|oraz|and|then|potem)\s+""")
    private val modifiers = setOf("surow", "mielon", "swiez", "gotowan", "wedzon", "smazon", "pieczon")
    private fun stem(token: String): String =
        if (token.length >= 4) token.removeSuffix("a").removeSuffix("y").removeSuffix("o").removeSuffix("u") else token

    private val concepts by lazy {
        val pairs = mutableMapOf<String, MutableSet<String>>()
        for (rule in UsdaNameMap.rules) {
            val parts = rule.description.lowercase().split(',').map(String::trim)
            val group = if (parts.first() in setOf("beverages", "cereals", "spices", "nuts", "seeds", "fish", "oil"))
                parts.getOrNull(1) ?: continue else parts.first()
            val key = PolishText.tokens(group).firstOrNull { it.length >= 3 } ?: continue
            val names = listOf(rule.name.substringBefore(',')) + rule.aliases
            val tokens = names.flatMap { PolishText.tokens(it) }.filter { it.length >= 4 && it.all(Char::isLetter) }
            for (token in tokens + key) {
                if (modifiers.any(token::startsWith)) continue
                pairs.getOrPut(stem(token)) { mutableSetOf() }.add(key)
            }
        }
        pairs.mapNotNull { (word, groups) -> groups.singleOrNull()?.let { word to it } }.toMap()
    }

    /** Stop before the next clause or quantity to avoid binding another ingredient's name. */
    fun after(step: String, offset: Int): Set<String> {
        val end = boundary.find(step, offset)?.range?.first ?: step.length
        val words = PolishText.tokens(step.substring(offset, end))
        return words.take(4).mapNotNull { concepts[stem(it)] }.toSet()
    }
}
