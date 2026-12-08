package com.bioos.domain.readiness

import com.bioos.domain.nutrition.DayKeys

/** Poranny zapis dnia: HRV i tętno spoczynkowe z protokołu, sen i gotowość wpisane ręcznie. Jeden na dzień. */
data class MorningRecord(
    val dayKey: String,
    val timestampMs: Long,
    val rmssdMs: Double? = null,
    val restingBpm: Int? = null,
    val hrvSessionId: Long? = null,
    val sleepHours: Double? = null,
    /** Subiektywna gotowość 1–10. */
    val readiness: Int? = null
)

/** Norma HRV użytkownika: średnia RMSSD z poprzednich dni okna. */
data class HrvBaseline(val meanMs: Double, val days: Int)

/**
 * Wspólne obliczenia na porannych zapisach — JEDNO źródło dla ekranu Dziś i Tygodniowej Korekty (Check-in):
 * obie strony czytają HRV, sen i tętno spoczynkowe z tej samej tabeli tą samą matematyką.
 */
object ReadinessMath {
    const val BASELINE_WINDOW_DAYS = 7
    const val BASELINE_MIN_DAYS = 3

    private fun inRange(dayKey: String, fromKey: String, toKey: String) = dayKey >= fromKey && dayKey <= toKey

    /** Norma = średnia RMSSD z 7 dni PRZED dniem [todayKey] (bez dzisiaj); min. [minDays] dni z pomiarem, inaczej null („zbieram dane”). */
    fun baseline(records: List<MorningRecord>, todayKey: String, windowDays: Int = BASELINE_WINDOW_DAYS, minDays: Int = BASELINE_MIN_DAYS): HrvBaseline? {
        val from = DayKeys.plusDays(todayKey, -windowDays.toLong())
        val to = DayKeys.plusDays(todayKey, -1)
        val values = records.filter { inRange(it.dayKey, from, to) }.mapNotNull { it.rmssdMs }
        return if (values.size < minDays) null else HrvBaseline(values.average(), values.size)
    }

    /** Mediana tętna spoczynkowego z poprzednich 7 dni (min. 3 pomiary), null gdy za mało. */
    fun restingBaseline(records: List<MorningRecord>, todayKey: String, windowDays: Int = BASELINE_WINDOW_DAYS, minDays: Int = BASELINE_MIN_DAYS): Int? {
        val from = DayKeys.plusDays(todayKey, -windowDays.toLong())
        val to = DayKeys.plusDays(todayKey, -1)
        val values = records.filter { inRange(it.dayKey, from, to) }.mapNotNull { it.restingBpm }.sorted()
        return median(values, minDays)
    }

    /** Przy propozycji cardio uwzględniamy także zapisany pomiar z dzisiejszego poranka. */
    fun cardioResting(records: List<MorningRecord>, todayKey: String, maximum: Int): Pair<Int, Int?> {
        val first = DayKeys.plusDays(todayKey, 1L - BASELINE_WINDOW_DAYS)
        val values = records.filter { inRange(it.dayKey, first, todayKey) && it.hrvSessionId != null }
            .mapNotNull { it.restingBpm }.filter { it in 1 until maximum }.sorted()
        return values.size to median(values, BASELINE_MIN_DAYS)
    }

    private fun median(values: List<Int>, minDays: Int): Int? {
        if (values.size < minDays) return null
        val mid = values.size / 2
        return if (values.size % 2 == 1) values[mid] else ((values[mid - 1] + values[mid]) / 2.0).let { Math.round(it).toInt() }
    }

    /**
     * Średnie HRV z 3 ostatnich tygodni: [ten tydzień, poprzedni, wcześniejszy]; tydzień = 7 dni kończących się [todayKey] − 7k.
     * null = mniej niż [minDaysPerWeek] pomiarów w tygodniu (jeden pomiar to za mało na „trend tygodnia”).
     */
    fun weeklyHrv(records: List<MorningRecord>, todayKey: String, minDaysPerWeek: Int = 2): List<Double?> =
        (0..2).map { k ->
            val end = DayKeys.plusDays(todayKey, -7L * k)
            val start = DayKeys.plusDays(end, -6)
            val v = records.filter { inRange(it.dayKey, start, end) }.mapNotNull { it.rmssdMs }
            if (v.size < minDaysPerWeek) null else v.average()
        }

    /** Średni sen z ostatnich [days] dni (włącznie z dziś); min. [minEntries] wpisów, inaczej null (reguła HRV+sen pozostaje nieaktywna). */
    fun averageSleep(records: List<MorningRecord>, todayKey: String, days: Int = 7, minEntries: Int = 3): Double? {
        val from = DayKeys.plusDays(todayKey, -(days - 1).toLong())
        val v = records.filter { inRange(it.dayKey, from, todayKey) }.mapNotNull { it.sleepHours }
        return if (v.size < minEntries) null else v.average()
    }

    /** Liczba wpisów snu w oknie (do pokazania „średnia z N dni”). */
    fun sleepEntries(records: List<MorningRecord>, todayKey: String, days: Int = 7): Int {
        val from = DayKeys.plusDays(todayKey, -(days - 1).toLong())
        return records.count { inRange(it.dayKey, from, todayKey) && it.sleepHours != null }
    }
}
