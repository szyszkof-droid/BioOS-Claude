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
import kotlinx.coroutines.flow.first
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
    private val cycle: com.bioos.data.cycle.CycleRepository? = null,
    private val commitIfCurrent: ((Int?, Int) -> Unit)? = null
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
        // A crash can separate a durable preference write from the final Room receipt.
        // Reconcile only an already applied target. Never replay a stale preference over a newer one.
        for (report in source.recentReports(12)) {
            var stored = report
            for ((i, d) in report.decisions.withIndex()) {
                if (d.status != DecisionStatus.PENDING || d.operationId == null) continue
                val change = report.report.changes.getOrNull(i) as? Change.KcalOffset ?: continue
                if (kcalOverride() != change.newOffsetKcal || d.operationId != operationKey(report, i)) continue
                try {
                    if (d.pendingTarget != null) {
                        profileRepo.state.first { it !is ProfileState.Loading }
                        calories.applyPreparedOverride(change.newOffsetKcal, d.pendingTarget)
                    }
                    calories.refresh()
                    stored = writeDecision(stored, i, d.copy(status = DecisionStatus.ACCEPTED,
                        pendingTarget = null, note = "Potwierdzono zapisaną korektę celu kcal."))
                } catch (e: Exception) {
                    BioLog.e("Nie udało się potwierdzić zapisanej korekty", e)
                }
            }
        }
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
                if (existing != null && !existing.report.currentSignals && existing.anyDecided)
                    return@withLock GenerateOutcome.Existing(existing, "Zachowano wcześniejsze decyzje w historii.")
                if (!goalChanged) {
                    if (existing != null && existing.anyDecided) return@withLock GenerateOutcome.Existing(existing, "W tym tygodniu podjęto już decyzje — nowy raport będzie w przyszłym tygodniu.")
                    if (existing != null && existing.report.currentSignals && !force) return@withLock GenerateOutcome.Existing(existing, "Raport na ten tydzień już istnieje.")
                }

                // aktualna decyzja o kaloriach (tryb wzoru / adaptacyjny) BEZ zapisu: sam raport nie może ustawiać blokady „raz na 7 dni”
                val windowBefore = calories.evidence(today)
                val decision = calories.preview() ?: calories.decision.value
                val override = kcalOverride()
                val targets = DailyTargets.forToday(profile, decision, 0, override)

                // --- sygnały ---
                val measurements = windowBefore?.measurements ?: body.measurements.value
                val weights = windowBefore?.weights ?: profileRepo.weights.value
                val signals = SignalsBuilder.build(today, weights, measurements, heightCm = profile.heightCm)

                // --- adherence: ostatnie 7 pełnych dni (dziś niepełny) i ostatnie 7 dni treningów ---
                val window = (1..7).map { DayKeys.plusDays(today, -it.toLong()) }
                val intake = source.proteinEvidence(window)
                val evidence = AdherenceMath.proteinWindow(intake.grams, window, targets.proteinG, proteinFractionFor(profile.goal))
                val estimates = if (intake.estimatedDays.isEmpty()) emptyList() else listOf(
                    "Wliczono szacunki do potwierdzenia z dni " + intake.estimatedDays.joinToString { day ->
                        com.bioos.domain.format.PolishDates.formatDayKey(day)
                    }
                )
                val records = training.recordsSince(now - 56L * DAY_MS)
                val activePlan = (training.plan.value as? PlanState.Ready)?.stored?.plan
                val planned = activePlan?.days?.size
                val plannedGroups = activePlan?.exercises()?.map { it.group }?.toSet()?.takeIf { it.isNotEmpty() }
                    ?: com.bioos.domain.strength.MuscleGroup.entries.toSet()
                val sessions = records.filter { it.timestampMs >= now - 7L * DAY_MS && it.role.countsForVolume }.map { it.sessionId }.distinct().size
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
                    diet = evidence.weekly, unknownDietDays = evidence.unknown, training = trainingAdherence,
                    strengthChangePct = strength.changePct, weakestGroup = strength.weakestGroup,
                    hrvWeekly = ReadinessMath.weeklyHrv(morning, today), sleepHours = sleepHours,
                    activeExtraSets = training.adjustments.value.associate { it.group to it.extraSets },
                    cycle = cycle?.let { cy ->
                        val periods = cy.periods()
                        com.bioos.domain.cycle.CycleSignals.build(cy.assess(periods, today), periods.map { it.startDayKey }, weights, today, cy.effectiveSettings())
                    },
                    plannedGroups = plannedGroups
                )
                val proposed = WeeklyCorrection.decide(signals, ctx)
                if (windowBefore != calories.evidence(today)) {
                    return@withLock GenerateOutcome.Failed("Dziennik zmienił się w czasie obliczeń. Ponów tworzenie raportu.")
                }
                val intakeWarning = windowBefore?.warning()
                val report = proposed.copy(
                    intakeWarning = intakeWarning,
                    intakeFingerprint = windowBefore?.fingerprint,
                    trends = listOfNotNull(intakeWarning) + proposed.trends + evidence.summary + estimates +
                        SignalsBuilder.measurementDates(today, measurements),
                    estimatedProteinDays = intake.estimatedDays,
                    proteinWindow = evidence.samples, proteinWindowEnd = window.first(),
                    offsetAtGeneration = com.bioos.domain.checkin.OffsetSnapshot(override)
                )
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
    suspend fun decide(weekKey: String, index: Int, accept: Boolean, expected: StoredReport? = null): DecideOutcome = withContext(NonCancellable) {
        mutex.withLock {
            val stored = source.getReport(weekKey) ?: return@withLock DecideOutcome.Failed("Nie znaleziono raportu z tego tygodnia.")
            if (expected != null && stored != expected)
                return@withLock DecideOutcome.Failed("Raport został zmieniony. Otwórz go ponownie.")
            val change = stored.report.changes.getOrNull(index) ?: return@withLock DecideOutcome.Failed("Nie ma takiej zmiany w raporcie.")
            val current = stored.decisions.getOrNull(index) ?: return@withLock DecideOutcome.Failed("Brak decyzji dla tej zmiany (uszkodzony raport).")
            if (current.status != DecisionStatus.PENDING) return@withLock DecideOutcome.Failed("Ta zmiana została już rozpatrzona.")

            val today = DayKeys.of(clock())
            val key = operationKey(stored, index)
            if (current.operationId != null && current.operationId != key) {
                return@withLock DecideOutcome.Failed("Raport został zmieniony. Otwórz go ponownie.")
            }
            if (accept) {
                if (!stored.report.currentSignals && current.operationId == null)
                    return@withLock DecideOutcome.Failed("Raport pochodzi ze starszej wersji. Przelicz go przed przyjęciem zmiany.")
                val profile = profileOrNull() ?: return@withLock DecideOutcome.Failed("Brak profilu.")
                if (stored.report.goal != profile.goal) return@withLock DecideOutcome.Failed(
                    "Cel żywieniowy zmienił się (${stored.report.goal.label} → ${profile.goal.label}), więc ten raport jest nieaktualny. " +
                        "Nic nie zmieniono — wygeneruj nowy raport dla obecnego celu."
                )
            }
            val outcome = try {
                val prior = stored.report.proteinWindow
                // A successfully written preference still needs its receipt, even if the diary later changed.
                val alreadyWritten = current.operationId != null && change is Change.KcalOffset && kcalOverride() == change.newOffsetKcal
                // A receipt finalizes a previous write. Only a new effect needs fresh inputs.
                if (accept && !alreadyWritten && stored.dayKey != today &&
                    (change is Change.Volume || stored.decisions.any { it.status != DecisionStatus.PENDING })) {
                    return@withLock DecideOutcome.Failed(stored.outdatedMessage("Od utworzenia raportu zmienił się dzień."))
                }
                if (accept && change is Change.KcalOffset && !alreadyWritten && prior != null) {
                    if (stored.report.intakeFingerprint != calories.evidence(today)?.fingerprint) {
                        return@withLock DecideOutcome.Failed(stored.outdatedMessage("Dane z dziennika, pomiary lub zakres dni zmieniły się."))
                    }
                    val end = stored.report.proteinWindowEnd ?: DayKeys.plusDays(stored.dayKey, -1L)
                    val days = (0..6).map { DayKeys.plusDays(end, -it.toLong()) }
                    val entries = source.proteinEvidence(days)
                    val qualityChanged = stored.report.estimatedProteinDays?.let { it != entries.estimatedDays } ?: false
                    if (qualityChanged || prior != days.map { entries.grams[it]?.takeIf { grams -> grams >= 0 } })
                        return@withLock DecideOutcome.Failed(stored.outdatedMessage("Dane z dziennika zmieniły się."))
                }
                if (!accept) {
                    check(current.operationId == null || kcalOverride() == current.previousOffset) {
                        "Korekta jest już zapisana. Odśwież raport."
                    }
                    writeDecision(stored, index, ChangeDecision(DecisionStatus.REJECTED))
                    DecideOutcome.Rejected
                } else {
                    val receipt = current.copy(status = DecisionStatus.ACCEPTED, operationId = key,
                        decidedOnDayKey = current.decidedOnDayKey ?: today)
                    var note = ""
                    suspend fun record(message: String) {
                        writeDecision(stored, index, receipt.copy(note = message))
                        note = message
                    }
                    when (change) {
                        is Change.Volume -> {
                            val result = training.addVolume(change.group, change.extraSets, change.moveFirst,
                                stored.dayKey, stored.createdAtMs) { adjustment ->
                                record("Dodano ${change.extraSets} serie tygodniowo dla „${change.group.label}” (razem +${adjustment.extraSets})" +
                                    (if (adjustment.moveFirst) ", grupa na początku sesji." else "."))
                            }
                            if (result is TrainingService.VolumeOutcome.Outdated) {
                                return@withLock DecideOutcome.Failed(stored.outdatedMessage(
                                    "Propozycja dla grupy „${change.group.label}” nie pasuje już do planu lub dnia."))
                            }
                            if (result is TrainingService.VolumeOutcome.Failed) return@withLock DecideOutcome.Failed(result.message)
                        }
                        is Change.Deload -> training.forceDeload { record("Rozpoczęto tydzień deload (ok. 45% objętości).") }
                            ?: return@withLock DecideOutcome.Failed("Brak profilu — nie można rozpocząć deloadu.")
                        is Change.StepsAdvice -> record("Zapisano zalecenie. Dodaj ok. ${change.extraSteps} kroków dziennie.")
                        is Change.KcalOffset -> note = commitCalories(stored, index, change, receipt, today)
                    }
                    DecideOutcome.Applied(note)
                }
            } catch (e: Exception) {
                BioLog.e("Zapis decyzji nie powiódł się", e)
                return@withLock DecideOutcome.Failed("Nie udało się potwierdzić zmiany. ${e.message.orEmpty()}")
            }
            runCatching { reload() }.onFailure { BioLog.e("Nie udało się odświeżyć raportu", it) }
            outcome
        }
    }

    private fun operationKey(r: StoredReport, index: Int) = "${r.id}:${r.createdAtMs}:$index"

    private suspend fun writeDecision(stored: StoredReport, index: Int, decision: ChangeDecision): StoredReport {
        val fresh = source.getReport(stored.weekKey)
        check(fresh == stored) { "Raport został zmieniony. Otwórz go ponownie." }
        val updated = stored.decisions.toMutableList().also { it[index] = decision }
        source.updateDecisions(stored.id, updated)
        return stored.copy(decisions = updated)
    }

    private suspend fun commitCalories(
        stored: StoredReport, index: Int, change: Change.KcalOffset, receipt: ChangeDecision, today: String
    ): String {
        val previous = stored.decisions[index]
        val target = change.newOffsetKcal
        val current = kcalOverride()
        if (previous.operationId == null) {
            val snapshot = stored.report.offsetAtGeneration
            val base = target.toLong() - change.deltaKcal
            val same = if (snapshot != null) current == snapshot.manualKcal
                else current == null || current.toLong() == base
            // Zastosowana już taka sama decyzja z innego tygodnia może zostać
            // odnotowana po upływie karencji. Nie wykonujemy kolejnego zapisu korekty.
            val alreadyApplied = current == target && source.recentReports(12).any { earlier ->
                earlier.weekKey != stored.weekKey && earlier.report.changes.withIndex().any { (i, old) ->
                    old == change && earlier.decisions.getOrNull(i)?.status == DecisionStatus.ACCEPTED
                }
            }
            check(same || alreadyApplied) { stored.outdatedMessage("Ręczna korekta zmieniła się od czasu raportu.") }
        }
        check(previous.operationId == null || current == target || current == previous.previousOffset) {
            "Ustawienie celu zmieniło się od czasu rozpoczęcia korekty."
        }
        // Keep the original day when the write succeeded before a crash. When it failed,
        // recheck the interval and persist the actual retry day before touching preferences.
        val retryOnNewDay = current != target && previous.decidedOnDayKey != today
        val prepared = if (previous.operationId == null || retryOnNewDay) {
            check(isKcalChangeAllowedForCheckIn(today, stored.dayKey)) {
                "Cel kcal zmieniano niedawno (maks. raz na 7 dni) — spróbuj później."
            }
            val plan = if (current == target) null else calories.prepareOverride(target, setOf(today, stored.dayKey))
            writeDecision(stored, index, receipt.copy(
                status = DecisionStatus.PENDING, previousOffset = current, decidedOnDayKey = today,
                pendingTarget = plan
            ))
        } else stored
        val pending = prepared.decisions[index]
        check(kcalOverride() == current) { "Ustawienie celu zmieniło się w trakcie korekty." }
        if (current != target) {
            withContext(Dispatchers.IO) {
                calories.commitIfCurrent(today, stored.report.intakeFingerprint) {
                    if (commitIfCurrent != null) commitIfCurrent.invoke(current, target)
                    else {
                        check(kcalOverride() == current) { "Ustawienie celu zmieniło się przed zapisem." }
                        setKcalOverride(target)
                    }
                }
            }
            check(kcalOverride() == target) { "Nie udało się potwierdzić wartości celu." }
        }
        pending.pendingTarget?.let { calories.applyPreparedOverride(target, it) }
        val decision = calories.refresh()
        val kcal = profileOrNull()?.let { DailyTargets.forToday(it, decision, 0, target).kcal }
        val note = "Naddatek/deficyt ustawiony na ${String.format(java.util.Locale.ROOT, "%+d", target)} kcal względem TDEE." +
            (kcal?.let { " Cel dnia bez kroków to ok. $it kcal." } ?: "")
        writeDecision(prepared, index, pending.copy(status = DecisionStatus.ACCEPTED, note = note, pendingTarget = null))
        return note
    }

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
                ch is Change.KcalOffset && decision != null &&
                    (decision.status == DecisionStatus.ACCEPTED ||
                        (decision.operationId != null && kcalOverride() == ch.newOffsetKcal)) &&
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

    suspend fun resetTrainerState() = withContext(NonCancellable) {
        mutex.withLock { reload() }
    }

    companion object {
        private const val DAY_MS = 24L * 3600 * 1000
        /** Najwyżej jedna zaakceptowana zmiana kcal z raportu w tylu ostatnich dniach (jak zasada „raz na 7 dni” silnika kalorii). */
        private const val CHECKIN_KCAL_INTERVAL_DAYS = 7L
    }
}
