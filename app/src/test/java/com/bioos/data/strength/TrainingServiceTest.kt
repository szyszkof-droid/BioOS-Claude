package com.bioos.data.strength

import com.bioos.data.profile.InMemoryProfileDataSource
import com.bioos.data.profile.ProfileMapper
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.PlanGenerator
import com.bioos.domain.strength.PlanInputs
import com.bioos.domain.strength.ProgressionKind
import com.bioos.domain.strength.SetRecord
import com.bioos.domain.strength.WeekPhase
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
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TrainingServiceTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var profileStore: InMemoryProfileDataSource
    private lateinit var store: InMemoryTrainingDataSource
    private lateinit var profiles: ProfileRepository
    private lateinit var service: TrainingService
    private var nowMs = at(2026, 3, 2)
    private val dayMs = 24L * 3600 * 1000

    private fun at(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Profil: 4 dni, priorytety siła 3 / strefa 2 = 1 / interwały 0 → 3 dni siłowe (Full Body), siłownia, średnio zaawansowany. */
    @Before
    fun setUp() {
        profileStore = InMemoryProfileDataSource()
        profileStore.profile = ProfileMapper.toEntity(validProfile(), 1, 1, 1)
        store = InMemoryTrainingDataSource()
        profiles = ProfileRepository(profileStore, scope, clock = { nowMs })
        service = TrainingService(store, profiles, scope, clock = { nowMs })
    }

    private suspend fun ready() { withTimeout(5_000) { profiles.state.first { it is ProfileState.Ready } }; awaitPlan() }
    private suspend fun awaitPlan() { withTimeout(5_000) { service.plan.first { it !is PlanState.Loading } } }
    private fun stored() = (service.plan.value as PlanState.Ready).stored

    @Test fun `bez klikniecia plan nie powstaje - stan None`() = runBlocking {
        ready()
        assertEquals(PlanState.None, service.plan.value)
        assertNull(store.stored)
    }

    @Test fun `generowanie tworzy plan zgodny z podzialem tygodnia i zapisuje go`() = runBlocking {
        ready()
        val out = service.generatePlan()
        assertTrue("wynik: $out", out is TrainingService.GenerateOutcome.Created)
        assertEquals(3, stored().plan.days.size) // 3 dni siłowe z WeeklySplitCalculator
        assertEquals(0, stored().nextDayIndex)
        assertNotNull(store.stored)
        assertEquals(PlanGenerator.signature(PlanInputs.from(validProfile())), stored().signature)
    }

    @Test fun `priorytet sily 0 - jawny blad zamiast cichego powrotu`() = runBlocking {
        profileStore.profile = ProfileMapper.toEntity(validProfile().copy(priorities = TrainingPriorities(0, 3, 2)), 1, 1, 1)
        val fresh = ProfileRepository(profileStore, scope, clock = { nowMs })
        withTimeout(5_000) { fresh.state.first { it is ProfileState.Ready } }
        val s = TrainingService(store, fresh, scope, clock = { nowMs })
        val out = s.generatePlan()
        assertTrue("wynik: $out", out is TrainingService.GenerateOutcome.Failed)
        assertTrue((out as TrainingService.GenerateOutcome.Failed).message.contains("min. 2 dni"))
        assertNull(store.stored)
    }

    @Test fun `wyjatek zapisu planu daje Failed, stary plan zostaje`() = runBlocking {
        ready()
        service.generatePlan()
        val before = store.stored
        store.failOnReplace = IllegalStateException("dysk pelny")
        val out = service.generatePlan()
        assertTrue("wynik: $out", out is TrainingService.GenerateOutcome.Failed)
        assertTrue((out as TrainingService.GenerateOutcome.Failed).message.contains("dysk pelny"))
        assertEquals(before, store.stored)
        store.failOnReplace = null
        assertTrue(service.generatePlan() is TrainingService.GenerateOutcome.Created) // blokada nie została zajęta
    }

    @Test fun `plan jest nieaktualny po zmianie ustawien profilu`() = runBlocking {
        ready()
        service.generatePlan()
        val p = (profiles.state.value as ProfileState.Ready).profile
        assertFalse(service.isStale(stored(), p))
        assertTrue(service.isStale(stored(), p.copy(injuries = "ból kolana")))
        assertTrue(service.isStale(stored(), p.copy(equipment = com.bioos.domain.profile.Equipment.HOME)))
        assertTrue(service.isStale(stored(), p.copy(trainingDays = 5, priorities = TrainingPriorities(3, 3, 3))))
    }

    @Test fun `zamiennik jednym tapnieciem zapisuje sie w planie`() = runBlocking {
        ready()
        service.generatePlan()
        val before = stored().plan.days[0].items[1].exerciseId
        val out = service.swapExercise(0, 1)
        assertTrue("wynik: $out", out is TrainingService.SwapOutcome.Swapped)
        assertTrue(stored().plan.days[0].items[1].exerciseId != before)
        assertEquals(stored().plan.days[0].items[1].exerciseId, store.stored!!.plan.days[0].items[1].exerciseId)
    }

    @Test fun `zatwierdzenie sprawdza wybrany zamiennik i aktualna pozycje planu`() = runBlocking {
        ready()
        service.generatePlan()
        val initial = stored().plan
        val current = initial.days.first().items.first().exerciseId
        val options = com.bioos.domain.strength.PlanEditor.alternatives(initial, 0, 0,
            com.bioos.domain.strength.PlanInputs.from((profiles.state.value as ProfileState.Ready).profile))
        val chosen = options.last().id
        assertTrue(service.swapExercise(0, 0, current, current) is TrainingService.SwapOutcome.NoAlternative)
        assertEquals(initial, stored().plan)
        assertTrue(service.swapExercise(0, 0, current, chosen) is TrainingService.SwapOutcome.Swapped)
        assertTrue(service.swapExercise(0, 0, current, chosen) is TrainingService.SwapOutcome.NoAlternative)
        assertEquals(chosen, store.stored!!.plan.days.first().items.first().exerciseId)
    }

    @Test fun `zamiennik bez planu lub dla blednej pozycji - jawny komunikat`() = runBlocking {
        ready()
        assertTrue(service.swapExercise(0, 0) is TrainingService.SwapOutcome.NoAlternative)
        service.generatePlan()
        assertTrue(service.swapExercise(9, 0) is TrainingService.SwapOutcome.NoAlternative)
    }

    @Test fun `rotacja dni - po zakonczeniu dnia nastepny, po ostatnim wraca do pierwszego, cudzy dzien nie przesuwa`() = runBlocking {
        ready()
        service.generatePlan()
        service.finishDay(1) // nie jest „następnym” — bez zmian
        assertEquals(0, stored().nextDayIndex)
        service.finishDay(0)
        assertEquals(1, stored().nextDayIndex)
        service.finishDay(1); service.finishDay(2)
        assertEquals(0, stored().nextDayIndex)
    }

    // ---------- blok treningowy i deload ----------

    @Test fun `pierwsze odswiezenie bloku zapisuje blok i daje tydzien 1 narastania`() = runBlocking {
        ready()
        val w = service.refreshBlock()!!
        assertEquals(WeekPhase.ACCUMULATION, w.phase)
        assertEquals(1, w.weekInBlock)
        assertEquals(DayKeys.of(nowMs), store.block!!.startDayKey)
        assertEquals(1, store.blockSaves)
        service.refreshBlock() // idempotentne
        assertEquals(1, store.blockSaves)
    }

    @Test fun `po zakonczeniu narastania nastepuje deload, potem nowy blok`() = runBlocking {
        ready()
        service.refreshBlock()
        nowMs += 35 * dayMs // średniozaawansowany: 5 tygodni narastania
        assertTrue(service.refreshBlock()!!.isDeload)
        nowMs += 7 * dayMs
        val after = service.refreshBlock()!!
        assertFalse(after.isDeload)
        assertEquals(1, after.weekInBlock)
    }

    private fun fatigued(key: String, base: Long): List<SetRecord> {
        fun s(daysAgo: Int, sid: Long, kg: Float, reps: Int, rir: Int) = (1..3).map { SetRecord(key, sid, nowMs - daysAgo * dayMs, kg, reps, rir) }
        return s(25, base + 1, 100f, 8, 3) + s(18, base + 2, 100f, 8, 3) + s(10, base + 3, 100f, 6, 1) + s(3, base + 4, 100f, 6, 1)
    }

    @Test fun `objawy przemeczenia w historii wymuszaja deload od 3 tygodnia bloku`() = runBlocking {
        ready()
        store.block = com.bioos.domain.strength.TrainingBlock(DayKeys.plusDays(DayKeys.of(nowMs), -15), 5, null) // tydzień 3
        store.records += fatigued("bench_bb", 0) + fatigued("squat_bb", 10) + fatigued("row_bb", 20)
        val w = service.refreshBlock()!!
        assertTrue(w.reason, w.isDeload)
        assertTrue(w.reason, "Automatyczny deload" in w.reason)
        assertEquals(DayKeys.of(nowMs), store.block!!.deloadStartDayKey)
    }

    // ---------- trening dnia z historią ----------

    @Test fun `trening dnia - rekomendacje z progresji i serie z objetosci tygodnia`() = runBlocking {
        ready()
        service.generatePlan()
        val benchId = stored().plan.days[0].items.first { it.exerciseId == "bench_bb" }.exerciseId
        store.records += listOf(
            SetRecord(ExerciseRef.fromKey(benchId).key, 7, nowMs - 3 * dayMs, 60f, 12, 2),
            SetRecord(ExerciseRef.fromKey(benchId).key, 7, nowMs - 3 * dayMs + 1000, 60f, 12, 2),
            SetRecord(ExerciseRef.fromKey(benchId).key, 7, nowMs - 3 * dayMs + 2000, 60f, 12, 2)
        )
        service.refreshBlock()
        val w = service.workoutFor(0)
        assertEquals(stored().plan.days[0].items.size, w.size)
        val bench = w.first { it.ref.id == "bench_bb" }
        assertEquals(ProgressionKind.ADD_LOAD, bench.decision.kind)
        assertEquals(62.5f, bench.decision.weightKg)
        assertTrue(bench.decision.reason, "RPE ≤ 8" in bench.decision.reason)
        assertTrue(w.all { it.sets >= 1 })
        assertTrue(w.filter { it.ref.id != "bench_bb" }.all { it.decision.kind == ProgressionKind.START })
    }

    @Test fun `trwajaca sesja nie wplywa na rekomendacje - ciezar nie skacze w trakcie treningu`() = runBlocking {
        ready()
        service.generatePlan()
        service.refreshBlock()
        val key = ExerciseRef.fromKey("bench_bb").key
        // poprzednia sesja (7): 60 × 8; trwająca sesja (9): trzy serie 60 × 12 przy RPE 7 (które po sesji dałyby +2,5 kg)
        store.records += listOf(SetRecord(key, 7, nowMs - 5 * dayMs, 60f, 8, 2), SetRecord(key, 7, nowMs - 5 * dayMs + 1, 60f, 8, 2))
        store.records += (1..3).map { SetRecord(key, 9, nowMs - 1000 + it, 60f, 12, 3) }

        val during = service.workoutFor(0, excludeSessionId = 9).first { it.ref.id == "bench_bb" }
        assertEquals(ProgressionKind.ADD_REPS, during.decision.kind)   // wg poprzedniej sesji: 8 → 9 powt.
        assertEquals(60f, during.decision.weightKg)
        assertEquals(9, during.decision.targetReps)

        val after = service.workoutFor(0).first { it.ref.id == "bench_bb" } // po zakończeniu sesji 9 liczy się jako ostatnia
        assertEquals(ProgressionKind.ADD_LOAD, after.decision.kind)
        assertEquals(62.5f, after.decision.weightKg)

        val rec = service.recommendationFor(ExerciseRef.fromKey("bench_bb"), excludeSessionId = 9)
        assertEquals(60f, rec.weightKg)
    }

    @Test fun `trening dnia bez planu lub z bledna pozycja - pusta lista`() = runBlocking {
        ready()
        assertTrue(service.workoutFor(0).isEmpty())
        service.generatePlan()
        assertTrue(service.workoutFor(42).isEmpty())
    }

    @Test fun `rekomendacja dla cwiczenia wlasnego i z katalogu poza planem`() = runBlocking {
        ready()
        service.refreshBlock()
        assertEquals(ProgressionKind.START, service.recommendationFor(ExerciseRef.fromName("Moje ćwiczenie")).kind)
        val d = service.recommendationFor(ExerciseRef.fromName("Wyciskanie sztangi leżąc"))
        assertEquals(40f, d.weightKg) // 0,5 × 80 kg
    }

    @Test fun `zapis planu nie jest anulowany po wyjsciu z ekranu`() = runBlocking {
        ready()
        store.writeDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { service.generatePlan() }
        delay(40)
        job.cancelAndJoin() // użytkownik opuszcza ekran w trakcie zapisu
        withTimeout(2_000) { service.plan.first { it is PlanState.Ready } }
        assertEquals(3, store.stored!!.plan.days.size)
    }
}
