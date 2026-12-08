package com.bioos.data.nutrition

import com.bioos.data.db.BioDao
import com.bioos.data.db.CalorieTargetStateEntity
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.AdaptiveParams
import com.bioos.domain.nutrition.CalorieDecision
import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.domain.nutrition.DayIntake
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Goal
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Dane potrzebne do adaptacyjnego celu kcal (Room w aplikacji, pamięć w testach). */
interface CalorieDataSource {
    suspend fun dailyKcalSince(fromDayKey: String): List<DayIntake>
    suspend fun getState(): CalorieTargetState?
    suspend fun saveState(state: CalorieTargetState)
}

class RoomCalorieDataSource(private val dao: BioDao) : CalorieDataSource {
    override suspend fun dailyKcalSince(fromDayKey: String) =
        dao.getDailyKcalSince(fromDayKey).map { DayIntake(it.dayKey, it.kcal) }

    override suspend fun getState(): CalorieTargetState? {
        val e = dao.getCalorieTargetState() ?: return null
        val goal = Goal.entries.firstOrNull { it.name == e.goal } ?: return null
        return CalorieTargetState(e.targetKcal, e.changedOnDayKey, goal, e.previousKcal)
    }

    override suspend fun saveState(state: CalorieTargetState) =
        dao.upsertCalorieTargetState(CalorieTargetStateEntity(1, state.targetKcal, state.changedOnDayKey, state.goal.name, state.previousKcal))
}

/**
 * Jedyne miejsce, które ocenia i zapisuje cel kcal. Ekran Dieta, kontekst AI i czat czytają [decision].
 * [refresh] wołamy po zmianie danych (profil, waga, dziennik jedzenia) i przy otwarciu ekranu; jest idempotentne —
 * zapisuje nowy stan tylko wtedy, gdy zmiana celu jest dozwolona (raz na 7 dni, max ±250 kcal; patrz [AdaptiveCalories]).
 */
class CalorieTargetService(
    private val source: CalorieDataSource,
    private val profileRepo: ProfileRepository,
    private val overrideKcal: () -> Int?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val params: AdaptiveParams = AdaptiveParams(),
    /** Reguła bezpieczeństwa wstrzymująca obniżanie kalorii (np. status „Przerwa” w dzienniku cyklu). */
    private val holdLowering: suspend () -> Boolean = { false }
) {
    private val mutex = Mutex()
    private val _decision = MutableStateFlow<CalorieDecision?>(null)
    val decision: StateFlow<CalorieDecision?> = _decision.asStateFlow()

    /** Czy wolno teraz zmienić cel kcal (maks. raz na 7 dni) — jedno miejsce odpowiedzi także dla Tygodniowej Korekty. */
    suspend fun kcalChangeAllowed(): Boolean {
        val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return false
        return AdaptiveCalories.changeAllowed(source.getState(), DayKeys.of(clock()), profile.goal, params)
    }

    suspend fun refresh(): CalorieDecision? = withContext(NonCancellable) {
        mutex.withLock {
            val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return@withLock null
            val today = DayKeys.of(clock())
            val from = DayKeys.plusDays(today, -params.intakeWindowDays.toLong())
            val decision = AdaptiveCalories.evaluate(
                AdaptiveCalories.Input(
                    profile = profile,
                    todayKey = today,
                    weights = profileRepo.weights.value,
                    intake = source.dailyKcalSince(from),
                    state = source.getState(),
                    userOverrideKcal = overrideKcal(),
                    params = params,
                    holdLowering = holdLowering()
                )
            )
            decision.newState?.let { source.saveState(it) }
            _decision.value = decision
            decision
        }
    }
}
