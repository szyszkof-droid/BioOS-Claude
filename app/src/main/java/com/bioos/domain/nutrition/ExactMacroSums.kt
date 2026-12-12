package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.products.ProductData
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Sumowanie makroskładników bez kumulacji błędów zaokrągleń poszczególnych wpisów (P3-6).
 *
 * Jeśli wpis pochodzi z bazy produktów ([EstimateSource.DATABASE]), ma [NutritionLogEntity.ingredientsJson]
 * i nie miał ręcznie nadpisanej kaloryczności ([DiaryEnergy.original] == null), a wszystkie składniki
 * są dostępne w [productsById] i zgadzają się z zapisanym zaokrągleniem (różnica ≤ 1,5 g makro / ≤ 5 kcal),
 * sumuje dokładne wartości niezaokrąglone (Double) i zaokrągla dopiero wynik końcowy.
 * W przeciwnym razie bezpiecznie korzysta z zapisanych liczb całkowitych wpisu.
 */
object ExactMacroSums {
    fun referencedProductIds(logs: List<NutritionLogEntity>): Set<Long> {
        val ids = HashSet<Long>()
        for (log in logs) {
            if (log.estimateSource != EstimateSource.DATABASE || log.ingredientsJson.isNullOrBlank()) continue
            IngredientsJson.decode(log.ingredientsJson)?.forEach { ref ->
                ref.productId?.takeIf { it > 0L }?.let { ids.add(it) }
            }
        }
        return ids
    }

    fun sum(logs: List<NutritionLogEntity>, productsById: Map<Long, ProductData>): MacroSums {
        if (logs.isEmpty()) return MacroSums(0, 0, 0, 0)
        var totalKcal = 0.0
        var totalP = 0.0
        var totalF = 0.0
        var totalC = 0.0

        for (log in logs) {
            val exact = exactForLog(log, productsById)
            if (exact != null) {
                totalKcal += exact.kcal
                totalP += exact.proteinG
                totalF += exact.fatG
                totalC += exact.carbsG
            } else {
                totalKcal += log.calories.toDouble()
                totalP += log.proteinG.toDouble()
                totalF += log.fatG.toDouble()
                totalC += log.carbsG.toDouble()
            }
        }
        return MacroSums(
            kcal = totalKcal.roundToInt(),
            proteinG = totalP.roundToInt(),
            fatG = totalF.roundToInt(),
            carbsG = totalC.roundToInt()
        )
    }

    private data class ExactRow(val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double)

    private fun exactForLog(log: NutritionLogEntity, productsById: Map<Long, ProductData>): ExactRow? {
        if (log.estimateSource != EstimateSource.DATABASE) return null
        if (log.ingredientsJson.isNullOrBlank()) return null
        if (DiaryEnergy.original(log) != null) return null
        val refs = IngredientsJson.decode(log.ingredientsJson) ?: return null
        if (refs.isEmpty()) return null

        var kcal = 0.0
        var p = 0.0
        var f = 0.0
        var c = 0.0
        for (ref in refs) {
            val pid = ref.productId ?: return null
            val prod = productsById[pid] ?: return null
            val factor = ref.grams / 100.0
            if (factor < 0.0) return null
            kcal += prod.nutrients.kcal * factor
            p += prod.nutrients.proteinG * factor
            f += prod.nutrients.fatG * factor
            c += prod.nutrients.carbsG * factor
        }
        // Bezpiecznik: jeśli produkt w bazie został później mocno zmieniony, trzymamy się zapisanego snapshotu wpisu
        if (abs(p - log.proteinG) > 1.5 || abs(f - log.fatG) > 1.5 || abs(c - log.carbsG) > 1.5 || abs(kcal - log.calories) > 5.0) {
            return null
        }
        return ExactRow(kcal, p, f, c)
    }
}
