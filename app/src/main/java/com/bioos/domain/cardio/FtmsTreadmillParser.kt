package com.bioos.domain.cardio

/**
 * Zdekodowany pakiet Bluetooth SIG Fitness Machine Service — Treadmill Data (charakterystyka 0x2ACD, serwis 0x1826).
 * Zgodnie ze specyfikacją FTMS v1.0.1 bieżnia nadaje prędkość, nachylenie, przewyższenie i dystans (tętno pochodzi z Polar H9).
 */
data class FtmsTreadmillSample(
    val speedKmh: Double? = null,
    val avgSpeedKmh: Double? = null,
    val totalDistanceMeters: Int? = null,
    val inclinationPct: Double? = null,
    val rampAngleDeg: Double? = null,
    val positiveElevationGainM: Double? = null,
    val negativeElevationGainM: Double? = null,
    val elapsedTimeSec: Int? = null,
    val heartRateBpm: Int? = null
) {
    /**
     * Łączy bieżący stan bieżni z kolejnym powiadomieniem FTMS (np. gdy bieżnia dzieli ramkę na kilka pakietów BLE
     * przy MTU 20 B i drugi pakiet ma bit More Data = 1 bez prędkości).
     */
    fun mergeWith(next: FtmsTreadmillSample): FtmsTreadmillSample = FtmsTreadmillSample(
        speedKmh = next.speedKmh ?: speedKmh,
        avgSpeedKmh = next.avgSpeedKmh ?: avgSpeedKmh,
        totalDistanceMeters = next.totalDistanceMeters ?: totalDistanceMeters,
        inclinationPct = next.inclinationPct ?: inclinationPct,
        rampAngleDeg = next.rampAngleDeg ?: rampAngleDeg,
        positiveElevationGainM = next.positiveElevationGainM ?: positiveElevationGainM,
        negativeElevationGainM = next.negativeElevationGainM ?: negativeElevationGainM,
        elapsedTimeSec = next.elapsedTimeSec ?: elapsedTimeSec,
        heartRateBpm = next.heartRateBpm ?: heartRateBpm
    )
}

/**
 * Deterministyczny parser binarny pakietów BLE FTMS Treadmill Data (UUID 0x2ACD).
 * Uwaga wg specyfikacji Bluetooth FTMS v1.0.1 §4.3.1:
 * Bit 0 flag = `More Data`: gdy bit 0 == 0, pole `Instantaneous Speed` (uint16, 0,01 km/h) JEST obecne!
 */
object FtmsTreadmillParser {
    const val FTMS_SERVICE_UUID = "00001826-0000-1000-8000-00805f9b34fb"
    const val TREADMILL_DATA_CHAR_UUID = "00002acd-0000-1000-8000-00805f9b34fb"
    const val CLIENT_CONFIG_DESCRIPTOR_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    fun parse(payload: ByteArray): FtmsTreadmillSample? {
        if (payload.size < 2) return null
        val flags = u16(payload, 0)
        var pos = 2

        var speedKmh: Double? = null
        var avgSpeedKmh: Double? = null
        var totalDistanceMeters: Int? = null
        var inclinationPct: Double? = null
        var rampAngleDeg: Double? = null
        var posElevM: Double? = null
        var negElevM: Double? = null
        var elapsedSec: Int? = null
        var hrBpm: Int? = null

        // Bit 0: More Data == 0 → Instantaneous Speed present (uint16, 0.01 km/h)
        if ((flags and (1 shl 0)) == 0) {
            if (pos + 2 > payload.size) return null
            speedKmh = u16(payload, pos) * 0.01
            pos += 2
        }
        // Bit 1: Average Speed present (uint16, 0.01 km/h)
        if ((flags and (1 shl 1)) != 0) {
            if (pos + 2 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            avgSpeedKmh = u16(payload, pos) * 0.01
            pos += 2
        }
        // Bit 2: Total Distance present (uint24, meters)
        if ((flags and (1 shl 2)) != 0) {
            if (pos + 3 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            totalDistanceMeters = u24(payload, pos)
            pos += 3
        }
        // Bit 3: Inclination & Ramp Angle present (sint16 0.1%, sint16 0.1 deg)
        if ((flags and (1 shl 3)) != 0) {
            if (pos + 4 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            val rawInc = s16(payload, pos)
            val rawRamp = s16(payload, pos + 2)
            if (rawInc != 0x7FFF) inclinationPct = rawInc * 0.1
            if (rawRamp != 0x7FFF) rampAngleDeg = rawRamp * 0.1
            pos += 4
        }
        // Bit 4: Elevation Gain present (Positive uint16 0.1 m, Negative uint16 0.1 m)
        if ((flags and (1 shl 4)) != 0) {
            if (pos + 4 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            posElevM = u16(payload, pos) * 0.1
            negElevM = u16(payload, pos + 2) * 0.1
            pos += 4
        }
        // Bit 5: Instantaneous Pace present (uint8, 0.1 km/min) — skip 1 byte
        if ((flags and (1 shl 5)) != 0) {
            if (pos + 1 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            pos += 1
        }
        // Bit 6: Average Pace present (uint8) — skip 1 byte
        if ((flags and (1 shl 6)) != 0) {
            if (pos + 1 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            pos += 1
        }
        // Bit 7: Expended Energy present (Total uint16 + Per Hour uint16 + Per Minute uint8 = 5 bytes)
        if ((flags and (1 shl 7)) != 0) {
            if (pos + 5 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            pos += 5
        }
        // Bit 8: Heart Rate present (uint8, bpm)
        if ((flags and (1 shl 8)) != 0) {
            if (pos + 1 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            val hr = payload[pos].toInt() and 0xFF
            if (hr in 30..240) hrBpm = hr
            pos += 1
        }
        // Bit 9: Metabolic Equivalent present (uint8, 0.1 MET) — skip 1 byte
        if ((flags and (1 shl 9)) != 0) {
            if (pos + 1 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            pos += 1
        }
        // Bit 10: Elapsed Time present (uint16, seconds)
        if ((flags and (1 shl 10)) != 0) {
            if (pos + 2 > payload.size) return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
            elapsedSec = u16(payload, pos)
            pos += 2
        }

        return finish(speedKmh, avgSpeedKmh, totalDistanceMeters, inclinationPct, rampAngleDeg, posElevM, negElevM, elapsedSec, hrBpm)
    }

    private fun finish(
        speedKmh: Double?,
        avgSpeedKmh: Double?,
        totalDistanceMeters: Int?,
        inclinationPct: Double?,
        rampAngleDeg: Double?,
        posElevM: Double?,
        negElevM: Double?,
        elapsedSec: Int?,
        hrBpm: Int?
    ) = FtmsTreadmillSample(
        speedKmh = speedKmh,
        avgSpeedKmh = avgSpeedKmh,
        totalDistanceMeters = totalDistanceMeters,
        inclinationPct = inclinationPct,
        rampAngleDeg = rampAngleDeg,
        positiveElevationGainM = posElevM,
        negativeElevationGainM = negElevM,
        elapsedTimeSec = elapsedSec,
        heartRateBpm = hrBpm
    )

    private fun u16(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun s16(b: ByteArray, offset: Int): Int = u16(b, offset).toShort().toInt()

    private fun u24(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16)
}
