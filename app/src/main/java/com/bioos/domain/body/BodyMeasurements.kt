package com.bioos.domain.body

import com.bioos.domain.nutrition.DayKeys
import java.util.Locale
import kotlin.math.abs

/** Miejsca pomiaru obwodów. Każde mierzymy 2x i liczymy średnią (protokół z CLAUDE.md). */
enum class Site(val label: String, val weekly: Boolean, val optional: Boolean, val min: Double, val max: Double) {
    WAIST("Talia (pępek)", weekly = true, optional = false, min = 40.0, max = 200.0),
    CHEST("Klatka", weekly = false, optional = false, min = 60.0, max = 200.0),
    BICEPS("Biceps (napięty)", weekly = false, optional = false, min = 15.0, max = 70.0),
    FOREARM("Przedramię", weekly = false, optional = false, min = 15.0, max = 50.0),
    THIGH("Udo", weekly = false, optional = false, min = 30.0, max = 110.0),
    CALF("Łydka", weekly = false, optional = false, min = 20.0, max = 70.0),
    HIPS("Biodra", weekly = false, optional = false, min = 50.0, max = 200.0),
    NECK("Kark", weekly = false, optional = true, min = 25.0, max = 60.0),
    SHOULDERS("Barki (obwód)", weekly = false, optional = true, min = 80.0, max = 200.0)
}

/** Dwa odczyty tego samego miejsca. Średnia z tego, co wpisano (jeden odczyt też się liczy, ale UI ostrzega). */
data class Reading(val a: Double?, val b: Double?) {
    val values: List<Double> get() = listOfNotNull(a, b)
    val average: Double? get() = if (values.isEmpty()) null else values.average()
    val spread: Double? get() = if (a != null && b != null) abs(a - b) else null
    val isEmpty: Boolean get() = a == null && b == null
}

/** Pełny pomiar z jednego dnia (jeden na dzień). Waga NIE jest tutaj — jedyna seria wagi to weight_log. */
data class BodyMeasurement(
    val dayKey: String,
    val timestampMs: Long,
    val readings: Map<Site, Reading>,
    val morningRestingBpm: Int? = null,
    val morningRmssdMs: Float? = null
) {
    fun avg(site: Site): Double? = readings[site]?.average
}

data class MeasurementCheck(val errors: List<String>, val warnings: List<String>) {
    val ok: Boolean get() = errors.isEmpty()
}

object MeasurementRules {
    /** Różnica dwóch odczytów > tyle cm → ostrzeżenie „powtórz”; powyżej [SPREAD_ERROR_CM] → błąd (to raczej literówka). */
    const val SPREAD_WARN_CM = 1.0
    const val SPREAD_ERROR_CM = 3.0

    private val PL = Locale.forLanguageTag("pl-PL")
    private fun n1(v: Double) = String.format(PL, "%.1f", v)

    /** Parsuje pole tekstowe (przecinek lub kropka). Pusty tekst = null (brak odczytu); śmieci = [NaN] oznaczające błąd. */
    fun parseCm(text: String): Double? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty()) return null
        return t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: Double.NaN
    }

    fun validate(readings: Map<Site, Reading>): MeasurementCheck {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (readings.values.all { it.isEmpty }) errors += "Wpisz co najmniej jeden pomiar (najlepiej talię)."
        for ((site, r) in readings) {
            if (r.isEmpty) continue
            for (v in r.values) {
                if (v.isNaN()) { errors += "${site.label}: to nie jest liczba."; break }
            }
            if (r.values.any { it.isNaN() }) continue
            for (v in r.values) {
                if (v < site.min || v > site.max) {
                    errors += "${site.label}: ${site.min.toInt()}–${site.max.toInt()} cm."
                    break
                }
            }
            val spread = r.spread
            when {
                spread != null && spread > SPREAD_ERROR_CM -> errors += "${site.label}: odczyty różnią się o ${n1(spread)} cm (> ${n1(SPREAD_ERROR_CM)}) — sprawdź, czy to nie literówka."
                spread != null && spread > SPREAD_WARN_CM -> warnings += "${site.label}: odczyty różnią się o ${n1(spread)} cm (> ${n1(SPREAD_WARN_CM)}) — dla pewności zmierz jeszcze raz."
                r.a != null && r.b == null || r.a == null && r.b != null -> warnings += "${site.label}: wpisano jeden odczyt — protokół zakłada pomiar 2x i średnią."
            }
        }
        return MeasurementCheck(errors, warnings)
    }

    /** Talia / wzrost — cel < 0,5. */
    fun waistToHeight(waistCm: Double, heightCm: Int): Double = waistCm / heightCm

    /** Talia / biceps — im mniejsza, tym lepsza proporcja (do śledzenia w czasie, bez „normy”). */
    fun waistToBiceps(waistCm: Double, bicepsCm: Double): Double = waistCm / bicepsCm
}

/** Serie i zmiany obwodów w czasie (czysty Kotlin). */
object MeasurementSeries {
    /** (dayKey, średnia) dla miejsca, rosnąco po dacie; dni bez pomiaru tego miejsca pomijamy. */
    fun series(site: Site, list: List<BodyMeasurement>): List<Pair<String, Double>> =
        list.sortedBy { it.dayKey }.mapNotNull { m -> m.avg(site)?.let { m.dayKey to it } }

    /**
     * Zmiana między najnowszym pomiarem a pomiarem sprzed [minDays]..[maxDays] dni (wybieramy najstarszy w oknie —
     * czyli najdłuższy dostępny ślad). null = brak dwóch pomiarów w odpowiednim odstępie (1 tydzień = szum).
     */
    fun delta(site: Site, list: List<BodyMeasurement>, minDays: Int, maxDays: Int): Delta? {
        val s = series(site, list)
        val latest = s.lastOrNull() ?: return null
        val base = s.dropLast(1).firstOrNull { (day, _) ->
            val d = DayKeys.daysBetween(day, latest.first)
            d in minDays..maxDays
        } ?: return null
        return Delta(base.first, latest.first, base.second, latest.second)
    }

    data class Delta(val fromDay: String, val toDay: String, val from: Double, val to: Double) {
        val change: Double get() = to - from
        val days: Int get() = DayKeys.daysBetween(fromDay, toDay).toInt()
    }
}
