package com.bioos.core.bus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SensorStatus {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED_NO_DATA,
    LIVE,
    STALE,
    ERROR
}

data class HeartRateSnapshot(
    val bpm: Int? = null,
    val rmssdMs: Double? = null,
    val rrCountInWindow: Int = 0,
    val rhythmJumpsCount: Int = 0,
    val latestRhythmNote: String = "Rytm stabilny",
    val lastPacketTimestampMs: Long = 0L,
    val status: SensorStatus = SensorStatus.DISCONNECTED,
    val statusNote: String = "Rozłączony"
) {
    fun isFresh(nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 5_000L): Boolean {
        return status == SensorStatus.LIVE &&
            bpm != null &&
            bpm > 0 &&
            (nowMs - lastPacketTimestampMs) <= maxAgeMs
    }

    fun ageSeconds(nowMs: Long = System.currentTimeMillis()): Long? {
        return if (lastPacketTimestampMs > 0L) ((nowMs - lastPacketTimestampMs) / 1000L).coerceAtLeast(0L) else null
    }
}

data class GpsSnapshot(
    val active: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedMps: Float = 0f,
    val accuracyMeters: Float? = null,
    val timestampMs: Long = 0L,
    val statusNote: String = "Nieaktywny"
)

data class StepSnapshot(
    val stepsToday: Int = 0,
    val estimatedMetersToday: Double = 0.0,
    /** true = wartość oszacowana (pierwsze uruchomienie, podział na dni po przerwie, restart telefonu); [note] mówi dlaczego. */
    val approximate: Boolean = false,
    val note: String? = null,
    /** Odróżnia oczekiwanie na pierwszy odczyt od zmierzonych 0 kroków. */
    val hasReading: Boolean = true
)

data class StrengthZoneAlert(val sessionId: Long?, val threshold: Int)

class BioEventBus {
    // The first set is performed before the first saved set creates a Room session.
    private val _firstStrengthSetOpen = MutableStateFlow(false)
    internal val firstStrengthSetOpen = _firstStrengthSetOpen.asStateFlow()
    internal fun setFirstStrengthSetOpen(open: Boolean) { _firstStrengthSetOpen.value = open }

    private val _strengthZoneAlert = MutableStateFlow<StrengthZoneAlert?>(null)
    val strengthZoneAlert = _strengthZoneAlert.asStateFlow()
    internal fun setStrengthZoneAlert(alert: StrengthZoneAlert?) { _strengthZoneAlert.value = alert }

    private val _heartRate = MutableStateFlow(HeartRateSnapshot())
    val heartRate: StateFlow<HeartRateSnapshot> = _heartRate.asStateFlow()

    private val _gps = MutableStateFlow(GpsSnapshot())
    val gps: StateFlow<GpsSnapshot> = _gps.asStateFlow()

    private val _steps = MutableStateFlow(StepSnapshot(hasReading = false))
    val steps: StateFlow<StepSnapshot> = _steps.asStateFlow()

    fun updateHeartRate(snapshot: HeartRateSnapshot) {
        _heartRate.value = snapshot
    }

    fun updateGps(snapshot: GpsSnapshot) {
        _gps.value = snapshot
    }

    fun updateSteps(snapshot: StepSnapshot) {
        _steps.value = snapshot
    }
}
