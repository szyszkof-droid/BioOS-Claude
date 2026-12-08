package com.bioos.domain.reminder

import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutReminderPlannerTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private fun time(value: String) = ZonedDateTime.parse(value).toInstant().toEpochMilli()

    @Test fun mondayAfterMidnightIsAnnouncedOnSundayEvenAcrossYear() {
        val workout = WorkoutReminderPlanner.nextWorkout(time("2023-12-31T12:00+01:00"), setOf(DayOfWeek.MONDAY), 20, zone)
        assertEquals(time("2024-01-01T00:20+01:00"), workout)
        assertEquals(time("2023-12-31T23:35+01:00"), workout - WorkoutReminderPlanner.LEAD_MS)
        assertEquals(time("2024-01-08T00:20+01:00"), WorkoutReminderPlanner.nextWorkout(workout - WorkoutReminderPlanner.LEAD_MS,
            setOf(DayOfWeek.MONDAY), 20, zone))
    }
    @Test fun weeklyClockAlarmMovesTheSelectedWeekdaysAcrossMidnight() {
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
        val early = WorkoutReminderPlanner.weeklyAlarm(days, 20)
        assertEquals(java.time.LocalTime.of(23, 35), early.time)
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY), early.days)
        assertEquals(days, WorkoutReminderPlanner.weeklyAlarm(days, 45).days)
        assertEquals(java.time.LocalTime.of(17, 15), WorkoutReminderPlanner.weeklyAlarm(days, 18 * 60).time)
    }

    @Test fun springClockChangeStillGives45RealMinutes() {
        val workout = WorkoutReminderPlanner.nextWorkout(time("2026-03-28T15:00+01:00"), setOf(DayOfWeek.SUNDAY), 190, zone)
        assertEquals(time("2026-03-29T01:25+01:00"), workout - WorkoutReminderPlanner.LEAD_MS)
    }
}
