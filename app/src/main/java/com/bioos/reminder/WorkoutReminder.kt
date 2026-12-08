package com.bioos.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.Data
import com.bioos.MainActivity
import com.bioos.domain.reminder.WorkoutReminderPlanner
import com.bioos.ui.nav.AppRoute
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal data class WorkoutSchedule(val days: Set<DayOfWeek>, val minute: Int, val nextWorkout: Long, val exact: Boolean) {
    val enabled get() = nextWorkout > 0
}

internal object WorkoutReminder {
    const val CHANNEL = "workout_reminder"
    const val ID = 4781
    private const val START = "workout_start"
    fun prefs(c: Context) = c.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
    fun settings(c: Context): WorkoutSchedule {
        val p = prefs(c)
        val mask = p.getInt("days", 0)
        return WorkoutSchedule(DayOfWeek.values().filter { mask and (1 shl it.ordinal) != 0 }.toSet(),
            p.getInt("minute", -1), p.getLong(START, 0), p.getBoolean("exact", false))
    }

    private fun alarm(c: Context, start: Long) = PendingIntent.getBroadcast(c, ID,
        Intent(c, WorkoutReminderReceiver::class.java).putExtra(START, start),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    @Synchronized fun save(c: Context, days: Set<DayOfWeek>, minute: Int) {
        val now = System.currentTimeMillis()
        val next = WorkoutReminderPlanner.nextWorkout(now, days, minute)
        arm(c, days, minute, next)
    }

    @Synchronized fun disable(c: Context) {
        val old = settings(c).nextWorkout
        prefs(c).edit().remove(START).apply()
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c, 0))
        WorkManager.getInstance(c).cancelUniqueWork("workout_$old")
        c.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    @Synchronized fun reconcile(c: Context) {
        val s = settings(c)
        if (!s.enabled) return
        val now = System.currentTimeMillis()
        val upcoming = WorkoutReminderPlanner.nextWorkout(now - WorkoutReminderPlanner.LEAD_MS, s.days, s.minute)
        val next = if (upcoming == s.nextWorkout) upcoming else WorkoutReminderPlanner.nextWorkout(now, s.days, s.minute)
        if (next == s.nextWorkout && now >= next - WorkoutReminderPlanner.LEAD_MS && now < next) fire(c, next)
        else arm(c, s.days, s.minute, next)
    }

    private fun arm(c: Context, days: Set<DayOfWeek>, minute: Int, start: Long) {
        val old = settings(c).nextWorkout
        val due = start - WorkoutReminderPlanner.LEAD_MS
        val am = c.getSystemService(AlarmManager::class.java)
        val pending = alarm(c, start)
        val exact = if (CheckInReminder.canScheduleExact(c)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending)
                true
            } catch (_: SecurityException) { false }
        } else false
        if (!exact) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending)
        prefs(c).edit().putInt("days", days.sumOf { 1 shl it.ordinal }).putInt("minute", minute)
            .putLong(START, start).putBoolean("exact", exact).apply()
        val work = WorkManager.getInstance(c)
        if (old > 0 && old != start) work.cancelUniqueWork("workout_$old")
        val backup = OneTimeWorkRequest.Builder(WorkoutReminderWorker::class.java).setInputData(Data.Builder().putLong(START, start).build())
            .setInitialDelay((due - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).build()
        work.enqueueUniqueWork("workout_$start", ExistingWorkPolicy.KEEP, backup)
    }

    @Synchronized fun fire(c: Context, start: Long) {
        val s = settings(c)
        val now = System.currentTimeMillis()
        if (!s.enabled || s.nextWorkout != start || now < start - WorkoutReminderPlanner.LEAD_MS) return
        if (now < start && prefs(c).getLong("last_posted", 0) != start && CheckInReminder.notificationsAllowed(c)) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Przed treningiem",
                NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_SECRET })
            val intent = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MorningReminder.EXTRA_ROUTE, AppRoute.STRENGTH.id)
            val open = PendingIntent.getActivity(c, ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val time = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
            val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Trening o $time").setContentText("Czas na przygotowanie posiłku i sprzętu.")
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET).build()
            try {
                nm.notify(ID, n)
                prefs(c).edit().putLong("last_posted", start).apply()
            } catch (_: SecurityException) { /* Permission changed during delivery. */ }
        }
        arm(c, s.days, s.minute, WorkoutReminderPlanner.nextWorkout(now, s.days, s.minute))
    }

    fun fromAlarm(c: Context, intent: Intent) = fire(c, intent.getLongExtra(START, 0))
    fun fromWorker(c: Context, params: Data) = fire(c, params.getLong(START, 0))
}

class WorkoutReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = WorkoutReminder.fromAlarm(context, intent)
}

class WorkoutReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        WorkoutReminder.fromWorker(applicationContext, inputData)
        return Result.success()
    }
}
