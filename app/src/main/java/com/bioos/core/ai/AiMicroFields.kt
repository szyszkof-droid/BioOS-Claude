package com.bioos.core.ai

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroCodec
import org.json.JSONObject

/**
 * Mikro w odpowiedziach AI: pole, którego model NIE podał (albo podał nieczytelnie), to BRAK DANYCH — nie wymyślona liczba i nie „zero kompletne”.
 * W wierszach z Room (kolumny Int/Float bez NULL) brak zapisujemy jako 0 + oznaczenie „brak danych” (`microIncomplete` i `microMissing`), tak jak w sumach z silnika dań.
 */
object AiMicroFields {
    private val keys: Map<String, Micro> = mapOf(
        "fiberG" to Micro.FIBER, "potassiumMg" to Micro.POTASSIUM, "magnesiumMg" to Micro.MAGNESIUM, "sodiumMg" to Micro.SODIUM,
        "zincMg" to Micro.ZINC, "seleniumMcg" to Micro.SELENIUM, "vitaminDIu" to Micro.VITAMIN_D, "omega3Mg" to Micro.OMEGA3
    )

    private fun present(j: JSONObject, key: String): Boolean {
        val v = j.opt(key) ?: return false
        if (j.isNull(key)) return false
        return v is Number || Regex("\\d").containsMatchIn(v.toString())
    }

    /** Dawne mikro, których brakuje w odpowiedzi. */
    fun missing(j: JSONObject): Set<Micro> = keys.filter { (k, _) -> !present(j, k) }.values.toSet()

    private fun missingColumn(extra: Set<Micro>): String = MicroCodec.encodeSet(MicroCodec.decodeSet(MicroCodec.DEFAULT_MISSING) + extra)

    fun flag(e: NutritionLogEntity, missing: Set<Micro>): NutritionLogEntity =
        if (missing.isEmpty()) e else e.copy(microIncomplete = true, microMissing = missingColumn(MicroCodec.decodeSet(e.microMissing) + missing))

    fun flag(e: SavedDishEntity, missing: Set<Micro>): SavedDishEntity =
        if (missing.isEmpty()) e else e.copy(microIncomplete = true, microMissing = missingColumn(MicroCodec.decodeSet(e.microMissing) + missing))

    /** Danie zapisane z odpowiedzi AI (asystent głosowy): wszystkie dawne mikro i flagi „brak danych” przenoszone 1:1 z rozpoznanego wpisu. */
    fun savedDishFrom(parsed: NutritionLogEntity, dishName: String, totalWeightGrams: Int): SavedDishEntity = SavedDishEntity(
        dishName = dishName, ingredientsSummary = parsed.mealDescription, totalWeightGrams = totalWeightGrams,
        totalCalories = parsed.calories, totalProteinG = parsed.proteinG, totalFatG = parsed.fatG, totalCarbsG = parsed.carbsG,
        totalFiberG = parsed.fiberG, totalPotassiumMg = parsed.potassiumMg, totalMagnesiumMg = parsed.magnesiumMg, totalZincMg = parsed.zincMg,
        totalSeleniumMcg = parsed.seleniumMcg, totalSodiumMg = parsed.sodiumMg, totalVitaminDIu = parsed.vitaminDIu, totalOmega3Mg = parsed.omega3Mg,
        microIncomplete = parsed.microIncomplete, microMissing = parsed.microMissing,
        estimateSource = com.bioos.domain.nutrition.EstimateSource.AI, estimateConfirmed = false
    )
}
