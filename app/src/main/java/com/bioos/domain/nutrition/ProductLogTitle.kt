package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.format.PolishNumbers

object ProductLogTitle {
    private val amountSuffix = Regex(""": \d+(?:[.,]\d+)? g$""")

    fun format(name: String, grams: Double): String =
        "$name: ${PolishNumbers.trimmed(Math.round(grams * 10.0) / 10.0)} g"

    /** Recognize the scanner's generated title using the original ingredient, including branded products. */
    fun current(log: NutritionLogEntity, edited: List<IngredientRef>? = null): String {
        val title = log.mealDescription
        if (log.estimateSource != EstimateSource.DATABASE || !title.endsWith(" g")) return title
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
