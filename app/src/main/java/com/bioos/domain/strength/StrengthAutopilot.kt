package com.bioos.domain.strength

import com.bioos.domain.readiness.DayDecision
import com.bioos.domain.readiness.DayPlan
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Szacowanie czasu sesji siłowej i miękkie dopasowanie objętości do budżetu czasowego (PROPOZYCJA §3.1).
 *
 * Model czasu:
 *  - rozgrzewka ogólna + wstępna: 8 min (gdy plan ma ≥ 1 ćwiczenie),
 *  - każda seria robocza: ok. 45 s pracy,
 *  - przerwa między seriami ćwiczenia: środek przedziału [PlannedExercise.restSeconds],
 *  - zmiana stanowiska / przygotowanie kolejnego ćwiczenia: 2 min na ćwiczenie.
 */
object SessionTimeEstimator {
    const val WARMUP_SECONDS = 8 * 60
    const val WORK_SECONDS_PER_SET = 45
    const val TRANSITION_SECONDS_PER_EXERCISE = 120
    const val DEFAULT_MAX_MINUTES = 75
    val ALLOWED_LIMITS = listOf(45, 60, 75, 90, 0) // 0 = bez limitu

    data class BudgetResult(
        val adjusted: List<PlannedExercise>,
        val estimatedMinutes: Int,
        val originalMinutes: Int,
        val trimmedSets: Int,
        val overBudget: Boolean
    )

    fun estimateMinutes(workout: List<PlannedExercise>): Int {
        if (workout.isEmpty()) return 0
        var totalSec = WARMUP_SECONDS
        for (ex in workout) {
            val sets = ex.sets.coerceAtLeast(0)
            if (sets == 0) continue
            val restMid = (ex.restSeconds.first + ex.restSeconds.last) / 2
            totalSec += TRANSITION_SECONDS_PER_EXERCISE
            totalSec += sets * WORK_SECONDS_PER_SET
            totalSec += (sets - 1).coerceAtLeast(0) * restMid
        }
        return (totalSec / 60.0).roundToInt().coerceAtLeast(1)
    }

    /**
     * Jeśli [maxMinutes] > 0 i szacowany czas przekracza limit, stopniowo zdejmuje po 1 serii
     * z ćwiczeń o największej liczbie serii (najpierw dalsze / pomocnicze, zachowując min. 2 serie na ćwiczenie).
     * Gdy nawet przy 2 seriach czas przekracza limit, oznacza [BudgetResult.overBudget] = true bez usuwania ćwiczeń.
     */
    fun applyBudget(workout: List<PlannedExercise>, maxMinutes: Int): BudgetResult {
        val originalMin = estimateMinutes(workout)
        if (workout.isEmpty() || maxMinutes <= 0 || originalMin <= maxMinutes) {
            return BudgetResult(workout, originalMin, originalMin, 0, false)
        }
        val current = workout.toMutableList()
        var trimmed = 0
        while (estimateMinutes(current) > maxMinutes) {
            // Szukamy ćwiczenia z > 2 seriami; przy remisie zdejmujemy od końca listy (ćwiczenia pomocnicze/izolowane)
            val maxSets = current.maxOfOrNull { it.sets } ?: break
            if (maxSets <= 2) break
            val idx = current.indexOfLast { it.sets == maxSets }
            if (idx < 0) break
            val item = current[idx]
            current[idx] = item.copy(sets = item.sets - 1)
            trimmed++
        }
        val finalMin = estimateMinutes(current)
        return BudgetResult(
            adjusted = current,
            estimatedMinutes = finalMin,
            originalMinutes = originalMin,
            trimmedSets = trimmed,
            overBudget = finalMin > maxMinutes
        )
    }
}

/**
 * Opcjonalny Dzienny Korektor objętości siłowej (PROPOZYCJA §3.6, decyzja 22).
 *
 * Domyślnie WYŁĄCZONY — włączany świadomie przez użytkownika w ustawieniach planu.
 * Korzysta wyłącznie z deterministycznej decyzji dnia ([DayDecision]).
 * Użytkownik może jednym dotknięciem pominąć korektę na dzisiejszą sesję.
 */
object DailyStrengthCorrector {
    data class Result(
        val adjusted: List<PlannedExercise>,
        val applied: Boolean,
        val skippedByUser: Boolean,
        val recommendRestOrLightCardio: Boolean,
        val headline: String?,
        val reason: String?,
        val removedSets: Int
    )

    fun apply(
        workout: List<PlannedExercise>,
        decision: DayDecision,
        enabled: Boolean,
        skippedToday: Boolean
    ): Result {
        if (!enabled || decision.factors == 0 || decision.plan == DayPlan.FULL || workout.isEmpty()) {
            return Result(workout, applied = false, skippedByUser = false, recommendRestOrLightCardio = false, headline = null, reason = null, removedSets = 0)
        }
        if (skippedToday) {
            return Result(workout, applied = false, skippedByUser = true, recommendRestOrLightCardio = false,
                headline = "Dzienny korektor pominięty na dziś",
                reason = "Wykonujesz pełny plan mimo dzisiejszego sygnału regeneracji (${decision.title}).",
                removedSets = 0)
        }
        val factor = when (decision.plan) {
            DayPlan.REDUCED -> 0.8
            DayPlan.LIGHT -> 0.6
            DayPlan.REST -> 0.5
            DayPlan.FULL -> 1.0
        }
        val minSets = if (decision.plan == DayPlan.REDUCED) 2 else 1
        var removed = 0
        val scaled = workout.map { ex ->
            val target = (ex.sets * factor).roundToInt().coerceIn(minOf(ex.sets, minSets), ex.sets)
            removed += (ex.sets - target).coerceAtLeast(0)
            ex.copy(sets = target)
        }
        val detail = decision.reasons.filter { !it.startsWith("Brak ") }.take(2).joinToString(" ")
        val (headline, recommendRest) = when (decision.plan) {
            DayPlan.REDUCED -> "Dzienny korektor: −20% objętości (−$removed serii)" to false
            DayPlan.LIGHT -> "Dzienny korektor: lekki dzień (−$removed serii)" to true
            DayPlan.REST -> "Dzienny korektor: zalecany odpoczynek lub spokojne cardio" to true
            DayPlan.FULL -> null to false
        }
        val reasonText = buildString {
            if (detail.isNotBlank()) append(detail)
            else append(decision.title)
            if (recommendRest) append(" Możesz zamienić dzisiejszą siłę na spokojną Strefę 2 lub dzień wolny.")
        }
        return Result(
            adjusted = scaled,
            applied = true,
            skippedByUser = false,
            recommendRestOrLightCardio = recommendRest,
            headline = headline,
            reason = reasonText,
            removedSets = removed
        )
    }
}

/**
 * Kalibracja deklarowanego RIR na podstawie porównania kolejnych serii tego samego ćwiczenia
 * na tym samym ciężarze (PROPOZYCJA §3.4, Zourdos et al.).
 */
object RirCalibrator {
    data class LoggedSetSample(
        val weightKg: Float,
        val reps: Int,
        val rir: Int,
        val restSecondsBeforeSet: Int
    )

    fun feedback(chronologicalExerciseSets: List<LoggedSetSample>): String? {
        if (chronologicalExerciseSets.size < 2) return null
        val prev = chronologicalExerciseSets[chronologicalExerciseSets.size - 2]
        val curr = chronologicalExerciseSets.last()
        val sameLoad = abs(curr.weightKg - prev.weightKg) <= 1.0f
        if (!sameLoad) return null
        // 1) Niedoszacowany RIR: w poprzedniej serii RIR 0 (upadek), a w kolejnej weszło więcej powtórzeń na tym samym ciężarze
        if (prev.rir == 0 && curr.reps > prev.reps) {
            return "Kalibracja RIR: po poprzedniej serii z RIR 0 weszło więcej powtórzeń (${curr.reps} vs ${prev.reps}) na tym samym ciężarze — tamta seria była raczej na RIR 2+."
        }
        // 2) Przeszacowany RIR: wysoki zapas (RIR ≥ 3), a przy normalnej przerwie kolejna seria mocno spadła do RIR 0
        if (prev.rir >= 3 && curr.rir == 0 && (prev.reps - curr.reps) >= 3 && (curr.restSecondsBeforeSet == 0 || curr.restSecondsBeforeSet >= 60)) {
            return "Kalibracja RIR: duży spadek powtórzeń (${prev.reps} → ${curr.reps} przy RIR 0) po wcześniejszym RIR ${prev.rir} — poprzednia seria mogła być bliżej RIR 1–2."
        }
        return null
    }
}
