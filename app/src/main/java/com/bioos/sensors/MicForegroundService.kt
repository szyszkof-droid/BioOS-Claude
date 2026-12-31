package com.bioos.sensors

import androidx.core.content.IntentCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.view.KeyEvent
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bioos.BioOsApp
import com.bioos.core.log.BioLog
import com.bioos.ui.permissions.Perms

/**
 * Usługa pierwszoplanowa typu `microphone` dla SESJI KUCHENNEJ (decyzja 23: tylko gdy użytkownik uruchamia sesję z widocznej akcji w aplikacji). Daje prawo do mikrofonu przy wygaszonym ekranie,
 * pokazuje powiadomienie z przyciskami „Wznów” i „Stop” ([SessionNotification]) i trzyma aktywną sesję multimediów, żeby przycisk Bluetooth (słuchawki, pilot) mógł wznowić sesję.
 * Nie uruchamia się sama i nie wstaje po zabiciu procesu.
 */
class MicForegroundService : Service() {

    companion object {
        const val ACTION_STOP = "com.bioos.action.STOP_MIC"

        /** false = brak zgody na mikrofon (serwis nie jest uruchamiany). */
        fun start(context: Context): Boolean {
            if (!Perms.granted(context, Perms.microphone())) return false
            ContextCompat.startForegroundService(context, Intent(context, MicForegroundService::class.java))
            return true
        }

        fun stop(context: Context) {
            context.startService(Intent(context, MicForegroundService::class.java).setAction(ACTION_STOP))
        }
    }

    private var media: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(SessionNotification.CHANNEL_ID, "Tryb kuchenny", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || intent == null) {
            releaseMedia()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            runCatching { androidx.core.app.NotificationManagerCompat.from(this).cancel(SessionNotification.NOTIF_ID) }
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val state = (applicationContext as BioOsApp).kitchenSessionHost.session.value?.state?.value
            ServiceCompat.startForeground(this, SessionNotification.NOTIF_ID, SessionNotification.build(this, state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            BioLog.e("startForeground (microphone) nie powiodło się", e)
            stopSelf()
            return START_NOT_STICKY
        }
        startMedia()
        return START_NOT_STICKY
    }

    /** Aktywna sesja multimediów (stan „gra”), by przyciski słuchawek/pilota BT trafiały do aplikacji: dowolny przycisk odtwarzania = wznowienie sesji kuchennej. */
    private fun startMedia() {
        if (media != null) return
        runCatching {
            val s = MediaSession(this, "BioOS-tryb-kuchenny")
            s.setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    if (isMediaKeyDown(mediaButtonIntent)) (applicationContext as BioOsApp).kitchenSessionHost.onMediaButton()
                    return true
                }
                override fun onPlay() { (applicationContext as BioOsApp).kitchenSessionHost.onMediaButton() }
                override fun onPause() { (applicationContext as BioOsApp).kitchenSessionHost.onMediaButton() }
            })
            s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE).setState(PlaybackState.STATE_PLAYING, 0L, 1f).build())
            s.isActive = true
            media = s
        }.onFailure { BioLog.e("sesja multimediów (przycisk BT) niedostępna", it) }
    }

    private fun releaseMedia() { runCatching { media?.isActive = false; media?.release() }; media = null }

    override fun onDestroy() {
        releaseMedia()
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).cancel(SessionNotification.NOTIF_ID) }
        // serwis kończy się = koniec nasłuchu; oddaj dźwięk, jeśli nasłuch zostawił strumienie wyciszone
        BeepMuteGuard.restoreIfNeeded(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

internal fun isMediaKeyDown(intent: Intent): Boolean =
    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)?.action == KeyEvent.ACTION_DOWN
