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

    /**
     * Czy zapisany stan celu kcal został zmieniony w dniu [dayKey] przy tym samym celu żywieniowym (np. przez adaptacyjny silnik w dniu check-inu).
     * Tygodniowa Korekta odróżnia tak blokadę „raz na 7 dni” wynikającą z dzisiejszej automatycznej zmiany od blokady po wcześniejszej zmianie.
     */
    suspend fun changedOn(dayKey: String): Boolean = mutex.withLock {
        val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return@withLock false
        val state = source.getState() ?: return@withLock false
        state.goal == profile.goal && state.changedOnDayKey == dayKey
    }

    suspend fun refresh(): CalorieDecision? = evaluateInternal(persist = true)

    /** Ocena celu kcal BEZ zapisu: nie zmienia stanu w bazie ani [decision] (np. przy generowaniu raportu Tygodniowej Korekty). */
    suspend fun preview(): CalorieDecision? = evaluateInternal(persist = false)

    /**
     * Ponowna ocena po zaakceptowanej zmianie naddatku/deficytu z Tygodniowej Korekty. Gdy blokada „raz na 7 dni” wynika ze zmiany z dnia
     * z [allowDays] (dzień raportu albo dziś), na potrzeby tej oceny jest pomijana, więc zaakceptowana korekta od razu zmienia cel.
     * Zapisany stan dostaje dzisiejszą datę zmiany, więc kolejna zmiana jest możliwa dopiero za 7 dni.
     */
    suspend fun applyOverrideRefresh(allowDays: Set<String>): CalorieDecision? = evaluateInternal(persist = true, ignoreLockForDays = allowDays)

    private suspend fun evaluateInternal(persist: Boolean, ignoreLockForDays: Set<String> = emptySet()): CalorieDecision? = withContext(NonCancellable) {
        mutex.withLock {
            val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return@withLock null
            val today = DayKeys.of(clock())
            val from = DayKeys.plusDays(today, -params.intakeWindowDays.toLong())
            val rawState = source.getState()
            // Tylko do oceny: data zmiany cofnięta o okres blokady, gdy zmiana była w dozwolonym dniu. Zapisany stan zostaje bez zmian, dopóki ocena nie da nowego.
            val state = if (rawState != null && rawState.goal == profile.goal && rawState.changedOnDayKey in ignoreLockForDays)
                rawState.copy(changedOnDayKey = DayKeys.plusDays(rawState.changedOnDayKey, -params.minChangeIntervalDays.toLong()))
            else rawState
            val decision = AdaptiveCalories.evaluate(
                AdaptiveCalories.Input(
                    profile = profile,
                    todayKey = today,
                    weights = profileRepo.weights.value,
                    intake = source.dailyKcalSince(from),
                    state = state,
                    userOverrideKcal = overrideKcal(),
                    params = params,
                    holdLowering = holdLowering()
                )
            )
            if (persist) {
                decision.newState?.let { source.saveState(it) }
                _decision.value = decision
            }
            decision
        }
    }
}
