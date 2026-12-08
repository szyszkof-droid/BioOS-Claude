package com.bioos.sensors

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import com.bioos.BioOsApp
import com.bioos.core.bus.StrengthZoneAlert
import com.bioos.data.db.SessionType
import com.bioos.data.profile.ProfileState
import com.bioos.domain.cardio.WorkoutZoneGate
import com.bioos.domain.cardio.effectiveMaxHr
import com.bioos.domain.cardio.referenceZones
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class ZoneSignal { START_Z5, STOP_Z5, LEAVE_Z2 }

@Suppress("DEPRECATION")
internal class WorkoutHaptics(context: Context) {
    private val vibrator = context.getSystemService(Vibrator::class.java)
    fun signal(value: ZoneSignal) {
        when (value) {
            ZoneSignal.START_Z5 -> vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 650, 200), 0))
            ZoneSignal.STOP_Z5 -> vibrator?.cancel()
            ZoneSignal.LEAVE_Z2 -> vibrator?.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

private data class ZoneWatch(val sessionId: Long?, val strength: Boolean, val range: IntRange, val delayMs: Long)

internal suspend fun watchWorkoutZoneAlerts(app: BioOsApp, signal: (ZoneSignal) -> Unit) {
    val bus = app.eventBus
    val policy = combine(app.configRepository.config, app.profileRepository.state,
        app.database.bioDao().observeOpenWorkouts(), bus.gps.map { it.active }.distinctUntilChanged(),
        bus.firstStrengthSetOpen) { cfg, state, sessions, gps, firstSet ->
        val session = sessions.firstOrNull { it.type == if (gps) SessionType.CARDIO_GPS else SessionType.STRENGTH }
        if (session == null && (gps || !firstSet)) return@combine null
        val strength = !gps
        val range = if (strength) {
            if (!cfg.zone5AlertEnabled) return@combine null
            val profile = (state as? ProfileState.Ready)?.profile ?: return@combine null
            val fifth = referenceZones(profile.effectiveMaxHr(cfg.hrMaxFormula), cfg.restingBpm, cfg.referenceZonesUseReserve)
                .lastOrNull() ?: return@combine null
            fifth.first..Int.MAX_VALUE
        } else {
            if (!cfg.cardioZone2PulseEnabled || cfg.zone2MinBpm > cfg.zone2MaxBpm) return@combine null
            cfg.zone2MinBpm..cfg.zone2MaxBpm
        }
        ZoneWatch(session?.id, strength, range, cfg.zoneAlertDelaySeconds * 1000L)
    }.distinctUntilChanged()

    policy.collectLatest { watch ->
        if (watch == null) return@collectLatest
        val gate = WorkoutZoneGate(watch.delayMs, requirePriorEntry = !watch.strength)
        val start = System.currentTimeMillis()
        var active = false
        fun publish(next: Boolean) {
            if (next == active) return
            active = next
            if (watch.strength) {
                bus.setStrengthZoneAlert(if (next) StrengthZoneAlert(watch.sessionId, watch.range.first) else null)
                signal(if (next) ZoneSignal.START_Z5 else ZoneSignal.STOP_Z5)
            } else if (next) signal(ZoneSignal.LEAVE_Z2)
        }
        try {
            bus.heartRate.collectLatest { hr ->
                val now = System.currentTimeMillis()
                val packet = hr.lastPacketTimestampMs
                val bpm = hr.bpm
                if (bpm != null && packet in start..now && hr.isFresh(now, WorkoutZoneGate.MAX_GAP_MS)) {
                    publish(gate.sample(packet, if (watch.strength) bpm in watch.range else bpm !in watch.range))
                    delay(WorkoutZoneGate.MAX_GAP_MS - (now - packet) + 1)
                }
                gate.reset()
                publish(false)
            }
        } finally { publish(false) }
    }
}
