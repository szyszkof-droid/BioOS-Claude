package com.bioos.domain.nutrition

import com.bioos.domain.dishes.MealType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Zmiana typu posiłku i godziny wpisu (2e2): [mealTypeId] = null → „bez typu”; [minuteOfDay] = godzina w obrębie dnia wpisu (0–1439). */
data class LogMetaEdit(val mealTypeId: String?, val minuteOfDay: Int)

sealed class LogMetaResult {
    /** Nowy typ i nowy znacznik czasu (zawsze w tym samym dniu co wpis). [typeChanged]/[timeChanged] = co faktycznie się zmienia. */
    data class Ok(val mealTypeId: String?, val timestampMs: Long, val typeChanged: Boolean, val timeChanged: Boolean) : LogMetaResult()
    data class Rejected(val message: String) : LogMetaResult()
}

/**
 * Reguły zmiany typu posiłku i godziny wpisu dziennika (2e2). TYLKO te dwa pola: `dayKey` zostaje bez zmian (wpis nie przechodzi na inny dzień), kcal/makro/mikro, sumy dnia i status dnia
 * nie są ruszane. Edytowalne są wyłącznie wpisy z dzisiaj (decyzja 113); godzina nie może być późniejsza niż teraz. Czysty Kotlin (java.time).
 */
object LogMeta {
    fun minuteOfDay(timestampMs: Long, zone: ZoneId): Int {
        val t = java.time.Instant.ofEpochMilli(timestampMs).atZone(zone).toLocalTime()
        return t.hour * 60 + t.minute
    }

    /** Wpis jest „z dzisiaj” w strefie [zone] (jedyne wpisy, które wolno edytować — decyzja 113). Wpis z przyszłego dnia (zmiana zegara) nie jest dzisiejszy. */
    fun isToday(logDayKey: String, nowMs: Long, zone: ZoneId): Boolean = logDayKey == DayKeys.of(nowMs, zone)

    fun formatTime(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

    /** „12:20”, „9:05”, „0:00”, „23:59” → minuty od północy; inne zapisy (puste, „24:00”, „12:60”, „1220”, „12.20”) → null. */
    fun parseTime(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2}):(\d{2})\s*$""").matchEntire(text) ?: return null
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }

    fun apply(logDayKey: String, logTimestampMs: Long, logMealTypeId: String?, edit: LogMetaEdit, nowMs: Long, zone: ZoneId): LogMetaResult {
        if (logDayKey != DayKeys.of(nowMs, zone)) return LogMetaResult.Rejected("Typ posiłku i godzinę można zmienić tylko we wpisach z dzisiaj.")
        if (edit.mealTypeId != null && MealType.fromId(edit.mealTypeId) == null) return LogMetaResult.Rejected("Nieznany typ posiłku.")
        if (edit.minuteOfDay !in 0..1439) return LogMetaResult.Rejected("Godzina musi być z zakresu 00:00–23:59.")
        val currentMinute = minuteOfDay(logTimestampMs, zone)
        val timeChanged = edit.minuteOfDay != currentMinute
        val newTs = if (!timeChanged) logTimestampMs else {
            val date = LocalDate.parse(logDayKey)
            val at = LocalDateTime.of(date, LocalTime.of(edit.minuteOfDay / 60, edit.minuteOfDay % 60)).atZone(zone)
            // godzina z luki zmiany czasu (np. 02:30 przy przejściu na czas letni) nie istnieje — nie przesuwamy po cichu, tylko odrzucamy
            if (at.toLocalDate() != date || at.hour * 60 + at.minute != edit.minuteOfDay) return LogMetaResult.Rejected("Ta godzina nie istnieje w tym dniu (zmiana czasu) — wybierz inną.")
            at.toInstant().toEpochMilli()
        }
        if (timeChanged && newTs > nowMs) return LogMetaResult.Rejected("Godzina nie może być późniejsza niż teraz (${formatTime(minuteOfDay(nowMs, zone))}).")
        return LogMetaResult.Ok(edit.mealTypeId, newTs, typeChanged = edit.mealTypeId != logMealTypeId, timeChanged = timeChanged)
    }
}
