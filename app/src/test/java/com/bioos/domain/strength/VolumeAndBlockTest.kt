package com.bioos.domain.strength

import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Experience
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.floor

class VolumeAndBlockTest {

    private fun accWeek(week: Int, n: Int = 5) = WeekInfo(WeekPhase.ACCUMULATION, week, n, "")
    private fun deload(n: Int = 5) = WeekInfo(WeekPhase.DELOAD, n + 1, n, "")

    // ---------- objętość ----------

    @Test fun `zakresy tygodniowej objetosci wg doswiadczenia i max 20`() {
        assertEquals(6..10, VolumeRanges.forExperience(Experience.BEGINNER))
        assertEquals(10..16, VolumeRanges.forExperience(Experience.INTERMEDIATE))
        assertEquals(14..20, VolumeRanges.forExperience(Experience.ADVANCED))
        assertEquals(20, VolumeRanges.ABSOLUTE_MAX)
    }

    @Test fun `start przy dolnej granicy, wzrost w bloku do szczytu`() {
        // klatka, początkujący, priorytet siły 3: zakres 6–10
        val sets = (1..5).map { VolumePlanner.weeklySets(MuscleGroup.CHEST, Experience.BEGINNER, 3, accWeek(it)) }
        assertEquals(listOf(6, 7, 8, 9, 10), sets)
    }

    @Test fun `priorytet sily ogranicza szczyt objetosci`() {
        fun peak(p: Int) = VolumePlanner.weeklySets(MuscleGroup.CHEST, Experience.BEGINNER, p, accWeek(5))
        assertEquals(8, peak(1))   // 6 + 4 × 0,4
        assertEquals(9, peak(2))   // 6 + 4 × 0,7
        assertEquals(10, peak(3))
        // tydzień 1 zawsze od dolnej granicy
        assertEquals(6, VolumePlanner.weeklySets(MuscleGroup.CHEST, Experience.BEGINNER, 1, accWeek(1)))
    }

    @Test fun `male grupy maja mniejsze zakresy`() {
        assertEquals(4, VolumePlanner.weeklySets(MuscleGroup.BICEPS, Experience.BEGINNER, 3, accWeek(1)))
        assertEquals(7, VolumePlanner.weeklySets(MuscleGroup.BICEPS, Experience.BEGINNER, 3, accWeek(5)))
    }

    @Test fun `niezmienniki objetosci - rosnaco w bloku, w zakresie, nigdy powyzej 20, deload 40-50 procent szczytu`() {
        for (exp in Experience.entries) for (g in MuscleGroup.entries) for (prio in 1..3) {
            val n = Mesocycle.accumulationWeeks(exp)
            val weeks = (1..n).map { VolumePlanner.weeklySets(g, exp, prio, accWeek(it, n)) }
            val tag = "$exp/$g/p$prio"
            assertEquals(tag, weeks, weeks.sorted())                       // nie maleje
            assertTrue(tag, weeks.all { it in 2..VolumeRanges.ABSOLUTE_MAX })
            val peak = weeks.last()
            val dl = VolumePlanner.weeklySets(g, exp, prio, deload(n))
            assertTrue("$tag deload=$dl peak=$peak", dl >= 2 && dl <= ceil(peak * 0.5).toInt() && dl >= floor(peak * 0.4).toInt())
        }
    }

    @Test fun `rozkladanie serii na wystapienia - kazde min 1, roznice max 1, suma sie zgadza`() {
        assertEquals(listOf(3, 3), VolumePlanner.distribute(6, 2))
        assertEquals(listOf(3, 2, 2), VolumePlanner.distribute(7, 3))
        assertEquals(listOf(1, 1, 1), VolumePlanner.distribute(2, 3)) // za mało serii: min. 1 na wystąpienie
        assertEquals(listOf(1, 1), VolumePlanner.distribute(0, 2))
        assertEquals(emptyList<Int>(), VolumePlanner.distribute(5, 0))
        for (t in 1..20) for (a in 1..5) {
            val d = VolumePlanner.distribute(t, a)
            assertEquals(maxOf(t, a), d.sum())
            assertTrue(d.max() - d.min() <= 1)
        }
    }

    // ---------- blok treningowy ----------

    private val d0 = "2026-01-05"
    private fun day(offset: Int) = DayKeys.plusDays(d0, offset.toLong())

    @Test fun `dlugosc narastania 4-6 tygodni zalezna od doswiadczenia`() {
        assertEquals(6, Mesocycle.accumulationWeeks(Experience.BEGINNER))
        assertEquals(5, Mesocycle.accumulationWeeks(Experience.INTERMEDIATE))
        assertEquals(4, Mesocycle.accumulationWeeks(Experience.ADVANCED))
        Experience.entries.forEach { assertTrue(Mesocycle.accumulationWeeks(it) in Mesocycle.MIN_ACCUMULATION_WEEKS..Mesocycle.MAX_ACCUMULATION_WEEKS) }
    }

    @Test fun `brak bloku - nowy blok od tygodnia 1`() {
        val e = Mesocycle.evaluate(d0, null, false, Experience.INTERMEDIATE)
        assertEquals(TrainingBlock(d0, 5, null), e.block)
        assertEquals(1, e.week.weekInBlock)
        assertFalse(e.week.isDeload)
        assertTrue(e.changed)
    }

    @Test fun `numer tygodnia rosnie co 7 dni, deload dopiero po ostatnim tygodniu narastania`() {
        val b = TrainingBlock(d0, 5, null)
        fun week(offset: Int) = Mesocycle.evaluate(day(offset), b, false, Experience.INTERMEDIATE)
        assertEquals(1, week(6).week.weekInBlock)
        assertEquals(2, week(7).week.weekInBlock)
        val last = week(28)
        assertEquals(5, last.week.weekInBlock)
        assertFalse(last.week.isDeload)
        assertTrue(last.week.reason, "ostatni tydzień narastania" in last.week.reason)
        assertFalse(last.changed)

        val dl = week(35) // tydzień 6 > 5 → zaplanowany deload
        assertTrue(dl.week.isDeload)
        assertEquals(day(35), dl.block.deloadStartDayKey)
        assertTrue(dl.changed)
    }

    @Test fun `deload trwa 7 dni, potem nowy blok od tygodnia 1`() {
        val b = TrainingBlock(d0, 5, day(35))
        assertTrue(Mesocycle.evaluate(day(36), b, false, Experience.INTERMEDIATE).week.isDeload)
        assertTrue(Mesocycle.evaluate(day(41), b, false, Experience.INTERMEDIATE).week.isDeload)
        val after = Mesocycle.evaluate(day(42), b, false, Experience.INTERMEDIATE)
        assertFalse(after.week.isDeload)
        assertEquals(1, after.week.weekInBlock)
        assertEquals(TrainingBlock(day(42), 5, null), after.block)
        assertTrue(after.changed)
        // kilka dni po deloadzie nadal tydzień 1 nowego bloku (start wyrównany do końca deloadu)
        assertEquals(1, Mesocycle.evaluate(day(46), b, false, Experience.INTERMEDIATE).week.weekInBlock)
    }

    @Test fun `po dlugiej przerwie blok startuje od nowa`() {
        val b = TrainingBlock(d0, 5, day(35))
        val e = Mesocycle.evaluate(day(35 + 7 + 14), b, false, Experience.INTERMEDIATE)
        assertEquals(day(56), e.block.startDayKey)
        assertEquals(1, e.week.weekInBlock)
    }

    @Test fun `objawy przemeczenia uruchamiaja deload dopiero od 3 tygodnia bloku`() {
        val b = TrainingBlock(d0, 5, null)
        val early = Mesocycle.evaluate(day(10), b, true, Experience.INTERMEDIATE) // tydzień 2
        assertFalse(early.week.isDeload)

        val week3 = Mesocycle.evaluate(day(14), b, true, Experience.INTERMEDIATE)  // tydzień 3
        assertTrue(week3.week.isDeload)
        assertEquals(day(14), week3.block.deloadStartDayKey)
        assertTrue(week3.week.reason, "Automatyczny deload" in week3.week.reason)
        assertTrue(week3.changed)

        // następnego dnia deload trwa, nawet gdy objawy zniknęły (zapisany początek deloadu)
        val next = Mesocycle.evaluate(day(15), week3.block, false, Experience.INTERMEDIATE)
        assertTrue(next.week.isDeload)
        assertFalse(next.changed)
    }

    @Test fun `bez objawow w tygodniu 3 blok idzie dalej`() {
        val e = Mesocycle.evaluate(day(14), TrainingBlock(d0, 5, null), false, Experience.INTERMEDIATE)
        assertFalse(e.week.isDeload)
        assertEquals(3, e.week.weekInBlock)
    }

    // ---------- detektor przemęczenia ----------

    private val dayMs = 24L * 3600 * 1000
    private val now = 100 * dayMs

    /** Dwie sesje w oknie „poprzednim” (15–28 dni temu) i dwie w „ostatnim” (0–13 dni temu). */
    private fun records(key: String, priorKg: Float, priorReps: Int, priorRir: Int, recentKg: Float, recentReps: Int, recentRir: Int, idBase: Long): List<SetRecord> {
        fun s(daysAgo: Int, sid: Long, kg: Float, reps: Int, rir: Int) =
            (1..3).map { SetRecord(key, sid, now - daysAgo * dayMs, kg, reps, rir) }
        return s(25, idBase + 1, priorKg, priorReps, priorRir) + s(18, idBase + 2, priorKg, priorReps, priorRir) +
            s(10, idBase + 3, recentKg, recentReps, recentRir) + s(3, idBase + 4, recentKg, recentReps, recentRir)
    }

    private fun worse(key: String, base: Long) = records(key, 100f, 8, 3, 100f, 6, 1, base)    // RPE +2, siła −25%
    private fun same(key: String, base: Long) = records(key, 100f, 8, 3, 100f, 8, 3, base)
    private fun rpeUpStronger(key: String, base: Long) = records(key, 100f, 8, 3, 105f, 8, 1, base) // RPE rośnie, ale siła też

    @Test fun `RPE rosnie przy spadku sily w wiekszosci cwiczen - wykryto`() {
        val r = FatigueDetector.evaluate(worse("a", 0) + worse("b", 10) + worse("c", 20), now)
        assertTrue(r.detected)
        assertEquals(3, r.compared)
        assertEquals(3, r.symptomatic)
    }

    @Test fun `jedno z trzech cwiczen slabsze to za malo`() {
        val r = FatigueDetector.evaluate(worse("a", 0) + same("b", 10) + same("c", 20), now)
        assertFalse(r.detected)
        assertEquals(1, r.symptomatic)
    }

    @Test fun `granica - 2 z 3 cwiczen to wystarczajaco (66 procent, min 2)`() {
        val r = FatigueDetector.evaluate(worse("a", 0) + worse("b", 10) + same("c", 20), now)
        assertTrue(r.detected)
    }

    @Test fun `rosnace RPE ale rosnaca sila to nie przemeczenie`() {
        val r = FatigueDetector.evaluate(rpeUpStronger("a", 0) + rpeUpStronger("b", 10) + rpeUpStronger("c", 20), now)
        assertFalse(r.detected)
        assertEquals(0, r.symptomatic)
    }

    @Test fun `za malo cwiczen do porownania - brak decyzji`() {
        val r = FatigueDetector.evaluate(worse("a", 0) + worse("b", 10), now)
        assertFalse(r.detected)
        assertEquals(2, r.compared)
    }

    // ADD_LOAD: 100 × 12 (RPE 7) → 102,5 × 8 (RPE 9): RPE +2 i e1RM 140 → 129,8 (−7%) — bez ochrony wyglądałoby jak przemęczenie
    private fun addLoad(key: String, base: Long) = records(key, 100f, 12, 3, 102.5f, 8, 1, base)
    // wyższy ciężar, ale porażka: 102,5 × 4 (poniżej dolnej granicy 6) przy RPE 10 — e1RM −17%
    private fun heavierButFailed(key: String, base: Long) = records(key, 100f, 12, 3, 102.5f, 4, 0, base)
    // niższy ciężar i niższe e1RM: 100 × 8 → 95 × 7 przy RPE +2 — e1RM −7,5%
    private fun lighterAndWeaker(key: String, base: Long) = records(key, 100f, 8, 3, 95f, 7, 1, base)

    @Test fun `ADD_LOAD - wyzszy ciezar roboczy z powtorzeniami w zakresie nie wyzwala falszywego deloadu`() {
        val r = FatigueDetector.evaluate(addLoad("a", 0) + addLoad("b", 10) + addLoad("c", 20), now)
        assertFalse(r.detected)
        assertEquals(3, r.compared)
        assertEquals(0, r.symptomatic)
    }

    @Test fun `prawdziwa regresja e1RM nadal wykrywana - mniej powtorzen na tym samym ciezarze, spadek ciezaru, porazka na wyzszym ciezarze`() {
        val r = FatigueDetector.evaluate(worse("a", 0) + lighterAndWeaker("b", 10) + heavierButFailed("c", 20), now)
        assertTrue(r.detected)
        assertEquals(3, r.symptomatic)
        // ADD_LOAD obok dwóch prawdziwych regresji nie zmienia wyniku (2 z 3 to wystarczająco), ale sam nie jest liczony jako objaw
        val mixed = FatigueDetector.evaluate(worse("a", 0) + lighterAndWeaker("b", 10) + addLoad("c", 20), now)
        assertTrue(mixed.detected)
        assertEquals(listOf("a", "b"), mixed.details.sorted())
    }

    /** Ten sam zestaw serii z dodatkową serią wstępną (ciężar roboczy × [reps] przy RIR 4) przed seriami każdej sesji z okna „ostatniego”. */
    private fun withWarmups(rs: List<SetRecord>, reps: Int = 4): List<SetRecord> {
        val recentFrom = now - 14 * dayMs
        val warm = rs.filter { it.timestampMs >= recentFrom }.groupBy { it.sessionId }
            .map { (sid, s) -> SetRecord(s.first().exerciseKey, sid, s.first().timestampMs - 1, s.maxOf { it.weightKg }, reps, 4) }
        return rs + warm
    }

    @Test fun `B02 - seria wstepna 62,5 x 4 RIR 4 przed seriami roboczymi nie wyzwala falszywego deloadu - wynik jak bez niej`() {
        fun step(key: String, base: Long) = records(key, 60f, 12, 3, 62.5f, 8, 1, base)   // 60 × 12 → 62,5 × 8 (ADD_LOAD)
        val without = FatigueDetector.evaluate(step("a", 0) + step("b", 10) + step("c", 20), now)
        val with = FatigueDetector.evaluate(withWarmups(step("a", 0)) + withWarmups(step("b", 10)) + withWarmups(step("c", 20)), now)
        assertFalse(without.detected)
        assertFalse(with.detected)
        assertEquals(3, with.compared)
        assertEquals(0, with.symptomatic)                                   // 0/3, jak bez serii wstępnej
        assertEquals(without, with)
        // prawdziwe zmęczenie (ten sam ciężar, mniej powtórzeń, RPE w górę) z seriami wstępnymi nadal wykrywane
        val tired = FatigueDetector.evaluate(withWarmups(worse("a", 0)) + withWarmups(worse("b", 10)) + withWarmups(worse("c", 20)), now)
        assertTrue(tired.detected)
        assertEquals(3, tired.symptomatic)
    }

    @Test fun `za malo sesji w oknie - cwiczenie nie jest porownywane`() {
        val onlyRecent = worse("a", 0).filter { it.timestampMs >= now - 14 * dayMs }
        val r = FatigueDetector.evaluate(onlyRecent + worse("b", 10) + worse("c", 20) + worse("d", 30), now)
        assertEquals(3, r.compared)
    }
}
