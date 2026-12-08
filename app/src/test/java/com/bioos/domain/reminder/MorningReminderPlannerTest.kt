package com.bioos.domain.reminder

import com.bioos.domain.reminder.MorningReminderPlanner.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Przypomnienie poranne (2g2): termin „około” godziny (okno ±15 min), dedup po dniu, brak przypomnienia po zapisanym poranku, zmiana godziny i strefy. */
class MorningReminderPlannerTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = warsaw) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()
    private fun at(ms: Long, zone: ZoneId = warsaw) = Instant.ofEpochMilli(ms).atZone(zone)

    @Test fun `podpowiedz godziny to 06 30 i okno jest plus minus 15 minut`() {
        assertEquals(390, MorningReminderPlanner.DEFAULT_MINUTE_OF_DAY); assertEquals("06:30", MorningReminderPlanner.format(390))
        val t = ms(2026, 11, 28, 6, 30)
        assertEquals(t - 15 * 60_000L, MorningReminderPlanner.windowStartMs(t)); assertEquals(30 * 60_000L, MorningReminderPlanner.windowLengthMs)
    }

    @Test fun `najblizszy termin - przed godzina dzis, po godzinie jutro, dokladnie o godzinie jutro`() {
        assertEquals(ms(2026, 11, 28, 6, 30), MorningReminderPlanner.nextFireMs(ms(2026, 11, 28, 5, 0), 390, warsaw))
        assertEquals(ms(2026, 11, 29, 6, 30), MorningReminderPlanner.nextFireMs(ms(2026, 11, 28, 7, 0), 390, warsaw))
        assertEquals(ms(2026, 11, 29, 6, 30), MorningReminderPlanner.nextFireMs(ms(2026, 11, 28, 6, 30), 390, warsaw))
    }

    @Test fun `po odpaleniu w oknie - takze przed srodkiem - nastepny termin to jutro`() {
        val firedEarly = ms(2026, 11, 28, 6, 16)                                        // okno zaczyna się 06:15
        assertEquals(ms(2026, 11, 29, 6, 30), MorningReminderPlanner.nextAfterFire(firedEarly, 390, warsaw))
        assertEquals(ms(2026, 11, 29, 6, 30), MorningReminderPlanner.nextAfterFire(ms(2026, 11, 28, 6, 45), 390, warsaw))
    }

    @Test fun `zmiana godziny przelicza termin od nowa`() {
        val now = ms(2026, 11, 28, 5, 0)
        assertEquals(ms(2026, 11, 28, 6, 30), MorningReminderPlanner.nextFireMs(now, 390, warsaw))
        assertEquals(ms(2026, 11, 28, 5, 10), MorningReminderPlanner.nextFireMs(now, MorningReminderPlanner.minuteOf(5, 10), warsaw))
        assertEquals(ms(2026, 11, 29, 4, 0), MorningReminderPlanner.nextFireMs(now, MorningReminderPlanner.minuteOf(4, 0), warsaw))
    }

    @Test fun `zmiana strefy czasowej - ta sama godzina lokalna w nowej strefie`() {
        val now = ms(2026, 11, 28, 5, 0, warsaw)
        val tokyo = ZoneId.of("Asia/Tokyo")
        val inTokyo = MorningReminderPlanner.nextFireMs(now, 390, tokyo)
        assertEquals(6, at(inTokyo, tokyo).hour); assertEquals(30, at(inTokyo, tokyo).minute); assertTrue(inTokyo > now)
    }

    @Test fun `zmiana czasu na letni - termin nadal o 06 30 lokalnie`() {
        val beforeDst = ms(2026, 3, 28, 12, 0)                                           // 29.03.2026 jest zmiana na czas letni (doba 23 h)
        val next = MorningReminderPlanner.nextFireMs(beforeDst, 390, warsaw)
        assertEquals(29, at(next).dayOfMonth); assertEquals(6, at(next).hour); assertEquals(30, at(next).minute)
        val after = MorningReminderPlanner.nextAfterFire(next, 390, warsaw)
        assertEquals(30, at(after).dayOfMonth); assertEquals(6, at(after).hour)
    }

    @Test fun `granice godziny - 00 00 i 23 59 oraz wartosci spoza zakresu`() {
        assertEquals(ms(2026, 11, 29, 0, 0), MorningReminderPlanner.nextFireMs(ms(2026, 11, 28, 0, 0), 0, warsaw))
        assertEquals(ms(2026, 11, 28, 23, 59), MorningReminderPlanner.nextFireMs(ms(2026, 11, 28, 23, 0), 23 * 60 + 59, warsaw))
        assertEquals("23:59", MorningReminderPlanner.format(99_999)); assertEquals("00:00", MorningReminderPlanner.format(-5))
    }

    @Test fun `decyzja - wylaczone, zapisany poranek, duplikat, brak zgody, przypomnij`() {
        val today = "2026-11-28"
        assertEquals(Decision.SKIP_DISABLED, MorningReminderPlanner.decide(false, true, null, today, false))
        assertEquals("poranek zapisany (waga, sen albo gotowość) = bez przypomnienia", Decision.SKIP_SAVED, MorningReminderPlanner.decide(true, true, null, today, true))
        assertEquals(Decision.SKIP_DUPLICATE, MorningReminderPlanner.decide(true, true, today, today, false))
        assertEquals("wczorajsze powiadomienie nie blokuje dzisiejszego", Decision.POST, MorningReminderPlanner.decide(true, true, "2026-11-27", today, false))
        assertEquals(Decision.BLOCKED_NO_NOTIFICATIONS, MorningReminderPlanner.decide(true, false, null, today, false))
        assertEquals(Decision.POST, MorningReminderPlanner.decide(true, true, null, today, false))
    }

    @Test fun `tresc neutralna i trasa`() {
        assertEquals("Poranek — 1 minuta", MorningReminderPlanner.NOTIFICATION_TITLE); assertEquals("today:checkin", MorningReminderPlanner.ROUTE_ID)
    }
}
