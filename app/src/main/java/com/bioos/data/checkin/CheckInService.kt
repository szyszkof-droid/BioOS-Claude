package com.bioos.data.checkin

import com.bioos.core.log.BioLog
import com.bioos.data.body.BodyRepository
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.data.strength.PlanState
import com.bioos.data.strength.TrainingService
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.readiness.ReadinessMath
import com.bioos.domain.checkin.AdherenceMath
import com.bioos.domain.checkin.Change
import com.bioos.domain.checkin.ChangeDecision
import com.bioos.domain.checkin.CorrectionContext
import com.bioos.domain.checkin.DecisionStatus
import com.bioos.domain.checkin.SignalsBuilder
import com.bioos.domain.checkin.StoredReport
import com.bioos.domain.checkin.WeekKeys
import com.bioos.domain.checkin.WeeklyCorrection
import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.StrengthTrend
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

/**
 * Tygodniowy Check-in: zbiera dane z jedynych źródeł (seria wagi, pomiary, dziennik białka, historia serii), uruchamia czystą funkcję
 * [WeeklyCorrection], zapisuje raport (jeden na tydzień) i wykonuje zaakceptowane zmiany ISTNIEJĄCYMI mechanizmami:
 * kalorie → naddatek/deficyt silnika [AdaptiveCalories] (przez [CalorieTargetService]), objętość/deload → [TrainingService].
 * Zapisy są serializowane i nieanulowalne; każdy wynik jest jawny dla UI.
 */
class CheckInService(
    private val source: CheckInDataSource,
    private val profileRepo: ProfileRepository,
    private val body: BodyRepository,
    private val training: TrainingService,
    private val calories: CalorieTargetService,
    /** HRV i sen — to samo źródło co ekran Dziś (poranne zapisy). */
    private val readiness: ReadinessRepository,
    private val kcalOverride: () -> Int?,
    private val setKcalOverride: (Int) -> Unit,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Dziennik cyklu (opcjonalny): daje Tygodniowej Korekcie ostrożność dla wagi i regułę bezpieczeństwa „Przerwa”. Dane nie trafiają do raportu. */
    private val cycle: com.bioos.data.cycle.CycleRepository? = null
) {
    private val mutex = Mutex()

    private val _current = MutableStateFlow<StoredReport?>(null)
    /** Raport bieżącego tygodnia (null = jeszcze nie wygenerowany). */
    val current: StateFlow<StoredReport?> = _current.asStateFlow()

    private val _history = MutableStateFlow<List<StoredReport>>(emptyList())
    val history: StateFlow<List<StoredReport>> = _history.asStateFlow()

    // init po deklaracji WSZYSTKICH pól (wczytywanie rusza na innym wątku).
    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { reload() } }
    }

    sealed interface GenerateOutcome {
        data class Created(val report: StoredReport) : GenerateOutcome
        /** Raport tego tygodnia już istnieje (z decyzjami albo bez wymuszenia) — nie nadpisujemy. */
        data class Existing(val report: StoredReport, val reason: String) : GenerateOutcome
        data class Failed(val message: String) : GenerateOutcome
    }

    sealed interface DecideOutcome {
        data class Applied(val note: String) : DecideOutcome
        data object Rejected : DecideOutcome
        data class Failed(val message: String) : DecideOutcome
    }

    private fun profileOrNull() = (profileRepo.state.value as? ProfileState.Ready)?.profile

    /** Wywoływać tylko pod [mutex]. */
    private suspend fun reload() {
        val list = source.recentReports(12)
        _history.value = list
        val week = WeekKeys.of(DayKeys.of(clock()))
        _current.value = list.firstOrNull { it.weekKey == week }
    }

    /**
     * Generuje raport bieżącego tygodnia. Jeśli już istnieje: bez [force] albo po podjętej decyzji zwraca [GenerateOutcome.Existing];
     * z [force] i bez decyzji przelicza od nowa (np. po dopisaniu snu lub nowego pomiaru).
     * Wyjątek: raport policzony dla innego celu żywieniowego niż obecny w profilu jest nieaktualny — wtedy powstaje świeży raport dla nowego celu,
     * także gdy w starym podjęto już decyzje (jeden raport na tydzień: stary zostaje zastąpiony).
     */
    suspend fun generate(force: Boolean = false): GenerateOutcome = withContext(NonCancellable) {
        mutex.withLock {
            val profile = profileOrNull() ?: return@withLock GenerateOutcome.Failed("Brak profilu — uzupełnij go najpierw.")
            try {
                val now = clock()
                val today = DayKeys.of(now)
                val weekKey = WeekKeys.of(today)
                val existing = source.getReport(weekKey)
                val goalChanged = existing != null && existing.report.goal != profile.goal
                if (!goalChanged) {
                    if (existing != null && existing.anyDecided) return@withLock GenerateOutcome.Existing(existing, "W tym tygodniu podjęto już decyzje — nowy raport będzie w przyszłym tygodniu.")
                    if (existing != null && !force) return@withLock GenerateOutcome.Existing(existing, "Raport na ten tydzień już istnieje.")
                }

                // aktualna decyzja o kaloriach (tryb wzoru / adaptacyjny) BEZ zapisu: sam raport nie może ustawiać blokady „raz na 7 dni”
                val decision = calories.preview() ?: calories.decision.value
                val override = kcalOverride()
                val targets = DailyTargets.forToday(profile, decision, 0, override)

                // --- sygnały ---
                val signals = SignalsBuilder.build(today, profileRepo.weights.value, body.measurements.value, heightCm = profile.heightCm)

                // --- adherence: ostatnie 7 pełnych dni (dziś niepełny) i ostatnie 7 dni treningów ---
                val window = (1..7).map { DayKeys.plusDays(today, -it.toLong()) }
                val diet = AdherenceMath.protein(source.proteinPerDay(window.last()), window, targets.proteinG, proteinFraction = proteinFractionFor(profile.goal))
                val records = training.recordsSince(now - 56L * DAY_MS)
                val activePlan = (training.plan.value as? PlanState.Ready)?.stored?.plan
                val planned = activePlan?.days?.size
                val plannedGroups = activePlan?.exercises()?.map { it.group }?.toSet()?.takeIf { it.isNotEmpty() }
                    ?: com.bioos.domain.strength.MuscleGroup.entries.toSet()
                val sessions = records.filter { it.timestampMs >= now - 7L * DAY_MS }.map { it.sessionId }.distinct().size
                val trainingAdherence = planned?.let { AdherenceMath.training(sessions, it) }
                val strength = StrengthTrend.compute(records, now)

                // HRV i sen z porannych zapisów (ekran Dziś): tygodniowe średnie HRV z 3 tygodni i średni sen z 7 dni (min. 3 wpisy)
                readiness.refresh()
                val morning = readiness.records.value
                val sleepHours = ReadinessMath.averageSleep(morning, today)

                val ctx = CorrectionContext(
                    goal = profile.goal,
                    currentKcalOffset = AdaptiveCalories.effectiveOffset(profile, override, adaptiveMode = decision?.mode == CalorieMode.ADAPTIVE),
                    targetKcal = targets.kcal,
                    kcalFloor = DailyTargets.floorKcal(profile),
                    kcalChangeAllowed = isKcalChangeAllowedForCheckIn(today),
                    diet = diet, training = trainingAdherence,
                    strengthChangePct = strength.changePct, weakestGroup = strength.weakestGroup,
                    hrvWeekly = ReadinessMath.weeklyHrv(morning, today), sleepHours = sleepHours,
                    activeExtraSets = training.adjustments.value.associate { it.group to it.extraSets },
                    cycle = cycle?.let { cy ->
                        val periods = cy.periods()
                        com.bioos.domain.cycle.CycleSignals.build(cy.assess(periods, today), periods.map { it.startDayKey }, profileRepo.weights.value, today, cy.effectiveSettings())
                    },
                    plannedGroups = plannedGroups
                )
                val report = WeeklyCorrection.decide(signals, ctx)
                val stored = source.saveReport(
                    StoredReport(existing?.id ?: 0, weekKey, today, now, sleepHours, report, report.changes.map { ChangeDecision() })
                )
                reload()
                GenerateOutcome.Created(stored)
            } catch (e: Exception) {
                BioLog.e("Generowanie raportu check-in nie powiodło się", e)
                GenerateOutcome.Failed("Nie udało się wygenerować raportu: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    /**
     * Akceptacja lub odrzucenie jednej zmiany z raportu tygodnia [weekKey]. Przy akceptacji zmiana jest WYKONANA istniejącym mechanizmem;
     * gdy wykonanie się nie uda, decyzja zostaje „oczekująca” (można spróbować ponownie), a użytkownik dostaje powód.
     */
    suspend fun decide(weekKey: String, index: Int, accept: Boolean): DecideOutcome = withContext(NonCancellable) {
        mutex.withLock {
            val stored = source.getReport(weekKey) ?: return@withLock DecideOutcome.Failed("Nie znaleziono raportu z tego tygodnia.")
            val change = stored.report.changes.getOrNull(index) ?: return@withLock DecideOutcome.Failed("Nie ma takiej zmiany w raporcie.")
            val current = stored.decisions.getOrNull(index) ?: return@withLock DecideOutcome.Failed("Brak decyzji dla tej zmiany (uszkodzony raport).")
            if (current.status != DecisionStatus.PENDING) return@withLock DecideOutcome.Failed("Ta zmiana została już rozpatrzona.")

            val newDecision: ChangeDecision = if (!accept) {
                ChangeDecision(DecisionStatus.REJECTED)
            } else {
                // Raport liczony dla innego celu żywieniowego jest nieaktualny: jego korekty (np. naddatek dla masy) nie mogą zmienić planu po zmianie celu.
                val profile = profileOrNull()
                    ?: return@withLock DecideOutcome.Failed("Brak profilu — nie można wykonać zmiany z raportu.")
                if (stored.report.goal != profile.goal) return@withLock DecideOutcome.Failed(
                    "Cel żywieniowy zmienił się (${stored.report.goal.label} → ${profile.goal.label}), więc ten raport jest nieaktualny. " +
                        "Nic nie zmieniono — wygeneruj nowy raport dla obecnego celu."
                )
                val note = try {
                    apply(change, stored.dayKey)
                } catch (e: Exception) {
                    BioLog.e("Wykonanie zmiany z raportu nie powiodło się", e)
                    return@withLock DecideOutcome.Failed("Nie udało się wykonać zmiany: ${e.message ?: e::class.java.simpleName}")
                } ?: return@withLock DecideOutcome.Failed(lastFailure ?: "Nie udało się wykonać zmiany.")
                ChangeDecision(DecisionStatus.ACCEPTED, note, decidedOnDayKey = DayKeys.of(clock()))
            }
            val updated = stored.decisions.toMutableList().also { it[index] = newDecision }
            try {
                source.updateDecisions(stored.id, updated)
            } catch (e: Exception) {
                BioLog.e("Zapis decyzji nie powiódł się", e)
                return@withLock DecideOutcome.Failed("Zmiana została wykonana, ale nie udało się zapisać decyzji: ${e.message ?: e::class.java.simpleName}")
            }
            reload()
            if (accept) DecideOutcome.Applied(newDecision.note.orEmpty()) else DecideOutcome.Rejected
        }
    }

    @Volatile private var lastFailure: String? = null

    /**
     * Czy Tygodniowa Korekta może teraz zmienić kalorie.
     * 1. Zaakceptowana zmiana kcal z raportu w ostatnich [CHECKIN_KCAL_INTERVAL_DAYS] dniach blokuje kolejną — w KAŻDYM trybie (wzór i adaptacyjny),
     *    także bez zapisanego stanu silnika. Liczy się dzień akceptacji ([ChangeDecision.decidedOnDayKey]); decyzje sprzed tego pola — dzień raportu.
     * 2. Poza tym zwykła zasada „raz na 7 dni” silnika ([CalorieTargetService.kcalChangeAllowed]) z wyjątkiem blokady ustawionej przez adaptacyjny
     *    silnik DZIŚ albo w dniu raportu [reportDayKey] (inaczej automatyczna zmiana w dniu check-inu blokowałaby każdą korektę z raportu).
     */
    private suspend fun isKcalChangeAllowedForCheckIn(todayKey: String, reportDayKey: String = todayKey): Boolean {
        val recentAcceptedKcal = source.recentReports(12).any { r ->
            r.report.changes.withIndex().any { (i, ch) ->
                val decision = r.decisions.getOrNull(i)
                ch is Change.KcalOffset && decision?.status == DecisionStatus.ACCEPTED &&
                    DayKeys.daysBetween(decision.decidedOnDayKey ?: r.dayKey, todayKey) in 0L until CHECKIN_KCAL_INTERVAL_DAYS
            }
        }
        if (recentAcceptedKcal) return false
        if (calories.kcalChangeAllowed()) return true
        return calories.changedOn(todayKey) || (reportDayKey != todayKey && calories.changedOn(reportDayKey))
    }

    /** Próg dnia „białko na celu” jako ułamek celu g/kg z [DailyTargets] (masa 2,0 g/kg × 0,80 = 1,6 g/kg — dolna granica ISSN). */
    private fun proteinFractionFor(goal: Goal): Double = when (goal) {
        Goal.MASS -> 0.80
        Goal.MAINTAIN -> 0.85
        Goal.CUT -> 0.85
    }

    /** Wykonuje zmianę z raportu z dnia [reportDayKey]; zwraca opis wyniku albo null (powód w [lastFailure]). */
    private suspend fun apply(change: Change, reportDayKey: String): String? {
        lastFailure = null
        return when (change) {
            is Change.KcalOffset -> {
                val today = DayKeys.of(clock())
                if (!isKcalChangeAllowedForCheckIn(today, reportDayKey)) { lastFailure = "Cel kcal zmieniano niedawno (maks. raz na 7 dni) — spróbuj później."; return null }
                setKcalOverride(change.newOffsetKcal)
                val d = calories.applyOverrideRefresh(setOf(today, reportDayKey))
                val profile = profileOrNull()
                val kcal = profile?.let { DailyTargets.forToday(it, d, 0, change.newOffsetKcal).kcal }
                "Naddatek/deficyt ustawiony na ${String.format("%+d", change.newOffsetKcal)} kcal względem TDEE" + (kcal?.let { "; cel dnia (bez kroków): ok. $it kcal." } ?: ".")
            }
            is Change.Volume -> when (val r = training.addVolume(change.group, change.extraSets, change.moveFirst)) {
                is TrainingService.VolumeOutcome.Applied ->
                    "Dodano ${change.extraSets} serie tygodniowo dla „${change.group.label}” (razem +${r.adjustment.extraSets})" +
                        (if (r.adjustment.moveFirst) ", grupa na początku sesji." else ".")
                is TrainingService.VolumeOutcome.Failed -> { lastFailure = r.message; null }
            }
            is Change.Deload -> {
                val w = training.forceDeload()
                if (w == null) { lastFailure = "Brak profilu — nie można rozpocząć deloadu."; null } else "Rozpoczęto tydzień deload (ok. 45% objętości)."
            }
            is Change.StepsAdvice -> "Zapisano zalecenie: dodaj ok. ${change.extraSteps} kroków dziennie (aplikacja nie ma jeszcze docelowej liczby kroków — to zalecenie do wykonania ręcznie)."
        }
    }

    suspend fun resetTrainerState() = withContext(NonCancellable) {
        mutex.withLock { reload() }
    }

    companion object {
        private const val DAY_MS = 24L * 3600 * 1000
        /** Najwyżej jedna zaakceptowana zmiana kcal z raportu w tylu ostatnich dniach (jak zasada „raz na 7 dni” silnika kalorii). */
        private const val CHECKIN_KCAL_INTERVAL_DAYS = 7L
    }
}
