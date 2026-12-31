package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import kotlin.math.roundToInt

/**
 * Dzienne cele z PROFILU + [EnergyMath]. Czysty Kotlin.
 *
 * Tryb WZORU (za mało danych): kalorie = BMR × [ACTIVITY_FACTOR] + kroki × 0,04 + korekta dla celu.
 * Tryb ADAPTACYJNY: cel kcal pochodzi z [AdaptiveCalories] (kroki są już w zmierzonym TDEE); makro liczy [EnergyMath].
 * Ekran Dieta, kontekst AI i czat używają WYŁĄCZNIE [forToday] — jedno źródło prawdy dla celu dnia.
 */
object DailyTargets {
    const val ACTIVITY_FACTOR = 1.35
    /** Górna granica bezpieczeństwa celu dziennego w trybie wzoru (spójna z [AdaptiveParams.ceilingKcal]). */
    const val CEILING_KCAL = 4500

    fun bmrKcal(p: UserProfile): Int = EnergyMath.mifflinBmrKcal(p.weightKg, p.heightCm, p.ageYears, p.sex)

    /** Dolna granica celu dla profilu: wyższa z granicy dla płci i BMR ([com.bioos.domain.profile.SexParams.effectiveFloor]). */
    fun floorKcal(p: UserProfile): Int = com.bioos.domain.profile.SexParams.effectiveFloor(p.sex, bmrKcal(p))

    fun targetKcal(p: UserProfile, stepsToday: Int, calorieAdjustmentKcal: Int): Int {
        val neatAndBase = (bmrKcal(p) * ACTIVITY_FACTOR).roundToInt()
        val stepsBurn = (stepsToday.coerceAtLeast(0) * 0.04).roundToInt()
        val floor = floorKcal(p)
        return (neatAndBase.toLong() + stepsBurn + calorieAdjustmentKcal)
            .coerceIn(floor.toLong(), maxOf(floor, CEILING_KCAL).toLong()).toInt()
    }

    /** Przesunięcie większe od całego zakresu celu nie ma sensownego zastosowania. */
    fun validAdjustment(raw: String): Boolean = raw.isBlank() ||
        raw.trim().toIntOrNull()?.let { it in -CEILING_KCAL..CEILING_KCAL } == true

    fun macros(p: UserProfile, stepsToday: Int, calorieAdjustmentKcal: Int): MacroTargets =
        EnergyMath.macros(p.weightKg, targetKcal(p, stepsToday, calorieAdjustmentKcal), p.nutritionGoal())

    /** Cele dnia dokładnie tak, jak pokazuje je ekran Dieta (białko i tłuszcz z wagi, węglowodany z kroków). */
    data class Today(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int)

    fun today(p: UserProfile, stepsToday: Int, userOverrideKcal: Int?): Today {
        val adj = adjustmentFor(p.goal, userOverrideKcal)
        return Today(
            kcal = targetKcal(p, stepsToday, adj),
            proteinG = macros(p, 0, adj).proteinG,
            fatG = macros(p, 0, adj).fatG,
            carbsG = macros(p, stepsToday, adj).carbsG
        )
    }

    /**
     * Cele dnia z uwzględnieniem decyzji adaptacyjnej: w trybie ADAPTIVE kcal z decyzji, białko i tłuszcz z wagi (g/kg),
     * węglowodany = reszta; w trybie FORMULA (lub brak decyzji) — wzór z krokami ([today]).
     */
    fun forToday(p: UserProfile, decision: CalorieDecision?, stepsToday: Int, userOverrideKcal: Int?): Today {
        val adaptiveKcal = if (decision?.mode == CalorieMode.ADAPTIVE) decision.targetKcal else null
        if (adaptiveKcal == null) return today(p, stepsToday, userOverrideKcal)
        val m = EnergyMath.macros(p.weightKg, adaptiveKcal, p.nutritionGoal())
        return Today(kcal = adaptiveKcal, proteinG = m.proteinG, fatG = m.fatG, carbsG = m.carbsG)
    }

    /**
     * Domyślna korekta kalorii dla celu w trybie wzoru. Zakresy z CLAUDE.md:
     * masa +200–350, redukcja −300–500; utrzymanie 0. (W trybie adaptacyjnym offset liczy [AdaptiveCalories.goalOffsetKcal].)
     */
    fun interimAdjustmentKcal(goal: Goal): Int = when (goal) {
        Goal.MASS -> 300
        Goal.CUT -> -400
        Goal.MAINTAIN -> 0
    }

    /** Korekta kalorii: ręczne nadpisanie użytkownika (z ustawień), a gdy go nie ma — domyślna dla celu. */
    fun adjustmentFor(goal: Goal, userOverrideKcal: Int?): Int = userOverrideKcal ?: interimAdjustmentKcal(goal)
}
