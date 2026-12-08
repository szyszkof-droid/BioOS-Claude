package com.bioos.domain.history

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ocena „cel spełniony” dla jednego zakończonego dnia (czysta funkcja, dane do przyszłej zakładki Historia i odznak; odznak jeszcze nie ma).
 *
 * Zasady (jeden zestaw liczb w [GoalParams]):
 *  • tolerancja ±15% wokół celu (kcal, tłuszcze, węglowodany); białko: od −15% w górę (bez limitu górnego), powyżej +15% = „w celu z uwagą”;
 *  • brak danych to NIE zero: dzień bez wpisów, dzień niepełny (zalogowane < [GoalParams.minLoggedDayKcal], ta sama reguła co w `AdaptiveCalories`),
 *    brak zapisanego celu dnia albo brak celu kroków → status [GoalStatus.NO_DATA] z powodem;
 *  • „w celu z uwagą” = w tolerancji, ale z zastrzeżeniem: wpisy z niepotwierdzonymi szacunkami AI, kroki szacowane „~” albo białko > +15%;
 *  • wpadka = poza tolerancją (nad lub pod celem — kierunek w notatce, żeby UI mógł pokazać przekroczenie na czerwono).
 */
data class GoalParams(val tolerance: Double = 0.15, val minLoggedDayKcal: Int = 1000)

enum class GoalType { KCAL, PROTEIN, FAT, CARBS, STEPS }

enum class GoalStatus { MET, MET_WITH_NOTE, MISSED, NO_DATA }

/** Wynik jednego celu w jednym dniu. [percent] = wartość / cel × 100 (null przy braku danych). */
data class GoalOutcome(val type: GoalType, val target: Double?, val actual: Double?, val percent: Int?, val status: GoalStatus, val note: String)

/** Cele dnia z migawki. */
data class DayTargets(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int)

/** Zalogowane jedzenie z dnia: [entries] = liczba wpisów; [hasUnconfirmedEstimates] = są niepotwierdzone szacunki AI. */
data class DayNutrition(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val entries: Int, val hasUnconfirmedEstimates: Boolean)

/** Kroki dnia z historii; [goal] = cel kroków, jeśli ustawiony. */
data class DaySteps(val steps: Int, val goal: Int?, val approximate: Boolean)

object GoalEvaluator {
    private const val EPS = 1e-9

    fun evaluateDay(targets: DayTargets?, food: DayNutrition?, steps: DaySteps?, p: GoalParams = GoalParams()): List<GoalOutcome> =
        evaluateNutrition(targets, food, p) + evaluateSteps(steps, p)

    fun evaluateNutrition(targets: DayTargets?, food: DayNutrition?, p: GoalParams = GoalParams()): List<GoalOutcome> {
        val types = listOf(GoalType.KCAL, GoalType.PROTEIN, GoalType.FAT, GoalType.CARBS)
        fun noData(reason: String, t: GoalType, target: Double?) = GoalOutcome(t, target, null, null, GoalStatus.NO_DATA, reason)
        fun targetOf(t: GoalType): Double? = targets?.let { when (t) { GoalType.KCAL -> it.kcal; GoalType.PROTEIN -> it.proteinG; GoalType.FAT -> it.fatG; GoalType.CARBS -> it.carbsG; else -> null }?.toDouble() }
        if (targets == null) return types.map { noData("brak zapisanego celu dnia", it, null) }
        if (food == null || food.entries == 0) return types.map { noData("brak wpisów w dzienniku", it, targetOf(it)) }
        if (food.kcal < p.minLoggedDayKcal) return types.map { noData("dzień niepełny (zalogowane ${food.kcal} kcal, minimum ${p.minLoggedDayKcal})", it, targetOf(it)) }
        return types.map { t ->
            val target = targetOf(t)!!
            val actual = when (t) { GoalType.KCAL -> food.kcal; GoalType.PROTEIN -> food.proteinG; GoalType.FAT -> food.fatG; else -> food.carbsG }.toDouble()
            if (target <= 0.0) return@map noData("cel równy 0", t, target)
            val ratio = actual / target
            val percent = (ratio * 100).roundToInt()
            val low = 1.0 - p.tolerance - EPS    // EPS: dokładnie na granicy (np. 85,0%) nie może zależeć od zaokrągleń double
            val high = 1.0 + p.tolerance + EPS
            val over = percent - 100
            val estimateNote = "w tym niepotwierdzone szacunki AI"
            val (status, note) = when {
                t == GoalType.PROTEIN && ratio < low -> GoalStatus.MISSED to "poniżej celu o ${100 - percent}%"
                t == GoalType.PROTEIN && ratio > high -> GoalStatus.MET_WITH_NOTE to "powyżej celu o $over% (białko bez limitu górnego)"
                t != GoalType.PROTEIN && ratio < low -> GoalStatus.MISSED to "poniżej celu o ${100 - percent}%"
                t != GoalType.PROTEIN && ratio > high -> GoalStatus.MISSED to "ponad celem o $over%"
                food.hasUnconfirmedEstimates -> GoalStatus.MET_WITH_NOTE to estimateNote
                else -> GoalStatus.MET to ""
            }
            GoalOutcome(t, target, actual, percent, status, note)
        }
    }

    fun evaluateSteps(steps: DaySteps?, p: GoalParams = GoalParams()): GoalOutcome {
        if (steps == null) return GoalOutcome(GoalType.STEPS, null, null, null, GoalStatus.NO_DATA, "brak zapisu kroków z tego dnia")
        val goal = steps.goal ?: return GoalOutcome(GoalType.STEPS, null, steps.steps.toDouble(), null, GoalStatus.NO_DATA, "brak celu kroków")
        if (goal <= 0) return GoalOutcome(GoalType.STEPS, goal.toDouble(), steps.steps.toDouble(), null, GoalStatus.NO_DATA, "cel kroków równy 0")
        val ratio = steps.steps.toDouble() / goal
        val percent = (ratio * 100).roundToInt()
        val (status, note) = when {
            ratio < 1.0 - p.tolerance - EPS -> GoalStatus.MISSED to "poniżej celu o ${100 - percent}%"
            steps.approximate -> GoalStatus.MET_WITH_NOTE to "kroki szacowane (~)"
            else -> GoalStatus.MET to ""
        }
        return GoalOutcome(GoalType.STEPS, goal.toDouble(), steps.steps.toDouble(), percent, status, note)
    }

    /** Odległość od celu w procentach punktowych (do porządkowania/odznak w przyszłości). */
    fun deviationPercent(o: GoalOutcome): Int? = o.percent?.let { abs(it - 100) }
}
