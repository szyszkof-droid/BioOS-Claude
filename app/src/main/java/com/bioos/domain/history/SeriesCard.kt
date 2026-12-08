package com.bioos.domain.history

import com.bioos.domain.format.PolishDates
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Model karty „Serie” na ekranie Dziś (etap 2h; czysta logika, bez Androida). Dwie serie: „Waga rano” i „Kompletne wpisy” (z `day_status`).
 * Zasady (decyzje użytkownika 2026-11-28): seria liczy się od DNIA AKTYWACJI karty (brak oceny wstecznej); seria wagi przez pierwsze 7 dni od aktywacji tylko zbiera dane
 * („Zbieranie danych: waga w N z 7 dni”, bez wpadek), potem reguła ≥ 5 z 7; bieżący dzień NIE jest oceniany (liczą się dni do wczoraj); brak danych to „Seria zacznie się po pierwszych wpisach”, nigdy „0 dni”.
 * Trening, cardio, kroki i kalorie nie są pokazywane (brak danych dziennych albo niespójne progi).
 */
enum class SeriesRowState { START, GATHERING, ACTIVE }

data class UsedShield(
    val use: Failure,
    val subsequentFailure: Failure?,
    val returnsOn: LocalDate,
    val daysRemaining: Int
)

data class SeriesRow(
    val kind: SeriesKind,
    val state: SeriesRowState,
    /** „4 dni” / „Zbieranie danych: waga w 3 z 7 dni” / „Seria zacznie się po pierwszych wpisach”. */
    val headline: String,
    /** Nazwa rangi albo „zaczynasz serię” (tylko ACTIVE). */
    val badge: String? = null,
    val rank: Rank? = null,
    val nextRank: Rank? = Rank.BRONZE,
    val daysToNext: Int? = Rank.BRONZE.days,
    val shieldText: String? = null,
    /** Ostatnia wpadka z powodem (rozwijane w „Szczegółach”); null = brak. */
    val detail: String? = null,
    val message: String? = null,
    val usedShield: UsedShield? = null
) {
    val nextText: String?
        get() = if (state == SeriesRowState.ACTIVE && nextRank != null && daysToNext != null)
            "do następnej (${nextRank.label}): ${SeriesCard.days(daysToNext)}" else null
}

object SeriesCard {
    const val START_TEXT = "Seria zacznie się po pierwszych wpisach"

    fun days(n: Int): String = if (n == 1) "1 dzień" else "$n dni"

    /**
     * [weightRows]/[entryRows]: dzień → czy waga zapisana / czy zapisy kompletne (brak klucza = brak wiersza `day_status` = brak danych).
     * [activation]: dzień pierwszego pokazania karty; [today]: dzisiejszy dzień (nieoceniany).
     */
    fun build(activation: LocalDate, today: LocalDate, weightRows: Map<LocalDate, Boolean>, entryRows: Map<LocalDate, Boolean>): List<SeriesRow> =
        listOf(weight(activation, today, weightRows), entries(activation, today, entryRows))

    private fun weight(activation: LocalDate, today: LocalDate, rows: Map<LocalDate, Boolean>): SeriesRow {
        val yesterday = today.minusDays(1)
        val firstEvaluated = activation.plusDays(StreakParams.GATHER_DAYS.toLong())
        if (yesterday < firstEvaluated) {
            val gatherEnd = minOf(activation.plusDays(StreakParams.GATHER_DAYS - 1L), today)
            val n = generateSequence(activation) { it.plusDays(1) }.takeWhile { !it.isAfter(gatherEnd) }.count { rows[it] == true }
            val headline = if (n == 0) START_TEXT else "Zbieranie danych: waga w $n z ${StreakParams.GATHER_DAYS} dni"
            return SeriesRow(SeriesKind.WEIGHT_LOG, SeriesRowState.GATHERING, headline)
        }
        return active(SeriesKind.WEIGHT_LOG, Streaks.weightDays(activation, yesterday, rows, activation), today)
    }

    private fun entries(activation: LocalDate, today: LocalDate, rows: Map<LocalDate, Boolean>): SeriesRow {
        val yesterday = today.minusDays(1)
        if (yesterday < activation) return SeriesRow(SeriesKind.ENTRIES_COMPLETE, SeriesRowState.START, START_TEXT)
        return active(SeriesKind.ENTRIES_COMPLETE, Streaks.entriesDays(activation, yesterday, rows, activation), today)
    }

    private fun active(kind: SeriesKind, results: List<DayResult>, today: LocalDate): SeriesRow {
        if (results.none { it.outcome != DayOutcome.NO_DATA }) return SeriesRow(kind, SeriesRowState.START, START_TEXT)
        val st = Streaks.evaluate(kind, results)
        val use = st.lastShieldUse
        val last = st.lastFailure
        // Dzisiejsze wpisy nie są jeszcze ocenione. Ochrona obejmuje już dzień odnowienia.
        val usedShield = if (use != null && last != null) {
            val returnsOn = last.date.plusDays(StreakParams.SHIELD_WINDOW_DAYS.toLong())
            if (today < returnsOn) UsedShield(use, last.takeIf { it.kind == FailureKind.HALVED }, returnsOn,
                ChronoUnit.DAYS.between(today, returnsOn).toInt()) else null
        } else null
        return SeriesRow(
            kind = kind, state = SeriesRowState.ACTIVE, headline = days(st.streak),
            badge = st.rank?.label ?: "zaczynasz serię", rank = st.rank,
            nextRank = st.nextRank, daysToNext = st.daysToNext,
            shieldText = usedShield?.let { "Tarcza zużyta (${PolishDates.format(it.use.date)})" } ?: "Tarcza gotowa",
            usedShield = usedShield,
            detail = st.lastFailure?.let { "Ostatnia wpadka ${PolishDates.format(it.date)}: ${it.reason}. Seria ${it.streakBefore} → ${it.streakAfter}." },
            message = st.message
        )
    }
}
