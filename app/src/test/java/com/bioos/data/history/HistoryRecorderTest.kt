package com.bioos.data.history

import com.bioos.core.bus.StepSnapshot
import com.bioos.data.db.DailyGoalSnapshotEntity
import com.bioos.data.db.GoalResultEntity
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.StepDayEntity
import com.bioos.data.db.mergeStepDay
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Zbieranie danych pod Historię: migawka celu dnia, kroki dnia, wyniki zakończonych dni (na atrapie magazynu, z wirtualnym czasem). */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRecorderTest {
    private class FakeStore : HistoryStore {
        val snapshots = sortedMapOf<String, DailyGoalSnapshotEntity>()
        val steps = sortedMapOf<String, StepDayEntity>()
        val logs = mutableMapOf<String, List<NutritionLogEntity>>()
        val results = mutableMapOf<Pair<String, String>, GoalResultEntity>()
        var snapshotWrites = 0; var stepWrites = 0
        override suspend fun snapshot(dayKey: String) = snapshots[dayKey]
        override suspend fun putSnapshot(e: DailyGoalSnapshotEntity) { snapshotWrites++; snapshots[e.dayKey] = e }
        override suspend fun snapshotsBetween(from: String, toExclusive: String) = snapshots.values.filter { it.dayKey >= from && it.dayKey < toExclusive }
        override suspend fun upsertSteps(dayKey: String, steps: Int, goal: Int?, approximate: Boolean, nowMs: Long) { stepWrites++; this.steps[dayKey] = mergeStepDay(this.steps[dayKey], dayKey, steps, goal, approximate, nowMs) }
        override suspend fun stepDay(dayKey: String) = steps[dayKey]
        override suspend fun nutrition(dayKey: String) = logs[dayKey].orEmpty()
        override suspend fun putResults(rows: List<GoalResultEntity>) { rows.forEach { results[it.dayKey to it.goalType] = it } }
    }

    private val zone = ZoneId.systemDefault()
    private val start = java.time.LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private val dayMs = 24L * 3_600_000

    private class Rig(scope: TestScope, val store: FakeStore, startMs: Long, profile: Boolean = true) {
        var now = startMs
        val stepsFlow = MutableStateFlow(StepSnapshot())
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        val recorder = HistoryRecorder(
            scope, store, GoalResultsService(store),
            profile = { if (profile) validProfile() else null }, decision = { null }, userOverrideKcal = { null },
            stepsNow = { stepsFlow.value.stepsToday }, changes = changes, stepFlow = stepsFlow, nowMs = { now }
        )
    }

    private fun log(day: String, kcal: Int, p: Int = 150, f: Int = 70, c: Int = 250, confirmed: Boolean = true) =
        NutritionLogEntity(dayKey = day, timestampMs = 1, mealDescription = "x", calories = kcal, proteinG = p, fatG = f, carbsG = c, estimateSource = "DATABASE", estimateConfirmed = confirmed)

    @Test fun `na starcie powstaje migawka celu dnia z trybem i zrodlem`() = runTest {
        val store = FakeStore(); val r = Rig(this, store, start)
        r.recorder.start(); runCurrent()
        val snap = store.snapshots["2026-11-22"]!!
        assertTrue(snap.targetKcal > 0 && snap.proteinG > 0 && snap.fatG > 0 && snap.carbsG > 0)
        assertEquals("FORMULA", snap.mode); assertEquals("AUTO", snap.source); assertEquals(validProfile().goal.name, snap.goal)
        assertEquals(1, store.snapshots.size)
        r.recorder.stop()
    }

    @Test fun `bez profilu nic sie nie zapisuje`() = runTest {
        val store = FakeStore(); val r = Rig(this, store, start, profile = false)
        r.recorder.start(); runCurrent()
        assertTrue(store.snapshots.isEmpty())
        r.recorder.stop()
    }

    @Test fun `ta sama wartosc nie jest zapisywana drugi raz, zmiana dnia daje nowa migawke`() = runTest {
        val store = FakeStore(); val r = Rig(this, store, start)
        r.recorder.start(); runCurrent()
        val writes = store.snapshotWrites
        r.changes.tryEmit(Unit); runCurrent()
        assertEquals("bez zmiany celu brak zapisu", writes, store.snapshotWrites)
        r.now += dayMs; advanceTimeBy(60_001); runCurrent()
        assertEquals(setOf("2026-11-22", "2026-11-23"), store.snapshots.keys)
        r.recorder.stop()
    }

    @Test fun `kroki - zerowy odczyt nie tworzy wiersza, pierwszy dodatni jest zapisany od razu, potem co tik i bez cofania`() = runTest {
        val store = FakeStore(); val r = Rig(this, store, start)
        r.recorder.start(); runCurrent()
        assertTrue("brak wiersza = brak danych", store.steps.isEmpty())
        r.stepsFlow.value = StepSnapshot(stepsToday = 4000, approximate = true); runCurrent()
        assertEquals(StepDayEntity("2026-11-22", 4000, null, true, start), store.steps["2026-11-22"])
        r.stepsFlow.value = StepSnapshot(stepsToday = 4500, approximate = false); runCurrent()
        assertEquals("zapis dopiero w tiku", 4000, store.steps["2026-11-22"]!!.steps)
        advanceTimeBy(60_001); runCurrent()
        assertEquals(4500, store.steps["2026-11-22"]!!.steps); assertEquals(false, store.steps["2026-11-22"]!!.approximate)
        r.stepsFlow.value = StepSnapshot(stepsToday = 100); advanceTimeBy(60_001); runCurrent()
        assertEquals("niższa wartość nie cofa dnia", 4500, store.steps["2026-11-22"]!!.steps)
        r.recorder.stop()
    }

    @Test fun `zmiana dnia domyka kroki starego dnia i liczy wyniki wczorajszego dnia`() = runTest {
        val store = FakeStore(); val r = Rig(this, store, start)
        store.logs["2026-11-22"] = listOf(log("2026-11-22", 2000))
        r.recorder.start(); runCurrent()
        r.stepsFlow.value = StepSnapshot(stepsToday = 7000); runCurrent()
        r.stepsFlow.value = StepSnapshot(stepsToday = 9000); runCurrent()
        r.now += dayMs; advanceTimeBy(60_001); runCurrent()
        assertEquals("kroki starego dnia domknięte ostatnią wartością", 9000, store.steps["2026-11-22"]!!.steps)
        val kcal = store.results["2026-11-22" to "KCAL"]!!
        assertTrue(kcal.status in setOf("MET", "MISSED")); assertEquals("STEPS: brak celu kroków", "NO_DATA", store.results["2026-11-22" to "STEPS"]!!.status)
        assertNull("dzień bieżący nie ma jeszcze wyniku", store.results["2026-11-23" to "KCAL"])
        r.recorder.stop()
    }

    @Test fun `wyniki - dzien bez wpisow to brak danych, a nie zero`() = runTest {
        val store = FakeStore()
        store.snapshots["2026-11-20"] = DailyGoalSnapshotEntity("2026-11-20", 2800, 160, 80, 356, "ADAPTIVE", "MASS", "AUTO", 1)
        GoalResultsService(store).recompute("2026-11-23", 5)
        val rows = store.results.filterKeys { it.first == "2026-11-20" }.values
        assertEquals(5, rows.size)
        assertTrue(rows.filter { it.goalType != "STEPS" }.all { it.status == "NO_DATA" && it.actual == null && it.target != null })
    }

    @Test fun `wyniki - dzien z wpisami, niepotwierdzony szacunek i powtorne przeliczenie nie dubluje`() = runTest {
        val store = FakeStore()
        store.snapshots["2026-11-20"] = DailyGoalSnapshotEntity("2026-11-20", 2000, 150, 70, 250, "FORMULA", "MASS", "AUTO", 1)
        store.logs["2026-11-20"] = listOf(log("2026-11-20", 1500, confirmed = true), log("2026-11-20", 500, p = 0, f = 0, c = 0, confirmed = false))
        val svc = GoalResultsService(store)
        svc.recompute("2026-11-23", 5); svc.recompute("2026-11-23", 5)
        assertEquals(5, store.results.size)
        assertEquals("MET_WITH_NOTE", store.results["2026-11-20" to "KCAL"]!!.status)
        assertEquals(100, store.results["2026-11-20" to "KCAL"]!!.percent)
    }

    @Test fun `data dnia jest zgodna z kluczem dziennika`() = runTest {
        assertEquals("2026-11-22", DayKeys.of(start, zone))
    }
}
