package com.bioos.domain.reminder

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Czysta logika przypomnienia porannego (2g2; bez Androida): kiedy następne odpalenie i czy w ogóle przypominać. Przypomnienie jest OPCJONALNE (domyślnie wyłączone), „około” godziny
 * (okno ±[WINDOW_HALF_MIN] min, bez alarmów dokładnych i bez nowych uprawnień). Alarm i zadanie zapasowe mogą odpalić się oba — [decide] pilnuje dedupu po dniu.
 */
object MorningReminderPlanner {
    /** Podpowiedź godziny (można zmienić w Ustawieniach). */
    const val DEFAULT_MINUTE_OF_DAY = 6 * 60 + 30
    const val WINDOW_HALF_MIN = 15
    const val WINDOW_HALF_MS = WINDOW_HALF_MIN * 60_000L
    /** Neutralna treść (bez szczegółów zdrowotnych, bez treści powiadomienia). */
    const val NOTIFICATION_TITLE = "Poranek — 1 minuta"
    /** Trasa otwierana po stuknięciu powiadomienia (ten sam identyfikator co `AppRoute.MORNING`). */
    const val ROUTE_ID = "today:checkin"

    /** Środek okna: najbliższa godzina [minuteOfDay] lokalnie ŚCIŚLE po [nowMs] (dokładnie o tej minucie → jutro). Odporne na zmianę czasu i strefy. */
    fun nextFireMs(nowMs: Long, minuteOfDay: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        val m = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        fun at(daysAhead: Long): ZonedDateTime = ZonedDateTime.of(now.toLocalDate().plusDays(daysAhead), LocalTime.of(m / 60, m % 60), zone)
        var c = at(0)
        if (!c.toInstant().isAfter(now.toInstant())) c = at(1)
        return c.toInstant().toEpochMilli()
    }

    /** Początek okna alarmu dla terminu [targetMs] (±15 min); długość okna to [windowLengthMs]. */
    fun windowStartMs(targetMs: Long): Long = targetMs - WINDOW_HALF_MS
    const val windowLengthMs: Long = 2 * WINDOW_HALF_MS

    /** Termin po odpaleniu: alarm może przyjść w dowolnym momencie okna (także przed środkiem), więc liczymy od +1 h — zawsze następny dzień. */
    fun nextAfterFire(nowMs: Long, minuteOfDay: Int, zone: ZoneId = ZoneId.systemDefault()): Long = nextFireMs(nowMs + 3_600_000L, minuteOfDay, zone)

    enum class Decision { POST, SKIP_DISABLED, SKIP_SAVED, SKIP_DUPLICATE, BLOCKED_NO_NOTIFICATIONS }

    /**
     * @param savedToday dzisiejszy poranek jest już zapisany (waga LUB sen LUB gotowość) — wtedy NIE przypominamy
     * @param lastNotifiedDay dzień, w którym powiadomienie już pokazano (dedup: alarm i zadanie zapasowe)
     */
    fun decide(enabled: Boolean, notificationsAllowed: Boolean, lastNotifiedDay: String?, todayKey: String, savedToday: Boolean): Decision = when {
        !enabled -> Decision.SKIP_DISABLED
        savedToday -> Decision.SKIP_SAVED
        lastNotifiedDay == todayKey -> Decision.SKIP_DUPLICATE
        !notificationsAllowed -> Decision.BLOCKED_NO_NOTIFICATIONS
        else -> Decision.POST
    }

    fun format(minuteOfDay: Int): String { val m = minuteOfDay.coerceIn(0, 24 * 60 - 1); return "%02d:%02d".format(m / 60, m % 60) }

    fun minuteOf(hour: Int, minute: Int): Int = (hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59))
}
