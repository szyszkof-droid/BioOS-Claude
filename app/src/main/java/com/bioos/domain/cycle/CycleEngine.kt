package com.bioos.domain.cycle

import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Dziennik cyklu jest WYŁĄCZNIE informacyjny: nie zmienia automatycznie planu treningowego ani kalorii. Wpływa tylko na (1) adnotacje o wahaniach wagi,
 * (2) ostrożność Tygodniowej Korekty (waga z różnych faz = niepewna) i (3) regułę bezpieczeństwa „Przerwa”. Dane cyklu nie trafiają do AI ani do logów.
 */
object CycleParams {
    /** Do prognozy potrzeba co najmniej tylu odstępów między początkami (czyli ≥ 4 początków). */
    const val MIN_INTERVALS = 3
    /** Liczymy z ostatnich tylu odstępów. */
    const val WINDOW_INTERVALS = 6
    /** Cykl „regularny”: wszystkie odstępy w tym zakresie dni i rozstęp (maks − min) nie większy niż [MAX_SPREAD_DAYS]. */
    val REGULAR_RANGE = 21..35
    const val MAX_SPREAD_DAYS = 7
    /** „Przerwa”: od ostatniego początku minęło więcej niż tyle dni (sztywno, bez względu na własną średnią i liczbę danych). */
    const val GAP_DAYS = 60
    /** Prognoza jako przedział ± tyle dni. */
    const val FORECAST_HALF_RANGE_DAYS = 2
    /** Wpisy bliżej niż tyle dni od siebie traktujemy jako pomyłkę/duplikat. */
    const val MIN_DAYS_BETWEEN_STARTS = 10
    const val REMINDER_HOUR = 9
    val DAYS_BEFORE_RANGE = 1..3
    const val DEFAULT_DAYS_BEFORE = 2

    // Wahania wagi: dni wokół początku miesiączki (koniec fazy lutealnej i początek miesiączki), gdy zatrzymanie wody jest typowe.
    const val RETENTION_DAYS_BEFORE_START = 5
    const val RETENTION_DAYS_AFTER_START = 4
    /** Trend 4-tygodniowy „potwierdza” tygodniowy, gdy różnią się o nie więcej niż tyle kg/tydz. */
    const val TREND_CONFIRM_TOLERANCE = 0.15
}

enum class CycleStatus(val label: String) {
    NOT_TRACKING("Śledzenie wyłączone"),
    FORECASTS_OFF("Prognozy wyłączone ręcznie"),
    NO_DATA("Za mało danych"),
    IRREGULAR("Cykl nieregularny"),
    REGULAR("Cykl regularny"),
    GAP("Przerwa")
}

/** Co zrobić z zapisanym w korekcie sygnałem wagi, gdy porównywane tygodnie wypadają w różnych fazach cyklu. */
enum class UncertainWeightPolicy(val label: String) {
    WAIT_WEEK("Czekaj tydzień"),
    TREND_4_WEEKS("Wymagaj trendu 4 tygodni"),
    OFF("Wyłączone")
}

data class CycleSettings(
    val enabled: Boolean = false,
    /** Jedna ręczna opcja „wyłącz prognozy” (np. ciąża, karmienie, antykoncepcja hormonalna) — bez podawania powodu. */
    val forecastsDisabled: Boolean = false,
    val reminderEnabled: Boolean = false,
    val reminderDaysBefore: Int = CycleParams.DEFAULT_DAYS_BEFORE,
    /** Domyślnie włączone (decyzja użytkownika): dane cyklu trafiają do kopii JSON bazy. */
    val includeInBackup: Boolean = true,
    val weightPolicy: UncertainWeightPolicy = UncertainWeightPolicy.WAIT_WEEK
)

data class CycleForecast(val expectedStartDayKey: String, val fromDayKey: String, val toDayKey: String, val medianLengthDays: Int)

data class CycleAssessment(
    val status: CycleStatus,
    val forecast: CycleForecast?,
    val intervals: List<Int>,
    val averageDays: Double?,
    val daysSinceLastStart: Int?,
    /** Komunikat dla użytkownika (bez diagnoz). */
    val message: String
) {
    val forecastActive: Boolean get() = status == CycleStatus.REGULAR && forecast != null
}

object CycleEngine {

    /** Początki (dayKey) bez duplikatów, posortowane rosnąco. */
    fun normalizeStarts(starts: List<String>): List<String> = starts.distinct().sorted()

    fun intervals(starts: List<String>): List<Int> {
        val s = normalizeStarts(starts).takeLast(CycleParams.WINDOW_INTERVALS + 1)
        return s.zipWithNext { a, b -> DayKeys.daysBetween(a, b).toInt() }
    }

    fun assess(starts: List<String>, todayKey: String, settings: CycleSettings): CycleAssessment {
        val sorted = normalizeStarts(starts)
        val iv = intervals(sorted)
        val avg = iv.takeIf { it.isNotEmpty() }?.average()
        val since = sorted.lastOrNull()?.let { DayKeys.daysBetween(it, todayKey).toInt() }
        fun out(status: CycleStatus, msg: String, forecast: CycleForecast? = null) = CycleAssessment(status, forecast, iv, avg, since, msg)

        if (!settings.enabled) return out(CycleStatus.NOT_TRACKING, "Śledzenie cyklu jest wyłączone.")
        if (settings.forecastsDisabled) return out(CycleStatus.FORECASTS_OFF, "Prognozy są wyłączone — zapisywane są tylko daty.")
        if (since != null && since > CycleParams.GAP_DAYS) {
            return out(
                CycleStatus.GAP,
                "Od ostatniego początku minęło $since dni (więcej niż ${CycleParams.GAP_DAYS}). Prognozy są wstrzymane. " +
                    "Przy dłuższej przerwie warto skonsultować się z lekarzem."
            )
        }
        if (iv.size < CycleParams.MIN_INTERVALS) {
            return out(CycleStatus.NO_DATA, "Za mało danych na prognozę: potrzebne co najmniej ${CycleParams.MIN_INTERVALS + 1} początki (jest ${sorted.size}).")
        }
        val regular = iv.all { it in CycleParams.REGULAR_RANGE } && (iv.max() - iv.min()) <= CycleParams.MAX_SPREAD_DAYS
        if (!regular) {
            return out(CycleStatus.IRREGULAR, "Odstępy między początkami są zbyt zmienne do prognozy (${iv.joinToString(", ")} dni).")
        }
        val median = median(iv)
        val last = sorted.last()
        val expected = DayKeys.plusDays(last, median.toLong())
        val forecast = CycleForecast(
            expected, DayKeys.plusDays(expected, -CycleParams.FORECAST_HALF_RANGE_DAYS.toLong()),
            DayKeys.plusDays(expected, CycleParams.FORECAST_HALF_RANGE_DAYS.toLong()), median
        )
        return out(CycleStatus.REGULAR, "Oczekiwany początek: ${PolishDates.formatDayKey(forecast.expectedStartDayKey)} (±${CycleParams.FORECAST_HALF_RANGE_DAYS} dni).", forecast)
    }

    private fun median(v: List<Int>): Int {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else ((s[s.size / 2 - 1] + s[s.size / 2]) / 2.0).roundToInt()
    }

    // ---------- walidacja wpisu ----------

    sealed interface AddCheck { object Ok : AddCheck; data class Rejected(val message: String) : AddCheck }

    fun checkNewStart(existing: List<String>, newStart: String, todayKey: String): AddCheck {
        val d = runCatching { LocalDate.parse(newStart) }.getOrNull() ?: return AddCheck.Rejected("Data musi mieć format dd.mm.rrrr.")
        if (DayKeys.daysBetween(newStart, todayKey) < 0) return AddCheck.Rejected("Data nie może być z przyszłości.")
        if (d.isBefore(LocalDate.parse(todayKey).minusYears(5))) return AddCheck.Rejected("Data jest zbyt odległa.")
        val tooClose = existing.firstOrNull { kotlin.math.abs(DayKeys.daysBetween(it, newStart)) in 0 until CycleParams.MIN_DAYS_BETWEEN_STARTS }
        if (tooClose != null) return AddCheck.Rejected(
            if (tooClose == newStart) "Ten początek jest już zapisany." else "Początki muszą być oddalone o co najmniej ${CycleParams.MIN_DAYS_BETWEEN_STARTS} dni (jest już wpis z ${PolishDates.formatDayKey(tooClose)})."
        )
        return AddCheck.Ok
    }

    // ---------- wahania wagi: fazy ----------

    /** true = dzień wypada w oknie typowego zatrzymania wody (koniec fazy lutealnej / początek miesiączki). Znane są tylko dni z prognozą (cykl regularny). */
    fun inRetentionWindow(dayKey: String, starts: List<String>, avgLengthDays: Int): Boolean {
        val sorted = normalizeStarts(starts)
        val lastBefore = sorted.lastOrNull { DayKeys.daysBetween(it, dayKey) >= 0 } ?: return false
        val nextActual = sorted.firstOrNull { DayKeys.daysBetween(dayKey, it) > 0 }
        val next = nextActual ?: DayKeys.plusDays(lastBefore, avgLengthDays.toLong())
        val sinceStart = DayKeys.daysBetween(lastBefore, dayKey).toInt()
        val toNext = DayKeys.daysBetween(dayKey, next).toInt()
        return sinceStart <= CycleParams.RETENTION_DAYS_AFTER_START || toNext in 1..CycleParams.RETENTION_DAYS_BEFORE_START
    }

    /**
     * Czy porównywane tygodnie wagi (ostatni vs poprzedni) wypadają w RÓŻNYCH fazach (większość dni jednego tygodnia w oknie zatrzymania wody, drugiego nie).
     * Ocena możliwa tylko przy aktywnej prognozie (cykl regularny); inaczej false (nie wiemy, więc niczego nie oznaczamy).
     */
    fun weightPhasesDiffer(recentDays: List<String>, previousDays: List<String>, starts: List<String>, assessment: CycleAssessment): Boolean {
        val len = assessment.forecast?.medianLengthDays ?: return false
        if (!assessment.forecastActive || recentDays.isEmpty() || previousDays.isEmpty()) return false
        fun majorityRetention(days: List<String>) = days.count { inRetentionWindow(it, starts, len) } * 2 > days.size
        return majorityRetention(recentDays) != majorityRetention(previousDays)
    }
}
