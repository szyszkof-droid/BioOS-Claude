package com.bioos.data.history

import android.content.Context
import com.bioos.domain.nutrition.DayKeys
import java.time.LocalDate

/** Dzień pierwszego pokazania karty „Serie” (2h): zapisywany raz w ustawieniach; od niego (nie wstecz) liczą się serie. */
object SeriesActivation {
    private const val PREFS = "series_card"
    private const val KEY = "activation_day"

    fun get(c: Context): LocalDate? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Zwraca dzień aktywacji; przy pierwszym wywołaniu zapisuje [todayKey] (klucz „rrrr-mm-dd”). */
    fun ensure(c: Context, todayKey: String = DayKeys.of(System.currentTimeMillis())): LocalDate {
        get(c)?.let { return it }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, todayKey).apply()
        return LocalDate.parse(todayKey)
    }
}
