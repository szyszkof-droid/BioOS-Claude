package com.bioos.domain.history

import java.time.LocalDate

/**
 * SILNIK SERII I RANG (czysta logika, bez UI; decyzje użytkownika 2026-11-25 i 84). Dane wejściowe to dzienne wyniki z `day_status` (zapisy), migawek celów i `goal_result` (kcal, kroki, trening, cardio).
 * Każda seria ma własny ciąg wyników dni ([DayOutcome]); silnik liczy: bieżącą serię, rangę, dni do następnej rangi, tarczę i ostatnią wpadkę z powodem oraz komunikat.
 *
 * Reguły:
 *  - dzień zaliczony → seria +1; dzień BEZ wpisów ([DayOutcome.NO_DATA]) ZAWIESZA serię (ani +1, ani wpadka); dzień odpoczynku ([DayOutcome.REST]) nie przerywa serii (i jej nie wydłuża);
 *  - TARCZA: pierwsza wpadka w oknie 7 dni nie zmienia serii ani rangi; druga wpadka w ciągu 7 dni od poprzedniej obniża serię o połowę (zaokrąglenie w dół, nigdy do zera, jeśli seria > 0);
 *  - rangi co 3 progi: Brąz 3, Srebro 9, Złoto 21, Platyna 42, Diament 90 dni serii.
 */
enum class DayOutcome { SUCCESS, FAIL, NO_DATA, REST }

enum class SeriesKind(val label: String) {
    WEIGHT_LOG("Waga rano"), ENTRIES_COMPLETE("Kompletne wpisy"), KCAL_ON_TARGET("Kalorie w celu"), TRAINING("Trening"), CARDIO("Cardio"), STEPS("Kroki")
}

enum class Rank(val label: String, val days: Int) { BRONZE("Brąz", 3), SILVER("Srebro", 9), GOLD("Złoto", 21), PLATINUM("Platyna", 42), DIAMOND("Diament", 90) }

/** Jeden dzień serii: [reason] opisuje wpadkę (do pokazania użytkownikowi), [withNote] = zaliczony „z uwagą”. */
data class DayResult(val date: LocalDate, val outcome: DayOutcome, val reason: String? = null, val withNote: Boolean = false)

enum class FailureKind { SHIELDED, HALVED }
data class Failure(val date: LocalDate, val kind: FailureKind, val reason: String, val streakBefore: Int, val streakAfter: Int)

data class SeriesStatus(
    val kind: SeriesKind,
    val streak: Int,
    val rank: Rank?,
    /** Ile dni serii brakuje do następnej rangi; null przy najwyższej randze. */
    val daysToNext: Int?,
    val nextRank: Rank?,
    /** Tarcza dostępna: w ostatnich 7 dniach (do ostatniego dnia danych) nie było wpadki. */
    val shieldAvailable: Boolean,
    val lastFailure: Failure?,
    val notedDays: Int,
    val message: String?,
    val lastShieldUse: Failure? = null
)

object StreakParams {
    const val SHIELD_WINDOW_DAYS = 7
    const val WEIGHT_MIN_DAYS_PER_WEEK = 5
    /** Seria wagi liczy się od dnia aktywacji karty; przez pierwsze 7 dni od aktywacji dni mają status „brak danych” (zbieramy dane, bez wpadek). */
    const val GATHER_DAYS = 7
    /** Cele dzienne: ≥ 90% planu; kcal: w granicach ±10% celu, powyżej ±5% „z uwagą”. */
    const val PLAN_MIN_PERCENT = 90.0
    const val KCAL_TOLERANCE_PERCENT = 10.0
    const val KCAL_NOTE_PERCENT = 5.0
}

/** Teksty rang i wpadek (krótkie, neutralne, bez gramatycznej płci użytkownika). */
object StreakTexts {
    val rank: Map<Rank, String> = mapOf(
        Rank.BRONZE to "Dobry początek. Trzy dni z rzędu to już nawyk w zalążku.",
        Rank.SILVER to "Dziewięć dni. Rytm zaczyna się utrwalać.",
        Rank.GOLD to "Trzy tygodnie konsekwencji. Twoje ciało i głowa już to czują.",
        Rank.PLATINUM to "Sześć tygodni. To już styl życia, nie dieta.",
        Rank.DIAMOND to "Trzy miesiące. Masz to opanowane, wyniki mówią za siebie."
    )
    const val FIRST_FAILURE = "Jedna wpadka nie zmienia rangi. Wróć do planu jutro."
    const val SECOND_FAILURE = "Seria skrócona o połowę. Dwa dobre dni i znów rośniesz."
}

object Streaks {
    fun rankOf(streak: Int): Rank? = Rank.values().lastOrNull { streak >= it.days }

    fun evaluate(kind: SeriesKind, days: List<DayResult>): SeriesStatus {
        val sorted = days.sortedBy { it.date }
        var streak = 0; var lastFailure: Failure? = null; var prevFailDate: LocalDate? = null; var noted = 0
        var lastShieldUse: Failure? = null
        for (d in sorted) when (d.outcome) {
            DayOutcome.SUCCESS -> { streak++; if (d.withNote) noted++ }
            DayOutcome.NO_DATA, DayOutcome.REST -> Unit
            DayOutcome.FAIL -> {
                val inWindow = prevFailDate != null && java.time.temporal.ChronoUnit.DAYS.between(prevFailDate, d.date) < StreakParams.SHIELD_WINDOW_DAYS
                val before = streak
                if (inWindow) streak = if (streak > 0) maxOf(1, streak / 2) else 0
                lastFailure = Failure(d.date, if (inWindow) FailureKind.HALVED else FailureKind.SHIELDED, d.reason ?: "wpadka", before, streak)
                if (lastFailure.kind == FailureKind.SHIELDED) lastShieldUse = lastFailure
                prevFailDate = d.date
            }
        }
        val rank = rankOf(streak); val next = Rank.values().firstOrNull { it.days > streak }
        val lastDate = sorted.lastOrNull()?.date
        val shield = lastDate == null || prevFailDate == null || java.time.temporal.ChronoUnit.DAYS.between(prevFailDate, lastDate) >= StreakParams.SHIELD_WINDOW_DAYS
        val message = when {
            // komunikat o wpadce ma pierwszeństwo tylko przy aktywnej serii z nieodnowioną tarczą i brakiem późniejszego zaliczonego dnia
            lastFailure != null && streak > 0 && !shield && sorted.dropWhile { it.date <= lastFailure!!.date }.none { it.outcome == DayOutcome.SUCCESS } ->
                if (lastFailure!!.kind == FailureKind.HALVED) StreakTexts.SECOND_FAILURE else StreakTexts.FIRST_FAILURE
            rank != null -> StreakTexts.rank[rank]
            else -> null
        }
        return SeriesStatus(kind, streak, rank, next?.let { it.days - streak }, next, shield, lastFailure, noted, message, lastShieldUse)
    }

    // ---------- zamiana danych na wyniki dni ----------

    /** Waga rano: dzień zaliczony, gdy w ostatnich 7 dniach (z tym dniem) wpisy wagi są w ≥ 5 dniach; dzień bez wiersza statusu = brak danych. [rows]: data → czy waga zapisana tego dnia (null = brak wiersza). */
    fun weightDays(from: LocalDate, to: LocalDate, rows: Map<LocalDate, Boolean>, activation: LocalDate? = null): List<DayResult> = dates(from, to).map { d ->
        if (activation != null && d < activation.plusDays(StreakParams.GATHER_DAYS.toLong())) return@map DayResult(d, DayOutcome.NO_DATA)   // brak oceny wstecznej i tydzień zbierania danych
        if (rows[d] == null) return@map DayResult(d, DayOutcome.NO_DATA)
        val window = (0 until 7).map { d.minusDays(it.toLong()) }
        val count = window.count { rows[it] == true }
        if (count >= StreakParams.WEIGHT_MIN_DAYS_PER_WEEK) DayResult(d, DayOutcome.SUCCESS)
        else DayResult(d, DayOutcome.FAIL, "waga zapisana tylko w $count z ostatnich 7 dni (potrzeba ${StreakParams.WEIGHT_MIN_DAYS_PER_WEEK})")
    }

    /** Kompletne wpisy: wiersz statusu z `entriesComplete` (≥ 1000 kcal, reguła `AdaptiveParams.minLoggedDayKcal`) = zaliczony; wiersz bez kompletnych wpisów = wpadka; brak wiersza = brak danych (zawieszenie). */
    fun entriesDays(from: LocalDate, to: LocalDate, rows: Map<LocalDate, Boolean>, activation: LocalDate? = null): List<DayResult> = dates(from, to).map { d ->
        if (activation != null && d < activation) return@map DayResult(d, DayOutcome.NO_DATA)   // brak oceny wstecznej
        when (rows[d]) { null -> DayResult(d, DayOutcome.NO_DATA); true -> DayResult(d, DayOutcome.SUCCESS); false -> DayResult(d, DayOutcome.FAIL, "zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane") }
    }

    /** Kalorie: [percent] = zjedzone / cel x 100 (null = brak danych). W granicach ±10% = zaliczone (powyżej ±5% „z uwagą”), poza nimi wpadka. */
    fun kcalDays(from: LocalDate, to: LocalDate, percent: Map<LocalDate, Double?>): List<DayResult> = dates(from, to).map { d ->
        val p = percent[d] ?: return@map DayResult(d, DayOutcome.NO_DATA)
        val dev = kotlin.math.abs(p - 100.0)
        when {
            dev <= StreakParams.KCAL_NOTE_PERCENT -> DayResult(d, DayOutcome.SUCCESS)
            dev <= StreakParams.KCAL_TOLERANCE_PERCENT -> DayResult(d, DayOutcome.SUCCESS, withNote = true)
            else -> DayResult(d, DayOutcome.FAIL, "kalorie ${"%.1f".format(p)}% celu (dozwolone ${"%.0f".format(100 - StreakParams.KCAL_TOLERANCE_PERCENT)}–${"%.0f".format(100 + StreakParams.KCAL_TOLERANCE_PERCENT)}%)")
        }
    }

    /** Trening / cardio / kroki: [percent] wykonania planu (null = brak planu lub danych), [restDays] = dni odpoczynku zaplanowane (nie przerywają serii). Zaliczone od 90% planu. */
    fun planDays(from: LocalDate, to: LocalDate, percent: Map<LocalDate, Double?>, restDays: Set<LocalDate>, what: String): List<DayResult> = dates(from, to).map { d ->
        if (d in restDays) return@map DayResult(d, DayOutcome.REST)
        val p = percent[d] ?: return@map DayResult(d, DayOutcome.NO_DATA)
        if (p >= StreakParams.PLAN_MIN_PERCENT) DayResult(d, DayOutcome.SUCCESS) else DayResult(d, DayOutcome.FAIL, "$what: ${"%.1f".format(p)}% planu (potrzeba ${"%.0f".format(StreakParams.PLAN_MIN_PERCENT)}%)")
    }

    private fun dates(from: LocalDate, to: LocalDate): List<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
}
