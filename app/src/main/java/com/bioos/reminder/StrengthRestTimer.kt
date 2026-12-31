package com.bioos.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bioos.MainActivity
import com.bioos.core.log.BioLog

/**
 * Lokalny timer przerwy między seriami treningu siłowego:
 * działa przez AlarmManager także przy zablokowanym ekranie i w tle,
 * emituje wyraźną wibrację oraz neutralne powiadomienie (bez danych treningowych na ekranie blokady).
 */
object StrengthRestTimer {
    const val CHANNEL_ID = "strength_rest_timer"
    private const val ACTION = "com.bioos.STRENGTH_REST_TIMER"
    private const val NOTIF_ID = 7490
    private val VIBRATION_PATTERN = longArrayOf(0L, 180L, 120L, 260L)

    /** Jedyna przerwa, której termin może być pokazany przy otwartej sesji. Zero oznacza pominięcie. */
    internal data class Rest(val sessionId: Long, val setId: Long, val startMs: Long, val seconds: Int) {
        val deadlineMs get() = startMs + seconds * 1000L
    }

    private fun prefs(context: Context) = context.getSharedPreferences(CHANNEL_ID, Context.MODE_PRIVATE)

    // Nie rekonstruuj decyzji użytkownika z domyślnej przerwy ćwiczenia.
    internal fun restore(context: Context, sessionId: Long, setId: Long, startMs: Long): Rest? {
        val store = prefs(context)
        if (store.getLong("session", -1L) != sessionId || store.getLong("set", -1L) != setId ||
            store.getLong("start", -1L) != startMs) return null
        val seconds = store.getInt("seconds", -1)
        return if (seconds < 0) null else Rest(sessionId, setId, startMs, seconds)
    }

    internal fun update(context: Context, rest: Rest?) {
        if (rest == null) {
            prefs(context).edit().clear().apply()
        } else {
            prefs(context).edit().putLong("session", rest.sessionId).putLong("set", rest.setId)
                .putLong("start", rest.startMs).putInt("seconds", rest.seconds).apply()
        }
        if (rest == null || rest.seconds == 0 || rest.deadlineMs <= System.currentTimeMillis()) cancel(context)
        else schedule(context, rest.deadlineMs)
    }

    private fun schedule(context: Context, triggerAtMs: Long): Boolean = try {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(context)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        true
    } catch (e: Exception) {
        BioLog.e("Nie udało się zaplanować timera przerwy", e)
        false
    }

    private fun cancel(context: Context) {
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context)) }
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
    }

    fun vibrateDone(context: Context) {
        runCatching {
            val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(effect)
            }
        }
    }

    private fun pending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            NOTIF_ID,
            Intent(context, StrengthRestTimerReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun notifyDone(context: Context): Boolean {
        return try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Timer przerwy treningowej", NotificationManager.IMPORTANCE_HIGH).apply {
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    enableVibration(true)
                    vibrationPattern = VIBRATION_PATTERN
                }
            )
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                vibrateDone(context)
                return false
            }
            val open = PendingIntent.getActivity(
                context,
                NOTIF_ID,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MorningReminder.EXTRA_ROUTE, "strength")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Przerwa zakończona")
                .setContentText("Czas na kolejną serię.")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVibrate(VIBRATION_PATTERN)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID, n)
            true
        } catch (e: Exception) {
            BioLog.e("Nie udało się pokazać powiadomienia o końcu przerwy", e)
            false
        }
    }
}

class StrengthRestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        StrengthRestTimer.notifyDone(context)
    }
}
