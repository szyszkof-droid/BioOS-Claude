package com.bioos.domain.reminder

import com.bioos.domain.reminder.ReminderPlanner.FireDecision
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderPlannerTest {

    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int = 0) = ZonedDateTime.of(y, m, d, h, min, s, 0, warsaw).toInstant().toEpochMilli()
    private fun fmt(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(warsaw).toLocalDateTime().toString()

    // 2026-03-22 to niedziela
    @Test fun `sroda - najblizsza niedziela 08-00`() {
        assertEquals("2026-03-22T08:00", fmt(ReminderPlanner.nextFireMs(ms(2026, 3, 18, 12, 0), warsaw)))
    }

    @Test fun `niedziela 07-59 - jeszcze dzisiaj, granica`() {
        assertEquals("2026-03-22T08:00", fmt(ReminderPlanner.nextFireMs(ms(2026, 3, 22, 7, 59, 59), warsaw)))
    }

    @Test fun `niedziela dokladnie 08-00 - za tydzien, granica`() {
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextFireMs(ms(2026, 3, 22, 8, 0), warsaw)))
    }

    @Test fun `niedziela wieczorem i poniedzialek - kolejna niedziela`() {
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextFireMs(ms(2026, 3, 22, 20, 0), warsaw)))
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextFireMs(ms(2026, 3, 23, 0, 0), warsaw)))
    }

    @Test fun `zmiana czasu - niedziela 29 marca 2026 08-00 lokalnie to 06-00 UTC`() {
        val fire = ReminderPlanner.nextFireMs(ms(2026, 3, 25, 10, 0), warsaw)
        assertEquals("2026-03-29T08:00", fmt(fire))
        assertEquals("2026-03-29T06:00:00Z", java.time.Instant.ofEpochMilli(fire).toString().replace(".000", ""))
    }

    @Test fun `po odpaleniu - nastepny termin to kolejna niedziela, takze gdy alarm przyszedl chwile przed 08-00`() {
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextAfterFire(ms(2026, 3, 22, 8, 0, 3), warsaw)))
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextAfterFire(ms(2026, 3, 22, 7, 59, 59), warsaw)))
        assertEquals("2026-03-29T08:00", fmt(ReminderPlanner.nextAfterFire(ms(2026, 3, 22, 10, 30), warsaw))) // spóźnione zadanie WorkManager
    }

    @Test fun `test alarmu - termin to dokladnie 2 minuty od teraz`() {
        assertEquals(1_120_000L, ReminderPlanner.testAlarmAt(1_000_000L))
    }

    @Test fun `test alarmu - przed terminem oczekuje z odliczaniem, na granicy 0 sekund, nigdy nie byl - brak`() {
        val at = 1_000_000L
        assertEquals(ReminderPlanner.TestState.None, ReminderPlanner.testState(null, null, at))
        assertEquals(ReminderPlanner.TestState.Pending(at, 120), ReminderPlanner.testState(at, null, at - 120_000))
        assertEquals(ReminderPlanner.TestState.Pending(at, 1), ReminderPlanner.testState(at, null, at - 1))
        assertEquals(ReminderPlanner.TestState.Pending(at, 0), ReminderPlanner.testState(at, null, at))
    }

    @Test fun `test alarmu - po terminie krotko jeszcze oczekuje, po minucie to nieudany test z liczba sekund`() {
        val at = 1_000_000L
        assertEquals(ReminderPlanner.TestState.Pending(at, 0), ReminderPlanner.testState(at, null, at + ReminderPlanner.TEST_MISSED_AFTER_MS))
        assertEquals(ReminderPlanner.TestState.Missed(at, 61), ReminderPlanner.testState(at, null, at + 61_000))
    }

    @Test fun `test alarmu - odpalony pokazuje opoznienie, stary wynik nie liczy sie do nowego testu`() {
        val at = 1_000_000L
        assertEquals(ReminderPlanner.TestState.Fired(at, at + 3_000, 3), ReminderPlanner.testState(at, at + 3_000, at + 10_000))
        assertEquals(ReminderPlanner.TestState.Fired(at, at, 0), ReminderPlanner.testState(at, at, at + 1))
        // odpalenie sprzed poprzedniego testu (starsze niż termin o > 5 s) nie zalicza nowego
        assertEquals(ReminderPlanner.TestState.Pending(at, 100), ReminderPlanner.testState(at, at - 300_000, at - 100_000))
    }

    @Test fun `decyzja - wylaczone przypomnienie nic nie pokazuje`() {
        assertEquals(FireDecision.SKIP_DISABLED, ReminderPlanner.decide(false, null, "2026-03-22", true))
    }

    @Test fun `decyzja - powiadomienie jest tylko jedno gdy odpala alarm i zadanie zapasowe`() {
        assertEquals(FireDecision.POST, ReminderPlanner.decide(true, null, "2026-03-22", true))
        assertEquals(FireDecision.POST, ReminderPlanner.decide(true, "2026-03-15", "2026-03-22", true))
        assertEquals(FireDecision.SKIP_DUPLICATE, ReminderPlanner.decide(true, "2026-03-22", "2026-03-22", true))
    }

    @Test fun `decyzja - wylaczone powiadomienia w systemie to jawny stan, nie ciche pominiecie`() {
        assertEquals(FireDecision.BLOCKED_NO_NOTIFICATIONS, ReminderPlanner.decide(true, null, "2026-03-22", false))
        assertEquals(FireDecision.SKIP_DISABLED, ReminderPlanner.decide(false, null, "2026-03-22", false)) // wyłączone ma pierwszeństwo
    }
}
