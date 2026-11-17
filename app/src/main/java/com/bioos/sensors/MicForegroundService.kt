package com.bioos.sensors

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bioos.core.log.BioLog
import com.bioos.ui.permissions.Perms

/**
 * Serwis mikrofonu (typ `microphone`) — trzyma proces przy życiu, gdy użytkownik włączył „Cichy nasłuch w tle” (ekran wygaszony).
 * Nasłuchem zajmuje się [BackgroundChatWakeManager]; ten serwis tylko daje mu prawo do mikrofonu w tle i pokazuje powiadomienie.
 * Nie uruchamia się sam i nie wznawia po zabiciu procesu.
 */
class MicForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "bioos_mic_v1"
        const val NOTIF_ID = 1003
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

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL_ID, "Cichy nasłuch", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || intent == null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            BioLog.e("startForeground (microphone) nie powiodło się", e)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Cichy nasłuch aktywny")
        .setContentText("Mikrofon jest włączony. Wyłącz w zakładce Dieta.")
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setOngoing(true)
        .build()

    override fun onDestroy() {
        // serwis kończy się = koniec nasłuchu; oddaj dźwięk, jeśli nasłuch zostawił strumienie wyciszone
        BeepMuteGuard.restoreIfNeeded(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
