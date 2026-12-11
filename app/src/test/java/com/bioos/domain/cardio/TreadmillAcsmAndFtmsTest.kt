package com.bioos.domain.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TreadmillAcsmAndFtmsTest {

    @Test fun `ACSM poprawnie liczy VO2 i METs dla marszu pod gore oraz biegu po plaskim`() {
        // Marsz 5 km/h (83.333 m/min), 8% nachylenia: 0.1*83.333 + 1.8*83.333*0.08 + 3.5 = 23.83 ml/kg/min
        val walk = TreadmillAcsm.compute(speedKmh = 5.0, inclinePct = 8.0, weightKg = 80.0, avgBpm = 130)
        assertFalse(walk.usedRunningFormula)
        assertEquals(23.83, walk.vo2MlKgMin, 0.05)
        assertEquals(6.81, walk.mets, 0.05)
        assertEquals(9.53, walk.kcalPerMin!!, 0.05)
        assertEquals(0.183, walk.vo2PerBeat!!, 0.005)

        // Bieg 9 km/h (150 m/min), 0% nachylenia: 0.2*150 + 3.5 = 33.50 ml/kg/min
        val run = TreadmillAcsm.compute(speedKmh = 9.0, inclinePct = 0.0, weightKg = 80.0, avgBpm = 150)
        assertTrue(run.usedRunningFormula)
        assertEquals(33.50, run.vo2MlKgMin, 0.05)
        assertEquals(9.57, run.mets, 0.05)
    }

    @Test fun `autopilot biezni obniza obciazenie gdy tetno za wysokie i podnosi gdy za niskie z limitem 15 procent`() {
        assertNull(TreadmillAcsm.recommendNext(emptyList(), 125..138, 60))

        val baseVo2 = TreadmillAcsm.compute(5.5, 8.0).vo2MlKgMin

        val tooHigh = TreadmillAcsm.recommendNext(
            recentLogs = listOf(TreadmillSessionLog("2026-12-09", speedKmh = 5.5, inclinePct = 8.0, avgBpm = 152)),
            zone2Target = 125..138,
            restingBpm = 60
        )!!
        assertTrue("Powinno obniżyć VO2: ${tooHigh.expectedVo2MlKgMin} < $baseVo2", tooHigh.expectedVo2MlKgMin < baseVo2)
        assertTrue("Limit -15% bezpieczeństwa", tooHigh.expectedVo2MlKgMin >= baseVo2 * 0.80)
        assertTrue(tooHigh.inclinePct < 8.0)

        val tooLow = TreadmillAcsm.recommendNext(
            recentLogs = listOf(TreadmillSessionLog("2026-12-09", speedKmh = 5.5, inclinePct = 6.0, avgBpm = 112)),
            zone2Target = 125..138,
            restingBpm = 60
        )!!
        val baseLowVo2 = TreadmillAcsm.compute(5.5, 6.0).vo2MlKgMin
        assertTrue("Powinno podnieść VO2: ${tooLow.expectedVo2MlKgMin} > $baseLowVo2", tooLow.expectedVo2MlKgMin > baseLowVo2)
        assertTrue("Limit +15% bezpieczeństwa", tooLow.expectedVo2MlKgMin <= baseLowVo2 * 1.20)
        assertTrue(tooLow.inclinePct > 6.0)

        // Bieg po płaskim: reguluje prędkość
        val runTooHigh = TreadmillAcsm.recommendNext(
            recentLogs = listOf(TreadmillSessionLog("2026-12-09", speedKmh = 10.0, inclinePct = 0.0, avgBpm = 158)),
            zone2Target = 125..138,
            restingBpm = 60
        )!!
        assertTrue(runTooHigh.speedKmh < 10.0)
        assertEquals(0.0, runTooHigh.inclinePct, 0.01)
    }

    @Test fun `encodeLogs i decodeLogs poprawnie serializuja maksymalnie 10 sesji`() {
        val logs = (1..12).map { i ->
            TreadmillSessionLog(String.format("2026-12-%02d", i), 5.0 + i * 0.1, 6.0, 128 + i, 35)
        }
        val raw = TreadmillAcsm.encodeLogs(logs)
        val decoded = TreadmillAcsm.decodeLogs(raw)
        assertEquals(10, decoded.size)
        assertEquals("2026-12-01", decoded.first().dayKey)
        assertEquals(5.1, decoded.first().speedKmh, 0.01)
        assertEquals(6.0, decoded.first().inclinePct, 0.01)
        assertEquals(129, decoded.first().avgBpm)
    }

    @Test fun `FtmsTreadmillParser dekoduje predkosc, dystans, nachylenie, przewyzszenie, tetno i czas`() {
        // Flagi: bit0=0 (speed present), bit2=1 (distance), bit3=1 (inclination+ramp), bit4=1 (elevation), bit8=1 (HR), bit10=1 (elapsed)
        // 0b0000_0101_0001_1100 = 0x051C -> LE: 0x1C, 0x05
        val payload = byteArrayOf(
            0x1C, 0x05,             // flags
            0x26, 0x02,             // speed = 550 -> 5.50 km/h
            0xE8.toByte(), 0x03, 0x00, // total distance = 1000 m (uint24)
            0x50, 0x00,             // inclination = 80 -> 8.0%
            0x2D, 0x00,             // ramp angle = 45 -> 4.5 deg
            0x2C, 0x01,             // pos elevation = 300 -> 30.0 m
            0x00, 0x00,             // neg elevation = 0.0 m
            0x84.toByte(),          // heart rate = 132 bpm
            0x84.toByte(), 0x03     // elapsed = 900 s (15 min)
        )
        val sample = FtmsTreadmillParser.parse(payload)
        assertNotNull(sample)
        assertEquals(5.50, sample!!.speedKmh!!, 0.001)
        assertEquals(1000, sample.totalDistanceMeters)
        assertEquals(8.0, sample.inclinationPct!!, 0.01)
        assertEquals(4.5, sample.rampAngleDeg!!, 0.01)
        assertEquals(30.0, sample.positiveElevationGainM!!, 0.01)
        assertEquals(0.0, sample.negativeElevationGainM!!, 0.01)
        assertEquals(132, sample.heartRateBpm)
        assertEquals(900, sample.elapsedTimeSec)
    }

    @Test fun `FtmsTreadmillParser obsluguje ujemne i niedostepne nachylenie, brak speed (bit0=1) oraz uciete pakiety`() {
        // bit0=1 (brak speed), bit3=1 (inclination = -2.0% = -20 = 0xFFEC, ramp = 0x7FFF niedostępne)
        val negPayload = byteArrayOf(
            0x09, 0x00,
            0xEC.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0x7F
        )
        val neg = FtmsTreadmillParser.parse(negPayload)!!
        assertNull(neg.speedKmh)
        assertEquals(-2.0, neg.inclinationPct!!, 0.01)
        assertNull(neg.rampAngleDeg)

        assertNull(FtmsTreadmillParser.parse(byteArrayOf(0x00)))
        // Ucięty pakiet: speed poprawny, brak bajtów na zadeklarowany dystans -> zwraca częściowy wynik bez wyjątku
        val truncated = FtmsTreadmillParser.parse(byteArrayOf(0x04, 0x00, 0xF4.toByte(), 0x01))
        assertNotNull(truncated)
        assertEquals(5.0, truncated!!.speedKmh!!, 0.01)
        assertNull(truncated.totalDistanceMeters)
    }

    @Test fun `mergeWith laczy podzielone pakiety FTMS bez nadpisywania predkosci brakiem z kolejnej ramki (E1)`() {
        // Pakiet 1: bit0=0 (speed = 6.00 km/h), bit2=1 (distance = 1200 m)
        val p1 = byteArrayOf(
            0x04, 0x00,
            0x58, 0x02,
            0xB0.toByte(), 0x04, 0x00
        )
        // Pakiet 2: bit0=1 (More Data, brak speed), bit3=1 (inclination = 7.5%, ramp = 4.0 deg), bit10=1 (elapsed = 600 s)
        val p2 = byteArrayOf(
            0x09, 0x04,
            0x4B, 0x00,
            0x28, 0x00,
            0x58, 0x02
        )
        val s1 = FtmsTreadmillParser.parse(p1)!!
        val s2 = FtmsTreadmillParser.parse(p2)!!
        assertNull(s2.speedKmh)

        val merged = s1.mergeWith(s2)
        assertEquals(6.00, merged.speedKmh!!, 0.001)
        assertEquals(1200, merged.totalDistanceMeters)
        assertEquals(7.5, merged.inclinationPct!!, 0.01)
        assertEquals(4.0, merged.rampAngleDeg!!, 0.01)
        assertEquals(600, merged.elapsedTimeSec)
    }

    @Test fun `recommendNext zwraca null zamiast wyjatku przy nierealnej dolnej granicy strefy 2 (E3)`() {
        val log = listOf(TreadmillSessionLog("2026-12-11", speedKmh = 5.5, inclinePct = 6.0, avgBpm = 140))
        assertNull(TreadmillAcsm.recommendNext(log, zone2Target = 11..130, restingBpm = 64))
        assertNull(TreadmillAcsm.recommendNext(log, zone2Target = 40..45, restingBpm = 64))
        assertNull(TreadmillAcsm.recommendNext(log, zone2Target = 140..130, restingBpm = 64))
    }
}
