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

    /**
     * Makro: białko i tłuszcz z g/kg, węglowodany = reszta kalorii.
     * [minCarbBudgetKcal] chroni przed ujemnymi/absurdalnie niskimi węglami przy błędnych danych.
     */
    fun macros(
        weightKg: Float,
        targetKcal: Int,
        goal: NutritionGoal,
        minCarbBudgetKcal: Int = 800
    ): MacroTargets {
        val protein = (weightKg * proteinPerKg(goal)).roundToInt()
        val fat = (weightKg * fatPerKg(goal)).roundToInt()
        val carbKcal = (targetKcal - protein * 4 - fat * 9).coerceAtLeast(minCarbBudgetKcal)
        return MacroTargets(protein, fat, carbKcal / 4)
    }
}
