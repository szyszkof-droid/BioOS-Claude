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

class InMemoryCheckInDataSource : CheckInDataSource {
    var protein: Map<String, Int> = emptyMap()
    val reports = linkedMapOf<String, StoredReport>()
    var failOnSave: Exception? = null
    var saveDelayMs = 0L
    private var nextId = 1L

    override suspend fun proteinPerDay(fromDayKey: String) = protein.filterKeys { it >= fromDayKey }
    override suspend fun getReport(weekKey: String) = reports[weekKey]
    override suspend fun saveReport(report: StoredReport): StoredReport {
        if (saveDelayMs > 0) delay(saveDelayMs)
        failOnSave?.let { throw it }
        val withId = if (report.id != 0L) report else report.copy(id = nextId++)
        reports[report.weekKey] = withId
        return withId
    }
    override suspend fun updateDecisions(id: Long, decisions: List<ChangeDecision>) {
        val e = reports.values.first { it.id == id }
        reports[e.weekKey] = e.copy(decisions = decisions)
    }
    override suspend fun recentReports(limit: Int) = reports.values.sortedByDescending { it.weekKey }.take(limit)
}

/** Pełny przepływ Tygodniowej Korekty na prawdziwych usługach (dane w pamięci): dane → raport → decyzja → wykonanie istniejącym mechanizmem. */
class CheckInServiceTest {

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

    @Test fun `bez profilu - jawny blad, nic nie zapisane`() = runBlocking {
        build(withProfile = false); start()
        val r = service.generate()
        assertTrue("wynik: $r", r is CheckInService.GenerateOutcome.Failed)
        assertTrue(ds.reports.isEmpty())
    }

    @Test fun `za malo danych - raport z werdyktem za malo danych, zapisany i widoczny jako biezacy`() = runBlocking {
        build(); start()
        val r = service.generate()
        assertTrue("wynik: $r", r is CheckInService.GenerateOutcome.Created)
        val stored = (r as CheckInService.GenerateOutcome.Created).report
        assertEquals(VerdictKind.INSUFFICIENT_DATA, stored.report.verdictKind)
        assertEquals(WeekKeys.of(today()), stored.weekKey)
        assertEquals(stored, service.current.value)
        assertTrue(stored.decisions.isEmpty())
    }

    @Test fun `jeden raport na tydzien - drugie wywolanie nie nadpisuje, force przelicza, po decyzji juz nie`() = runBlocking {
        build(); start(); withPlan()
        massTooFast()
        val first = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val again = service.generate()
        assertTrue(again is CheckInService.GenerateOutcome.Existing)
        assertEquals(first.id, (again as CheckInService.GenerateOutcome.Existing).report.id)

        assertNull(first.sleepHours) // brak wpisów snu → reguła HRV+sen nieaktywna
        listOf(0, -1, -2).forEach { morning(it, sleep = 7.0) } // użytkownik dopisał sen na ekranie Dziś
        val forced = service.generate(force = true)
        assertTrue(forced is CheckInService.GenerateOutcome.Created)
        assertEquals(first.id, (forced as CheckInService.GenerateOutcome.Created).report.id) // ten sam wiersz tygodnia, nie duplikat
        assertEquals(7.0, forced.report.sleepHours!!, 1e-6) // średnia z wpisów porannych (to samo źródło co ekran Dziś)
        assertEquals(1, ds.reports.size)

        service.decide(first.weekKey, 0, accept = false)
        val locked = service.generate(force = true)
        assertTrue(locked is CheckInService.GenerateOutcome.Existing)
        assertTrue((locked as CheckInService.GenerateOutcome.Existing).reason.contains("decyzje"))
    }

    @Test fun `mniej niz 3 wpisy snu - sen nieznany, a HRV bez snu nie uruchamia deloadu tylko radzi dopisac sen`() = runBlocking {
        build(); withPlan0()
        seedWeights(82.0, 81.4, 81.0)
        measure(-14, 84.0, biceps = 35.0); measure(0, 85.2, biceps = 35.5)
        listOf(-15 to 52.0, -17 to 52.0, -8 to 48.0, -10 to 48.0, 0 to 45.0, -2 to 45.0).forEach { (o, v) -> morning(o, rmssd = v) }
        morning(-1, sleep = 5.0); morning(-3, sleep = 5.0) // tylko 2 wpisy snu
        proteinGood(); trainedThisWeek(3)
        start()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertNull(stored.sleepHours)
        assertTrue(stored.report.verdictKind != VerdictKind.DELOAD)
        assertTrue(stored.report.advice.joinToString(), stored.report.advice.any { "brak danych o śnie" in it })
    }

    // ---------- masa, reguła 2: pełny przepływ ----------

    @Test fun `regula 2 - zmiana kalorii jest przyjeta i wykonana przez naddatek silnika kalorii`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(VerdictKind.CHANGES, stored.report.verdictKind)
        val change = stored.report.changes.single() as Change.KcalOffset
        assertEquals(-150, change.deltaKcal)
        assertEquals(150, change.newOffsetKcal) // tryb wzoru: korekta dla masy +300 → +150
        assertNull(override)

        val before = calories.refresh()!!
        val out = service.decide(stored.weekKey, 0, accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Applied)
        assertEquals(150, override) // JEDNO źródło: nadpisanie naddatku, które czyta silnik kalorii
        assertEquals(DecisionStatus.ACCEPTED, service.current.value!!.decisions.single().status)
        assertEquals(DecisionStatus.ACCEPTED, ds.reports.values.single().decisions.single().status) // zapisane w bazie
        val after = calories.decision.value!!
        assertTrue(after.explanation.joinToString(), before.maintenanceKcal == after.maintenanceKcal)
    }

    @Test fun `odrzucenie zmiany nic nie zmienia, ale decyzja jest zapisana`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(CheckInService.DecideOutcome.Rejected, service.decide(stored.weekKey, 0, accept = false))
        assertNull(override)
        assertEquals(DecisionStatus.REJECTED, ds.reports.values.single().decisions.single().status)
    }

    @Test fun `ta sama zmiana nie moze byc rozpatrzona dwa razy, a bledny indeks lub tydzien daja jawny blad`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        service.decide(stored.weekKey, 0, accept = true)
        val twice = service.decide(stored.weekKey, 0, accept = true)
        assertTrue("wynik: $twice", twice is CheckInService.DecideOutcome.Failed)
        assertTrue((twice as CheckInService.DecideOutcome.Failed).message.contains("już rozpatrzona"))
        assertTrue(service.decide(stored.weekKey, 5, true) is CheckInService.DecideOutcome.Failed)
        assertTrue(service.decide("1999-01-04", 0, true) is CheckInService.DecideOutcome.Failed)
    }

    @Test fun `kalorie zmieniane niedawno - raport odklada zmiane kcal i nie wykonuje jej`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        calSource.state = com.bioos.domain.nutrition.CalorieTargetState(2900, day(-3), Goal.MASS, 2700)
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertTrue(stored.report.changes.isEmpty())
        assertTrue(stored.report.deferred.joinToString(), stored.report.deferred.any { "7 dni" in it.reason })
    }

    // ---------- adaptacyjny silnik kalorii w dniu check-inu (brak wzajemnej blokady) ----------

    /** Waga codziennie przez 21 dni (komplet danych dla adaptacyjnego TDEE): przyrost [perWeek] kg/tydz., [nowKg] dziś. */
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

    @Test fun `aktywny adaptacyjny silnik w dniu check-inu nie blokuje zmiany kcal - raport ja proponuje, a akceptacja tego samego dnia od razu zmienia cel`() = runBlocking {
        build(); start(); withPlan(); adaptiveMassTooFast()
        val before = engineChangedTargetToday()
        val saves = calSource.saves

        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(saves, calSource.saves) // generowanie raportu nie zapisuje stanu kalorii (podgląd)
        val change = stored.report.changes.filterIsInstance<Change.KcalOffset>().single()
        assertEquals(2, change.rule); assertEquals(125, change.newOffsetKcal) // adaptacyjnie: naddatek z tempa +275 → +125
        assertTrue(stored.report.deferred.joinToString(), stored.report.deferred.none { "7 dni" in it.reason })

        val out = service.decide(stored.weekKey, stored.report.changes.indexOf(change), accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Applied)
        assertEquals(125, override)
        val state = calSource.state!!
        assertEquals(today(), state.changedOnDayKey)
        assertEquals(before.targetKcal!! - 150, state.targetKcal) // ten sam TDEE, naddatek −150 kcal
        assertEquals(state.targetKcal, calories.decision.value!!.targetKcal)
        assertTrue(calories.decision.value!!.explanation.joinToString(), calories.decision.value!!.explanation.any { "+125 kcal" in it })
    }

    @Test fun `aktywny adaptacyjny silnik w dniu check-inu nie blokuje akceptacji zmiany kcal nastepnego dnia`() = runBlocking {
        build(); start(); withPlan(); adaptiveMassTooFast()
        val before = engineChangedTargetToday()
        val reportDay = today()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val change = stored.report.changes.filterIsInstance<Change.KcalOffset>().single()

        nowMs += dayMs // akceptacja dzień po wygenerowaniu raportu: cel zmieniono wczoraj, w dniu raportu
        assertFalse(calories.kcalChangeAllowed())
        val out = service.decide(stored.weekKey, stored.report.changes.indexOf(change), accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Applied)
        assertEquals(125, override)
        val state = calSource.state!!
        assertEquals(today(), state.changedOnDayKey)
        assertTrue(reportDay != state.changedOnDayKey)
        assertTrue("przed ${before.targetKcal}, po ${state.targetKcal}", state.targetKcal < before.targetKcal!!)
        assertEquals(DecisionStatus.ACCEPTED, ds.reports.values.single().decisions[stored.report.changes.indexOf(change)].status)
    }

    @Test fun `po zaakceptowanej zmianie kcal z raportu kolejna zmiana kcal w ciagu 7 dni jest odlozona, nawet gdy silnik zmienil cel dzis`() = runBlocking {
        build(); start(); withPlan(); adaptiveMassTooFast()
        engineChangedTargetToday()
        val first = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = first.report.changes.indexOfFirst { it is Change.KcalOffset }
        assertTrue(service.decide(first.weekKey, idx, accept = true) is CheckInService.DecideOutcome.Applied)

        nowMs += 5 * dayMs // piątek następnego tygodnia: nowy raport, ale zaakceptowana zmiana kcal była 5 dni temu
        adaptiveMassTooFast() // te same sygnały względem nowego dnia (reguła 2 nadal proponuje obniżkę)
        calSource.state = calSource.state!!.copy(changedOnDayKey = today()) // silnik zmienił cel dziś
        val second = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertTrue(second.weekKey != first.weekKey)
        assertTrue(second.report.changes.joinToString { it.text }, second.report.changes.none { it is Change.KcalOffset })
        assertTrue(second.report.deferred.joinToString(), second.report.deferred.any { "7 dni" in it.reason })
    }

    // ---------- B03: zmiana celu żywieniowego unieważnia stary raport ----------

    private suspend fun switchGoalToCut() {
        val profile = (profiles.state.value as ProfileState.Ready).profile
        assertEquals(ProfileRepository.SaveResult.Saved, profiles.save(profile.copy(goal = Goal.CUT, paceKgPerWeek = 0.5f, targetWeightKg = 70f)))
        assertEquals(Goal.CUT, (profiles.state.value as ProfileState.Ready).profile.goal)
    }

    @Test fun `B03 - stary raport MASS po zmianie celu na CUT nie zmienia kalorii, a ponowne generowanie tworzy raport CUT`() = runBlocking {
        build(); start(); withPlan(); adaptiveMassTooFast()
        engineChangedTargetToday()
        val mass = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(Goal.MASS, mass.report.goal)
        val idx = mass.report.changes.indexOfFirst { it is Change.KcalOffset }
        assertEquals(125, (mass.report.changes[idx] as Change.KcalOffset).newOffsetKcal)

        switchGoalToCut()
        val cutDecision = calories.refresh()!! // kalorie odświeżone po zmianie celu (jak w aplikacji po zapisie profilu)
        val stateBefore = calSource.state
        val savesBefore = calSource.saves

        val out = service.decide(mass.weekKey, idx, accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Failed)
        val msg = (out as CheckInService.DecideOutcome.Failed).message
        assertTrue(msg, "Masa → Redukcja" in msg && "nowy raport" in msg)
        assertNull(override) // naddatek +125 dla masy NIE trafił do celu redukcji
        assertEquals(stateBefore, calSource.state)
        assertEquals(savesBefore, calSource.saves)
        assertEquals(cutDecision.targetKcal, calories.decision.value!!.targetKcal)
        assertEquals(DecisionStatus.PENDING, ds.reports.getValue(mass.weekKey).decisions[idx].status)

        val cut = service.generate() // bez wymuszenia: raport dla innego celu jest nieaktualny
        assertTrue("wynik: $cut", cut is CheckInService.GenerateOutcome.Created)
        val fresh = (cut as CheckInService.GenerateOutcome.Created).report
        assertEquals(Goal.CUT, fresh.report.goal)
        assertEquals(mass.weekKey, fresh.weekKey)
        assertEquals(1, ds.reports.size) // jeden raport na tydzień: stary zastąpiony
        assertEquals(fresh, service.current.value)
    }

    @Test fun `B03 - po zmianie celu nowy raport powstaje mimo decyzji w starym, a bez zmiany celu nadal nie`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val mass = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(CheckInService.DecideOutcome.Rejected, service.decide(mass.weekKey, 0, accept = false))
        assertTrue(service.generate(force = true) is CheckInService.GenerateOutcome.Existing) // ten sam cel: decyzje blokują przeliczenie

        switchGoalToCut()
        val cut = service.generate(force = true)
        assertTrue("wynik: $cut", cut is CheckInService.GenerateOutcome.Created)
        assertEquals(Goal.CUT, (cut as CheckInService.GenerateOutcome.Created).report.report.goal)
        assertTrue(cut.report.decisions.none { it.status != DecisionStatus.PENDING })
    }

    // ---------- B04: 7 dni między zmianami kcal z raportu — także w trybie wzoru, liczone od dnia akceptacji ----------

    /** Oczekująca kopia [source] jako raport bieżącego tygodnia (np. policzona, zanim przyjęto poprzednią zmianę). */
    private fun pendingCopyThisWeek(source: StoredReport, id: Long): String {
        val week = WeekKeys.of(today())
        ds.reports[week] = StoredReport(id, week, today(), nowMs, null, source.report, source.report.changes.map { ChangeDecision() })
        return week
    }

    @Test fun `B04 - tryb wzoru - zmiana kcal przyjeta w niedziele blokuje kolejna w poniedzialek`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val sunday = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = sunday.report.changes.indexOfFirst { it is Change.KcalOffset }
        assertTrue(service.decide(sunday.weekKey, idx, accept = true) is CheckInService.DecideOutcome.Applied)
        assertEquals(150, override)
        assertNull(calSource.state) // tryb wzoru: brak stanu adaptacyjnego, więc zasada silnika („raz na 7 dni”) niczego nie blokuje
        assertEquals(today(), ds.reports.getValue(sunday.weekKey).decisions[idx].decidedOnDayKey)

        nowMs += dayMs // poniedziałek, nowy tydzień
        assertTrue(calories.kcalChangeAllowed())
        val week = pendingCopyThisWeek(sunday, id = 99)
        val out = service.decide(week, idx, accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Failed)
        assertTrue((out as CheckInService.DecideOutcome.Failed).message, "7 dni" in out.message)
        assertEquals(150, override)
        assertEquals(DecisionStatus.PENDING, ds.reports.getValue(week).decisions[idx].status)

        massTooFast() // te same sygnały względem poniedziałku: nowy raport odkłada zmianę kcal
        val monday = (service.generate(force = true) as CheckInService.GenerateOutcome.Created).report
        assertTrue(monday.report.changes.joinToString { it.text }, monday.report.changes.none { it is Change.KcalOffset })
        assertTrue(monday.report.deferred.joinToString(), monday.report.deferred.any { "7 dni" in it.reason })
    }

    @Test fun `B04 - odroczona akceptacja - raport z dnia 0 przyjety w dniu 5 blokuje zmiane kcal w dniu 8, a w dniu 12 juz nie`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val day0 = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = day0.report.changes.indexOfFirst { it is Change.KcalOffset }

        nowMs += 5 * dayMs
        assertTrue(service.decide(day0.weekKey, idx, accept = true) is CheckInService.DecideOutcome.Applied)
        val accepted = ds.reports.getValue(day0.weekKey).decisions[idx]
        assertEquals(today(), accepted.decidedOnDayKey)
        assertEquals(5L, DayKeys.daysBetween(day0.dayKey, accepted.decidedOnDayKey!!))

        nowMs += 3 * dayMs // dzień 8: od raportu minęło 8 dni, ale od akceptacji dopiero 3
        val blocked = service.decide(pendingCopyThisWeek(day0, id = 99), idx, accept = true)
        assertTrue("wynik: $blocked", blocked is CheckInService.DecideOutcome.Failed)
        assertTrue((blocked as CheckInService.DecideOutcome.Failed).message, "7 dni" in blocked.message)

        nowMs += 4 * dayMs // dzień 12: 7 dni od akceptacji
        val allowed = service.decide(pendingCopyThisWeek(day0, id = 100), idx, accept = true)
        assertTrue("wynik: $allowed", allowed is CheckInService.DecideOutcome.Applied)
    }

    // ---------- adherence białka na masie: 1,6 g/kg ----------

    @Test fun `adherence bialka na masie - prog 80 procent celu 2,0 g na kg, czyli 1,6 g na kg`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val profile = (profiles.state.value as ProfileState.Ready).profile
        val target = com.bioos.domain.nutrition.DailyTargets.forToday(profile, calories.preview(), 0, override).proteinG
        assertEquals((profile.weightKg * 2.0f).roundToInt(), target)
        val minG = ceil(target * 0.80).toInt()
        assertEquals(1.6, minG / profile.weightKg.toDouble(), 0.02)
        assertTrue(minG < target * 0.9) // wcześniejszy próg 90% blokowałby ten dzień

        ds.protein = (1..7).associate { day(-it) to minG - 1 } // tuż poniżej 1,6 g/kg: dieta nie jest trzymana
        val below = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertTrue(below.report.changes.none { it is Change.KcalOffset })
        assertTrue(below.report.deferred.joinToString(), below.report.deferred.any { "adherence diety" in it.reason })

        ds.protein = (1..7).associate { day(-it) to minG } // dokładnie 1,6 g/kg każdego dnia: adherence 7 z 7
        val atLimit = (service.generate(force = true) as CheckInService.GenerateOutcome.Created).report
        assertEquals(2, atLimit.report.changes.filterIsInstance<Change.KcalOffset>().single().rule)
    }

    // ---------- objętość ----------

    @Test fun `regula 5 - przyjecie dodaje serie bicepsa istniejacym planerem objetosci i ustawia biceps na poczatku sesji`() = runBlocking {
        build(); start(); withPlan()
        seedWeights(82.0, 81.8, 81.6) // waga w normie (+0,2)... idealna masa: 0,2 < 0,25, więc brak R1
        measure(-28, 84.0, biceps = 35.0, chest = 100.0); measure(-14, 84.0, biceps = 35.0, chest = 100.5); measure(0, 84.2, biceps = 35.1, chest = 101.2)
        proteinGood(); trainedThisWeek(3)
        start()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val v = stored.report.changes.filterIsInstance<Change.Volume>().single { it.rule == 5 }
        assertEquals(MuscleGroup.BICEPS, v.group)

        val idx = stored.report.changes.indexOf(v)
        val out = service.decide(stored.weekKey, idx, accept = true)
        assertTrue("wynik: $out", out is CheckInService.DecideOutcome.Applied)
        val adj = training.adjustments.value.single()
        assertEquals(MuscleGroup.BICEPS, adj.group); assertEquals(v.extraSets, adj.extraSets); assertTrue(adj.moveFirst)
        // trening dnia: biceps na początku i więcej serii
        val workout = training.workoutFor(0)
        assertEquals(MuscleGroup.BICEPS, workout.first().group)
    }

    @Test fun `blad wykonania zmiany - decyzja zostaje oczekujaca, jawny komunikat, ponowna proba dziala`() = runBlocking {
        build(); start(); withPlan()
        seedWeights(82.0, 81.8, 81.6)
        measure(-28, 84.0, biceps = 35.0, chest = 100.0); measure(-14, 84.0, biceps = 35.0, chest = 100.5); measure(0, 84.2, biceps = 35.1, chest = 101.2)
        proteinGood(); trainedThisWeek(3)
        start()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = stored.report.changes.indexOfFirst { it is Change.Volume }

        trainingStore.failOnAdjustment = IllegalStateException("dysk pelny")
        val failed = service.decide(stored.weekKey, idx, accept = true)
        assertTrue("wynik: $failed", failed is CheckInService.DecideOutcome.Failed)
        assertEquals(DecisionStatus.PENDING, ds.reports.values.single().decisions[idx].status)
        assertTrue(training.adjustments.value.isEmpty())

        trainingStore.failOnAdjustment = null
        assertTrue(service.decide(stored.weekKey, idx, accept = true) is CheckInService.DecideOutcome.Applied)
    }

    // ---------- deload (bezpieczeństwo) ----------

    @Test fun `HRV spada i sen ponizej 6 h - raport proponuje deload, przyjecie rozpoczyna tydzien deload w bloku`() = runBlocking {
        build(); start(); withPlan()
        seedWeights(82.0, 81.4, 81.0)
        measure(-14, 84.0); measure(-7, 84.2); measure(0, 85.0)
        // HRV tygodniowo: 52 → 48 → 45 ms (min. 2 pomiary w tygodniu), sen 5,5 h z 3 wpisów — z ekranu Dziś
        listOf(-15 to 52.0, -17 to 52.0, -8 to 48.0, -10 to 48.0, 0 to 45.0, -2 to 45.0).forEach { (o, v) -> morning(o, rmssd = v) }
        listOf(0, -1, -3).forEach { morning(it, rmssd = readinessDs.morning[day(it)]?.rmssdMs, sleep = 5.5) }
        proteinGood(); trainedThisWeek(3)
        start()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertEquals(5.5, stored.sleepHours!!, 1e-6)
        assertEquals(VerdictKind.DELOAD, stored.report.verdictKind)
        assertTrue(stored.report.changes.single() is Change.Deload)

        training.refreshBlock()
        assertFalse(training.week.value!!.isDeload)
        assertTrue(service.decide(stored.weekKey, 0, accept = true) is CheckInService.DecideOutcome.Applied)
        assertTrue(training.week.value!!.isDeload)
        assertEquals(today(), trainingStore.block!!.deloadStartDayKey)
    }


    // ---------- adherence ----------

    @Test fun `brak logowania bialka - adherence diety nieznana, zmiana kcal nie jest proponowana`() = runBlocking {
        build(); start(); withPlan()
        seedWeights(82.0, 81.4, 81.0)
        measure(-14, 84.0, biceps = 35.0); measure(0, 85.2, biceps = 35.5)
        start()
        trainedThisWeek(3) // dieta: ds.protein puste → 0 z 7 dni
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertTrue(stored.report.changes.none { it is Change.KcalOffset })
        assertTrue(stored.report.deferred.joinToString(), stored.report.deferred.any { "adherence diety" in it.reason })
        assertEquals(VerdictKind.ADHERENCE_FIRST, stored.report.verdictKind)
    }

    @Test fun `redukcja - regula 7 przez serwis - podniesienie kalorii o 150 po przyjeciu zapisuje nowy deficyt`() = runBlocking {
        build(goal = Goal.CUT); start(); withPlan()
        seedWeights(80.2, 81.0, 81.5) // −0,8 kg/tydz.
        measure(-14, 84.0, biceps = 36.0); measure(0, 82.8, biceps = 35.2)
        proteinGood(); trainedThisWeek(3)
        ds.protein = ds.protein.mapValues { 220 } // cel białka na redukcji jest wyższy niż na masie
        start()
        val stored = (service.generate() as CheckInService.GenerateOutcome.Created).report
        assertTrue("raport: ${stored.report}", stored.report.changes.isNotEmpty())
        val change = stored.report.changes.filterIsInstance<Change.KcalOffset>().single()
        assertEquals(7, change.rule)
        assertEquals(-250, change.newOffsetKcal) // wzór: −400 + 150
        service.decide(stored.weekKey, stored.report.changes.indexOf(change), accept = true)
        assertEquals(-250, override)
    }

    @Test fun `zapis raportu nie jest anulowany po wyjsciu z ekranu`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        ds.saveDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { service.generate() }
        delay(60)
        job.cancelAndJoin()
        withTimeout(2_000) { service.current.first { it != null } }
        assertEquals(1, ds.reports.size)
    }

    @Test fun `blad zapisu raportu - Failed z komunikatem, bez raportu, kolejna proba dziala`() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        ds.failOnSave = IllegalStateException("blad bazy")
        val r = service.generate()
        assertTrue("wynik: $r", r is CheckInService.GenerateOutcome.Failed)
        assertTrue((r as CheckInService.GenerateOutcome.Failed).message.contains("blad bazy"))
        assertNull(service.current.value)
        ds.failOnSave = null
        assertNotNull((service.generate() as? CheckInService.GenerateOutcome.Created)?.report)
    }
}
