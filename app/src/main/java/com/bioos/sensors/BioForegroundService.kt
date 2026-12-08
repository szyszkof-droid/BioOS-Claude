package com.bioos.sensors

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.bioos.BioOsApp
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.core.log.BioLog
import com.bioos.ui.permissions.Perms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Serwis rdzenia — WYŁĄCZNIE obsługa pasa H9 (typ `connectedDevice`): utrzymuje połączenie z pasem (auto-reconnect w [PolarH9Manager])
 * i odtwarza komunikaty głosowe o tętnie. Działa tylko, gdy użytkownik połączył pas; rozłączenie zatrzymuje serwis.
 * GPS i mikrofon mają osobne serwisy ([GpsForegroundService], [MicForegroundService]) uruchamiane przez moduły, które ich potrzebują.
 */
class BioForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "bioos_h9_v1"
        const val NOTIF_ID = 1001

        const val ACTION_START_BLE = "com.bioos.action.START_BLE"
        const val ACTION_STOP_BLE = "com.bioos.action.STOP_BLE"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var voiceHelper: VoiceCueHelper? = null
    private var liveHrCoachJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as BioOsApp
        when {
            intent?.action == ACTION_STOP_BLE -> { shutdown(app); return START_NOT_STICKY }
            // restart po zabiciu procesu: wznawiamy tylko, jeśli użytkownik wcześniej połączył pas i nadal ma zgodę
            intent == null && !(H9Control.wanted(this) && Perms.granted(this, Perms.ble())) -> { shutdown(app); return START_NOT_STICKY }
        }
        if (!promote()) {
            app.eventBus.updateHeartRate(HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Nie można uruchomić usługi pasa H9 (brak zgody Bluetooth albo ograniczenie systemu)"))
            stopSelf()
            return START_NOT_STICKY
        }
        app.heartRateSource.start() // idempotentne: drugi start przy działającym połączeniu nic nie zrywa
        startLiveHrVoiceWatcher(app)
        return START_STICKY
    }

    private fun shutdown(app: BioOsApp) {
        app.heartRateSource.stop()
        liveHrCoachJob?.cancel(); liveHrCoachJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** true = serwis działa na pierwszym planie z typem connectedDevice. false = system nie pozwolił (np. brak uprawnienia) — powód w logu. */
    private fun promote(): Boolean = try {
        ServiceCompat.startForeground(this, NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        true
    } catch (e: Exception) {
        BioLog.e("startForeground (connectedDevice) nie powiodło się", e)
        false
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Pas H9 aktywny")
        .setContentText("Trzymaj telefon przy sobie — H9 nie ma pamięci.")
        .setSmallIcon(android.R.drawable.ic_menu_compass)
        .setOngoing(true)
        .build()

    /** Komunikaty głosowe o tętnie (alarm progu i strefa 2 podczas aktywnego GPS). Zależy tylko od magistrali, nie od innych serwisów. */
    private fun startLiveHrVoiceWatcher(app: BioOsApp) {
        if (liveHrCoachJob?.isActive == true) return
        val voice = voiceHelper ?: VoiceCueHelper(this).also { voiceHelper = it }
        liveHrCoachJob = serviceScope.launch {
            val haptics = WorkoutHaptics(this@BioForegroundService)
            launch { watchWorkoutZoneAlerts(app, haptics::signal) }
            var consecutiveAboveZone2 = 0
            while (isActive) {
                delay(2000L)
                val hr = app.eventBus.heartRate.value
                val cfg = app.configRepository.config.value
                if (!hr.isFresh()) { consecutiveAboveZone2 = 0; continue }
                val bpm = hr.bpm ?: continue
                if (bpm >= cfg.hrAlertBpm) {
                    voice.speakCue("Uwaga, tetno $bpm. Przekroczono prog alarmowy. Zwolnij i wyrownaj oddech.", enabled = cfg.voicePromptsEnabled, minIntervalMs = 15_000L,
                        vibrate = app.eventBus.strengthZoneAlert.value == null && !(cfg.cardioZone2PulseEnabled && app.eventBus.gps.value.active))
                } else if (app.eventBus.gps.value.active) { // aktywna sesja terenowa GPS
                    if (bpm > cfg.zone2MaxBpm) {
                        consecutiveAboveZone2++
                        if (consecutiveAboveZone2 >= 4) {
                            voice.speakCue("Tetno $bpm, powyzej drugiej strefy. Zwolnij lekko krok.", enabled = cfg.voicePromptsEnabled, minIntervalMs = 25_000L, vibrate = false)
                            consecutiveAboveZone2 = 0
                        }
                    } else consecutiveAboveZone2 = 0
                }
            }
        }
    }

    override fun onDestroy() {
        liveHrCoachJob?.cancel()
        voiceHelper?.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Pas H9", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
