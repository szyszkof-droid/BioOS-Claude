package com.bioos.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bioos.BioOsApp
import com.bioos.core.ai.AiBridge
import com.bioos.core.bus.AudioEventType
import com.bioos.core.bus.SensorStatus
import com.bioos.data.db.SessionType
import com.bioos.data.db.TelemetryPointEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BioForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "biogem_pro_live_v3"
        const val NOTIF_ID = 1001

        const val ACTION_START_BLE = "com.bioos.action.START_BLE"
        const val ACTION_STOP_BLE = "com.bioos.action.STOP_BLE"
        const val ACTION_START_GPS = "com.bioos.action.START_GPS"
        const val ACTION_STOP_GPS = "com.bioos.action.STOP_GPS"
        const val ACTION_START_SLEEP = "com.bioos.action.START_SLEEP"
        const val ACTION_STOP_SLEEP = "com.bioos.action.STOP_SLEEP"
        const val ACTION_START_CAMERA = "com.bioos.action.START_CAMERA"
        const val ACTION_STOP_CAMERA = "com.bioos.action.STOP_CAMERA"
        const val EXTRA_SESSION_ID = "extra_session_id"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var polarManager: PolarH9Manager
    private lateinit var gpsManager: GpsTrackerManager
    private lateinit var stepManager: StepCounterManager
    private lateinit var audioAnalyzer: AudioSleepAnalyzer
    private lateinit var tapoMotion: TapoRtspMotion
    private lateinit var voiceHelper: VoiceCueHelper
    private val aiBridge = AiBridge()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private var activeCardioSessionId: Long? = null
    private var activeSleepSessionId: Long? = null
    private var cardioLoggerJob: Job? = null
    private var sleepLoggerJob: Job? = null
    private var liveHrCoachJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val app = application as? BioOsApp ?: return
            serviceScope.launch {
                val cfg = app.configRepository.config.value
                val primaryKey = app.configRepository.getApiKey(cfg.aiProvider)
                val groqBackupKey = app.configRepository.getApiKey(com.bioos.core.config.AiProvider.GROQ)
                if (primaryKey.isNotBlank() || groqBackupKey.isNotBlank()) {
                    aiBridge.syncPendingMealsWithAi(app.database.bioDao(), cfg, primaryKey, groqBackupKey)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        promoteForeground()

        val app = application as BioOsApp
        polarManager = PolarH9Manager(this, app.eventBus, serviceScope)
        gpsManager = GpsTrackerManager(this, app.eventBus)
        stepManager = StepCounterManager(this, app.eventBus)
        audioAnalyzer = AudioSleepAnalyzer(this, app.eventBus, serviceScope)
        tapoMotion = TapoRtspMotion(this, app.eventBus, serviceScope)
        voiceHelper = VoiceCueHelper(this)

        stepManager.start()
        startLiveHrVoiceWatcher()

        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(networkCallback)
        }

        serviceScope.launch {
            val activeSleep = app.database.bioDao().getActiveSession(SessionType.SLEEP)
            if (activeSleep != null && activeSleepSessionId == null) {
                startSleepMonitoringInternal(activeSleep.id)
            }
            val activeGps = app.database.bioDao().getActiveSession(SessionType.CARDIO_GPS)
            if (activeGps != null && activeCardioSessionId == null) {
                activeCardioSessionId = activeGps.id
                gpsManager.startTracking()
                startCardioTelemetryLogger(activeGps.id)
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireNightLocks() {
        runCatching {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BIOGem:NightSleepLock")?.apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L)
                }
            }
            if (wifiLock?.isHeld != true) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "BIOGem:NightWifiLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseNightLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    private fun startSleepMonitoringInternal(sid: Long) {
        val app = application as BioOsApp
        activeSleepSessionId = sid
        acquireNightLocks()
        polarManager.startScanAndConnect()
        audioAnalyzer.startMonitoring { app.configRepository.config.value.snoreThresholdDbfs }
        val cfg = app.configRepository.config.value
        tapoMotion.start(cfg.tapoCameraIp, cfg.tapoRtspUser, cfg.tapoRtspPass)
        startSleepTimelineLogger(sid)
    }

    private fun startLiveHrVoiceWatcher() {
        val app = application as BioOsApp
        liveHrCoachJob = serviceScope.launch {
            var consecutiveAboveZone2 = 0
            while (isActive) {
                delay(2000L)
                val hr = app.eventBus.heartRate.value
                val cfg = app.configRepository.config.value
                if (!hr.isFresh()) {
                    consecutiveAboveZone2 = 0
                    continue
                }
                val bpm = hr.bpm ?: continue

                if (bpm >= cfg.hrAlertBpm) {
                    voiceHelper.speakCue(
                        "Uwaga, tetno $bpm. Przekroczono prog alarmowy. Zwolnij i wyrownaj oddech.",
                        enabled = cfg.voicePromptsEnabled,
                        minIntervalMs = 15_000L
                    )
                } else if (activeCardioSessionId != null) {
                    if (bpm > cfg.zone2MaxBpm) {
                        consecutiveAboveZone2++
                        if (consecutiveAboveZone2 >= 4) {
                            voiceHelper.speakCue(
                                "Tetno $bpm, powyzej drugiej strefy. Zwolnij lekko krok.",
                                enabled = cfg.voicePromptsEnabled,
                                minIntervalMs = 25_000L
                            )
                            consecutiveAboveZone2 = 0
                        }
                    } else {
                        consecutiveAboveZone2 = 0
                    }
                }
            }
        }
    }

    private fun promoteForeground() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BIOGem PRO — Nadzor biometryczny aktywny")
            .setContentText("Kroki, Polar H9 i monitoring dzialaja w tle")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            if (hasBleConnectPermission()) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }
            if (hasLocationPermission()) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (hasMicPermission()) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            ServiceCompat.startForeground(this, NOTIF_ID, notification, types)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteForeground()
        val app = application as BioOsApp

        when (intent?.action) {
            ACTION_START_BLE -> polarManager.startScanAndConnect()
            ACTION_START_CAMERA -> { val cfg = app.configRepository.config.value; tapoMotion.start(cfg.tapoCameraIp, cfg.tapoRtspUser, cfg.tapoRtspPass) }
            ACTION_STOP_CAMERA -> tapoMotion.stop()
            ACTION_STOP_BLE -> polarManager.disconnect()

            ACTION_START_GPS -> {
                val sid = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                if (sid > 0L) {
                    activeCardioSessionId = sid
                    gpsManager.startTracking()
                    startCardioTelemetryLogger(sid)
                    voiceHelper.speakCue("Rozpoczeto sesje terenowa GPS. Pilnuje drugiej strefy tetna.", app.configRepository.config.value.voicePromptsEnabled, 2000L)
                }
            }
            ACTION_STOP_GPS -> {
                activeCardioSessionId = null
                cardioLoggerJob?.cancel()
                gpsManager.stopTracking()
            }

            ACTION_START_SLEEP -> {
                val sid = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                if (sid > 0L) {
                    startSleepMonitoringInternal(sid)
                }
            }
            ACTION_STOP_SLEEP -> {
                activeSleepSessionId = null
                sleepLoggerJob?.cancel()
                audioAnalyzer.stopMonitoring()
                tapoMotion.stop()
                releaseNightLocks()
            }
        }
        return START_STICKY
    }

    private fun startCardioTelemetryLogger(sessionId: Long) {
        cardioLoggerJob?.cancel()
        val app = application as BioOsApp
        cardioLoggerJob = serviceScope.launch {
            while (isActive && activeCardioSessionId == sessionId) {
                delay(3000L)
                val hr = app.eventBus.heartRate.value
                val gps = app.eventBus.gps.value
                val freshBpm = if (hr.isFresh()) hr.bpm else null
                if (gps.latitude != null && gps.longitude != null) {
                    app.database.bioDao().insertTelemetryPoint(
                        TelemetryPointEntity(
                            sessionId = sessionId,
                            timestampMs = System.currentTimeMillis(),
                            bpm = freshBpm,
                            rmssdMs = hr.rmssdMs,
                            hrStatus = hr.status.name,
                            latitude = gps.latitude,
                            longitude = gps.longitude,
                            speedMps = gps.speedMps
                        )
                    )
                }
            }
        }
    }

    private fun startSleepTimelineLogger(sessionId: Long) {
        sleepLoggerJob?.cancel()
        val app = application as BioOsApp
        sleepLoggerJob = serviceScope.launch {
            while (isActive && activeSleepSessionId == sessionId) {
                delay(5000L)
                val hr = app.eventBus.heartRate.value
                val aud = app.eventBus.audio.value
                val cam = app.eventBus.cameraMotion.value
                val freshBpm = if (hr.isFresh()) hr.bpm else null

                if (!aud.active) {
                    audioAnalyzer.startMonitoring { app.configRepository.config.value.snoreThresholdDbfs }
                }

                app.database.bioDao().insertTelemetryPoint(
                    TelemetryPointEntity(
                        sessionId = sessionId,
                        timestampMs = System.currentTimeMillis(),
                        bpm = freshBpm,
                        rmssdMs = hr.rmssdMs,
                        hrStatus = hr.status.name,
                        audioDbfs = if (aud.active) aud.relativeDbfs else null,
                        audioEventType = if (aud.active && aud.eventType != AudioEventType.QUIET) aud.eventType.name else null,
                        cameraMotionPercent = if (cam.status == SensorStatus.LIVE) cam.motionPercent else null
                    )
                )
            }
        }
    }

    private fun hasBleConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        releaseNightLocks()
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.unregisterNetworkCallback(networkCallback)
        }
        liveHrCoachJob?.cancel()
        cardioLoggerJob?.cancel()
        sleepLoggerJob?.cancel()
        stepManager.stop()
        polarManager.disconnect()
        gpsManager.stopTracking()
        audioAnalyzer.stopMonitoring()
        tapoMotion.stop()
        voiceHelper.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "BIOGem PRO Sensory Na Zywo",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}