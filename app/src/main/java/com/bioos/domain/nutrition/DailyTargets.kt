package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import kotlin.math.roundToInt

/**
 * Dzienne cele z PROFILU + [EnergyMath]. Czysty Kotlin.
 *
 * UWAGA (tymczasowe do kroku 4): kalorie = BMR × 1,35 + kroki × 0,04 + korekta — dokładnie jak
 * dotychczas w UserProfileConfig. Adaptacyjne TDEE (trend wagi 7d + zalogowane kcal) zastąpi to w kroku 4.
 */
object DailyTargets {

    fun bmrKcal(p: UserProfile): Int = EnergyMath.mifflinBmrKcal(p.weightKg, p.heightCm, p.ageYears)

    fun targetKcal(p: UserProfile, stepsToday: Int, calorieAdjustmentKcal: Int): Int {
        val neatAndBase = (bmrKcal(p) * 1.35).roundToInt()
        val stepsBurn = (stepsToday * 0.04).roundToInt()
        return neatAndBase + stepsBurn + calorieAdjustmentKcal
    }

    fun macros(p: UserProfile, stepsToday: Int, calorieAdjustmentKcal: Int): MacroTargets =
        EnergyMath.macros(p.weightKg, targetKcal(p, stepsToday, calorieAdjustmentKcal), p.nutritionGoal())

    /**
     * Startowa korekta kalorii dla celu — tylko do czasu kroku 4. Zakresy z CLAUDE.md:
     * masa +200–350, redukcja −300–500; wydolność = utrzymanie.
     */
    fun interimAdjustmentKcal(goal: Goal): Int = when (goal) {
        Goal.MASS -> 300
        Goal.CUT -> -400
        Goal.ENDURANCE -> 0
    }

    /** Korekta kalorii: ręczne nadpisanie użytkownika (z ustawień), a gdy go nie ma — domyślna dla celu. */
    fun adjustmentFor(goal: Goal, userOverrideKcal: Int?): Int = userOverrideKcal ?: interimAdjustmentKcal(goal)
}
