package com.bioos.domain.readiness

import com.bioos.domain.nutrition.DayKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {

    private val today = "2026-03-22"
    private fun d(off: Int) = DayKeys.plusDays(today, off.toLong())
    private fun rec(off: Int, rmssd: Double? = null, rhr: Int? = null, sleep: Double? = null, readiness: Int? = null) =
        MorningRecord(d(off), 0, rmssd, rhr, null, sleep, readiness)

    // ---------- baseline ----------
    @Test fun `baseline - srednia z 7 dni bez dzisiaj, min 3 dni`() {
        val r = listOf(rec(0, 20.0), rec(-1, 40.0), rec(-2, 50.0), rec(-3, 60.0))
        val b = ReadinessMath.baseline(r, today)!!
        assertEquals(50.0, b.meanMs, 1e-9); assertEquals(3, b.days) // dzisiejsze 20 ms nie wlicza się do własnej normy
    }

    @Test fun `baseline - dwa dni to za malo, trzy wystarczaja, granica okna -7 wlacznie i -8 poza`() {
        assertNull(ReadinessMath.baseline(listOf(rec(-1, 40.0), rec(-2, 50.0)), today))
        assertEquals(3, ReadinessMath.baseline(listOf(rec(-1, 40.0), rec(-2, 50.0), rec(-3, 60.0)), today)!!.days)
        val edge = listOf(rec(-7, 40.0), rec(-6, 50.0), rec(-5, 60.0), rec(-8, 1000.0))
        val b = ReadinessMath.baseline(edge, today)!!
        assertEquals(3, b.days); assertEquals(50.0, b.meanMs, 1e-9)
    }

    @Test fun `baseline - wpisy bez HRV (sam sen) nie liczą sie jako dni pomiaru`() {
        val r = listOf(rec(-1, 40.0), rec(-2, sleep = 7.0), rec(-3, 50.0), rec(-4, sleep = 6.0))
        assertNull(ReadinessMath.baseline(r, today))
    }

    @Test fun `tetno spoczynkowe - mediana nieparzysta i parzysta, min 3 pomiary`() {
        assertEquals(55, ReadinessMath.restingBaseline(listOf(rec(-1, rhr = 60), rec(-2, rhr = 50), rec(-3, rhr = 55)), today))
        assertEquals(56, ReadinessMath.restingBaseline(listOf(rec(-1, rhr = 60), rec(-2, rhr = 50), rec(-3, rhr = 55), rec(-4, rhr = 57)), today)) // (55+57)/2
        assertNull(ReadinessMath.restingBaseline(listOf(rec(-1, rhr = 60), rec(-2, rhr = 50)), today))
    }

    // ---------- tygodnie dla Check-in ----------
    @Test fun `HRV tygodniowe - trzy tygodnie, min 2 pomiary w tygodniu, reszta null`() {
        val r = listOf(rec(0, 45.0), rec(-3, 47.0), rec(-7, 50.0), rec(-9, 52.0), rec(-14, 55.0), rec(-30, 99.0))
        val w = ReadinessMath.weeklyHrv(r, today)
        assertEquals(46.0, w[0]!!, 1e-9); assertEquals(51.0, w[1]!!, 1e-9)
        assertNull(w[2]) // tylko jeden pomiar w trzecim tygodniu (−14), za mało
    }

    @Test fun `HRV tygodniowe - granice tygodnia i konfigurowalne minimum`() {
        // −6 jest jeszcze w tym tygodniu, −7 już w poprzednim
        val r = listOf(rec(-6, 40.0), rec(0, 50.0), rec(-7, 70.0), rec(-13, 90.0))
        val w = ReadinessMath.weeklyHrv(r, today)
        assertEquals(45.0, w[0]!!, 1e-9); assertEquals(80.0, w[1]!!, 1e-9)
        // minimum 1: pojedynczy pomiar tworzy tydzień; pusty tydzień (−14…−20) nadal null
        assertEquals(50.0, ReadinessMath.weeklyHrv(listOf(rec(0, 50.0)), today, minDaysPerWeek = 1)[0]!!, 1e-9)
        assertNull(ReadinessMath.weeklyHrv(r, today, minDaysPerWeek = 1)[2])
    }

    @Test fun `sen - srednia z 7 dni wlacznie z dzisiaj, min 3 wpisy`() {
        val r = listOf(rec(0, sleep = 5.0), rec(-1, sleep = 6.0), rec(-6, sleep = 7.0), rec(-7, sleep = 10.0))
        assertEquals(6.0, ReadinessMath.averageSleep(r, today)!!, 1e-9) // −7 poza oknem
        assertEquals(3, ReadinessMath.sleepEntries(r, today))
        assertNull(ReadinessMath.averageSleep(listOf(rec(0, sleep = 5.0), rec(-1, sleep = 6.0)), today))
    }

    @Test fun `sen - brak wpisow to null a nie zero`() {
        assertNull(ReadinessMath.averageSleep(emptyList(), today))
        assertEquals(0, ReadinessMath.sleepEntries(emptyList(), today))
    }

    // ---------- decyzja dnia ----------
    private fun decide(hrv: Double? = null, base: Double? = null, sleep: Double? = null, ready: Int? = null, p: DayDecisionParams = DayDecisionParams()) =
        DayDecider.decide(DayInputs(hrv, base, sleep, ready), p)

    @Test fun `decyzja - wszystko w normie to pelny plan z liczbami w uzasadnieniu`() {
        val x = decide(hrv = 50.0, base = 50.0, sleep = 7.5, ready = 8)
        assertEquals(DayPlan.FULL, x.plan); assertEquals(3, x.factors)
        assertTrue(x.reasons.joinToString(), x.reasons.any { "100% normy" in it } && x.reasons.any { "7,5 h" in it } && x.reasons.any { "8/10" in it })
    }

    @Test fun `decyzja - progi HRV 90, 80, 70 procent normy z granicami wlacznie`() {
        assertEquals(DayPlan.FULL, decide(hrv = 45.0, base = 50.0).plan)      // 0,90
        assertEquals(DayPlan.REDUCED, decide(hrv = 44.9, base = 50.0).plan)   // 0,898
        assertEquals(DayPlan.REDUCED, decide(hrv = 40.0, base = 50.0).plan)   // 0,80
        assertEquals(DayPlan.LIGHT, decide(hrv = 39.9, base = 50.0).plan)     // 0,798
        assertEquals(DayPlan.LIGHT, decide(hrv = 35.0, base = 50.0).plan)     // 0,70
        assertEquals(DayPlan.LIGHT, decide(hrv = 34.9, base = 50.0).plan)     // poniżej 0,70, ale to jedyny czynnik → lekki, nie odpoczynek
    }

    @Test fun `decyzja - progi snu 7, 6, 5 godzin z granicami wlacznie`() {
        assertEquals(DayPlan.FULL, decide(sleep = 7.0).plan)
        assertEquals(DayPlan.REDUCED, decide(sleep = 6.9).plan)
        assertEquals(DayPlan.REDUCED, decide(sleep = 6.0).plan)
        assertEquals(DayPlan.LIGHT, decide(sleep = 5.9).plan)
        assertEquals(DayPlan.LIGHT, decide(sleep = 5.0).plan)
    }

    @Test fun `decyzja - progi gotowosci 7, 5, 3 z granicami wlacznie`() {
        assertEquals(DayPlan.FULL, decide(ready = 7).plan)
        assertEquals(DayPlan.REDUCED, decide(ready = 6).plan)
        assertEquals(DayPlan.REDUCED, decide(ready = 5).plan)
        assertEquals(DayPlan.LIGHT, decide(ready = 4).plan)
        assertEquals(DayPlan.LIGHT, decide(ready = 3).plan)
    }

    @Test fun `decyzja - odpoczynek dopiero gdy bardzo niski czynnik potwierdza drugi, pojedynczy alarm to lekki dzien z wyjasnieniem`() {
        val single = decide(ready = 2)
        assertEquals(DayPlan.LIGHT, single.plan)
        assertTrue(single.reasons.joinToString(), single.reasons.any { "nie potwierdzają" in it })
        assertEquals(DayPlan.REST, decide(ready = 2, sleep = 5.5).plan)                         // 3 + 2
        assertEquals(DayPlan.REST, decide(hrv = 30.0, base = 50.0, sleep = 4.0).plan)           // 3 + 3
        assertEquals(DayPlan.LIGHT, decide(ready = 4, sleep = 5.5).plan)                        // 2 + 2, bez poziomu 3
        assertEquals(DayPlan.REDUCED, decide(ready = 6, sleep = 6.5).plan)                      // 1 + 1
    }

    @Test fun `decyzja - najgorszy czynnik decyduje, dobre czynniki nie maskuja slabego`() {
        assertEquals(DayPlan.LIGHT, decide(hrv = 50.0, base = 50.0, sleep = 5.5, ready = 9).plan)
    }

    @Test fun `decyzja - brak danych to pelny plan z jawnym komunikatem, HRV bez normy nie jest oceniane`() {
        val none = decide()
        assertEquals(DayPlan.FULL, none.plan); assertEquals(0, none.factors)
        assertTrue(none.title, "brak danych" in none.title)
        val noBase = decide(hrv = 20.0, base = null)
        assertEquals(DayPlan.FULL, noBase.plan); assertEquals(0, noBase.factors)
        assertTrue(noBase.reasons.joinToString(), noBase.reasons.any { "Do wyznaczenia normy" in it })
    }

    @Test fun `decyzja - uzasadnienie HRV zawiera liczby, procent normy i prog`() {
        val x = decide(hrv = 38.0, base = 45.0)
        assertEquals(DayPlan.REDUCED, x.plan)
        assertTrue(x.reasons.joinToString(), x.reasons.first().let { "38 ms" in it && "84% normy" in it && "45 ms" in it && "poniżej 90%" in it })
        assertEquals(38.0 / 45.0, x.hrvRatio!!, 1e-9)
    }

    @Test fun `decyzja - progi sa parametrami (zaostrzenie zmienia wynik, wspolczynnik objetosci w tytule)`() {
        val strict = DayDecisionParams(hrvRatio = Steps3(0.98, 0.9, 0.8), reducedVolumeFactor = 0.7)
        assertEquals(DayPlan.REDUCED, decide(hrv = 47.0, base = 50.0, p = strict).plan) // 0,94 — przy domyślnych FULL
        assertEquals(DayPlan.FULL, decide(hrv = 47.0, base = 50.0).plan)
        assertEquals("Plan −30% objętości", decide(hrv = 47.0, base = 50.0, p = strict).title)
        assertEquals("Plan −20% objętości", decide(ready = 6).title)
    }
}
