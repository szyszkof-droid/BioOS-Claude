package com.bioos.domain.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StreaksTest {
    private val d0 = LocalDate.of(2026, 11, 1)
    private fun day(i: Int, o: DayOutcome, reason: String? = null, note: Boolean = false) = DayResult(d0.plusDays(i.toLong()), o, reason, note)
    private fun run(vararg o: DayOutcome) = o.mapIndexed { i, x -> day(i, x, if (x == DayOutcome.FAIL) "powód" else null) }
    private fun streak(days: List<DayResult>) = Streaks.evaluate(SeriesKind.ENTRIES_COMPLETE, days)
    private val S = DayOutcome.SUCCESS; private val F = DayOutcome.FAIL; private val N = DayOutcome.NO_DATA; private val R = DayOutcome.REST

    @Test fun `rangi co progi 3-9-21-42-90`() {
        assertNull(Streaks.rankOf(2)); assertEquals(Rank.BRONZE, Streaks.rankOf(3)); assertEquals(Rank.BRONZE, Streaks.rankOf(8)); assertEquals(Rank.SILVER, Streaks.rankOf(9))
        assertEquals(Rank.GOLD, Streaks.rankOf(21)); assertEquals(Rank.PLATINUM, Streaks.rankOf(42)); assertEquals(Rank.DIAMOND, Streaks.rankOf(90)); assertEquals(Rank.DIAMOND, Streaks.rankOf(400))
    }

    @Test fun `seria rosnie, ranga i dni do nastepnej`() {
        val st = streak((0 until 5).map { day(it, S) })
        assertEquals(5, st.streak); assertEquals(Rank.BRONZE, st.rank); assertEquals(Rank.SILVER, st.nextRank); assertEquals(4, st.daysToNext)
        val top = streak((0 until 90).map { day(it, S) }); assertEquals(Rank.DIAMOND, top.rank); assertNull(top.daysToNext); assertNull(top.nextRank)
        val none = streak(run(S, S)); assertNull(none.rank); assertEquals(1, none.daysToNext)
    }

    @Test fun `dni bez wpisow zawieszaja serie, odpoczynek jej nie przerywa`() {
        assertEquals(4, streak(run(S, S, N, N, N, S, S)).streak)
        assertEquals(4, streak(run(S, S, R, S, S)).streak)
        assertTrue(streak(run(S, S, N)).lastFailure == null)
    }

    @Test fun `pierwsza wpadka w oknie 7 dni nie zmienia serii ani rangi (tarcza)`() {
        val st = streak(run(S, S, S, F, S))
        assertEquals(4, st.streak); assertEquals(Rank.BRONZE, st.rank)
        assertEquals(FailureKind.SHIELDED, st.lastFailure!!.kind); assertEquals("powód", st.lastFailure!!.reason)
    }

    @Test fun `druga wpadka w 7 dniach obniza serie o polowe, nigdy do zera`() {
        val st = streak((0 until 10).map { day(it, S) } + listOf(day(10, F, "a"), day(11, F, "b")))
        assertEquals(5, st.streak); assertEquals(FailureKind.HALVED, st.lastFailure!!.kind); assertEquals(10, st.lastFailure!!.streakBefore); assertEquals(5, st.lastFailure!!.streakAfter)
        val one = streak(run(S, F, F)); assertEquals(1, one.streak)                      // 1 / 2 = 0, ale nigdy do zera
        val zero = streak(run(F, F)); assertEquals(0, zero.streak)                     // seria już była zerem
        val third = streak((0 until 12).map { day(it, S) } + listOf(day(12, F), day(13, F), day(14, F)))
        assertEquals(3, third.streak)                                                  // 12 → (druga) 6 → (trzecia w 7 dniach od poprzedniej) 3
    }

    @Test fun `wpadka po 7 dniach od poprzedniej znowu jest pierwsza (tarcza odnowiona)`() {
        val days = (0 until 5).map { day(it, S) } + listOf(day(5, F)) + (6 until 13).map { day(it, S) } + listOf(day(13, F))
        val st = streak(days)
        assertEquals(FailureKind.SHIELDED, st.lastFailure!!.kind); assertEquals(12, st.streak)
    }

    @Test fun `tarcza dostepna tylko bez wpadki w ostatnich 7 dniach`() {
        assertTrue(streak(run(S, S, S)).shieldAvailable)
        assertFalse(streak(run(S, S, F, S, S)).shieldAvailable)
        assertTrue(streak((0 until 3).map { day(it, S) } + listOf(day(3, F)) + (4 until 12).map { day(it, S) }).shieldAvailable)
    }

    @Test fun `komunikaty rang i wpadek`() {
        assertEquals("Dobry początek. Trzy dni z rzędu to już nawyk w zalążku.", streak((0 until 3).map { day(it, S) }).message)
        assertEquals("Dziewięć dni. Rytm zaczyna się utrwalać.", streak((0 until 9).map { day(it, S) }).message)
        assertEquals("Trzy tygodnie konsekwencji. Twoje ciało i głowa już to czują.", streak((0 until 21).map { day(it, S) }).message)
        assertEquals("Sześć tygodni. To już styl życia, nie dieta.", streak((0 until 42).map { day(it, S) }).message)
        assertEquals("Trzy miesiące. Masz to opanowane, wyniki mówią za siebie.", streak((0 until 90).map { day(it, S) }).message)
        assertEquals("Jedna wpadka nie zmienia rangi. Wróć do planu jutro.", streak(run(S, S, S, F)).message)
        assertEquals("Seria skrócona o połowę. Dwa dobre dni i znów rośniesz.", streak(run(S, S, S, S, F, F)).message)
        assertEquals("po wpadce i zaliczonym dniu wraca komunikat rangi", StreakTexts.rank[Rank.BRONZE], streak(run(S, S, S, F, S)).message)
        assertNull(streak(run(S)).message)
    }

    @Test fun `teksty sa neutralne - bez form rodzaju`() {
        val all = StreakTexts.rank.values + listOf(StreakTexts.FIRST_FAILURE, StreakTexts.SECOND_FAILURE)
        val gendered = Regex("(?i)\\b\\w+(łem|łam|łeś|łaś)\\b")
        all.forEach { assertFalse(it, gendered.containsMatchIn(it)) }
    }

    // ---------- konwersje danych na dni ----------

    @Test fun `waga rano - dzien zaliczony przy 5 wpisach w 7 dniach, brak wiersza zawiesza`() {
        val rows = (0 until 7).associate { d0.plusDays(it.toLong()) to (it != 1 && it != 4) }   // 5 z 7 dni z wagą
        val r = Streaks.weightDays(d0, d0.plusDays(6), rows)
        assertEquals(DayOutcome.SUCCESS, r.last().outcome)
        val few = (0 until 7).associate { d0.plusDays(it.toLong()) to (it % 2 == 0) }           // 4 z 7
        assertEquals(DayOutcome.FAIL, Streaks.weightDays(d0, d0.plusDays(6), few).last().outcome)
        assertTrue(Streaks.weightDays(d0, d0.plusDays(6), few).last().reason!!.contains("4 z ostatnich 7"))
        assertEquals(DayOutcome.NO_DATA, Streaks.weightDays(d0, d0.plusDays(2), emptyMap()).first().outcome)
    }

    @Test fun `kompletne wpisy - niekompletny dzien to wpadka, brak wiersza to zawieszenie`() {
        val r = Streaks.entriesDays(d0, d0.plusDays(2), mapOf(d0 to true, d0.plusDays(1) to false))
        assertEquals(listOf(DayOutcome.SUCCESS, DayOutcome.FAIL, DayOutcome.NO_DATA), r.map { it.outcome })
    }

    @Test fun `kcal - granice 5 i 10 procent`() {
        fun o(p: Double?) = Streaks.kcalDays(d0, d0, mapOf(d0 to p)).single()
        assertEquals(false, o(100.0).withNote); assertEquals(false, o(105.0).withNote); assertEquals(true, o(105.1).withNote); assertEquals(true, o(94.0).withNote)
        assertEquals(DayOutcome.SUCCESS, o(110.0).outcome); assertEquals(DayOutcome.SUCCESS, o(90.0).outcome)
        assertEquals(DayOutcome.FAIL, o(110.1).outcome); assertEquals(DayOutcome.FAIL, o(89.9).outcome); assertTrue(o(120.0).reason!!.contains("120"))
        assertEquals(DayOutcome.NO_DATA, o(null).outcome)
        val st = Streaks.evaluate(SeriesKind.KCAL_ON_TARGET, Streaks.kcalDays(d0, d0.plusDays(3), mapOf(d0 to 100.0, d0.plusDays(1) to 108.0, d0.plusDays(2) to 97.0, d0.plusDays(3) to 99.0)))
        assertEquals(4, st.streak); assertEquals(1, st.notedDays)
    }

    @Test fun `trening cardio kroki - od 90 procent, odpoczynek nie przerywa, brak planu zawiesza`() {
        val pct = mapOf(d0 to 100.0, d0.plusDays(1) to null, d0.plusDays(2) to 89.9, d0.plusDays(3) to 90.0, d0.plusDays(4) to 130.0)
        val r = Streaks.planDays(d0, d0.plusDays(4), pct, restDays = setOf(d0.plusDays(1)), what = "trening")
        assertEquals(listOf(DayOutcome.SUCCESS, DayOutcome.REST, DayOutcome.FAIL, DayOutcome.SUCCESS, DayOutcome.SUCCESS), r.map { it.outcome })
        assertTrue(r[2].reason!!, r[2].reason!!.contains("89") && r[2].reason!!.contains("planu"))
        val noPlan = Streaks.planDays(d0, d0, emptyMap(), emptySet(), "kroki"); assertEquals(DayOutcome.NO_DATA, noPlan.single().outcome)
        val st = Streaks.evaluate(SeriesKind.TRAINING, Streaks.planDays(d0, d0.plusDays(3), mapOf(d0 to 100.0, d0.plusDays(2) to 95.0, d0.plusDays(3) to 91.0), setOf(d0.plusDays(1)), "trening"))
        assertEquals(3, st.streak); assertEquals(Rank.BRONZE, st.rank)
    }

    @Test fun `pelny scenariusz - seria, wpadka z powodem, tarcza, polowienie i odbudowa`() {
        val days = (0 until 12).map { day(it, S) } + listOf(day(12, F, "kalorie 120% celu"), day(13, S), day(14, F, "kalorie 70% celu")) + (15 until 18).map { day(it, S) }
        val st = streak(days)
        // 12 -> wpadka 1 (tarcza) 12 -> 13 -> wpadka 2 w 2 dniach: 13/2 = 6 -> +3 = 9
        assertEquals(9, st.streak); assertEquals(Rank.SILVER, st.rank); assertEquals(FailureKind.HALVED, st.lastFailure!!.kind); assertEquals("kalorie 70% celu", st.lastFailure!!.reason)
        assertEquals(StreakTexts.rank[Rank.SILVER], st.message); assertFalse(st.shieldAvailable)
    }
}
