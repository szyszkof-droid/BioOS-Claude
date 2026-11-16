package com.bioos.sensors

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.bioos.MainActivity
import java.util.Calendar

class BodyReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        postReminderNotification(context)
    }

    companion object {
        private const val CHANNEL_ID = "biogem_body_reminder_channel"
        private const val NOTIF_ID = 2002
        private const val REQ_CODE = 3003

        fun postReminderNotification(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "BIOGem Przypomnienia o Pomiarach",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(channel)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("BIOGem PRO: Czas na pomiar ciała i wagi!")
                .setContentText("Zważ się rano na czczo i wpisz obwody (pas, klatka, biceps), aby skontrolować czystą masę.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()

            nm.notify(NOTIF_ID, notif)
        }

        fun scheduleReminder(context: Context, intervalDays: Int, hourOfDay: Int, minute: Int) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, BodyReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                REQ_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            val intervalMs = intervalDays.coerceAtLeast(1) * AlarmManager.INTERVAL_DAY
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                cal.timeInMillis,
                intervalMs,
                pi
            )

            context.getSharedPreferences("biogem_reminders", Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", true)
                .putInt("days", intervalDays)
                .putInt("hour", hourOfDay)
                .putInt("minute", minute)
                .apply()
        }

        fun cancelReminder(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, BodyReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                REQ_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
            context.getSharedPreferences("biogem_reminders", Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", false)
                .apply()
        }
    }
}