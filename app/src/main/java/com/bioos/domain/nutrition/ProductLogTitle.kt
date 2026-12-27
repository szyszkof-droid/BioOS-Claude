package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.format.PolishNumbers

object ProductLogTitle {
    private val amountSuffix = Regex(""": \d+(?:[.,]\d+)? g$""")
    private val dishGramsSuffix = Regex("""\s*\((\d+(?:[.,]\d+)?)\s*g(?:\s+z\s+(\d+(?:[.,]\d+)?)\s*g)?( ~)?\)$""")
    private val dishPortionsSuffix = Regex("""\s*\(\d+(?:[.,]\d+)?\s+z\s+\d+\s+porcji([^)]*)\)$""")

    internal fun ingredientSummary(refs: List<IngredientRef>): String =
        refs.joinToString(", ") { "${it.name} ${AiMenuIngredients.formatGrams(it.grams)} g" }

    fun format(name: String, grams: Double): String =
        "$name: ${PolishNumbers.trimmed(Math.round(grams * 10.0) / 10.0)} g"

    /** Recognize the scanner's generated title using the original ingredient, including branded products, and keep partial dish weights in sync after editing. */
    fun current(log: NutritionLogEntity, edited: List<IngredientRef>? = null, refreshWhole: Boolean = false): String {
        val title = log.mealDescription
        if (log.estimateSource != EstimateSource.DATABASE) return title
        if (edited != null && edited.isNotEmpty() && edited.all { it.grams.isFinite() && it.grams > 0.0 }) {
            val origList = IngredientsJson.decode(log.ingredientsJson)
            // Odtwarzaj jedynie dokładny podpis zapisany z listą składników.
            // Masa całego dania może pozostać taka sama po zmianie produktu.
            if (!origList.isNullOrEmpty() && origList.all { it.grams.isFinite() && it.grams > 0.0 }) {
                val summary = ingredientSummary(origList)
                if (title == summary) return ingredientSummary(edited)
                val suffix = " ($summary)"
                if (title.endsWith(suffix)) return title.removeSuffix(suffix) + " (${ingredientSummary(edited)})"
            }
            val oldSum = origList?.sumOf { it.grams }
            val newSum = edited.sumOf { it.grams }
            if (oldSum != null && kotlin.math.abs(newSum - oldSum) > 1e-6) {
                val dm = dishGramsSuffix.find(title)
                if (dm != null) {
                    val base = title.substring(0, dm.range.first)
                    // An unchanged whole-dish description is part of the original quick-edit record.
                    // The diary editor explicitly rebuilds it together with its preview.
                    if (!refreshWhole && isWhole(dm)) return title
                    val extra = dm.groupValues[3]
                    return "$base (${AiMenuIngredients.formatGrams(newSum)} g$extra)"
                }
                val pm = dishPortionsSuffix.find(title)
                if (pm != null) {
                    val base = title.substring(0, pm.range.first)
                    val extra = pm.groupValues[1]
                    return "$base (${AiMenuIngredients.formatGrams(newSum)} g$extra)"
                }
            }
        }
        if (!title.endsWith(" g")) return title
        val suffix = amountSuffix.find(title) ?: return title
        val original = IngredientsJson.decode(log.ingredientsJson)?.singleOrNull() ?: return title
        if (original.productId == null) return title
        val name = title.substring(0, suffix.range.first)
        if (name != original.name && !(name.startsWith("${original.name} (") && name.endsWith(")"))) return title
        val item = if (edited == null) original else edited.singleOrNull() ?: return name
        if (!item.grams.isFinite() || item.grams <= 0.0) return title
        return format(if (item.productId == original.productId) name else item.name, item.grams)
    }

    private fun isWhole(match: MatchResult): Boolean {
        fun grams(index: Int) = match.groupValues[index].replace(',', '.').toDoubleOrNull()
        return grams(2) != null && grams(1) == grams(2)
    }

    private fun displayTitle(log: NutritionLogEntity): String {
        val title = current(log)
        if (log.estimateSource != EstimateSource.DATABASE) return title
        val match = dishGramsSuffix.find(title) ?: return title
        // Only the approximate whole uses the sum of raw ingredients. Do not
        // reinterpret the weight of cooked food as the weight of raw ingredients.
        if (!isWhole(match) || match.groupValues[3].isBlank()) return title
        val refs = IngredientsJson.decode(log.ingredientsJson) ?: return title
        if (refs.isEmpty() || refs.any { !it.grams.isFinite() || it.grams <= 0.0 }) return title
        val grams = refs.sumOf { it.grams }
        if (kotlin.math.abs(grams - match.groupValues[1].replace(',', '.').toDouble()) <= 0.5) return title
        return title.substring(0, match.range.first) + " (" + AiMenuIngredients.formatGrams(grams) + " g ~)"
    }

    fun forDisplay(log: NutritionLogEntity): NutritionLogEntity {
        val title = displayTitle(log)
        return if (title == log.mealDescription) log else log.copy(mealDescription = title)
    }
}
