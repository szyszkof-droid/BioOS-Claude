package com.bioos.sensors

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.bioos.MainActivity
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState

/**
 * Powiadomienie sesji kuchennej: neutralny tekst (widoczny na ekranie blokady), przyciski „Wznów” i „Stop” działają przez odbiornik (bez odblokowania i bez otwierania aplikacji).
 * Nie zawiera nazw produktów ani transkryptów.
 */
object SessionNotification {
    const val CHANNEL_ID = "bioos_session_v1"
    const val NOTIF_ID = 1003
    const val ACTION_RESUME = "com.bioos.action.SESSION_RESUME"
    const val ACTION_STOP = "com.bioos.action.SESSION_STOP"

    fun text(s: SessionState?): Pair<String, String> = when (s?.phase) {
        SessionPhase.LISTENING -> "Tryb kuchenny: słucham" to (s.remainingMs?.let { "Okno zamknie się po ${(it + 999) / 1000} s ciszy." } ?: "Tryb ciągły — mikrofon włączony.")
        SessionPhase.PAUSED -> "Tryb kuchenny: wstrzymany" to "Mikrofon wyłączony. Dotknij „Wznów”."
        else -> "Tryb kuchenny" to (if (s?.busy == true) "Kończę przetwarzanie wypowiedzi…" else "Gotowy.")
    }

    private fun action(context: Context, act: String, req: Int): PendingIntent =
        PendingIntent.getBroadcast(context, req, Intent(context, KitchenSessionActionReceiver::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun build(context: Context, s: SessionState?): Notification {
        val (title, body) = text(s)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title).setContentText(body)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(0, "Wznów", action(context, ACTION_RESUME, 1))
            .addAction(0, "Stop", action(context, ACTION_STOP, 2))
            .build()
    }
}
