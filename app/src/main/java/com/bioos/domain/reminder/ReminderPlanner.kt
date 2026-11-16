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

    // ---------- testowy alarm (sprawdzenie, czy telefon w ogóle dostarcza alarmy) ----------
    const val TEST_DELAY_MS = 120_000L
    /** Po tylu ms od terminu uznajemy, że alarm nie przyszedł (system go zablokował). */
    const val TEST_MISSED_AFTER_MS = 60_000L

    fun testAlarmAt(nowMs: Long): Long = nowMs + TEST_DELAY_MS

    sealed interface TestState {
        data object None : TestState
        data class Pending(val atMs: Long, val secondsLeft: Long) : TestState
        /** [delaySec] > 0 = alarm przyszedł po terminie. */
        data class Fired(val atMs: Long, val firedAtMs: Long, val delaySec: Long) : TestState
        data class Missed(val atMs: Long, val overdueSec: Long) : TestState
    }

    /**
     * Stan testowego alarmu z zapisanych znaczników czasu.
     * @param scheduledAtMs termin ostatniego testu (null = nie było)
     * @param firedAtMs chwila odpalenia (null = jeszcze nie odpalił)
     */
    fun testState(scheduledAtMs: Long?, firedAtMs: Long?, nowMs: Long): TestState {
        if (scheduledAtMs == null) return TestState.None
        if (firedAtMs != null && firedAtMs >= scheduledAtMs - 5_000L) {
            return TestState.Fired(scheduledAtMs, firedAtMs, ((firedAtMs - scheduledAtMs) / 1000L).coerceAtLeast(0))
        }
        return if (nowMs < scheduledAtMs) TestState.Pending(scheduledAtMs, (scheduledAtMs - nowMs + 999L) / 1000L)
        else if (nowMs - scheduledAtMs <= TEST_MISSED_AFTER_MS) TestState.Pending(scheduledAtMs, 0)
        else TestState.Missed(scheduledAtMs, (nowMs - scheduledAtMs) / 1000L)
    }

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
