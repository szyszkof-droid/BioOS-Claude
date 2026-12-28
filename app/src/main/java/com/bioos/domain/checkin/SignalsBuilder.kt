package com.bioos.domain.checkin

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.MeasurementSeries
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.AdaptiveParams
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import kotlin.math.roundToLong

/**
 * Z surowych danych (seria wagi, pomiary obwodów) liczy sygnały dla reguł Tygodniowej Korekty.
 * Wagi: średnia 7 dni vs poprzednie 7 dni (wymaga min. 3 wpisów w tygodniu — jeden dzień nic nie znaczy).
 * Obwody: min. trend 2 tyg. (okno 12–21 dni dla talii — zapasowo 10–28 dni, powyżej 21 dni przeliczone na 14 dni; 12–30 dla biceps/klatka/udo,
 * 21–35 dla porównania klatka vs biceps w 4 tyg.).
 */
object SignalsBuilder {
    const val MIN_ENTRIES_PER_WEEK = 3

    private fun round(v: Double, decimals: Int): Double {
        val m = Math.pow(10.0, decimals.toDouble())
        return (v * m).roundToLong() / m
    }

    /** Średnia wag z tygodnia o indeksie [weekIndex] (0 = ostatnie 7 dni do dziś włącznie). null przy < 3 wpisach. */
    fun weeklyMean(weights: List<WeightEntry>, todayKey: String, weekIndex: Int): Double? {
        val end = DayKeys.parse(todayKey).minusDays(7L * weekIndex)
        val start = end.minusDays(6)
        val inWeek = weights.filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(start) && !d.isAfter(end) }
            .associateBy { it.dayKey }.values
        return if (inWeek.size < MIN_ENTRIES_PER_WEEK) null else inWeek.map { it.weightKg.toDouble() }.average()
    }

    private fun freshFor(today: String, site: Site, measurements: List<BodyMeasurement>): List<BodyMeasurement> {
        val past = measurements.filter { DayKeys.daysBetween(it.dayKey, today) in 0..49 }
        val latest = MeasurementSeries.series(site, past).lastOrNull()?.first ?: return emptyList()
        return if (DayKeys.daysBetween(latest, today) <= 14) past else emptyList()
    }

    private fun intervals(today: String, site: Site, measurements: List<BodyMeasurement>): List<MeasurementSeries.Delta> {
        val available = freshFor(today, site, measurements)
        fun delta(min: Int, max: Int) = MeasurementSeries.delta(site, available, min, max)
        return when (site) {
            Site.WAIST -> listOfNotNull(delta(12, 21) ?: delta(10, 28))
            Site.CHEST, Site.BICEPS -> listOfNotNull(delta(12, 30), delta(21, 35)).distinct()
            Site.THIGH, Site.CALF -> listOfNotNull(delta(12, 30))
            else -> emptyList()
        }
    }

    fun measurementDates(today: String, measurements: List<BodyMeasurement>): List<String> =
        listOf(Site.WAIST, Site.CHEST, Site.BICEPS, Site.THIGH, Site.CALF).flatMap { site ->
            intervals(today, site, measurements).map { delta ->
                val scaled = if (site == Site.WAIST && delta.days > 21) " · przeliczenie na 14 dni" else ""
                "${site.label} · ${delta.fromDay} – ${delta.toDay}$scaled"
            }
        }

    fun build(todayKey: String, weights: List<WeightEntry>, measurements: List<BodyMeasurement>, heightCm: Int? = null): Signals {
        val recentWeights = weights.filter { DayKeys.daysBetween(it.dayKey, todayKey) in 0..27 }
            .associateBy { it.dayKey }.values.toList()
        val clean = AdaptiveCalories.removeWaterSpikes(recentWeights, AdaptiveParams().spikeKg)
        // Allow a 35-day comparison, but anchor each site's latest reading near this check-in.
        fun fresh(site: Site) = freshFor(todayKey, site, measurements)
        val m0 = weeklyMean(clean, todayKey, 0)
        val m1 = weeklyMean(clean, todayKey, 1)
        val m2 = weeklyMean(clean, todayKey, 2)
        val rate = if (m0 != null && m1 != null) round(m0 - m1, 2) else null
        val prevRate = if (m1 != null && m2 != null) round(m1 - m2, 2) else null
        val latestWeight = m0?.let { round(it, 2) } ?: clean.maxByOrNull { it.dayKey }?.weightKg?.toDouble()?.let { round(it, 2) }
        val latestWaist = MeasurementSeries.series(Site.WAIST, fresh(Site.WAIST)).lastOrNull()?.second?.let { round(it, 1) }

        fun delta(site: Site, min: Int, max: Int) = MeasurementSeries.delta(site, fresh(site), min, max)?.let { round(it.change, 1) }
        // talia: najpierw okno 12–21 dni; bez pomiaru w tym oknie zapasowo 10–28 dni, a zmiana z okresu dłuższego niż 21 dni jest przeliczana na 14 dni
        val waist = intervals(todayKey, Site.WAIST, measurements).firstOrNull()
        val waist2w = waist?.let { d -> if (d.days > 21) round(d.change * 14.0 / d.days, 1) else round(d.change, 1) }
        return Signals(
            weightRate = rate,
            prevWeightRate = prevRate,
            waist2w = waist2w,
            bicepsDelta = delta(Site.BICEPS, 12, 30),
            chestDelta = delta(Site.CHEST, 12, 30),
            thighDelta = delta(Site.THIGH, 12, 30),
            calfDelta = delta(Site.CALF, 12, 30),
            chestDelta4w = delta(Site.CHEST, 21, 35),
            bicepsDelta4w = delta(Site.BICEPS, 21, 35),
            currentWeightKg = latestWeight,
            currentWaistCm = latestWaist,
            heightCm = heightCm
        )
    }
}

/** Adherence z surowych danych (czyste funkcje; dane dostarcza warstwa danych). */
object AdherenceMath {
    /** Dni z zalogowanym jedzeniem, w których białko ≥ [proteinFraction] celu, względem dni z oknem (wszystkie dni okna liczą się do mianownika). */
    fun protein(proteinPerDay: Map<String, Int>, windowDayKeys: List<String>, targetProteinG: Int, proteinFraction: Double = 0.9): Adherence {
        return proteinWindow(proteinPerDay, windowDayKeys, targetProteinG, proteinFraction).weekly
    }

    data class ProteinWindow(val weekly: Adherence, val samples: List<Int?>) {
        val known get() = samples.count { it != null }
        val zeros get() = samples.count { it == 0 }
        val unknown get() = samples.size - known
        val summary get() = "Białko · dni z wpisami $known/${weekly.total} · w celu ${weekly.done} · poniżej celu ${known - weekly.done} (w tym 0 g · $zeros) · bez danych lub pominięte $unknown"
    }

    fun proteinWindow(proteinPerDay: Map<String, Int>, days: List<String>, target: Int, fraction: Double): ProteinWindow {
        val samples = days.map { proteinPerDay[it]?.takeIf { value -> value >= 0 } }
        val done = samples.count { it != null && it >= target * fraction }
        return ProteinWindow(Adherence(done, days.size), samples)
    }

    /** Wykonane treningi siłowe względem zaplanowanych w tygodniu (planned = dni siłowe z planu). */
    fun training(sessionsDone: Int, planned: Int): Adherence = Adherence(sessionsDone.coerceAtMost(planned), planned)
}
