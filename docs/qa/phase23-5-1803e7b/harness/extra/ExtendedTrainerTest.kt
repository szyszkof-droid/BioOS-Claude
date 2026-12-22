package qa

import com.bioos.domain.checkin.*
import com.bioos.domain.nutrition.*
import com.bioos.domain.profile.*
import com.bioos.domain.strength.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** Testy NT i NC. Asercje dla wierszy BUG opisują oczekiwane działanie. */
class ExtendedTrainerTest {
    private val now = 100L * 86_400_000L
    private val lifts = mapOf("bench_bb" to 80f, "row_bb" to 70f, "squat_bb" to 100f)
    private fun exercise(key: String) = ExerciseCatalog.get(key)!!
    private fun set(w: Float, reps: Int, rir: Int = 2) = LoggedSet(w, reps, rir)
    private fun session(day: Int, vararg sets: LoggedSet) =
        SessionSets(day.toLong(), now - day * 86_400_000L, sets.toList())
    private fun rows(key: String, sessions: List<SessionSets>) = sessions.flatMap { s ->
        s.sets.map { SetRecord(key, s.sessionId, s.timestampMs, it.weightKg, it.reps, it.rir) }
    }
    private fun data(recent: (Float, Float) -> List<SessionSets>) = lifts.flatMap { (key, w) ->
        val old = listOf(44, 37, 26, 19).map { day -> session(day, set(w, 12, 3)) }
        rows(key, old + recent(w, w + exercise(key).loadStepKg))
    }
    private fun bench(xs: List<SetRecord>) = xs.filter { it.exerciseKey == "bench_bb" }
    private fun progression(xs: List<SetRecord>) = DoubleProgression.next(exercise("bench_bb"), SessionGrouper.group(bench(xs)), 80f)
    private fun best(xs: List<SetRecord>) = StrengthTrend.analyzeExercises(bench(xs)).single()

    @Test fun NT01_smallStepIsolation() {
        val curl = exercise("curl_db")
        val results = listOf(4, 3).map { lastRir ->
            val h = listOf(session(1, set(12f, 18, 4), set(12f, 18, lastRir)))
            DoubleProgression.next(curl, h, 80f, smallSteps=true, experience=Experience.BEGINNER).weightKg
        }
        println("NT01 curl_db smallSteps RIR 4/4 vs 4/3 -> $results")
        assertEquals(listOf(14.5f, 13.25f), results)
    }

    @Test fun NT02_oneRepBelowIsolationRange() {
        val curl = exercise("curl_db")
        val results = listOf(4, 3).map { rir ->
            val h = listOf(session(1, set(12.5f, 7, rir), set(12.5f, 15, 2), set(12.5f, 15, 2)))
            DoubleProgression.next(curl, h, 80f).kind
        }
        println("NT02 curl_db primer 7 RIR 4 vs 3 -> $results")
        assertEquals(listOf(ProgressionKind.ADD_LOAD, ProgressionKind.HOLD_FAILED), results)
    }

    @Test fun NT03_isolatedTopSet() {
        val xs = data { _, next -> listOf(12, 6).map { session(it, set(next, 5, 4), set(next, 6, 1)) } }.filterNot { it.sessionId in setOf(26L, 19L) }
        val global = StrengthTrend.compute(xs, now)
        val firstStep = xs.filter { it.sessionId != 6L }
        val local = best(firstStep)
        val decision = progression(firstStep)
        println("NT03 top 6 + primer RIR 4 -> global=$global local=$local stall=${decision.stalledSessions}")
        assertTrue(global.changePct == 0.0 && local.kind == ExerciseTrendKind.PROGRESSING && decision.stalledSessions == 0)
    }

    @Test fun NT04_backoffAfterSuccessfulStep() {
        val xs = data { base, next -> listOf(12, 6).map { session(it, set(next, 6, 1), set(base, 9)) } }.filterNot { it.sessionId in setOf(26L, 19L) }
        val global = StrengthTrend.compute(xs, now)
        val firstStep = xs.filter { it.sessionId != 6L }
        val local = best(firstStep)
        val decision = progression(firstStep)
        println("NT04 top 6 + backoff 9 -> global=$global local=$local stall=${decision.stalledSessions}")
        assertTrue("Udany krok nie powinien dawać regresji", global.changePct!! >= 0.0 && local.kind != ExerciseTrendKind.REGRESSING)
    }

    @Test fun NT05_failedSecondTopSet() {
        val xs = data { _, next -> listOf(session(12, set(next, 8, 1), set(next, 5, 0))) }.filter { it.sessionId == 12L || it.sessionId == 19L }
        val firstStep = xs.filter { it.sessionId != 6L }
        val local = best(firstStep)
        val decision = progression(firstStep)
        println("NT05 mixed top -> trend=$local decision=${decision.kind} stall=${decision.stalledSessions}")
        assertEquals(ProgressionKind.HOLD_FAILED, decision.kind)
        assertTrue("Nieudany krok bez rekordu e1RM nie jest postępem", local.kind != ExerciseTrendKind.PROGRESSING)
    }

    @Test fun NT06_oldLoadStepVersusSubsequentDecline() {
        val xs = data { base, next ->
            listOf(session(12, set(next, 6, 1)), session(6, set(base - 5, 5, 0)), session(1, set(base - 10, 4, 0)))
        }
        val with = FatigueDetector.evaluate(xs, now)
        val without = FatigueDetector.evaluate(xs.filter { it.sessionId != 12L }, now)
        println("NT06 fatigue with early step=$with without=$without")
        assertEquals(3, with.compared)
        assertTrue(without.detected)
    }

    @Test fun NT07_mixedTopSetsTriggerFatigue() {
        val xs = data { _, next -> listOf(12, 6, 1).map { d ->
            session(d, set(next, 5, 4), set(next, 8, 1), set(next, 5, 0))
        } }
        val f = FatigueDetector.evaluate(xs, now)
        println("NT07 repeated failures after primer=$f")
        assertTrue(f.detected && f.symptomatic == 3)
    }

    @Test fun NT08_protectLightSessionAtBoundary() {
        val full = session(8, set(80f, 12, 2))
        val returned = listOf(76f, 76.5f).map { load ->
            val h = listOf(session(1, set(load, 9, 2)), full)
            val a = DoubleProgression.next(exercise("bench_bb"), h, 80f)
            a.weightKg to a.targetReps
        }
        println("NT08 light 95% vs 95.625% -> $returned")
        assertEquals(listOf(80f to 12, 76.5f to 10), returned)
    }

    @Test fun NT09_bodyweightProgress() {
        val h = listOf(session(1, set(0f, 10)), session(9, set(0f, 9)))
        val local = StrengthTrend.analyzeExercises(rows("pullup", h)).single()
        val decision = DoubleProgression.next(exercise("pullup"), h, 80f)
        println("NT09 pullup bodyweight trend=$local decision=${decision.kind} reps=${decision.targetReps}")
        assertTrue(local.kind == ExerciseTrendKind.PROGRESSING && decision.targetReps == 11 && decision.stalledSessions == 0)
    }

    @Test fun NT10_backoffReachesCutRuleNine() {
        val reports = listOf(false, true).map { addBackoff ->
            val xs = data { base, next -> listOf(12, 6).map {
                if (addBackoff) session(it, set(next, 6, 1), set(base, 9))
                else session(it, set(next, 6, 1))
            } }.filterNot { it.sessionId in setOf(26L, 19L) }
            val trend = StrengthTrend.compute(xs, now)
            val context = CorrectionContext(Goal.CUT,-400,2200, diet=Adherence(7,7), training=Adherence(3,3),
                strengthChangePct=trend.changePct, weakestGroup=trend.weakestGroup)
            val report = WeeklyCorrection.decide(Signals(-0.4,-0.4,-0.6,0.0,0.0,0.0),context)
            println("NT10 extraSet=$addBackoff trend=$trend rules=${report.matchedRules} changes=${report.changes}")
            report
        }
        assertEquals("Udany krok z dodatkową serią nie uzasadnia dokładania objętości z reguły 9", reports[0].matchedRules, reports[1].matchedRules)
    }

    private val today = "2026-12-21"
    private fun day(ago: Int) = DayKeys.plusDays(today, -ago.toLong())
    private val p = validProfile()
    private val cut = p.copy(ageYears=70, heightCm=155, weightKg=110f, targetWeightKg=95f, paceKgPerWeek=0.5f, goal=Goal.CUT, sex=Sex.FEMALE)
    private fun input(profile: UserProfile=p, kcal: Int=2250) = AdaptiveCalories.Input(
        profile, today, (0..20).map { WeightEntry(day(it), profile.weightKg) },
        (1..14).map { DayIntake(day(it), kcal) }, null, null
    )
    private fun sum(m: DailyTargets.Today) = m.proteinG * 4 + m.fatG * 9 + m.carbsG * 4

    @Test fun NC05_formulaAtZeroSteps() {
        assertTrue(ProfileValidation.validate(cut).isEmpty())
        val m = DailyTargets.forToday(cut, null, 0, null)
        println("NC05 zero steps -> $m sum=${sum(m)}")
        assertTrue(abs(sum(m) - m.kcal) <= 2)
    }

    @Test fun NC06_formulaAfterWalking() {
        assertTrue(ProfileValidation.validate(cut).isEmpty())
        val m = DailyTargets.forToday(cut, null, 5000, null)
        val correctly = DailyTargets.macros(cut, 5000, DailyTargets.adjustmentFor(cut.goal, null))
        println("NC06 5000 steps -> $m sum=${sum(m)} macrosAtActualSteps=$correctly")
        assertTrue("Niespójność makro po doliczeniu kroków", abs(sum(m) - m.kcal) <= 2)
    }

    @Test fun NC07_macroGrid() {
        var count = 0
        var gaps = 0
        var worst = 0
        for (sex in listOf(Sex.MALE, Sex.FEMALE)) for (age in listOf(25, 45, 65, 75))
        for (cm in listOf(150, 165, 180, 195)) for (kg in 60..160 step 10) {
            val user = cut.copy(sex=sex, ageYears=age, heightCm=cm, weightKg=kg.toFloat(), targetWeightKg=kg-5f)
            check(ProfileValidation.validate(user).isEmpty())
            val m = DailyTargets.forToday(user, null, 8000, null)
            val diff = m.kcal - sum(m)
            count++
            if (diff > 2) gaps++
            worst = maxOf(worst, diff)
        }
        println("NC07 formula CUT 8000 steps n=$count deficits>2kcal=$gaps worst=$worst")
        assertEquals("Zaniżona suma makro", 0, gaps)
    }

    @Test fun NC08_adaptiveAtUpperBound() {
        val locked = CalorieTargetState(4720, day(6), p.goal, 4600)
        val d = AdaptiveCalories.evaluate(input().copy(state=locked))
        println("NC08 upper bound mode=${d.mode} target=${d.targetKcal} state=${d.newState}")
        assertTrue(d.targetKcal == 4500 && d.newState?.changedOnDayKey == locked.changedOnDayKey)
    }

    @Test fun NC09_dataLossPivot() {
        val before = input().copy(state=CalorieTargetState(2200, day(2), Goal.MASS, 2400), intake=input().intake.take(10))
        val after = before.copy(intake=before.intake.dropLast(1) + DayIntake(day(10), 999))
        val targets = listOf(before, after).map {
            val d = AdaptiveCalories.evaluate(it)
            d.mode to DailyTargets.forToday(p, d, 8000, null).kcal
        }
        println("NC09 10 days vs 9 days + 999 kcal at 8000 steps -> $targets")
        assertEquals(listOf(CalorieMode.ADAPTIVE, CalorieMode.FORMULA), targets.map { it.first })
    }

    @Test fun NC10_sparseWater() {
        val raw = (0..20).filterNot { it in 2..4 }.map { WeightEntry(day(it), if (it <= 1) 82f else 80f) }
        val filtered = AdaptiveCalories.removeWaterSpikes(raw, 1.5f)
        val d = AdaptiveCalories.evaluate(input().copy(weights=raw))
        val c = SignalsBuilder.build(today, raw, emptyList())
        println("NC10 sparse weights n=${raw.size} retained=${filtered.size} recent=${filtered.take(4)} rate=${c.weightRate} mode=${d.mode} tdee=${d.maintenanceKcal}")
        assertEquals(CalorieMode.ADAPTIVE, d.mode)
    }

    @Test fun NC11_lowBudgetAcrossWeeks() {
        val profile = cut.copy(weightKg=170f, targetWeightKg=155f)
        assertTrue(ProfileValidation.validate(profile).isEmpty())
        var state: CalorieTargetState? = null
        for (week in 0..2) {
            val date = day(-7*week)
            val i = AdaptiveCalories.Input(profile, date,
                (0..20).map { WeightEntry(day(it-7*week), profile.weightKg) },
                (1..14).map { DayIntake(day(it-7*week), 1800) }, state, null)
            val d = AdaptiveCalories.evaluate(i)
            val m = DailyTargets.forToday(profile, d, 0, null)
            println("NC11 week=$week mode=${d.mode} floor=${DailyTargets.floorKcal(profile)} $m sum=${sum(m)}")
            assertTrue(m.kcal >= DailyTargets.floorKcal(profile))
            state = d.newState ?: state
        }
    }
}
