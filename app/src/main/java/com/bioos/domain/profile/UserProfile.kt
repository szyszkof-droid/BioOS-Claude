package com.bioos.domain.profile

import com.bioos.domain.nutrition.NutritionGoal

enum class Goal(val label: String) {
    MASS("Masa"),
    CUT("Redukcja"),
    ENDURANCE("Wydolność")
}

enum class Experience(val label: String) {
    BEGINNER("Początkujący"),
    INTERMEDIATE("Średnio zaawansowany"),
    ADVANCED("Zaawansowany")
}

enum class Equipment(val label: String) {
    GYM("Siłownia"),
    HOME("Dom (bez sprzętu / minimum)"),
    DUMBBELLS("Hantle")
}

enum class Diet(val label: String) {
    MEAT("Mięso"),
    VEGETARIAN("Wege")
}

/** Rodzaj wykluczenia żywieniowego — twarde filtry stosowane w KODZIE przed i po LLM. */
enum class ExclusionKind(val label: String) {
    ALLERGY("Alergie"),
    WONT_EAT("Nie jem"),
    DISLIKE("Nie lubię")
}

/**
 * Profil użytkownika (czysty model domenowy, bez Androida).
 * [paceKgPerWeek] to oczekiwane tempo zmiany masy ciała (dodatnie, kg/tydz.); dla [Goal.ENDURANCE] = 0.
 */
data class UserProfile(
    val ageYears: Int,
    val heightCm: Int,
    val weightKg: Float,
    val targetWeightKg: Float?,
    val goal: Goal,
    val paceKgPerWeek: Float,
    val experience: Experience,
    val trainingDays: Int,
    val equipment: Equipment,
    val injuries: String,
    val diet: Diet,
    val lactoseFree: Boolean,
    val maxCookMinutes: Int,
    val hrMaxBpm: Int?,
    val allergies: List<String>,
    val wontEat: List<String>,
    val dislikes: List<String>
) {
    fun nutritionGoal(): NutritionGoal = when (goal) {
        Goal.MASS -> NutritionGoal.GAIN
        Goal.CUT -> NutritionGoal.CUT
        Goal.ENDURANCE -> NutritionGoal.MAINTAIN
    }

    fun exclusions(kind: ExclusionKind): List<String> = when (kind) {
        ExclusionKind.ALLERGY -> allergies
        ExclusionKind.WONT_EAT -> wontEat
        ExclusionKind.DISLIKE -> dislikes
    }

    /** Wszystkie hasła, które twardy filtr musi wykluczyć (alergie + "nie jem" + "nie lubię"). */
    fun allExcludedTerms(): Set<String> = (allergies + wontEat + dislikes).toSet()
}
