package com.bioos.domain.training

import com.bioos.domain.profile.TrainingPriorities

/**
 * Tygodniowy podział treningu policzony z liczby dni i priorytetów (czysty Kotlin, deterministyczny).
 * Granice z CLAUDE.md: każda grupa mięśniowa min. 2x/tydz. (czyli min. 2 dni siły, gdy siła > 0),
 * strefa 2: 120–150 min/tydz., interwały: 1–2x/tydz.
 *
 * Dni treningowe ([trainingDays]) = [strengthDays] + [intervalSessions] + [zone2OwnDays] + [freeDays].
 * Strefa 2 poza własnymi dniami ([zone2StackedSessions]) jest dokładana po treningu siłowym (niska intensywność).
 */
data class WeeklySplit(
    val trainingDays: Int,
    val strengthDays: Int,
    val zone2Sessions: Int,
    val zone2OwnDays: Int,
    val zone2StackedSessions: Int,
    val zone2MinutesPerSession: Int,
    val zone2MinutesTotal: Int,
    val intervalSessions: Int,
    val freeDays: Int
) {
    val cardioSessions: Int get() = zone2Sessions + intervalSessions

    /** Krótkie linie do pokazania na ekranie (Siła / GPS). */
    fun summaryLines(): List<String> = buildList {
        if (strengthDays > 0) add("Siła: $strengthDays ${dni(strengthDays)}")
        if (zone2Sessions > 0) {
            val where = if (zone2StackedSessions > 0) " ($zone2StackedSessions po treningu siłowym)" else ""
            add("Strefa 2: $zone2Sessions× ok. $zone2MinutesPerSession min (razem $zone2MinutesTotal min/tydz.)$where")
        }
        if (intervalSessions > 0) add("Interwały: ${intervalSessions}× w tygodniu")
        if (freeDays > 0) add("Wolne / lekka aktywność: $freeDays ${dni(freeDays)}")
    }

    private fun dni(n: Int) = if (n == 1) "dzień" else "dni"
}

object WeeklySplitCalculator {
    const val STRENGTH_MIN_DAYS = 2
    const val ZONE2_MIN_TOTAL = 120
    const val ZONE2_MAX_TOTAL = 150
    const val INTERVALS_MAX = 2

    /** Minuty strefy 2 w tygodniu: priorytet 1 → 120, 2 → 135, 3 → 150 (zakres z CLAUDE.md). */
    fun zone2TotalMinutes(priority: Int): Int = when (priority) {
        0 -> 0
        1 -> ZONE2_MIN_TOTAL
        2 -> 135
        else -> ZONE2_MAX_TOTAL
    }

    private fun zone2SessionCount(priority: Int): Int = when (priority) {
        0 -> 0
        1 -> 2
        else -> 3
    }

    /** Żądana liczba sesji interwałowych: priorytet 1–2 → 1x, 3 → 2x. */
    private fun intervalSessionCount(priority: Int): Int = when (priority) {
        0 -> 0
        1, 2 -> 1
        else -> INTERVALS_MAX
    }

    /**
     * @param trainingDays 3–5 dni treningowych
     * @return null, gdy wszystkie priorytety są zerowe (nie ma czego dzielić)
     */
    fun compute(trainingDays: Int, p: TrainingPriorities): WeeklySplit? {
        require(trainingDays in 1..7) { "trainingDays poza zakresem: $trainingDays" }
        if (p.total == 0) return null
        val days = trainingDays

        // 1) Siła: udział proporcjonalny do priorytetów, min. 2 dni (lub min. 3 dni przy ≥ 4 dniach, gdy siła ma najwyższy priorytet); gdy są interwały, zostaje dzień na nie.
        var strength = 0
        if (p.strength > 0) {
            val minDays = if (days >= 4 && p.strength > p.zone2 && p.strength >= p.intervals) 3 else STRENGTH_MIN_DAYS
            strength = Math.round(days.toDouble() * p.strength / p.total).toInt().coerceAtLeast(minDays)
            val cap = if (p.intervals > 0) days - 1 else days
            strength = strength.coerceAtMost(maxOf(cap, 1))
        }

        // 2) Interwały: własne dni (nie łączymy ich z siłą), tyle sesji, ile się mieści.
        val intervals = minOf(intervalSessionCount(p.intervals), days - strength).coerceAtLeast(0)

        // 3) Strefa 2: najpierw na wolnych dniach, reszta dokładana po treningu siłowym.
        val remaining = days - strength - intervals
        val zone2Sessions = zone2SessionCount(p.zone2)
        val zone2Own = minOf(zone2Sessions, remaining)
        val zone2Stacked = zone2Sessions - zone2Own
        var free = remaining - zone2Own

        // 4) Nieprzydzielone dni trafiają do siły (jeśli jest priorytetem), inaczej zostają wolne.
        if (free > 0 && p.strength > 0) {
            strength += free
            free = 0
        }

        val zone2Total = zone2TotalMinutes(p.zone2)
        val perSession = if (zone2Sessions == 0) 0 else (zone2Total + zone2Sessions - 1) / zone2Sessions

        return WeeklySplit(
            trainingDays = days,
            strengthDays = strength,
            zone2Sessions = zone2Sessions,
            zone2OwnDays = zone2Own,
            zone2StackedSessions = zone2Stacked,
            zone2MinutesPerSession = perSession,
            zone2MinutesTotal = zone2Total,
            intervalSessions = intervals,
            freeDays = free
        )
    }
}
