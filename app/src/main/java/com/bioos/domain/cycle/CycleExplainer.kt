package com.bioos.domain.cycle

import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import java.time.ZoneId
import java.util.Locale

/** Opis stanu prognozy cyklu po polsku (do ekranu ustawień): odstępy, średnia, status z uzasadnieniem, termin następnego początku i przypomnienia (albo powód, że go nie ma). */
data class CycleView(
    val intervalsLine: String?,
    val statusTitle: String,
    val statusReason: String,
    val forecastLine: String?,
    val reminderLine: String
)

object CycleExplainer {
    private fun avgText(v: Double) = String.format(Locale("pl", "PL"), "%.1f", v)

    fun describe(starts: List<String>, todayKey: String, settings: CycleSettings, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): CycleView {
        val a = CycleEngine.assess(starts, todayKey, settings)
        val sorted = CycleEngine.normalizeStarts(starts)
        val iv = a.intervals
        val intervalsLine = if (iv.isEmpty()) null else "Odstępy między początkami: ${iv.joinToString(", ")} dni • średnia: ${avgText(a.averageDays ?: 0.0)} dni"
        val reason = reason(a, sorted.size, iv, settings)
        val forecastLine = a.forecast?.takeIf { a.forecastActive }?.let { f -> "Następny początek: ok. ${PolishDates.formatDayKey(f.expectedStartDayKey)} (±${CycleParams.FORECAST_HALF_RANGE_DAYS} dni)" }
        return CycleView(intervalsLine, a.status.label, reason, forecastLine, reminderLine(a, settings, nowMs, zone))
    }

    /** Uzasadnienie statusu z konkretnymi liczbami. */
    fun reason(a: CycleAssessment, startsCount: Int, iv: List<Int>, settings: CycleSettings): String = when (a.status) {
        CycleStatus.NOT_TRACKING -> "Śledzenie cyklu jest wyłączone."
        CycleStatus.FORECASTS_OFF -> "Prognozy są wyłączone ręcznie — zapisywane są tylko daty."
        CycleStatus.GAP -> "Przerwa: od ostatniego początku minęło ${a.daysSinceLastStart} dni (więcej niż ${CycleParams.GAP_DAYS}), więc prognozy są wstrzymane. Przy dłuższej przerwie warto skonsultować się z lekarzem."
        CycleStatus.NO_DATA -> {
            val need = (CycleParams.MIN_INTERVALS + 1 - startsCount).coerceAtLeast(1)
            "Za mało danych: potrzeba jeszcze $need ${entries(need)} (prognoza wymaga co najmniej ${CycleParams.MIN_INTERVALS + 1} początków, jest $startsCount)."
        }
        CycleStatus.IRREGULAR -> {
            val outOfRange = iv.filter { it !in CycleParams.REGULAR_RANGE }
            val spread = if (iv.isEmpty()) 0 else iv.max() - iv.min()
            val parts = buildList {
                if (outOfRange.isNotEmpty()) add("odstępy poza zakresem ${CycleParams.REGULAR_RANGE.first}–${CycleParams.REGULAR_RANGE.last} dni (${outOfRange.joinToString(", ")})")
                if (spread > CycleParams.MAX_SPREAD_DAYS) add("rozstęp między najkrótszym a najdłuższym odstępem większy niż ${CycleParams.MAX_SPREAD_DAYS} dni ($spread)")
            }
            "Nieregularny: ${parts.joinToString(" oraz ")} — prognoza byłaby niewiarygodna."
        }
        CycleStatus.REGULAR -> "Regularny: wszystkie odstępy w zakresie ${CycleParams.REGULAR_RANGE.first}–${CycleParams.REGULAR_RANGE.last} dni, rozstęp nie większy niż ${CycleParams.MAX_SPREAD_DAYS} dni (jest ${iv.max() - iv.min()})."
    }

    private fun entries(n: Int) = when { n == 1 -> "wpis"; n % 10 in 2..4 && n % 100 !in 12..14 -> "wpisy"; else -> "wpisów" }

    /** „Przypomnienie: dd.mm.rrrr, godz. 09:00 (N dni przed)” albo powód braku przypomnienia. */
    fun reminderLine(a: CycleAssessment, s: CycleSettings, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (!s.enabled) return "Przypomnienie: brak — śledzenie cyklu jest wyłączone."
        if (!s.reminderEnabled) return "Przypomnienie: wyłączone (włącz przełącznik „Przypomnienie”)."
        if (!a.forecastActive) return "Przypomnienie: brak — ${a.status.label.lowercase(Locale("pl", "PL"))}, więc nie ma prognozy, do której można je ustawić."
        val at = CycleReminderPlanner.nextFireMs(a, s, nowMs, zone)
            ?: return "Przypomnienie: brak — termin (${s.reminderDaysBefore} dni przed ${PolishDates.formatDayKey(a.forecast!!.expectedStartDayKey)}) już minął; pojawi się po następnym wpisie."
        val days = s.reminderDaysBefore.coerceIn(CycleParams.DAYS_BEFORE_RANGE)
        return "Przypomnienie: ${PolishDates.format(at, zone)}, godz. ${String.format(Locale.US, "%02d:00", CycleParams.REMINDER_HOUR)} ($days ${if (days == 1) "dzień" else "dni"} przed)"
    }
}
