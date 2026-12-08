package com.bioos.domain.nutrition

import com.bioos.domain.profile.ProfileValidation

/**
 * Czysta logika ekranu Dieta wyciągnięta z `NutritionModule` (transza 2, etap 2c0) BEZ zmiany zachowania: teksty komunikatów i reguły są dokładnie te, które były wpisane w composable.
 */

/** Wynik wpisania wagi „dziś”: poprawna liczba (kg) albo komunikat o zakresie. */
sealed class WeightInputResult {
    data class Ok(val kg: Float) : WeightInputResult()
    data class Invalid(val message: String) : WeightInputResult()
}

object WeightInput {
    /** Akceptuje przecinek lub kropkę; zakres [ProfileValidation.WEIGHT_MIN]..[ProfileValidation.WEIGHT_MAX]. */
    fun parse(text: String): WeightInputResult {
        val kg = text.trim().replace(',', '.').toFloatOrNull()
        return if (kg == null || kg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX)
            WeightInputResult.Invalid("Podaj wagę ${ProfileValidation.WEIGHT_MIN.toInt()}–${ProfileValidation.WEIGHT_MAX.toInt()} kg.")
        else WeightInputResult.Ok(kg)
    }

    fun savedMessage(kg: Float) = "Zapisano wagę $kg kg na dziś."
    const val FAILED_MESSAGE = "Nie udało się zapisać wagi."
}

/** Porcja „Zjedz Xg” z Moich Dań: liczba gramów (przecinek lub kropka) albo null; komunikat dla null w [INVALID_MESSAGE]. */
object PortionInput {
    const val INVALID_MESSAGE = "Podaj porcję w gramach (liczba), np. 150."
    const val DEFAULT_TEXT = "200"
    fun grams(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()
}

/** Suma makro: kcal, białko, tłuszcz, węglowodany (g). */
data class MacroSums(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int) {
    /** Ile brakuje do celu (nigdy poniżej zera). */
    fun remainingTo(target: MacroSums) = MacroSums(
        (target.kcal - kcal).coerceAtLeast(0), (target.proteinG - proteinG).coerceAtLeast(0),
        (target.fatG - fatG).coerceAtLeast(0), (target.carbsG - carbsG).coerceAtLeast(0)
    )
}

/** Wpis dziennika w postaci potrzebnej do sum (bez zależności od Room). */
data class LogMacros(val dayKey: String, val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int)

object DietaSums {
    fun eaten(logs: List<LogMacros>) = MacroSums(logs.sumOf { it.kcal }, logs.sumOf { it.proteinG }, logs.sumOf { it.fatG }, logs.sumOf { it.carbsG })

    /** Historia: dni od najnowszego (po kluczu dnia malejąco) z wpisami dnia. */
    fun groupByDay(logs: List<LogMacros>): List<Pair<String, List<LogMacros>>> = logs.groupBy { it.dayKey }.toList().sortedByDescending { it.first }

    /** Podsumowanie dnia do widoku historii ([HistoryView]). */
    fun dayTotals(dayKey: String, logs: List<LogMacros>) = HistoryView.DayTotals(dayKey, logs.sumOf { it.kcal }, logs.sumOf { it.proteinG }, logs.sumOf { it.carbsG }, logs.sumOf { it.fatG }, logs.size)

    /** Bilans względem celu: dodatni z plusem („+120”), ujemny ze znakiem („-80”). */
    fun diffLabel(diff: Int) = if (diff >= 0) "+$diff" else "$diff"
}
