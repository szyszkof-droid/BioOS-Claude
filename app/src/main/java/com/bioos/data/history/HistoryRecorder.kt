package com.bioos.data.history

import com.bioos.core.bus.StepSnapshot
import com.bioos.core.log.BioLog
import com.bioos.data.db.BioDao
import com.bioos.data.db.DailyGoalSnapshotEntity
import com.bioos.data.db.GoalResultEntity
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.StepDayEntity
import com.bioos.domain.history.DayNutrition
import com.bioos.domain.history.DaySteps
import com.bioos.domain.history.DayTargets
import com.bioos.domain.history.GoalEvaluator
import com.bioos.domain.history.GoalParams
import com.bioos.domain.nutrition.CalorieDecision
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.Estimates
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Dostęp do danych historii (Room w aplikacji, atrapa w testach). */
interface HistoryStore {
    suspend fun snapshot(dayKey: String): DailyGoalSnapshotEntity?
    suspend fun putSnapshot(e: DailyGoalSnapshotEntity)
    suspend fun snapshotsBetween(from: String, toExclusive: String): List<DailyGoalSnapshotEntity>
    suspend fun upsertSteps(dayKey: String, steps: Int, goal: Int?, approximate: Boolean, nowMs: Long)
    suspend fun stepDay(dayKey: String): StepDayEntity?
    suspend fun nutrition(dayKey: String): List<NutritionLogEntity>
    suspend fun putResults(rows: List<GoalResultEntity>)
}

class RoomHistoryStore(private val dao: BioDao) : HistoryStore {
    override suspend fun snapshot(dayKey: String) = dao.goalSnapshot(dayKey)
    override suspend fun putSnapshot(e: DailyGoalSnapshotEntity) = dao.putGoalSnapshot(e)
    override suspend fun snapshotsBetween(from: String, toExclusive: String) = dao.goalSnapshotsBetween(from, toExclusive)
    override suspend fun upsertSteps(dayKey: String, steps: Int, goal: Int?, approximate: Boolean, nowMs: Long) = dao.upsertStepDay(dayKey, steps, goal, approximate, nowMs)
    override suspend fun stepDay(dayKey: String) = dao.stepDay(dayKey)
    override suspend fun nutrition(dayKey: String) = dao.getNutritionForDay(dayKey)
    override suspend fun putResults(rows: List<GoalResultEntity>) = dao.putGoalResults(rows)
}

/** Przelicza wyniki celów dla ZAKOŃCZONYCH dni (od wczoraj wstecz, [lookbackDays] dni), dla których jest zapisana migawka celu. Idempotentne. */
class GoalResultsService(private val store: HistoryStore, private val params: GoalParams = GoalParams(), private val lookbackDays: Int = 60) {
    suspend fun recompute(todayKey: String, nowMs: Long): Int {
        val from = DayKeys.plusDays(todayKey, -lookbackDays.toLong())
        var written = 0
        for (snap in store.snapshotsBetween(from, todayKey)) {
            val logs = store.nutrition(snap.dayKey)
            val food = if (logs.isEmpty()) null else DayNutrition(
                kcal = logs.sumOf { it.calories }, proteinG = logs.sumOf { it.proteinG }, fatG = logs.sumOf { it.fatG }, carbsG = logs.sumOf { it.carbsG },
                entries = logs.size, hasUnconfirmedEstimates = logs.any { Estimates.needsConfirmation(it.estimateSource, it.estimateConfirmed) }
            )
            val steps = store.stepDay(snap.dayKey)?.let { DaySteps(it.steps, it.goal, it.approximate) }
            val outcomes = GoalEvaluator.evaluateDay(DayTargets(snap.targetKcal, snap.proteinG, snap.fatG, snap.carbsG), food, steps, params)
            store.putResults(outcomes.map { GoalResultEntity(snap.dayKey, it.type.name, it.target, it.actual, it.percent, it.status.name, it.note, nowMs) })
            written += outcomes.size
        }
        return written
    }
}

/**
 * Zbiera dane pod zakładkę Historia (UI i odznak jeszcze nie ma — wstecz tych danych nie odtworzymy):
 *  • migawka celu dnia (kcal, makro, tryb, źródło): przy zmianie profilu/decyzji/ustawień, przy zmianie dnia i na starcie; w obrębie dnia zostaje ostatnia wartość;
 *  • kroki dnia: zapis przy starcie, co [tickMs] (jeśli się zmieniły) i przy zmianie dnia; w obrębie dnia kroki tylko rosną; zero kroków nie jest zapisywane (brak wiersza = brak danych);
 *  • wyniki celów zakończonych dni: na starcie i przy zmianie dnia.
 */
class HistoryRecorder(
    private val scope: CoroutineScope,
    private val store: HistoryStore,
    private val results: GoalResultsService,
    private val profile: () -> UserProfile?,
    private val decision: () -> CalorieDecision?,
    private val userOverrideKcal: () -> Int?,
    private val stepsNow: () -> Int,
    private val changes: Flow<Unit>,
    private val stepFlow: Flow<StepSnapshot>,
    private val nowMs: () -> Long,
    private val tickMs: Long = 60_000L
) {
    private var lastSnapshot: DailyGoalSnapshotEntity? = null
    private var pendingSteps: Triple<String, Int, Boolean>? = null   // dzień, kroki, szacunek
    private var written: Triple<String, Int, Boolean>? = null
    private var currentDay = DayKeys.of(nowMs())

    private val jobs = mutableListOf<kotlinx.coroutines.Job>()

    /** Zatrzymuje zbieranie (testy; w aplikacji rejestrator żyje tyle co proces). */
    fun stop() { jobs.forEach { it.cancel() }; jobs.clear() }

    fun start() {
        jobs += scope.launch { runCatching { recordGoal(); results.recompute(DayKeys.of(nowMs()), nowMs()) }.onFailure { BioLog.e("Historia: start nieudany", it) } }
        jobs += scope.launch { changes.collect { runCatching { recordGoal() }.onFailure { e -> BioLog.e("Historia: zapis celu nieudany", e) } } }
        jobs += scope.launch {
            stepFlow.collect { s ->
                if (s.stepsToday <= 0) return@collect   // domyślny/zerowy odczyt = brak danych, nie zero kroków
                val first = pendingSteps == null && written == null
                pendingSteps = Triple(DayKeys.of(nowMs()), s.stepsToday, s.approximate)
                if (first) runCatching { flushSteps() }.onFailure { e -> BioLog.e("Historia: zapis kroków nieudany", e) }
            }
        }
        jobs += scope.launch {
            while (true) {
                delay(tickMs)
                runCatching { tick() }.onFailure { e -> BioLog.e("Historia: tik nieudany", e) }
            }
        }
    }

    /** Jedno „tyknięcie”: zmiana dnia (domknięcie kroków, nowa migawka, wyniki wczoraj) albo zwykły zapis zmian w ciągu dnia. */
    suspend fun tick() {
        val day = DayKeys.of(nowMs())
        flushSteps()
        if (day != currentDay) {
            currentDay = day
            pendingSteps = null; written = null
            lastSnapshot = null
            recordGoal()
            results.recompute(day, nowMs())
        } else recordGoal()   // kroki w trybie wzoru zmieniają cel kcal w ciągu dnia
    }

    suspend fun flushSteps() {
        val p = pendingSteps ?: return
        if (p == written) return
        store.upsertSteps(p.first, p.second, null, p.third, nowMs())
        written = p
    }

    suspend fun recordGoal() {
        val p = profile() ?: return
        val dayKey = DayKeys.of(nowMs())
        val d = decision()
        val override = userOverrideKcal()
        val t = DailyTargets.forToday(p, d, stepsNow(), override)
        val mode = if (d?.mode == CalorieMode.ADAPTIVE) "ADAPTIVE" else "FORMULA"
        val source = if (mode == "FORMULA" && override != null) "USER_OVERRIDE" else "AUTO"
        val snap = DailyGoalSnapshotEntity(dayKey, t.kcal, t.proteinG, t.fatG, t.carbsG, mode, p.goal.name, source, nowMs())
        val last = lastSnapshot
        if (last != null && last.copy(updatedAtMs = 0) == snap.copy(updatedAtMs = 0)) return
        store.putSnapshot(snap)
        lastSnapshot = snap
    }
}
