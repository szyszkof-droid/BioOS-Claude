package com.bioos.domain.cycle

import com.bioos.domain.checkin.CycleCorrectionInput
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry

/** Zamienia dziennik cyklu i serię wagi na wejście Tygodniowej Korekty (bez dat w wyniku). */
object CycleSignals {
    private const val MIN_POINTS_4W = 10

    fun build(a: CycleAssessment, startDayKeys: List<String>, weights: List<WeightEntry>, todayKey: String, settings: CycleSettings): CycleCorrectionInput? {
        if (!settings.enabled) return null
        val recent = weights.map { it.dayKey }.filter { DayKeys.daysBetween(it, todayKey) in 0..6 }
        val previous = weights.map { it.dayKey }.filter { DayKeys.daysBetween(it, todayKey) in 7..13 }
        return CycleCorrectionInput(
            gapHold = a.status == CycleStatus.GAP,
            weightPhasesDiffer = CycleEngine.weightPhasesDiffer(recent, previous, startDayKeys, a),
            policy = settings.weightPolicy,
            weight4wRate = weeklyTrend(weights, todayKey)
        )
    }

    /** Nachylenie wagi (kg/tydz.) z ostatnich 28 dni (regresja liniowa); null przy mniej niż [MIN_POINTS_4W] pomiarach. */
    fun weeklyTrend(weights: List<WeightEntry>, todayKey: String): Double? {
        val pts = weights.filter { DayKeys.daysBetween(it.dayKey, todayKey) in 0..27 }
            .map { DayKeys.daysBetween(todayKey, it.dayKey).toDouble() to it.weightKg.toDouble() } // x = dzień względem dziś (≤ 0)
        if (pts.size < MIN_POINTS_4W) return null
        val mx = pts.map { it.first }.average(); val my = pts.map { it.second }.average()
        val varX = pts.sumOf { (it.first - mx) * (it.first - mx) }
        if (varX == 0.0) return null
        return pts.sumOf { (it.first - mx) * (it.second - my) } / varX * 7.0
    }
}
