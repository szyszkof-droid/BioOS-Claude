package com.bioos.domain.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateZonesTest {

    @Test
    fun maxHr_tanaka() {
        assertEquals(186, HeartRateZones.estimatedMaxHr(32)) // 208 - 22.4 = 185.6
    }

    @Test
    fun zone2_karvonen_knownValue() {
        // HRmax 186, RHR 64 → HRR 122 → 64+61=125 .. 64+75.64=140
        assertEquals(125 to 140, HeartRateZones.zone2Karvonen(32, 64))
    }

    @Test
    fun zone2_usesOverrideMaxHr() {
        val (low, high) = HeartRateZones.zone2Karvonen(32, 64, maxHrOverride = 195)
        assertTrue(low > 125 && high > 140)
    }

    @Test
    fun zone2_hrrFloorWhenRestingNearMax() {
        // graniczny: HRR < 40 → podłoga 40, strefa nie degeneruje się
        val (low, high) = HeartRateZones.zone2Karvonen(60, 160, maxHrOverride = 170)
        assertEquals(180, low)  // 160 + 40*0.5
        assertEquals(185, high) // 160 + 40*0.62 = 184.8
    }

    @Test
    fun zone2_karvonen_age38_resting64_tanaka181() {
        // C1/B1: wiek 38, RHR 64, Tanaka HRmax = 181 → HRR 117 → 123..137 bpm (nie odwrócone argumenty!)
        val maxHr = HeartRateZones.estimatedMaxHr(38)
        assertEquals(181, maxHr)
        assertEquals(123 to 137, HeartRateZones.zone2Karvonen(38, 64, maxHrOverride = maxHr))
    }
}
