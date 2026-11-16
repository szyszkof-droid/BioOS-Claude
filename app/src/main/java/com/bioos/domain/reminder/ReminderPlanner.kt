package com.bioos.domain.reminder

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Czysta logika przypomnienia niedzielnego (bez Androida): kiedy następne uruchomienie i co zrobić po jego odpaleniu.
 * Alarm dokładny i zadanie WorkManager (zapas) mogą odpalić się oba — decyzja [decide] pilnuje, żeby powiadomienie było jedno.
 */
object ReminderPlanner {
    const val HOUR = 8
    const val MINUTE = 0

    /** Następna niedziela o 08:00 czasu lokalnego, ściśle po [nowMs] (dokładnie o 08:00 → za tydzień). Odporne na zmianę czasu. */
    fun nextFireMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val daysToSunday = (DayOfWeek.SUNDAY.value - now.dayOfWeek.value + 7) % 7
        fun at(daysAhead: Long): ZonedDateTime = ZonedDateTime.of(now.toLocalDate().plusDays(daysAhead), LocalTime.of(HOUR, MINUTE), zone)
        var candidate = at(daysToSunday.toLong())
        if (!candidate.toInstant().isAfter(now.toInstant())) candidate = at(daysToSunday + 7L)
        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Termin kolejnego przypomnienia po odpaleniu. Margines godziny chroni przed pętlą, gdy system dostarczy alarm
     * ułamek sekundy przed 08:00 (wtedy samo [nextFireMs] znów wskazałoby dzisiaj).
     */
    fun nextAfterFire(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long = nextFireMs(nowMs + 3_600_000L, zone)

    enum class FireDecision { POST, SKIP_DISABLED, SKIP_DUPLICATE, BLOCKED_NO_NOTIFICATIONS }

    /**
     * @param lastNotifiedDay dzień ("yyyy-MM-dd"), w którym powiadomienie już pokazano (null = nigdy)
     * @param notificationsAllowed czy system pozwala aplikacji pokazywać powiadomienia
     */
    fun decide(enabled: Boolean, lastNotifiedDay: String?, todayKey: String, notificationsAllowed: Boolean): FireDecision = when {
        !enabled -> FireDecision.SKIP_DISABLED
        lastNotifiedDay == todayKey -> FireDecision.SKIP_DUPLICATE
        !notificationsAllowed -> FireDecision.BLOCKED_NO_NOTIFICATIONS
        else -> FireDecision.POST
    }
}
