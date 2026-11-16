package com.bioos.domain.body

import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry

object WeightSeries {
    /** Średnia ruchoma z ostatnich [windowDays] dni (wpisy z okna [dzień−(n−1), dzień]); dla każdego wpisu wagi. */
    fun movingAverage(entries: List<WeightEntry>, windowDays: Int = 7): List<Pair<String, Double>> {
        val sorted = entries.sortedBy { it.dayKey }
        return sorted.map { e ->
            val window = sorted.filter { o ->
                val d = DayKeys.daysBetween(o.dayKey, e.dayKey)
                d in 0 until windowDays
            }
            e.dayKey to window.map { it.weightKg.toDouble() }.average()
        }
    }
}
