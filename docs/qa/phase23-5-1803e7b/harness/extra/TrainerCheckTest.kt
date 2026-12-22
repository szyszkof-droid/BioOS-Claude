package com.bioos.data.checkin

import com.bioos.data.body.BodyRepository
import com.bioos.data.body.InMemoryBodyDataSource
import com.bioos.data.body.PhotoStorage
import com.bioos.data.db.WeightEntryEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.FakeCalorieDataSource
import com.bioos.data.profile.InMemoryProfileDataSource
import com.bioos.data.profile.ProfileMapper
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.data.readiness.InMemoryReadinessDataSource
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.readiness.MorningRecord
import com.bioos.data.strength.InMemoryTrainingDataSource
import com.bioos.data.strength.PlanState
import com.bioos.data.strength.TrainingService
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.checkin.Change
import com.bioos.domain.checkin.ChangeDecision
import com.bioos.domain.checkin.DecisionStatus
import com.bioos.domain.checkin.StoredReport
import com.bioos.domain.checkin.VerdictKind
import com.bioos.domain.checkin.WeekKeys
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.SetRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.ceil
import kotlin.math.roundToInt

class TrainerCheckTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dayMs = 24L * 3600 * 1000
    private var nowMs = at(2026, 3, 22) // niedziela
    private var override: Int? = null

    private lateinit var profileStore: InMemoryProfileDataSource
    private lateinit var profiles: ProfileRepository
    private lateinit var trainingStore: InMemoryTrainingDataSource
    private lateinit var training: TrainingService
    private lateinit var bodySource: InMemoryBodyDataSource
    private lateinit var body: BodyRepository
    private lateinit var calSource: FakeCalorieDataSource
    private lateinit var calories: CalorieTargetService
    private lateinit var ds: InMemoryCheckInDataSource
    private lateinit var readinessDs: InMemoryReadinessDataSource
    private lateinit var readiness: ReadinessRepository
    private lateinit var service: CheckInService

    private fun at(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 9, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun today() = DayKeys.of(nowMs)
    private fun day(offset: Int) = DayKeys.plusDays(today(), offset.toLong())

    private fun build(goal: Goal = Goal.MASS, withProfile: Boolean = true) {
        profileStore = InMemoryProfileDataSource()
        if (withProfile) profileStore.profile = ProfileMapper.toEntity(
            validProfile().copy(goal = goal, paceKgPerWeek = if (goal == Goal.CUT) 0.5f else 0.25f, targetWeightKg = if (goal == Goal.CUT) 70f else 88f), 1, 1, 1
        )
        seedWeights(0.0, 0.0, 0.0) // puste, nadpisywane przez scenariusze
        profileStore.weights.clear()
        trainingStore = InMemoryTrainingDataSource()
        bodySource = InMemoryBodyDataSource()
        calSource = FakeCalorieDataSource()
        ds = InMemoryCheckInDataSource()
        readinessDs = InMemoryReadinessDataSource()
    }

    /** Uruchamia usługi po zasianiu danych (repozytoria wczytują stan przy starcie). */
    private suspend fun start() {
        profiles = ProfileRepository(profileStore, scope, clock = { nowMs })
        training = TrainingService(trainingStore, profiles, scope, clock = { nowMs })
        body = BodyRepository(bodySource, profiles, PhotoStorage(tmp.root), scope, clock = { nowMs })
        calories = CalorieTargetService(calSource, profiles, { override }, clock = { nowMs })
        readiness = ReadinessRepository(readinessDs, scope, clock = { nowMs })
        service = CheckInService(ds, profiles, body, training, calories, readiness, { override }, { override = it }, scope, clock = { nowMs })
        withTimeout(5_000) { profiles.state.first { it is ProfileState.Ready || it is ProfileState.Missing } }
        withTimeout(5_000) { training.plan.first { it !is PlanState.Loading } }
        delay(100) // wczytanie pomiarów i raportów
    }

    /** Średnie wagi z 3 tygodni (po 3 wpisy): bieżący, poprzedni, wcześniejszy. */
    private fun seedWeights(w0: Double, w1: Double, w2: Double) {
        listOf(0, 2, 4).forEach { put(it, w0) }; listOf(7, 9, 11).forEach { put(it, w1) }; listOf(14, 16, 18).forEach { put(it, w2) }
    }
    private fun put(daysAgo: Int, kg: Double) { profileStore.weights[day(-daysAgo)] = WeightEntryEntity(day(-daysAgo), kg.toFloat(), nowMs) }

    private fun measure(offset: Int, waist: Double, biceps: Double? = null, chest: Double? = null) {
        val readings = buildMap {
            put(Site.WAIST, Reading(waist, waist))
            biceps?.let { put(Site.BICEPS, Reading(it, it)) }
            chest?.let { put(Site.CHEST, Reading(it, it)) }
        }
        bodySource.rows[day(offset)] = BodyMeasurement(day(offset), nowMs + offset * dayMs, readings)
    }

    /** Poranny zapis (HRV i/lub sen) — to samo źródło, które czyta ekran Dziś. */
    private fun morning(offset: Int, rmssd: Double? = null, sleep: Double? = null) {
        readinessDs.morning[day(offset)] = MorningRecord(day(offset), nowMs + offset * dayMs, rmssd, null, null, sleep, null)
    }

    private fun trainedThisWeek(sessions: Int) {
        (1..sessions).forEach { s -> trainingStore.records += SetRecord("bench_bb", 100L + s, nowMs - s * dayMs, 60f, 8, 2) }
    }
    private fun proteinGood(days: Int = 6) { ds.protein = (1..days).associate { day(-it) to 150 } } // cel 160 g, 90% = 144

    /** Masa: waga +0,6 kg/tydz., talia +1,2 cm w 2 tygodnie, biceps +0,5 cm → reguła 2. */
    private suspend fun massTooFast() {
        seedWeights(82.0, 81.4, 81.0)
        measure(-14, 84.0, biceps = 35.0); measure(0, 85.2, biceps = 35.5)
        proteinGood(); trainedThisWeek(3)
        start() // repozytoria wczytują dane tylko przy starcie
    }

    private suspend fun withPlan() { assertTrue(training.generatePlan() is TrainingService.GenerateOutcome.Created) }

    /** Jak [withPlan], ale dla scenariuszy, które najpierw zasiewają dane: plan powstaje na osobnym starcie, potem dane i drugi start. */
    private suspend fun withPlan0() { start(); withPlan() }

    // =====================================================================================================

    private fun dailyWeights(nowKg: Double, perWeek: Double) { (0..20).forEach { put(it, nowKg - perWeek * it / 7.0) } }

    /** Reguła 2 na danych wystarczających dla trybu adaptacyjnego: waga +0,6 kg/tydz. codziennie, 14 dni jedzenia, talia +1,2 cm, biceps +0,5 cm. */
    private suspend fun adaptiveMassTooFast() {
        dailyWeights(82.0, 0.6)
        calSource.intake = (1..14).map { com.bioos.domain.nutrition.DayIntake(day(-it), 3200) }
        measure(-14, 84.0, biceps = 35.0); measure(0, 85.2, biceps = 35.5)
        proteinGood(); trainedThisWeek(3)
        start()
    }

    /** Silnik kalorii zmienił cel w dniu check-inu (np. przy otwarciu Diety) — warunek wstępny scenariuszy poniżej. */
    private suspend fun engineChangedTargetToday(): com.bioos.domain.nutrition.CalorieDecision {
        val d = calories.refresh()!!
        assertEquals(com.bioos.domain.nutrition.CalorieMode.ADAPTIVE, d.mode)
        assertEquals(today(), calSource.state!!.changedOnDayKey)
        assertFalse(calories.kcalChangeAllowed()) // zwykła zasada „raz na 7 dni” blokuje
        return d
    }

    // Fixtures from CheckInServiceTest. Real services with in-memory sources.
    private suspend fun setGoal(target: Goal) {
        val prev = (profiles.state.value as ProfileState.Ready).profile
        val next = when (target) {
            Goal.MASS -> prev.copy(goal = target, paceKgPerWeek = 0.25f, targetWeightKg = 88f)
            Goal.CUT -> prev.copy(goal = target, paceKgPerWeek = 0.5f, targetWeightKg = 70f)
            Goal.MAINTAIN -> prev.copy(goal = target, paceKgPerWeek = 0f, targetWeightKg = null)
        }
        val action = com.bioos.data.profile.SaveProfileAction(profiles) { override = null }
        val saved = action.run(com.bioos.domain.profile.ProfileDraft.fromProfile(next), prev)
        check(saved is com.bioos.data.profile.SaveProfileAction.Outcome.Saved && saved.goalChanged)
    }

    private suspend fun generate() = (service.generate() as CheckInService.GenerateOutcome.Created).report

    private suspend fun sundayToMonday(id: String, regenerateAfterSwitch: Boolean) {
        build()
        withPlan0()
        massTooFast()
        val sun = generate()
        val idx = sun.report.changes.indexOfFirst { it is Change.KcalOffset }
        val first = service.decide(sun.weekKey, idx, true)
        check(first is CheckInService.DecideOutcome.Applied && override == 150)
        val accepted = ds.reports.getValue(sun.weekKey).decisions[idx].decidedOnDayKey
        setGoal(Goal.CUT)
        if (regenerateAfterSwitch) check(generate().report.goal == Goal.CUT)
        val history = ds.reports.values.map { it.report.goal to it.decisions.count { d -> d.status == DecisionStatus.ACCEPTED } }
        setGoal(Goal.MASS)
        nowMs += dayMs
        massTooFast()
        val mon = generate()
        val idx2 = mon.report.changes.indexOfFirst { it is Change.KcalOffset }
        val second = if (idx2 >= 0) service.decide(mon.weekKey, idx2, true) else null
        println("$id first=$accepted regenerate=$regenerateAfterSwitch history=$history monday=${mon.dayKey} second=$second offset=$override")
        assertTrue("Kolejna akceptacja przed upływem 7 dni", idx2 < 0 && second == null)
    }

    @Test fun NC01_switchWithoutIntermediateReport() = runBlocking {
        sundayToMonday("NC01", false)
    }

    @Test fun NC02_switchWithIntermediateReport() = runBlocking {
        sundayToMonday("NC02", true)
    }

    @Test fun NC03_changedOffsetSinceReport() = runBlocking {
        build()
        withPlan0()
        massTooFast()
        val report = generate()
        val change = report.report.changes.filterIsInstance<Change.KcalOffset>().single()
        override = 50 // Same setting that Settings writes between generate and decide.
        val profile = (profiles.state.value as ProfileState.Ready).profile
        fun target() = com.bioos.domain.nutrition.DailyTargets.today(profile, 0, override).kcal
        val before = target()
        val result = service.decide(report.weekKey, report.report.changes.indexOf(change), true)
        println("NC03 expectedDelta=${change.deltaKcal} before=$before after=${target()} offset=$override result=$result")
        assertTrue("Raport obiecuje obniżkę, ale podnosi cel", target() <= before)
    }

    @Test fun NC04_heldCaloriesDuringProfileEdit() = runBlocking {
        build()
        withPlan0()
        massTooFast()
        val report = generate()
        val idx = report.report.changes.indexOfFirst { it is Change.KcalOffset }
        setGoal(Goal.MAINTAIN)
        val rejected = service.decide(report.weekKey, idx, true)
        val maintain = generate()
        val changes = maintain.report.changes.map { it.rule }
        println("NC04 reject=$rejected goal=${maintain.report.goal} rules=$changes offset=$override")
        assertTrue(rejected is CheckInService.DecideOutcome.Failed && maintain.report.goal == Goal.MAINTAIN && override == null)
    }

    @Test fun NC12_singleGoalSwitchAcrossWeek() = runBlocking {
        build()
        withPlan0()
        massTooFast()
        val sun = generate()
        val idx = sun.report.changes.indexOfFirst { it is Change.KcalOffset }
        val first = service.decide(sun.weekKey, idx, true)
        check(first is CheckInService.DecideOutcome.Applied && override == 150)
        setGoal(Goal.MAINTAIN)
        val immediately = generate()
        check(immediately.report.goal == Goal.MAINTAIN && override == null)
        check(immediately.report.changes.none { it is Change.KcalOffset })
        nowMs += dayMs
        val mon = generate() // identical saved measurements, no reseeding
        val idx2 = mon.report.changes.indexOfFirst { it is Change.KcalOffset }
        val second = if (idx2 >= 0) service.decide(mon.weekKey, idx2, true) else null
        println("NC12 first=${sun.dayKey} MASS +150 -> MAINTAIN deferred=${immediately.report.deferred} monday=${mon.dayKey} second=$second offset=$override")
        assertTrue("Kolejna akceptacja przed upływem 7 dni po jednej zmianie celu", idx2 < 0 && second == null)
    }
}
