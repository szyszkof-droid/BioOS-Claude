package com.bioos.domain.cardio

import com.bioos.domain.profile.UserProfile
import kotlin.math.roundToInt

enum class HrMaxFormula(val label: String, val equation: String, private val intercept: Double, private val slope: Double) {
    TANAKA("Tanaka", "208 − 0,7 × wiek", 208.0, 0.7),
    GELLISH("Gellish", "207 − 0,7 × wiek", 207.0, 0.7),
    FOX("Fox i Haskell", "220 − wiek", 220.0, 1.0),
    HUNT("Nes / HUNT", "211 − 0,64 × wiek", 211.0, 0.64);

    fun estimate(ageYears: Int): Int = (intercept - slope * ageYears).roundToInt()
}

/** Without an explicit selection keep the profile's manual value or sex-specific default. */
fun UserProfile.effectiveMaxHr(formula: HrMaxFormula?): Int =
    formula?.estimate(ageYears) ?: hrMaxBpm ?: HeartRateZones.estimatedMaxHr(ageYears, sex)

internal fun referenceZones(maximum: Int, resting: Int?, useReserve: Boolean): List<IntRange> {
    val base = if (useReserve) resting?.takeIf { it in 1 until maximum } ?: return emptyList() else 0
    val boundaries = (5..10).map { (base + (maximum - base) * it / 10.0).roundToInt() }
    return boundaries.zipWithNext().mapIndexed { index, (low, high) -> low..(if (index == 4) high else high - 1) }
}
