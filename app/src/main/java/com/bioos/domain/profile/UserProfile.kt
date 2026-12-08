package com.bioos.domain.profile

import com.bioos.domain.nutrition.NutritionGoal

/**
 * JEDEN cel żywieniowy — decyduje o kaloriach i makro. Cele treningowe (siła, strefa 2, interwały)
 * to osobne [TrainingPriorities]; wydolność nie jest już celem żywieniowym.
 */
enum class Goal(val label: String) {
    MASS("Masa"),
    CUT("Redukcja"),
    MAINTAIN("Utrzymanie")
}

/**
 * Priorytety treningu (każdy 0–3, wiele naraz): siła i masa mięśniowa, kondycja (strefa 2),
 * wydolność (interwały). 0 = nie trenuję tego; 3 = najwyższy priorytet. Z nich domain/training liczy podział tygodnia.
 */
data class TrainingPriorities(val strength: Int, val zone2: Int, val intervals: Int) {
    val total: Int get() = strength + zone2 + intervals

    companion object {
        val RANGE = 0..3
        const val STRENGTH_LABEL = "Siła i masa mięśniowa"
        const val ZONE2_LABEL = "Kondycja (strefa 2)"
        const val INTERVALS_LABEL = "Wydolność (interwały)"
    }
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
 * [paceKgPerWeek] to oczekiwane tempo zmiany masy ciała (dodatnie, kg/tydz.); dla [Goal.MAINTAIN] = 0.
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
    val priorities: TrainingPriorities,
    val equipment: Equipment,
    val injuries: String,
    val diet: Diet,
    val lactoseFree: Boolean,
    val maxCookMinutes: Int,
    val hrMaxBpm: Int?,
    val allergies: List<String>,
    val wontEat: List<String>,
    val dislikes: List<String>,
    /** null = jeszcze nie wybrano (profil sprzed tej funkcji) — NIE ma płci domyślnej, aplikacja wymusza wybór. */
    val sex: Sex? = null,
    /** null = automatycznie wg płci i doświadczenia ([SexParams.smallStepsDefault]); true/false = wybór użytkownika. */
    val smallStepsOverride: Boolean? = null,
    /** „Rozumiem”: aplikacja nie jest przeznaczona dla ciąży ani karmienia piersią (wymaga porady lekarza/dietetyka). */
    val safetyAcknowledged: Boolean = false
) {
    /** Profil wymaga uzupełnienia (płeć albo zastrzeżenie bezpieczeństwa) — aplikacja pokazuje ekran „uzupełnij profil”. */
    val needsCompletion: Boolean get() = sex == null || !safetyAcknowledged

    fun nutritionGoal(): NutritionGoal = when (goal) {
        Goal.MASS -> NutritionGoal.GAIN
        Goal.CUT -> NutritionGoal.CUT
        Goal.MAINTAIN -> NutritionGoal.MAINTAIN
    }

    fun exclusions(kind: ExclusionKind): List<String> = when (kind) {
        ExclusionKind.ALLERGY -> allergies
        ExclusionKind.WONT_EAT -> wontEat
        ExclusionKind.DISLIKE -> dislikes
    }

    /** Wszystkie hasła, które twardy filtr musi wykluczyć (alergie + "nie jem" + "nie lubię"). */
    fun allExcludedTerms(): Set<String> = (allergies + wontEat + dislikes).toSet()
}
