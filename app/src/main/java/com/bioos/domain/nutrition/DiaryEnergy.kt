package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.products.LabelChecks
import com.bioos.domain.products.ProductSource
import org.json.JSONArray
import kotlin.math.roundToInt

object DiaryEnergy {
    // This value belongs to the logged portion, never to the catalog product.
    private const val LABEL_KCAL = "originalPortionLabelKcal"

    fun productId(log: NutritionLogEntity): Long? =
        if (log.estimateSource == EstimateSource.DATABASE) IngredientsJson.decode(log.ingredientsJson)?.singleOrNull()?.productId else null

    fun isLabel(source: String?) = source == ProductSource.LABEL || source == ProductSource.LABEL_PHOTO

    fun mismatch(log: NutritionLogEntity): Double? = LabelChecks.macroEnergyIfMismatch(
        log.calories.toDouble(), log.proteinG.toDouble(), log.fatG.toDouble(), log.carbsG.toDouble())

    fun original(log: NutritionLogEntity): Int? {
        val json = log.ingredientsJson ?: return null
        if (!json.contains(LABEL_KCAL) || productId(log) == null) return null
        return JSONArray(json).getJSONObject(0).optInt(LABEL_KCAL, -1).takeIf { it >= 0 }
    }

    fun fromMacros(log: NutritionLogEntity): NutritionLogEntity {
        val refs = JSONArray(requireNotNull(log.ingredientsJson))
        refs.getJSONObject(0).put(LABEL_KCAL, log.calories)
        val kcal = LabelChecks.macroEnergy(log.proteinG.toDouble(), log.fatG.toDouble(), log.carbsG.toDouble()).roundToInt()
        return log.copy(calories = kcal, ingredientsJson = refs.toString())
    }

    fun fromLabel(log: NutritionLogEntity, labelKcal: Int): NutritionLogEntity {
        val refs = JSONArray(requireNotNull(log.ingredientsJson))
        refs.getJSONObject(0).remove(LABEL_KCAL)
        return log.copy(calories = labelKcal, ingredientsJson = refs.toString())
    }
}
