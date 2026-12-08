package com.bioos.domain.history

import com.bioos.domain.nutrition.AdaptiveParams

/**
 * Dzienny status zapisów pod serie i odznaki (decyzja 84; bez UI, tylko zbieranie danych): „waga zapisana” (jest wpis wagi z dnia) i „zapisy kompletne”
 * (zalogowane >= [AdaptiveParams.minLoggedDayKcal], ta sama reguła co `AdaptiveCalories` i `GoalEvaluator`). Dzień bez żadnego wpisu nie ma wiersza (brak danych, nie „0”).
 */
object DayStatus {
    data class Result(val weightLogged: Boolean, val entriesComplete: Boolean, val loggedKcal: Int)

    fun compute(weightEntries: Int, loggedKcal: Int, minKcal: Int = AdaptiveParams().minLoggedDayKcal): Result =
        Result(weightLogged = weightEntries > 0, entriesComplete = loggedKcal >= minKcal, loggedKcal = loggedKcal)

    /** Czy dzień ma jakiekolwiek wpisy (waga albo choć jeden wpis dziennika, także 0 kcal) — tylko wtedy zapisujemy wiersz. */
    fun hasAnyData(weightEntries: Int, logCount: Int): Boolean = weightEntries > 0 || logCount > 0
}
