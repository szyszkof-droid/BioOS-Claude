package com.bioos.domain.cardio

import kotlin.math.roundToInt

/** Strefy tętna — informacja, nie porada medyczna. Czyste funkcje (bez Androida). */
object HeartRateZones {

    /** HRmax wg Tanaki: 208 - 0,7 × wiek. Użytkownik może nadpisać własną wartością. */
    fun estimatedMaxHr(ageYears: Int): Int = (208 - (0.7 * ageYears)).roundToInt()

    /** Strefa 2 metodą Karvonena (50-62% rezerwy tętna). */
    fun zone2Karvonen(ageYears: Int, restingBpm: Int, maxHrOverride: Int? = null): Pair<Int, Int> {
        val maxHr = maxHrOverride ?: estimatedMaxHr(ageYears)
        val hrr = (maxHr - restingBpm).coerceAtLeast(40)
        val low = (restingBpm + hrr * 0.50).roundToInt()
        val high = (restingBpm + hrr * 0.62).roundToInt()
        return low to high
    }
}
