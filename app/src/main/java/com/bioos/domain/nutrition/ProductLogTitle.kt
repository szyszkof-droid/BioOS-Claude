package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.format.PolishNumbers

object ProductLogTitle {
    private val amountSuffix = Regex(""": \d+(?:[.,]\d+)? g$""")
    private val dishGramsSuffix = Regex("""\s*\((\d+(?:[.,]\d+)?)\s*g\s+z\s+(\d+(?:[.,]\d+)?)\s*g([^)]*)\)$""")
    private val dishPortionsSuffix = Regex("""\s*\(\d+(?:[.,]\d+)?\s+z\s+\d+\s+porcji([^)]*)\)$""")

    internal fun ingredientSummary(refs: List<IngredientRef>): String =
        refs.joinToString(", ") { "${it.name} ${AiMenuIngredients.formatGrams(it.grams)} g" }

    fun format(name: String, grams: Double): String =
        "$name: ${PolishNumbers.trimmed(Math.round(grams * 10.0) / 10.0)} g"

    /** Recognize the scanner's generated title using the original ingredient, including branded products, and keep partial dish weights in sync after editing. */
    fun current(log: NutritionLogEntity, edited: List<IngredientRef>? = null): String {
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
            if (oldSum != null && kotlin.math.abs(newSum - oldSum) >= 0.5) {
                val dm = dishGramsSuffix.find(title)
                if (dm != null) {
                    val a = dm.groupValues[1].replace(',', '.').toDoubleOrNull()
                    val b = dm.groupValues[2].replace(',', '.').toDoubleOrNull()
                    if (a != null && b != null && kotlin.math.abs(a - b) >= 0.5) {
                        val base = title.substring(0, dm.range.first)
                        val extra = dm.groupValues[3]
                        return "$base (${PolishNumbers.trimmed(Math.round(newSum * 10.0) / 10.0)} g$extra)"
                    }
                }
                val pm = dishPortionsSuffix.find(title)
                if (pm != null) {
                    val base = title.substring(0, pm.range.first)
                    val extra = pm.groupValues[1]
                    return "$base (${PolishNumbers.trimmed(Math.round(newSum * 10.0) / 10.0)} g$extra)"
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

    fun forDisplay(log: NutritionLogEntity): NutritionLogEntity {
        val title = current(log)
        return if (title == log.mealDescription) log else log.copy(mealDescription = title)
    }
}
