package com.bioos.domain.cycle

import com.bioos.domain.nutrition.DayKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CycleReminderPlannerTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = "2026-11-17"
    private val on = CycleSettings(enabled = true, reminderEnabled = true, reminderDaysBefore = 2)
    private fun ms(day: String, h: Int, m: Int = 0) = LocalDateTime.of(DayKeys.parse(day), java.time.LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private fun regular(lastAgo: Int = 10): List<String> = (0 until 5).map { DayKeys.plusDays(today, -(lastAgo + (4 - it) * 28).toLong()) }
    private fun assess(starts: List<String>, s: CycleSettings = on, now: String = today) = CycleEngine.assess(starts, now, s)

    @Test fun `termin to N dni przed oczekiwanym poczatkiem o 9 00 lokalnie`() {
        val a = assess(regular(10)) // oczekiwany początek: dziś + 18 dni = 2026-12-05
        assertEquals("2026-12-05", a.forecast!!.expectedStartDayKey)
        assertEquals(ms("2026-12-03", 9), CycleReminderPlanner.nextFireMs(a, on, ms(today, 12), zone))
        assertEquals(ms("2026-12-04", 9), CycleReminderPlanner.nextFireMs(a, on.copy(reminderDaysBefore = 1), ms(today, 12), zone))
        assertEquals(ms("2026-12-02", 9), CycleReminderPlanner.nextFireMs(a, on.copy(reminderDaysBefore = 3), ms(today, 12), zone))
    }

    @Test fun `dni przed sa ograniczone do 1-3`() {
        val a = assess(regular(10))
        assertEquals(ms("2026-12-02", 9), CycleReminderPlanner.nextFireMs(a, on.copy(reminderDaysBefore = 9), ms(today, 12), zone))
        assertEquals(ms("2026-12-04", 9), CycleReminderPlanner.nextFireMs(a, on.copy(reminderDaysBefore = 0), ms(today, 12), zone))
    }

    @Test fun `termin juz minal - nie planujemy (czekamy na nowy wpis)`() {
        val a = assess(regular(10))
        assertNull(CycleReminderPlanner.nextFireMs(a, on, ms("2026-12-03", 9), zone))      // dokładnie o terminie: ściśle po
        assertNull(CycleReminderPlanner.nextFireMs(a, on, ms("2026-12-04", 8), zone))
        assertNotNull(CycleReminderPlanner.nextFireMs(a, on, ms("2026-12-03", 8, 59), zone))
    }

    @Test fun `bez przypomnienia lub bez prognozy nie ma terminu - dla kazdego statusu bez prognozy`() {
        val reg = regular(10)
        assertNull(CycleReminderPlanner.nextFireMs(assess(reg), on.copy(reminderEnabled = false), ms(today, 12), zone))
        assertNull(CycleReminderPlanner.nextFireMs(assess(reg, on.copy(enabled = false)), on.copy(enabled = false), ms(today, 12), zone))
        assertNull(CycleReminderPlanner.nextFireMs(assess(reg, on.copy(forecastsDisabled = true)), on.copy(forecastsDisabled = true), ms(today, 12), zone))
        assertNull(CycleReminderPlanner.nextFireMs(assess(reg.takeLast(3)), on, ms(today, 12), zone))                       // za mało danych
        assertNull(CycleReminderPlanner.nextFireMs(assess(listOf("2026-05-01", "2026-06-10", "2026-07-02", "2026-08-20", "2026-09-05")), on, ms(today, 12), zone)) // nieregularny
        assertNull(CycleReminderPlanner.nextFireMs(assess(regular(150)), on, ms(today, 12), zone))                          // przerwa
    }

    @Test fun `decyzja - POST tylko przy prognozie, zgodzie na powiadomienia i bez duplikatu`() {
        val a = assess(regular(10)); val exp = a.forecast!!.expectedStartDayKey
        assertEquals(CycleReminderPlanner.FireDecision.POST, CycleReminderPlanner.decide(a, on, null, "2026-12-03", true))
        assertEquals(CycleReminderPlanner.FireDecision.SKIP_DUPLICATE, CycleReminderPlanner.decide(a, on, exp, "2026-12-03", true))
        assertEquals(CycleReminderPlanner.FireDecision.BLOCKED_NO_NOTIFICATIONS, CycleReminderPlanner.decide(a, on, null, "2026-12-03", false))
        assertEquals(CycleReminderPlanner.FireDecision.SKIP_DISABLED, CycleReminderPlanner.decide(a, on.copy(reminderEnabled = false), null, "2026-12-03", true))
        assertEquals(CycleReminderPlanner.FireDecision.SKIP_TOO_LATE, CycleReminderPlanner.decide(a, on, null, "2026-12-06", true))
    }

    @Test fun `decyzja - w statusach bez prognozy nigdy nie wysyla`() {
        val off = on.copy(forecastsDisabled = true)
        for (a in listOf(assess(regular(150)), assess(regular(10), off), assess(regular(10).takeLast(2)), assess(regular(10), on.copy(enabled = false)))) {
            val d = CycleReminderPlanner.decide(a, on, null, "2026-12-03", true)
            assertTrue(a.status.name + " " + d, d == CycleReminderPlanner.FireDecision.SKIP_NO_FORECAST || d == CycleReminderPlanner.FireDecision.SKIP_DISABLED)
        }
    }

    @Test fun `powiadomienie jest neutralne`() {
        assertEquals("Przypomnienie z BioOS", CycleReminderPlanner.NOTIFICATION_TITLE)
    }
}
