package com.bioos.sensors

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bioos.BioOsApp
import com.bioos.core.bus.GpsSnapshot
import com.bioos.core.log.BioLog
import com.bioos.data.db.TelemetryPointEntity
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
 * Serwis GPS (typ `location`) — działa tylko w trakcie sesji terenowej uruchomionej przez użytkownika w module Cardio.
 * Zapisuje telemetrię (GPS + tętno z magistrali) i po zabiciu procesu wznawia aktywną sesję.
 */
class GpsForegroundService : Service() {

    companion object {
        private val recording = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
        val sessionInProgress: kotlinx.coroutines.flow.StateFlow<Long?> = recording
        const val CHANNEL_ID = "bioos_gps_v1"
        const val NOTIF_ID = 1002
        const val ACTION_START = "com.bioos.action.START_GPS"
        const val ACTION_STOP = "com.bioos.action.STOP_GPS"
        const val EXTRA_SESSION_ID = "extra_session_id"

        /** false = brak zgody na lokalizację (serwis nie jest uruchamiany — nie wolno wystartować go bez uprawnienia). */
        fun start(context: Context, sessionId: Long): Boolean {
            if (!Perms.granted(context, listOf(android.Manifest.permission.ACCESS_FINE_LOCATION))) return false
            ContextCompat.startForegroundService(
                context, Intent(context, GpsForegroundService::class.java).setAction(ACTION_START).putExtra(EXTRA_SESSION_ID, sessionId)
            )
            return true
        }

        fun stop(context: Context) {
            context.startService(Intent(context, GpsForegroundService::class.java).setAction(ACTION_STOP))
        }

        private const val REQ_OPEN = 1003

        /** Stuknięcie powiadomienia: [com.bioos.MainActivity] z trasą Trening → Cardio (`cardio_gps`); NEW_TASK + CLEAR_TOP (singleTask) — trasa dociera do `onNewIntent` albo `onCreate` (aplikacja zabita). */
        fun openIntent(context: Context): Intent = Intent(context, com.bioos.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(com.bioos.reminder.MorningReminder.EXTRA_ROUTE, "cardio_gps")
        }

        fun notification(context: Context): Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("Sesja GPS trwa")
            .setContentText("Trwa zapis trasy i tętna. Zakończ w zakładce Cardio.")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(context, REQ_OPEN, openIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var gps: GpsTrackerManager
    private var voice: VoiceCueHelper? = null
    private var loggerJob: Job? = null
    @Volatile private var activeSessionId: Long? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL_ID, "Sesja GPS", NotificationManager.IMPORTANCE_LOW))
        gps = GpsTrackerManager(this, (application as BioOsApp).eventBus)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as BioOsApp
        when (intent?.action) {
            ACTION_STOP -> { finish(); return START_NOT_STICKY }
            ACTION_START -> {
                val sid = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                if (sid <= 0L) { BioLog.e("GPS: brak identyfikatora sesji"); finish(); return START_NOT_STICKY }
                if (!promote()) { app.eventBus.updateGps(GpsSnapshot(active = false, statusNote = "Nie można uruchomić usługi GPS (brak zgody lokalizacji albo ograniczenie systemu)")); stopSelf(); return START_NOT_STICKY }
                begin(sid)
                val cfg = app.configRepository.config.value
                (voice ?: VoiceCueHelper(this).also { voice = it }).speakCue("Rozpoczęto sesję terenową GPS. Pilnowana jest druga strefa tętna.", cfg.voicePromptsEnabled, 2000L)
                return START_NOT_STICKY
            }
            // Po utracie procesu poprzedni odcinek kończy się na ostatniej próbce.
            // Bez nowego Start nie uruchamiaj po cichu kolejnego pomiaru.
            else -> { stopSelf(); return START_NOT_STICKY }
        }
    }

    private fun begin(sessionId: Long) {
        activeSessionId = sessionId
        recording.value = sessionId
        gps.startTracking()
        loggerJob?.cancel()
        val app = application as BioOsApp
        loggerJob = serviceScope.launch {
            var lastFixTs = 0L
            while (isActive && activeSessionId == sessionId) {
                delay(3000L)
                val hr = app.eventBus.heartRate.value
                val g = app.eventBus.gps.value
                val freshBpm = if (hr.isFresh()) hr.bpm else null
                val hasNewFix = g.latitude != null && g.longitude != null && g.timestampMs > lastFixTs
                if (hasNewFix || freshBpm != null) {
                    if (hasNewFix) lastFixTs = g.timestampMs
                    try {
                        app.database.bioDao().insertTelemetryPoint(
                            TelemetryPointEntity(
                                sessionId = sessionId, timestampMs = System.currentTimeMillis(), bpm = freshBpm, rmssdMs = hr.rmssdMs,
                                hrStatus = hr.status.name, latitude = if (hasNewFix) g.latitude else null,
                                longitude = if (hasNewFix) g.longitude else null, speedMps = if (hasNewFix) g.speedMps else 0f
                            )
                        )
                    } catch (e: Exception) { BioLog.e("Zapis telemetrii GPS nie powiódł się", e) }
                }
            }
        }
    }

    private fun finish() {
        recording.compareAndSet(activeSessionId, null)
        activeSessionId = null
        loggerJob?.cancel(); loggerJob = null
        gps.stopTracking()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promote(): Boolean = try {
        ServiceCompat.startForeground(this, NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        true
    } catch (e: Exception) {
        BioLog.e("startForeground (location) nie powiodło się", e)
        false
    }

    private fun notification(): Notification = notification(this)

    override fun onDestroy() {
        recording.compareAndSet(activeSessionId, null)
        activeSessionId = null
        loggerJob?.cancel()
        gps.stopTracking()
        voice?.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
