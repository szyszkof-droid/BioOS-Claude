package com.bioos.domain.cardio

import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.SexParams

import kotlin.math.roundToInt

/** Strefy tętna — informacja, nie porada medyczna. Czyste funkcje (bez Androida). */
object HeartRateZones {

    /** HRmax: kobiety wg Gulati (206 − 0,88 × wiek), pozostali wg Tanaki (208 − 0,7 × wiek) — wzory w [SexParams]. Użytkownik może nadpisać własną wartością. */
    fun estimatedMaxHr(ageYears: Int, sex: Sex? = null): Int = SexParams.estimatedMaxHr(ageYears, sex)

    /** Strefa 2 metodą Karvonena (50-62% rezerwy tętna). */
    fun zone2Karvonen(ageYears: Int, restingBpm: Int, maxHrOverride: Int? = null, sex: Sex? = null): Pair<Int, Int> {
        val maxHr = maxHrOverride ?: estimatedMaxHr(ageYears, sex)
        val hrr = (maxHr - restingBpm).coerceAtLeast(40)
        val low = (restingBpm + hrr * 0.50).roundToInt()
        val high = (restingBpm + hrr * 0.62).roundToInt()
        return low to high
    }
}
