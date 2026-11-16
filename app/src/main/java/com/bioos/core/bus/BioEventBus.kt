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

enum class AudioEventType {
    QUIET,
    SNORE_CANDIDATE,
    OTHER_SOUND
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
    val estimatedMetersToday: Double = 0.0
)

data class AudioSnapshot(
    val active: Boolean = false,
    val relativeDbfs: Double = -90.0,
    val lowBandRatio: Double = 0.0,
    val eventType: AudioEventType = AudioEventType.QUIET,
    val timestampMs: Long = 0L,
    val statusNote: String = "Nieaktywny"
)

data class CameraMotionSnapshot(
    val status: SensorStatus = SensorStatus.DISCONNECTED,
    val motionPercent: Float = 0f,
    val timestampMs: Long = 0L,
    val statusNote: String = "Nieaktywna"
)

class BioEventBus {
    private val _heartRate = MutableStateFlow(HeartRateSnapshot())
    val heartRate: StateFlow<HeartRateSnapshot> = _heartRate.asStateFlow()

    private val _gps = MutableStateFlow(GpsSnapshot())
    val gps: StateFlow<GpsSnapshot> = _gps.asStateFlow()

    private val _steps = MutableStateFlow(StepSnapshot())
    val steps: StateFlow<StepSnapshot> = _steps.asStateFlow()

    private val _audio = MutableStateFlow(AudioSnapshot())
    val audio: StateFlow<AudioSnapshot> = _audio.asStateFlow()

    private val _cameraMotion = MutableStateFlow(CameraMotionSnapshot())
    val cameraMotion: StateFlow<CameraMotionSnapshot> = _cameraMotion.asStateFlow()

    fun updateHeartRate(snapshot: HeartRateSnapshot) {
        _heartRate.value = snapshot
    }

    fun updateGps(snapshot: GpsSnapshot) {
        _gps.value = snapshot
    }

    fun updateSteps(snapshot: StepSnapshot) {
        _steps.value = snapshot
    }

    fun updateAudio(snapshot: AudioSnapshot) {
        _audio.value = snapshot
    }

    fun updateCameraMotion(snapshot: CameraMotionSnapshot) {
        _cameraMotion.value = snapshot
    }
}