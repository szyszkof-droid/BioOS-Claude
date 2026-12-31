package com.bioos.data.nutrition

import com.bioos.domain.nutrition.DailyTargets

import com.bioos.data.db.BioDao
import com.bioos.data.db.CalorieTargetStateEntity
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.AdaptiveParams
import com.bioos.domain.nutrition.CalorieDecision
import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.domain.nutrition.CalorieTargetUpdate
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
    suspend fun evidence(start: String, end: String): IntakeEvidence? = null
    suspend fun commitIfCurrent(start: String, end: String, expected: String, commit: () -> Unit) {
        check(evidence(start, end)?.fingerprint == expected)
        commit()
    }

    suspend fun dailyKcalSince(fromDayKey: String): List<DayIntake>
    suspend fun getState(): CalorieTargetState?
    suspend fun saveState(state: CalorieTargetState)
}

class RoomCalorieDataSource(private val dao: BioDao) : CalorieDataSource {
    override suspend fun evidence(start: String, end: String) = dao.intakeEvidence(start, end)

    override suspend fun commitIfCurrent(start: String, end: String, expected: String, commit: () -> Unit) =
        dao.commitIfIntakeCurrent(start, end, expected, commit)

    override suspend fun dailyKcalSince(fromDayKey: String) =
        dao.intakeForAdaptation(fromDayKey).map { DayIntake(it.dayKey, it.kcal) }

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

    private fun startOfWindow(day: String) = DayKeys.plusDays(day, -params.intakeWindowDays.toLong())

    internal suspend fun evidence(day: String) =
        source.evidence(startOfWindow(day), DayKeys.plusDays(day, -1))

    internal suspend fun commitIfCurrent(day: String, expected: String?, commit: () -> Unit) {
        if (expected == null) commit()
        else source.commitIfCurrent(startOfWindow(day), DayKeys.plusDays(day, -1), expected, commit)
    }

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

    /** Ten sam silnik co w Diecie, bez aktualizacji dziennego stanu w trakcie pisania. */
    suspend fun adjustmentPreview(proposed: Int?, steps: Int): String? = mutex.withLock {
        val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return@withLock null
        val today = DayKeys.of(clock())
        val state = source.getState()
        val (decision, warning) = evaluate(state, proposed) ?: return@withLock null
        val prefix = warning?.let { "$it\n" }.orEmpty()
        val kcal = DailyTargets.forToday(profile, decision, steps, proposed).kcal
        val offset = proposed?.let { "$it kcal względem TDEE" } ?: "korekta z profilu"
        if (decision.mode == com.bioos.domain.nutrition.CalorieMode.FORMULA) {
            return@withLock prefix + "Po zapisie od $today · $offset. Cel ze wzoru z krokami wyniesie $kcal kcal."
        }
        val next = state?.takeIf { it.goal == profile.goal }?.let {
            DayKeys.plusDays(it.changedOnDayKey, params.minChangeIntervalDays.toLong())
        }
        val whenChange = if (next != null && next > today && decision.newState == null)
            "Kolejna zwykła zmiana najwcześniej $next." else "Przeliczenie od $today."
        prefix + "Po zapisie · $offset. Cel adaptacyjny na $today to $kcal kcal. $whenChange " +
            "Nie dodaję ponownie kroków. Zmiana celu podlega limitowi ${params.maxStepKcal} kcal."
    }

    /** Wylicz krok z dnia akceptacji przed osobnym zapisem konfiguracji. */
    internal suspend fun prepareOverride(offset: Int, allowDays: Set<String>): CalorieTargetUpdate? = mutex.withLock {
        val before = source.getState()
        val decision = checkNotNull(evaluate(before, offset, allowDays)?.decision) { "Brak profilu." }
        decision.newState?.let { CalorieTargetUpdate(before, it) }
    }

    /** Przy ponowieniu nie zmieniaj nowszego celu ani nie wykonuj drugiego kroku adaptacji. */
    internal suspend fun applyPreparedOverride(offset: Int, plan: CalorieTargetUpdate) = mutex.withLock {
        val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile
        check(profile?.goal == plan.after.goal && overrideKcal() == offset) {
            "Cel lub ustawienie korekty uległo zmianie."
        }
        val state = source.getState()
        if (state != plan.after) {
            check(state == plan.before) { "Cel zmienił się po rozpoczęciu korekty." }
            source.saveState(plan.after)
        }
    }

    private suspend fun evaluateInternal(persist: Boolean): CalorieDecision? = withContext(NonCancellable) {
        mutex.withLock {
            val decision = evaluate(source.getState(), overrideKcal())?.decision ?: return@withLock null
            if (persist) {
                decision.newState?.let { source.saveState(it) }
                _decision.value = decision
            }
            decision
        }
    }

    private data class Evaluation(val decision: CalorieDecision, val intakeWarning: String?)

    private suspend fun evaluate(
        state: CalorieTargetState?, offset: Int?, amendOnDays: Set<String> = emptySet()
    ): Evaluation? {
        val profile = (profileRepo.state.value as? ProfileState.Ready)?.profile ?: return null
        val today = DayKeys.of(clock())
        val from = startOfWindow(today)
        val snapshot = evidence(today)
        val decision = AdaptiveCalories.evaluate(
            AdaptiveCalories.Input(
                profile = profile,
                todayKey = today,
                weights = snapshot?.weights ?: profileRepo.weights.value,
                intake = source.dailyKcalSince(from),
                state = state,
                userOverrideKcal = offset,
                params = params,
                holdLowering = holdLowering(),
                amendLastStep = state != null && state.changedOnDayKey in amendOnDays
            )
        )
        val warning = snapshot?.warning() ?: return Evaluation(decision, null)
        return Evaluation(decision.copy(explanation = listOf(warning) + decision.explanation), warning)
    }
}
