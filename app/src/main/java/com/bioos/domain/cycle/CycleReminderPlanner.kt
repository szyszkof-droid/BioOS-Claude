package com.bioos.domain.cycle

import com.bioos.domain.nutrition.DayKeys
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Termin i decyzja przypomnienia o spodziewanym początku. Przypomnienie jest tylko opcją (włączaną ręcznie) i działa WYŁĄCZNIE przy aktywnej prognozie
 * (cykl regularny, wystarczająco danych). W statusach, w których prognozy są wyłączone (brak danych, nieregularny, przerwa, wyłączone ręcznie,
 * śledzenie wyłączone) nie jest planowane ani wysyłane.
 */
object CycleReminderPlanner {

    /** Moment wysłania: [CycleSettings.reminderDaysBefore] dni przed oczekiwanym początkiem o 09:00 lokalnie; null = nie planujemy (albo termin już minął). */
    fun nextFireMs(a: CycleAssessment, s: CycleSettings, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (!s.enabled || !s.reminderEnabled || !a.forecastActive) return null
        val expected = a.forecast!!.expectedStartDayKey
        val day = DayKeys.parse(expected).minusDays(s.reminderDaysBefore.coerceIn(CycleParams.DAYS_BEFORE_RANGE).toLong())
        val at = ZonedDateTime.of(day, LocalTime.of(CycleParams.REMINDER_HOUR, 0), zone).toInstant().toEpochMilli()
        return at.takeIf { it > nowMs }
    }

    enum class FireDecision { POST, SKIP_DISABLED, SKIP_NO_FORECAST, SKIP_DUPLICATE, SKIP_TOO_LATE, BLOCKED_NO_NOTIFICATIONS }

    /**
     * @param lastNotifiedFor oczekiwany początek, dla którego powiadomienie już pokazano (dedup: alarm i zadanie zapasowe mogą odpalić się oba)
     */
    fun decide(a: CycleAssessment, s: CycleSettings, lastNotifiedFor: String?, todayKey: String, notificationsAllowed: Boolean): FireDecision {
        if (!s.enabled || !s.reminderEnabled) return FireDecision.SKIP_DISABLED
        if (!a.forecastActive) return FireDecision.SKIP_NO_FORECAST
        val expected = a.forecast!!.expectedStartDayKey
        if (lastNotifiedFor == expected) return FireDecision.SKIP_DUPLICATE
        if (DayKeys.daysBetween(todayKey, expected) < 0) return FireDecision.SKIP_TOO_LATE
        if (!notificationsAllowed) return FireDecision.BLOCKED_NO_NOTIFICATIONS
        return FireDecision.POST
    }

    /** Neutralny tekst: bez szczegółów zdrowotnych, bez treści (nic na ekranie blokady). */
    const val NOTIFICATION_TITLE = "Przypomnienie z BioOS"
}
