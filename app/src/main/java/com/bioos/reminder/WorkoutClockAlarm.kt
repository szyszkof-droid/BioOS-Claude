package com.bioos.reminder

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.bioos.domain.reminder.WorkoutReminderPlanner.WeeklyAlarm
import java.util.Calendar

internal object WorkoutClockAlarm {
    private const val GOOGLE_CLOCK = "com.google.android.deskclock"

    fun open(context: Context, alarm: WeeklyAlarm): Boolean {
        // java.time starts the week on Monday (1), while Calendar starts it on Sunday (1).
        val weekdays = ArrayList(alarm.days.sorted().map { it.value % 7 + Calendar.SUNDAY })
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "GPT BioOS · trening za 45 minut")
            .putExtra(AlarmClock.EXTRA_HOUR, alarm.time.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, alarm.time.minute)
            .putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, weekdays)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        return launchClock(context, intent)
    }

    fun showAlarms(context: Context): Boolean = launchClock(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))

    private fun launchClock(context: Context, intent: Intent): Boolean {
        val google = Intent(intent).setPackage(GOOGLE_CLOCK)
        val target = if (google.resolveActivity(context.packageManager) != null) google else intent
        return try {
            context.startActivity(target)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
