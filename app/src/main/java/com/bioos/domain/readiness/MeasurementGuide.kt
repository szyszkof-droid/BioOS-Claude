package com.bioos.domain.readiness

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry

data class MeasurementHygieneStatus(
    val weightDaysLast7: Int,
    val weightReady: Boolean,
    val hrvDaysLast7: Int,
    val hrvReady: Boolean,
    val waistDaysAgo: Int?,
    val waistReady: Boolean,
    val fullBodyDaysAgo: Int?,
    val fullBodyReady: Boolean,
    val checkInReady: Boolean,
    val allOptimal: Boolean,
    val headline: String,
    val items: List<String>
)

/**
 * Przewodnik higieny pomiarów (Etap 2):
 * sprawdza bez nachalnych powiadomień, czy w oknie 7 dni przed niedzielnym Check-inem są:
 * - min. 3 poranne ważenia,
 * - min. 3 poranne pomiary z pasem Polar H9 (do normy HRV i mediany RHR),
 * - pomiar talii z ostatnich 7 dni,
 * - pełne obwody (klatka i biceps lub min. 2 obwody poza talią) z ostatnich 28 dni.
 */
object MeasurementGuide {
    const val MIN_WEEKLY_WEIGHT_DAYS = 3
    const val MIN_WEEKLY_HRV_DAYS = 3
    const val WAIST_MAX_AGE_DAYS = 7
    const val FULL_BODY_MAX_AGE_DAYS = 28

    private fun dniTemu(days: Int): String = if (days == 1) "1 dzień temu" else "$days dni temu"

    fun evaluate(
        todayKey: String,
        weights: List<WeightEntry>,
        morningRecords: List<MorningRecord>,
        measurements: List<BodyMeasurement>
    ): MeasurementHygieneStatus {
        val from7 = DayKeys.plusDays(todayKey, -6L)
        val weightDays = weights
            .filter { it.dayKey in from7..todayKey }
            .map { it.dayKey }
            .distinct()
            .size
        val weightReady = weightDays >= MIN_WEEKLY_WEIGHT_DAYS

        val hrvDays = morningRecords
            .filter { it.dayKey in from7..todayKey && (it.rmssdMs != null || it.hrvSessionId != null) }
            .map { it.dayKey }
            .distinct()
            .size
        val hrvReady = hrvDays >= MIN_WEEKLY_HRV_DAYS

        val upToToday = measurements.filter { it.dayKey <= todayKey }
        val latestWaist = upToToday
            .filter { it.avg(Site.WAIST) != null }
            .maxByOrNull { it.dayKey }
        val waistDaysAgo = latestWaist?.let { DayKeys.daysBetween(it.dayKey, todayKey).toInt().coerceAtLeast(0) }
        val waistReady = waistDaysAgo != null && waistDaysAgo <= WAIST_MAX_AGE_DAYS

        val latestFull = upToToday
            .filter { m ->
                (m.avg(Site.CHEST) != null && m.avg(Site.BICEPS) != null) ||
                    Site.entries.count { site -> site != Site.WAIST && m.avg(site) != null } >= 2
            }
            .maxByOrNull { it.dayKey }
        val fullBodyDaysAgo = latestFull?.let { DayKeys.daysBetween(it.dayKey, todayKey).toInt().coerceAtLeast(0) }
        val fullBodyReady = fullBodyDaysAgo != null && fullBodyDaysAgo <= FULL_BODY_MAX_AGE_DAYS

        val checkInReady = weightReady && waistReady
        val allOptimal = weightReady && hrvReady && waistReady

        val headline = when {
            allOptimal -> "Dane do Check-inu kompletne ✓"
            checkInReady -> "Dane do Check-inu gotowe (warto uzupełnić poranny H9)"
            else -> "Higiena pomiarów przed niedzielnym Check-inem"
        }

        val items = listOf(
            "Waga (7 dni): $weightDays/$MIN_WEEKLY_WEIGHT_DAYS dni" +
                if (weightReady) " ✓" else " — zważ się rano min. 3× w tygodniu",
            "Poranny H9 (7 dni): $hrvDays/$MIN_WEEKLY_HRV_DAYS dni" +
                if (hrvReady) " ✓" else " — min. 3 pomiary w tygodniu do mediany RHR i normy HRV",
            when (waistDaysAgo) {
                null -> "Talia (co tydzień): brak pomiaru — zmierz talię 2× przed Check-inem"
                0 -> "Talia (co tydzień): zmierzona dziś ✓"
                else -> "Talia (co tydzień): ${dniTemu(waistDaysAgo)}" +
                    if (waistReady) " ✓" else " — czas na cotygodniowy pomiar"
            },
            when (fullBodyDaysAgo) {
                null -> "Pełne obwody (co 2–4 tyg.): brak zapisu (klatka, biceps, udo)"
                0 -> "Pełne obwody (co 2–4 tyg.): zmierzone dziś ✓"
                else -> "Pełne obwody (co 2–4 tyg.): ${dniTemu(fullBodyDaysAgo)}" +
                    if (fullBodyReady) " ✓" else " — warto odświeżyć obwody"
            }
        )

        return MeasurementHygieneStatus(
            weightDaysLast7 = weightDays,
            weightReady = weightReady,
            hrvDaysLast7 = hrvDays,
            hrvReady = hrvReady,
            waistDaysAgo = waistDaysAgo,
            waistReady = waistReady,
            fullBodyDaysAgo = fullBodyDaysAgo,
            fullBodyReady = fullBodyReady,
            checkInReady = checkInReady,
            allOptimal = allOptimal,
            headline = headline,
            items = items
        )
    }
}
