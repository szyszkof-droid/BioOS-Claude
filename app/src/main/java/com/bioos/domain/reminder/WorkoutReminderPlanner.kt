package com.bioos.domain.reminder

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal object WorkoutReminderPlanner {
    const val LEAD_MINUTES = 45L
    const val LEAD_MS = LEAD_MINUTES * 60_000

    data class WeeklyAlarm(val time: LocalTime, val days: Set<DayOfWeek>)

    fun weeklyAlarm(days: Set<DayOfWeek>, minute: Int): WeeklyAlarm {
        require(days.isNotEmpty() && minute in 0..1439)
        val start = LocalTime.of(minute / 60, minute % 60)
        val alarm = start.minusMinutes(LEAD_MINUTES)
        return WeeklyAlarm(alarm, if (alarm > start) days.map { it.minus(1) }.toSet() else days)
    }

    fun nextWorkout(now: Long, days: Set<DayOfWeek>, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        require(days.isNotEmpty() && minute in 0..1439)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = LocalTime.of(minute / 60, minute % 60)
        // The next eligible reminder may be eight dates ahead for a workout just after midnight.
        return (0L..8L).map { today.plusDays(it) }.filter { it.dayOfWeek in days }
            .map { it.atTime(time).atZone(zone).toInstant().toEpochMilli() }
            .first { it - LEAD_MS > now }
    }
}
