package com.bioos.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bioos.MainActivity
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.cooking.CookingTimerActions
import com.bioos.core.log.BioLog

/**
 * Minutniki trybu gotowania: lokalne alarmy (bez internetu), które kończą się powiadomieniem także na ekranie blokady.
 * Tekst powiadomienia jest NEUTRALNY („Minutnik — czas minął”): bez nazwy przepisu i bez jakichkolwiek danych o jedzeniu (prywatność na ekranie blokady).
 */
object CookingTimers {
    const val CHANNEL_ID = "cooking_timer"
    private const val ACTION = "com.bioos.COOKING_TIMER"
    private const val EXTRA_ID = "timerId"
    private const val NOTIF_BASE = 7400

    internal fun forRecipe(context: Context, base: Int, controller: CookingController) =
        CookingTimerActions(controller,
            schedule = { schedule(context, base + it.id, it.startedAtMs + it.durationMs) },
            cancelAlarm = { cancel(context, base + it) }
        )

    fun schedule(context: Context, timerId: Int, triggerAtMs: Long): Boolean = try {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(context, timerId)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        true
    } catch (e: Exception) {
        BioLog.e("Nie udało się zaplanować minutnika", e)
        false
    }

    fun cancel(context: Context, timerId: Int) {
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context, timerId)) }
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_BASE + timerId) }
    }

    private fun pending(context: Context, timerId: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, NOTIF_BASE + timerId,
            Intent(context, CookingTimerReceiver::class.java).setAction(ACTION).putExtra(EXTRA_ID, timerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Pokazuje neutralne powiadomienie o końcu minutnika (widoczne na ekranie blokady). false = brak zgody na powiadomienia albo błąd. */
    fun notifyDone(context: Context, timerId: Int): Boolean {
        return try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Minutniki gotowania", NotificationManager.IMPORTANCE_HIGH).apply { lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC })
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            val open = PendingIntent.getActivity(
                context, NOTIF_BASE, Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Minutnik")
                .setContentText("Czas minął.")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open).setAutoCancel(true).build()
            nm.notify(NOTIF_BASE + timerId, n)
            true
        } catch (e: Exception) {
            BioLog.e("Nie udało się pokazać powiadomienia minutnika", e)
            false
        }
    }
}

class CookingTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getIntExtra("timerId", -1) ?: -1
        if (id >= 0) CookingTimers.notifyDone(context, id)
    }
}
