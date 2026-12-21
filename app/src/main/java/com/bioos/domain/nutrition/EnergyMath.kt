package com.bioos.domain.nutrition

import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.SexParams
import kotlin.math.roundToInt

/** Cel dietetyczny — wpływa na dobór białka/tłuszczu (g/kg). */
enum class NutritionGoal { GAIN, MAINTAIN, CUT }

data class MacroTargets(val proteinG: Int, val fatG: Int, val carbsG: Int)

/** Czyste funkcje (bez Androida) do obliczeń energetycznych. Liczy KOD, nie LLM. */
object EnergyMath {

    /** Mifflin-St Jeor ze stałą zależną od płci ([SexParams.mifflinConstant]: +5 / −161; brak wyboru = stała dla kobiet, ostrożnie). */
    fun mifflinBmrKcal(weightKg: Float, heightCm: Int, ageYears: Int, sex: Sex?): Int =
        (10.0 * weightKg + 6.25 * heightCm - 5.0 * ageYears + SexParams.mifflinConstant(sex)).roundToInt()

    /** Białko g/kg wg celu (zakresy ISSN: masa 1,6-2,2; redukcja 2,0-2,4). */
    fun proteinPerKg(goal: NutritionGoal): Float = when (goal) {
        NutritionGoal.GAIN -> 2.0f
        NutritionGoal.MAINTAIN -> 1.8f
        NutritionGoal.CUT -> 2.2f
    }

    /** Tłuszcz g/kg (0,8-1,0). */
    fun fatPerKg(goal: NutritionGoal): Float = when (goal) {
        NutritionGoal.GAIN -> 1.0f
        NutritionGoal.MAINTAIN -> 0.9f
        NutritionGoal.CUT -> 0.8f
    }

    /** Najniższy tłuszcz (g/kg), do którego wolno zejść, gdy białko i tłuszcz z g/kg nie mieszczą się w celu kcal. */
    const val MIN_FAT_PER_KG = 0.5f

    /**
     * Makro: białko i tłuszcz z g/kg, węglowodany = reszta kalorii, więc 4·B + 9·T + 4·W = [targetKcal] (w granicach zaokrągleń).
     * Gdy białko i tłuszcz same przekraczają cel (bardzo niski budżet względem wagi), tłuszcz schodzi najwyżej do [MIN_FAT_PER_KG];
     * nadwyżka zostaje dopiero wtedy, gdy nawet to nie wystarcza. [minCarbBudgetKcal] (domyślnie 0) to jawna podłoga węglowodanów —
     * wartość większa od zera może podnieść sumę makro ponad cel.
     */
    fun macros(
        weightKg: Float,
        targetKcal: Int,
        goal: NutritionGoal,
        minCarbBudgetKcal: Int = 0
    ): MacroTargets {
        val protein = (weightKg * proteinPerKg(goal)).roundToInt()
        var fat = (weightKg * fatPerKg(goal)).roundToInt()
        if (protein * 4 + fat * 9 > targetKcal) {
            val minFat = (weightKg * MIN_FAT_PER_KG).roundToInt()
            val fitting = Math.floorDiv(targetKcal - protein * 4, 9)
            fat = fitting.coerceIn(minOf(minFat, fat), fat)
        }
        val carbs = ((targetKcal - protein * 4 - fat * 9).coerceAtLeast(minCarbBudgetKcal) / 4.0).roundToInt()
        return MacroTargets(protein, fat, carbs)
    }
}
