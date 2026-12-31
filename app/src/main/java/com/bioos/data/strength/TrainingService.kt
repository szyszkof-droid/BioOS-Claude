package com.bioos.data.strength

import com.bioos.core.log.BioLog
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.FatigueDetector
import com.bioos.domain.strength.Mesocycle
import com.bioos.domain.strength.PlanEditor
import com.bioos.domain.strength.PlanGenerator
import com.bioos.domain.strength.PlanInputs
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.SessionGrouper
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.SetRecord
import com.bioos.domain.strength.VolumeAdjustment
import com.bioos.domain.strength.VolumeAdjustments
import com.bioos.domain.strength.WeekInfo
import com.bioos.domain.strength.WorkoutBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Stan planu: [Loading] do pierwszego odczytu, [None] = plan jeszcze nie wygenerowany (nic nie powstaje bez kliknięcia). */
sealed interface PlanState {
    data object Loading : PlanState
    data object None : PlanState
    data class Ready(val stored: StoredPlan) : PlanState
}

/**
 * Jedyne miejsce, które zapisuje plan siłowy i blok treningowy oraz buduje trening dnia.
 * Zapisy są serializowane i nieanulowalne (wyjście z ekranu nie cofa zmian), a każdy wynik jest jawny dla UI.
 */
class TrainingService(
    private val source: TrainingDataSource,
    private val profileRepo: ProfileRepository,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()

    private val _plan = MutableStateFlow<PlanState>(PlanState.Loading)
    val plan: StateFlow<PlanState> = _plan.asStateFlow()

    private val _week = MutableStateFlow<WeekInfo?>(null)
    val week: StateFlow<WeekInfo?> = _week.asStateFlow()

    /** Dodatkowe serie z zaakceptowanych korekt tygodniowych (jedyne źródło: tabela volume_adjustment). */
    private val _adjustments = MutableStateFlow<List<VolumeAdjustment>>(emptyList())
    val adjustments: StateFlow<List<VolumeAdjustment>> = _adjustments.asStateFlow()

    // init po deklaracji WSZYSTKICH pól (wczytywanie rusza na innym wątku).
    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { reloadPlan() } }
    }

    sealed interface GenerateOutcome {
        data class Created(val notes: List<String>) : GenerateOutcome
        data class Failed(val message: String) : GenerateOutcome
    }

    sealed interface SwapOutcome {
        data class Swapped(val newName: String) : SwapOutcome
        data class NoAlternative(val message: String) : SwapOutcome
    }

    private fun profileOrNull(): UserProfile? = (profileRepo.state.value as? ProfileState.Ready)?.profile

    /** Wywoływać tylko pod [mutex]. */
    private suspend fun reloadPlan() {
        val stored = source.loadPlan()
        _adjustments.value = source.getVolumeAdjustments()
        _plan.value = if (stored == null) PlanState.None else PlanState.Ready(stored)
    }

    sealed interface VolumeOutcome {
        data class Applied(val adjustment: VolumeAdjustment) : VolumeOutcome
        data object Outdated : VolumeOutcome
        data class Failed(val message: String) : VolumeOutcome
    }

    /**
     * Dodaje [extra] serii tygodniowo dla grupy (limit 4 na grupę łącznie; ewentualnie grupa na początek sesji).
     * Działa przez istniejący planer objętości (PlanSets/WorkoutBuilder) — nie jest drugim mechanizmem.
     */
    suspend fun addVolume(
        group: MuscleGroup, extra: Int, moveFirst: Boolean,
        reportDay: String, reportTimeMs: Long,
        recordDecision: suspend (VolumeAdjustment) -> Unit = {}
    ): VolumeOutcome = withContext(NonCancellable) {
        mutex.withLock {
            // The check-in receipt and the adjustment share the same Room database.
            // Publish the new state only after both writes have committed.
            var outdated = false
            val committed = try {
                source.inTransaction {
                    // The cached plan may precede a concurrent regeneration. Read and
                    // check the durable plan under the very same lock as the receipt.
                    val plan = loadPlan()
                    val day = DayKeys.of(clock())
                    if (day != reportDay || plan == null || plan.createdAtMs > reportTimeMs ||
                        plan.plan.days.none { slot -> slot.items.any { it.group == group } }) {
                        outdated = true
                        return@inTransaction null
                    }
                    val current = getVolumeAdjustments()
                    val next = VolumeAdjustments.merge(current, group, extra, moveFirst)
                    val merged = next.first { it.group == group }
                    if (current.firstOrNull { it.group == group } == merged) return@inTransaction null
                    saveVolumeAdjustment(merged, day)
                    recordDecision(merged)
                    merged to next
                }
            } catch (e: Exception) {
                BioLog.e("Zapis dodatkowych serii nie powiódł się", e)
                return@withLock VolumeOutcome.Failed("Błąd zapisu: ${e.message ?: e::class.java.simpleName}")
            } ?: return@withLock if (outdated) VolumeOutcome.Outdated else VolumeOutcome.Failed(
                "Grupa „${group.label}” ma już maksymalną liczbę dodatkowych serii (${VolumeAdjustments.MAX_EXTRA_PER_GROUP})."
            )
            _adjustments.value = committed.second
            VolumeOutcome.Applied(committed.first)
        }
    }

    /** Cofnięcie dodatkowych serii dla grupy. */
    suspend fun removeVolume(group: MuscleGroup): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            try { source.deleteVolumeAdjustment(group); reloadPlan(); true } catch (e: Exception) { BioLog.e("Cofnięcie dodatkowych serii nie powiodło się", e); false }
        }
    }

    /** Wymuszony tydzień deload (np. z Tygodniowej Korekty). Zwraca nowy tydzień bloku albo null, gdy brak profilu. */
    suspend fun forceDeload(recordDecision: suspend () -> Unit = {}): WeekInfo? = withContext(NonCancellable) {
        mutex.withLock {
            val profile = profileOrNull() ?: return@withLock null
            val week = source.inTransaction {
                val ev = Mesocycle.forceDeload(DayKeys.of(clock()), getBlock(), profile.experience)
                if (ev.changed) saveBlock(ev.block)
                recordDecision()
                ev.week
            }
            _week.value = week
            week
        }
    }

    /** Serie od podanej chwili — wejście dla trendu siły i adherence w Tygodniowej Korekcie. */
    suspend fun recordsSince(sinceMs: Long): List<SetRecord> = source.setRecordsSince(sinceMs)

    /** Czy ustawienia profilu zmieniły się od wygenerowania planu (dni siłowe, sprzęt, ograniczenia, wykluczenia). */
    fun isStale(stored: StoredPlan, profile: UserProfile): Boolean =
        PlanGenerator.signature(PlanInputs.from(profile)) != stored.signature

    suspend fun generatePlan(): GenerateOutcome = withContext(NonCancellable) {
        mutex.withLock {
            val profile = profileOrNull() ?: return@withLock GenerateOutcome.Failed("Brak profilu — uzupełnij go najpierw.")
            val input = PlanInputs.from(profile)
            val result = PlanGenerator.generate(input)
            val plan = result.plan ?: return@withLock GenerateOutcome.Failed(result.notes.firstOrNull() ?: "Nie udało się wygenerować planu.")
            try {
                val now = clock()
                source.inTransaction { replacePlan(plan, now, PlanGenerator.signature(input)) }
                if (source.getBlock() != null && source.setRecordsSince(0L).isEmpty()) {
                    val ev = Mesocycle.evaluate(DayKeys.of(now), null, false, profile.experience)
                    source.saveBlock(ev.block)
                    _week.value = ev.week
                }
            } catch (e: Exception) {
                BioLog.e("Zapis planu nie powiódł się", e)
                return@withLock GenerateOutcome.Failed("Błąd zapisu planu: ${e.message ?: e::class.java.simpleName}")
            }
            reloadPlan()
            GenerateOutcome.Created(result.notes)
        }
    }

    /** Zamiennik jednym tapnięciem (zapisywany w planie). */
    suspend fun swapExercise(dayIndex: Int, position: Int): SwapOutcome =
        applySwap(dayIndex, position, null, null)

    suspend fun swapExercise(dayIndex: Int, position: Int, expectedId: String, replacementId: String): SwapOutcome =
        applySwap(dayIndex, position, expectedId, replacementId)

    private suspend fun applySwap(dayIndex: Int, position: Int, expectedId: String?, replacementId: String?): SwapOutcome = withContext(NonCancellable) {
        mutex.withLock {
            val stored = (_plan.value as? PlanState.Ready)?.stored ?: return@withLock SwapOutcome.NoAlternative("Brak planu.")
            val profile = profileOrNull() ?: return@withLock SwapOutcome.NoAlternative("Brak profilu.")
            if (expectedId != null && stored.plan.days.getOrNull(dayIndex)?.items?.getOrNull(position)?.exerciseId != expectedId)
                return@withLock SwapOutcome.NoAlternative("Pozycja planu uległa zmianie.")
            val options = PlanEditor.alternatives(stored.plan, dayIndex, position, PlanInputs.from(profile))
            val newId = options.firstOrNull { replacementId == null || it.id == replacementId }?.id
                ?: return@withLock SwapOutcome.NoAlternative("Brak dostępnego zamiennika dla tej pozycji.")
            try {
                source.updateItemExercise(dayIndex, position, newId)
            } catch (e: android.database.SQLException) {
                BioLog.e("Zapis zamiennika nie powiódł się", e)
                return@withLock SwapOutcome.NoAlternative("Nie udało się zapisać zamiany.")
            }
            reloadPlan()
            SwapOutcome.Swapped(ExerciseCatalog.get(newId)?.namePl ?: newId)
        }
    }

    /** Po zakończonym treningu: rotacja do następnego dnia planu (tylko jeśli skończono dzień, który był „następny”). */
    suspend fun finishDay(dayIndex: Int) = withContext(NonCancellable) {
        mutex.withLock {
            val stored = (_plan.value as? PlanState.Ready)?.stored ?: return@withLock
            if (stored.nextDayIndex == dayIndex) {
                source.setNextDayIndex((dayIndex + 1) % stored.plan.days.size)
                reloadPlan()
            }
        }
    }

    /** Ocena bloku (narastanie / deload) z automatycznym wykryciem przemęczenia; zapisuje blok, gdy się zmienił. */
    suspend fun refreshBlock(): WeekInfo? = withContext(NonCancellable) {
        mutex.withLock {
            val profile = profileOrNull() ?: return@withLock null
            val now = clock()
            val fatigue = FatigueDetector.evaluate(source.setRecordsSince(now - 28L * 24 * 3600 * 1000), now)
            val stored = source.getBlock()
            val ev = Mesocycle.evaluate(DayKeys.of(now), stored, fatigue.detected, profile.experience)
            if (ev.changed || stored != ev.block) source.saveBlock(ev.block)
            _week.value = ev.week
            ev.week
        }
    }

    /** Odświeża stan w pamięci po zresetowaniu historii trenera w bazie. */
    suspend fun resetTrainerState() = withContext(NonCancellable) {
        mutex.withLock {
            _week.value = null
            reloadPlan()
        }
    }

    /** Trening dnia: serie z objętości tygodnia, ciężar i powtórzenia z double progression, uzasadnienie dla każdego ćwiczenia. */
    suspend fun workoutFor(dayIndex: Int, excludeSessionId: Long? = null): List<PlannedExercise> {
        val stored = (_plan.value as? PlanState.Ready)?.stored ?: return emptyList()
        val profile = profileOrNull() ?: return emptyList()
        val week = _week.value ?: refreshBlock() ?: return emptyList()
        val day = stored.plan.days.getOrNull(dayIndex) ?: return emptyList()
        // Trwająca sesja nie liczy się do historii: rekomendacja dotyczy początku sesji i nie może „skakać” w jej trakcie.
        val histories = day.items.map { it.exerciseId }.distinct().associateWith { id ->
            source.movement(ExerciseRef.fromKey(id))
        }
        return WorkoutBuilder.build(
            plan = stored.plan, dayIndex = dayIndex, experience = profile.experience,
            strengthPriority = profile.priorities.strength, week = week, bodyWeightKg = profile.weightKg,
            adjustments = _adjustments.value, smallSteps = com.bioos.domain.profile.SexParams.smallStepsEnabled(profile),
            recommendation = { ref -> recommendation(ref, histories.getValue(ref.key), excludeSessionId, week.isDeload) },
            history = { id -> histories.getValue(id).sessions(excludeSessionId) }
        ).map { item ->
            item.copy(equipment = histories.getValue(item.ref.key).context.equipment)
        }
    }

    private fun MovementHistory.sessions(exclude: Long?) =
        SessionGrouper.group(rows.filter { it.sessionId != exclude })

    suspend fun recommendationFor(ref: ExerciseRef, excludeSessionId: Long? = null) =
        recommendation(ref, source.movement(ref), excludeSessionId, _week.value?.isDeload == true)

    private fun recommendation(ref: ExerciseRef, movement: MovementHistory, exclude: Long?, deload: Boolean): com.bioos.domain.strength.ProgressionDecision {
        val profile = profileOrNull()
        val history = movement.sessions(exclude)
        val small = profile?.let { com.bioos.domain.profile.SexParams.smallStepsEnabled(it) } ?: false
        val experience = profile?.experience ?: com.bioos.domain.profile.Experience.INTERMEDIATE
        val defaults = ref.exercise?.let {
            com.bioos.domain.strength.ProgressionSpec.of(it, profile?.weightKg ?: 80f, small)
        } ?: com.bioos.domain.strength.ProgressionSpec.CUSTOM
        val spec = defaults.copy(equipment = movement.context.equipment, readiness = movement.context.readiness)
        val decision = com.bioos.domain.strength.DoubleProgression.next(spec, history, deload, experience)
        return decision.withHistoryAge(history, clock())
    }


    /** Trend progresji i stagnacji ćwiczeń z ostatnich [windowDays] dni ([com.bioos.domain.strength.StrengthTrend.analyzeExercises], Etap 2). */
    suspend fun exerciseTrends(excludeSessionId: Long? = null, windowDays: Int = 56): Map<String, com.bioos.domain.strength.ExerciseTrend> {
        val now = clock()
        val records = source.trendRecordsSince(now - windowDays * 24L * 3600 * 1000)
            .filter { it.sessionId != excludeSessionId }
        return com.bioos.domain.strength.StrengthTrend.analyzeExercises(records).associateBy { it.exerciseKey }
    }
}
