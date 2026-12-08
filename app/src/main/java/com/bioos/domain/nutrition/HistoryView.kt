package com.bioos.domain.nutrition

/**
 * Widok Dieta → Historia (czyste funkcje, bez Androida): dzień „niepełny” (zalogowane < [AdaptiveParams.minLoggedDayKcal], ta sama reguła co w `AdaptiveCalories` i `GoalEvaluator`)
 * nie jest liczony do bilansu tygodniowego ani do kolorowania deficytu/nadwyżki; bilans pokazuje „mało danych”, gdy pełnych dni jest < [MIN_COMPLETE_DAYS].
 */
object HistoryView {
    const val MIN_COMPLETE_DAYS = 3

    data class DayTotals(val dayKey: String, val kcal: Int, val proteinG: Int, val carbsG: Int, val fatG: Int, val mealCount: Int)

    fun isComplete(kcal: Int, minKcal: Int = AdaptiveParams().minLoggedDayKcal): Boolean = kcal >= minKcal

    /** Tekst przy dniu: liczba posiłków w poprawnej odmianie i ewentualne „dzień niepełny”. */
    fun dayLabel(dateText: String, d: DayTotals): String =
        "$dateText (${mealsText(d.mealCount)})" + if (isComplete(d.kcal)) "" else " • dzień niepełny"

    /** Bilans: średnie z PEŁNYCH dni (z ostatnich [days] dni, które mają wpisy); [enough] = pełnych dni ≥ [MIN_COMPLETE_DAYS]. */
    data class Weekly(val windowDays: Int, val completeDays: Int, val incompleteDays: Int, val avgKcal: Int, val avgProteinG: Int, val avgCarbsG: Int, val avgFatG: Int) {
        val enough: Boolean get() = completeDays >= MIN_COMPLETE_DAYS
        val title: String get() = "Bilans tygodniowy (średnia z $completeDays ${plural(completeDays, "pełnego dnia", "pełnych dni", "pełnych dni")} vs cel)"
        val note: String? get() = when {
            !enough -> "Mało danych: do bilansu potrzeba co najmniej $MIN_COMPLETE_DAYS pełnych dni (od ${AdaptiveParams().minLoggedDayKcal} kcal), jest $completeDays." +
                if (incompleteDays > 0) " Dni niepełne nie są liczone ($incompleteDays)." else ""
            incompleteDays > 0 -> "Dni niepełne nie są liczone ($incompleteDays)."
            else -> null
        }
    }

    fun weekly(lastDays: List<DayTotals>): Weekly {
        val complete = lastDays.filter { isComplete(it.kcal) }
        val n = complete.size.coerceAtLeast(1)
        return Weekly(
            windowDays = lastDays.size, completeDays = complete.size, incompleteDays = lastDays.size - complete.size,
            avgKcal = complete.sumOf { it.kcal } / n, avgProteinG = complete.sumOf { it.proteinG } / n, avgCarbsG = complete.sumOf { it.carbsG } / n, avgFatG = complete.sumOf { it.fatG } / n
        )
    }

    /** Czy kolorować odchylenie dnia od celu (dzień niepełny = bez koloru: brak danych, nie „deficyt”). */
    fun colorizeDeficit(d: DayTotals): Boolean = isComplete(d.kcal)

    /** Polska odmiana liczebnika: 1 → [one], 2–4 (poza 12–14) → [few], reszta → [many]. */
    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = Math.abs(n); val last = a % 10; val last2 = a % 100
        return when {
            a == 1 -> one
            last in 2..4 && last2 !in 12..14 -> few
            else -> many
        }
    }

    fun mealsText(n: Int): String = "$n ${plural(n, "posiłek", "posiłki", "posiłków")}"
}
