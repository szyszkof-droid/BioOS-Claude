package com.bioos.modules.today

import com.bioos.ui.rememberLoadedState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.hr.MorningHrvService
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.strength.PlanState
import com.bioos.data.strength.TrainingService
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.cardio.effectiveMaxHr
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.Estimates
import com.bioos.domain.readiness.DayDecider
import com.bioos.domain.readiness.DayInputs
import com.bioos.domain.readiness.DayPlan
import com.bioos.domain.readiness.ReadinessMath
import com.bioos.reminder.CheckInReminder
import com.bioos.ui.profile.collectProfile
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val GREEN = Color(0xFF4ADE80)
private val YELLOW = Color(0xFFFACC15)
private val RED = Color(0xFFFF6B6B)
private val GRAY = Color(0xFF9CA3AF)

/**
 * Ekran „Dziś”: poranny briefing. Nie liczy niczego sam — czyta istniejące silniki:
 * decyzja dnia ([DayDecider]) z porannych zapisów ([ReadinessRepository]), trening z [TrainingService],
 * cele z [DailyTargets] (te same co na ekranie Dieta), przypomnienia z [CheckInReminder].
 */
class TodayModule : BioModule {
    override val id = "today"
    override val title = "Dziś"

    private lateinit var bus: BioEventBus
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var bodyRepo: com.bioos.data.body.BodyRepository
    private lateinit var calorieTargets: CalorieTargetService
    private lateinit var training: TrainingService
    private lateinit var readiness: ReadinessRepository
    private lateinit var morningHrv: MorningHrvService
    private lateinit var navigateTo: (String) -> Unit
    private lateinit var dao: com.bioos.data.db.BioDao

    override fun bind(deps: ModuleDeps) {
        bus = deps.bus; configRepo = deps.configRepo; profileRepo = deps.profileRepo; bodyRepo = deps.bodyRepository; calorieTargets = deps.calorieTargets
        training = deps.trainingService; readiness = deps.readiness; morningHrv = deps.morningHrv; navigateTo = deps.navigateTo; dao = deps.dao
    }

    /** Model poranka wspólny dla karty na Dziś i pełnego ekranu (2g1): szkic w [com.bioos.BioOsApp.morningDraft], zapis ISTNIEJĄCYMI mechanizmami ([com.bioos.domain.readiness.MorningSaver]). */
    private class MorningBundle(
        val state: com.bioos.ui.newui.NewMorningState,
        val saved: Boolean,
        val dateText: String,
        val baseline: com.bioos.domain.readiness.HrvBaseline?,
        val hasUnsavedChanges: Boolean,
        val onSaveAndClose: () -> Unit,
        val onDiscardChanges: () -> Unit
    )

    @Composable
    private fun rememberMorning(
        collapseWhenSaved: Boolean,
        prefillWeight: Boolean,
        onChange: (() -> Unit)?,
        onCloseAfterSave: (() -> Unit)? = null
    ): MorningBundle {
        val context = LocalContext.current
        val app = context.applicationContext as com.bioos.BioOsApp
        val draft = app.morningDraft
        val scope = rememberCoroutineScope()
        val records by readiness.records.collectAsState()
        val weights by profileRepo.weights.collectAsState()
        val todayKey = com.bioos.ui.newui.rememberDayKey()
        val todayRecord = records.firstOrNull { it.dayKey == todayKey }
        val baseline = ReadinessMath.baseline(records, todayKey)
        val decision = DayDecider.decide(DayInputs(todayRecord?.rmssdMs, baseline?.meanMs, todayRecord?.sleepHours, todayRecord?.readiness))
        val status = com.bioos.domain.readiness.MorningStatus.of(todayKey, todayRecord, weights)
        val todayWeight = weights.firstOrNull { it.dayKey == todayKey }?.weightKg

        // pola z dzisiejszego zapisu: wypełniane tylko gdy zmienił się dzień albo zapis (wpisany, a niezapisany tekst nie jest nadpisywany przy przejściu między widokami); po północy od nowa
        LaunchedEffect(todayKey, todayRecord?.sleepHours, todayRecord?.readiness) {
            val key = "$todayKey|${todayRecord?.sleepHours}|${todayRecord?.readiness}"
            if (draft.seededDay != key) {
                val newDay = draft.seededDay?.substringBefore('|') != todayKey
                draft.sleep = todayRecord?.sleepHours?.let { com.bioos.domain.format.PolishNumbers.dec1(it) } ?: ""
                draft.readiness = todayRecord?.readiness
                if (newDay) { draft.weight = ""; draft.message = null }
                draft.seededDay = key
            }
        }
        // pełny ekran: dzisiejsza waga w polu (drugi check-in tego samego dnia = „Zaktualizuj poranek”, waga nadpisuje dzisiejszy wpis)
        LaunchedEffect(todayKey, todayWeight, prefillWeight) { if (prefillWeight && todayWeight != null && draft.weight.isBlank()) draft.weight = com.bioos.domain.format.PolishNumbers.dec1(todayWeight.toDouble()) }

        val saver = remember(profileRepo, readiness) {
            com.bioos.domain.readiness.MorningSaver(
                saveWeight = { kg -> if (profileRepo.recordWeight(kg)) null else com.bioos.domain.nutrition.WeightInput.FAILED_MESSAGE },
                saveSleep = { h -> subjectiveError(readiness.recordSubjective(h, null)) },
                saveReadiness = { r -> subjectiveError(readiness.recordSubjective(null, r)) }
            )
        }
        val lastWeight = weights.lastOrNull()
        val tone = when (decision.plan) {
            DayPlan.FULL -> if (decision.factors == 0) com.bioos.ui.newui.BioTone.NEUTRAL else com.bioos.ui.newui.BioTone.OK
            DayPlan.REDUCED -> com.bioos.ui.newui.BioTone.NEUTRAL
            DayPlan.LIGHT -> com.bioos.ui.newui.BioTone.WARN; DayPlan.REST -> com.bioos.ui.newui.BioTone.DANGER
        }
        var pendingZeroSleepClose by remember { mutableStateOf<Boolean?>(null) }
        fun executeSave(closeOnSuccess: Boolean) {
            scope.launch {
                draft.saving = true
                try {
                    when (val o = saver.save(com.bioos.domain.readiness.MorningInput(draft.weight, draft.sleep, draft.readiness))) {
                        is com.bioos.domain.readiness.MorningOutcome.Invalid -> draft.show(o.message, true, o.step)
                        com.bioos.domain.readiness.MorningOutcome.NothingToSave -> draft.show("Wpisz wagę albo sen, albo wybierz gotowość.", true)
                        is com.bioos.domain.readiness.MorningOutcome.Done -> {
                            draft.show(o.message(), o.failed.isNotEmpty())
                            if (com.bioos.domain.readiness.MorningStep.WEIGHT in o.saved && !prefillWeight) draft.weight = ""
                            if (closeOnSuccess && o.failed.isEmpty()) onCloseAfterSave?.invoke()
                        }
                    }
                } finally { draft.saving = false }
            }
        }
        fun requestSave(closeOnSuccess: Boolean) {
            if (com.bioos.domain.readiness.MorningStatus.isZeroSleep(draft.sleep)) {
                pendingZeroSleepClose = closeOnSuccess
            } else {
                executeSave(closeOnSuccess)
            }
        }
        pendingZeroSleepClose?.let { shouldClose ->
            AlertDialog(
                onDismissRequest = { pendingZeroSleepClose = null },
                containerColor = com.bioos.ui.newui.BioTokens.Surface,
                title = { Text("0 h snu — na pewno zapisać?", color = com.bioos.ui.newui.BioTokens.Text) },
                text = { Text("Potwierdź, jeśli tej nocy w ogóle nie było snu.", color = com.bioos.ui.newui.BioTokens.TextSecondary) },
                confirmButton = {
                    TextButton(onClick = { pendingZeroSleepClose = null; executeSave(shouldClose) }) {
                        Text("Zapisz 0 h", color = com.bioos.ui.newui.BioTokens.Accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingZeroSleepClose = null }) { Text("Popraw") }
                }
            )
        }
        val hasUnsaved = com.bioos.domain.readiness.MorningStatus.hasUnsavedChanges(
            weightText = draft.weight,
            sleepText = draft.sleep,
            readiness = draft.readiness,
            savedWeightKg = todayWeight,
            savedSleepHours = todayRecord?.sleepHours,
            savedReadiness = todayRecord?.readiness
        )
        val discardChanges: () -> Unit = {
            draft.weight = if (prefillWeight && todayWeight != null) com.bioos.domain.format.PolishNumbers.dec1(todayWeight.toDouble()) else ""
            draft.sleep = todayRecord?.sleepHours?.let { com.bioos.domain.format.PolishNumbers.dec1(it) } ?: ""
            draft.readiness = todayRecord?.readiness
            draft.clearError()
        }
        val deleteToday: (() -> Unit)? = if (!collapseWhenSaved && status.saved) {
            {
                scope.launch {
                    draft.saving = true
                    try {
                        val deletedW = if (status.weight) profileRepo.deleteWeightForDay(todayKey) else false
                        val deletedS = if (status.sleep || status.readiness) readiness.deleteSubjectiveForDay(todayKey) else false
                        if (deletedW || deletedS) {
                            draft.clear()
                            draft.show("Usunięto dzisiejszy wpis poranka.", false)
                        } else {
                            draft.show("Nie znaleziono dzisiejszego wpisu do usunięcia.", true)
                        }
                    } finally { draft.saving = false }
                }
            }
        } else null
        val state = com.bioos.ui.newui.NewMorningState(
            weightText = draft.weight, onWeight = { draft.weight = it; draft.clearError() },
            weightInfo = "Ostatnia waga: " + (lastWeight?.let { "${com.bioos.domain.format.PolishNumbers.kg(it.weightKg)} (${com.bioos.domain.format.PolishDates.formatDayKey(it.dayKey)})" } ?: "—"),
            sleepText = draft.sleep, onSleep = { draft.sleep = it; draft.clearError() },
            readiness = draft.readiness, onReadiness = { draft.readiness = it; draft.clearError() },
            decisionTitle = decision.title, decisionTone = tone, decisionReasons = decision.reasons,
            missingReadings = todayRecord?.rmssdMs == null && todayRecord?.sleepHours == null && todayRecord?.readiness == null,
            saving = draft.saving, message = draft.message, messageIsError = draft.messageIsError,
            onSave = { requestSave(closeOnSuccess = false) },
            saveLabel = status.saveLabel(), savedLine = if (collapseWhenSaved) status.line() else null, onChange = if (collapseWhenSaved) onChange else null,
            weightError = draft.errorStep == com.bioos.domain.readiness.MorningStep.WEIGHT,
            sleepError = draft.errorStep == com.bioos.domain.readiness.MorningStep.SLEEP,
            onDeleteToday = deleteToday
        )
        val dateText = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.forLanguageTag("pl-PL")).format(Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault()))
        return MorningBundle(state, status.saved, dateText, baseline, hasUnsaved, { requestSave(closeOnSuccess = true) }, discardChanges)
    }

    /** Trasa `today:checkin` (nowy interfejs, 2g1): pełny ekran „Dziś: check-in poranny”; wstecz, „Pomiń dziś” i „Gotowe” wracają na Dziś (bez zapisu stanu). */
    @Composable
    fun RenderMorningCheckIn() {
        val profile = profileRepo.collectProfile() ?: return
        val closeToToday = { navigateTo(com.bioos.ui.nav.AppRoute.TODAY.id) }
        val bundle = rememberMorning(collapseWhenSaved = false, prefillWeight = true, onChange = null, onCloseAfterSave = closeToToday)
        LaunchedEffect(profile) { readiness.refresh() }
        com.bioos.ui.newui.NewMorningScreen(
            dateText = bundle.dateText, state = bundle.state, saved = bundle.saved,
            hrv = { HrvEntry(bundle.baseline) },
            hrvExtras = { H9Card(bus) },
            onClose = closeToToday,
            hasUnsavedChanges = bundle.hasUnsavedChanges,
            onSaveAndClose = bundle.onSaveAndClose,
            onDiscardChanges = bundle.onDiscardChanges
        )
    }

    /** Karta wejścia w pomiar HRV (nowy interfejs): stan protokołu jedną linią + przejście do planszy „Pomiar HRV”. */
    @Composable
    private fun HrvEntry(baseline: com.bioos.domain.readiness.HrvBaseline?) {
        val state by morningHrv.state.collectAsState()
        val hr by bus.heartRate.collectAsState()
        val records by readiness.records.collectAsState()
        val day = com.bioos.ui.newui.rememberDayKey()
        val attempts by remember(day, dao) { dao.observeHrvAttempts(day) }.collectAsState(initial = emptyList())
        val ui = com.bioos.domain.hrv.HrvScreenModel.build(state, hr, baseline, records, day, morningHrv.protocolParams, "")
            .withAttempts(attempts, records.firstOrNull { it.dayKey == day }?.hrvSessionId)
        val (summary, progress) = com.bioos.ui.newui.hrvEntrySummary(ui)
        val detail = listOfNotNull(summary.takeUnless { ui.last == null && ui.attemptsNote != null && ui.phase == com.bioos.domain.hrv.HrvPhase.IDLE },
            ui.attemptsNote).joinToString("\n")
        com.bioos.ui.newui.HrvEntryCard(detail, progress, isError = ui.messageIsError) { navigateTo(com.bioos.ui.nav.AppRoute.HRV.id) }
    }

    /** Trasa `today:hrv` (nowy interfejs, 3.1): plansza „Pomiar HRV” z TYM SAMYM [MorningHrvService]; wstecz wraca na poprzedni ekran. */
    @Composable
    fun RenderHrv(onBack: () -> Unit) {
        val context = LocalContext.current
        val state by morningHrv.state.collectAsState()
        val hr by bus.heartRate.collectAsState()
        val records by readiness.records.collectAsState()
        val todayKey = com.bioos.ui.newui.rememberDayKey()
        var message by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(hr.status) {
            if (hr.status == com.bioos.core.bus.SensorStatus.ERROR || hr.status == com.bioos.core.bus.SensorStatus.LIVE) {
                message = null
            }
        }
        val gate = com.bioos.ui.permissions.rememberPermissionGate(com.bioos.ui.permissions.Perms.ble(), "Bez zgody na Bluetooth połączenie z paskiem H9 nie jest możliwe.") { message = it }
        val battery = com.bioos.domain.hrv.BatteryReminder.status(com.bioos.sensors.H9Battery.changedAtMs(context), System.currentTimeMillis())
        val attempts by remember(todayKey, dao) { dao.observeHrvAttempts(todayKey) }.collectAsState(initial = emptyList())
        val ui = com.bioos.domain.hrv.HrvScreenModel.build(state, hr, ReadinessMath.baseline(records, todayKey), records, todayKey, morningHrv.protocolParams, battery.message)
            .withAttempts(attempts, records.firstOrNull { it.dayKey == todayKey }?.hrvSessionId)
        com.bioos.ui.newui.NewHrvScreen(
            ui,
            com.bioos.ui.newui.HrvActions(
                onBack = onBack,
                onStart = { morningHrv.reset(); morningHrv.start() },      // jak dotąd: odmowa startu kończy się stanem Failed z komunikatem
                onCancel = { morningHrv.cancel() },
                onClose = { morningHrv.reset() },
                onConnect = { gate { com.bioos.sensors.H9Control.start(context); message = "Łączenie z paskiem — zwilż elektrody i załóż pas." } },
                onDisconnect = { com.bioos.sensors.H9Control.stop(context); message = "Rozłączono pas." }
            ),
            deviceMessage = message
        )
    }

    private fun planColor(p: DayPlan) = when (p) {
        DayPlan.FULL -> GREEN
        DayPlan.REDUCED -> Color(0xFF60A5FA)
        DayPlan.LIGHT -> YELLOW
        DayPlan.REST -> RED
    }

    @Composable
    override fun RenderScreen() = RenderScreen(header = {})

    @Composable
    fun RenderScreen(header: @Composable (String) -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val profile = profileRepo.collectProfile() ?: return
        val config by configRepo.config.collectAsState()
        val records by readiness.records.collectAsState()
        val calorieDecision by calorieTargets.decision.collectAsState()
        val steps by bus.steps.collectAsState()
        val planState by training.plan.collectAsState()
        val week by training.week.collectAsState()
        val adjustments by training.adjustments.collectAsState()

        val nowMs = System.currentTimeMillis()
        val newUiOn = com.bioos.ui.newui.rememberNewUi((context.applicationContext as com.bioos.BioOsApp).newUi)
        val todayKey = if (newUiOn) com.bioos.ui.newui.rememberDayKey() else DayKeys.of(nowMs)
        val todayRecord = records.firstOrNull { it.dayKey == todayKey }
        val baseline = ReadinessMath.baseline(records, todayKey)
        val restingMedian = ReadinessMath.restingBaseline(records, todayKey)
        val decision = DayDecider.decide(DayInputs(todayRecord?.rmssdMs, baseline?.meanMs, todayRecord?.sleepHours, todayRecord?.readiness))

        LaunchedEffect(todayKey, profile) { calorieTargets.refresh() }
        LaunchedEffect(Unit) { readiness.refresh(); training.refreshBlock() }

        // pola wpisu snu i gotowości (podpowiedź z dzisiejszego zapisu)
        var sleepText by remember(todayRecord?.sleepHours, newUiOn) { mutableStateOf(todayRecord?.sleepHours?.let { if (newUiOn) com.bioos.domain.format.PolishNumbers.dec1(it) else "%.1f".format(Locale.US, it) } ?: "") }
        var readinessPick by remember(todayRecord?.readiness) { mutableStateOf(todayRecord?.readiness) }
        var message by remember { mutableStateOf<String?>(null) }
        var messageIsError by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        fun show(t: String, error: Boolean) { message = t; messageIsError = error }

        // trening dnia z planu (ten sam silnik i budżet czasu co ekran Siła)
        val readyPlan = (planState as? PlanState.Ready)?.stored
        var workoutSets by remember(planState, week, adjustments, config.maxStrengthSessionMinutes) { mutableStateOf<Int?>(null) }
        var workoutExercises by remember(planState, week, adjustments, config.maxStrengthSessionMinutes) { mutableIntStateOf(0) }
        LaunchedEffect(planState, week, adjustments, config.maxStrengthSessionMinutes) {
            val plan = (planState as? PlanState.Ready)?.stored
            if (plan == null) { workoutSets = null; workoutExercises = 0 }
            else {
                val raw = training.workoutFor(plan.nextDayIndex)
                val budgeted = com.bioos.domain.strength.SessionTimeEstimator.applyBudget(raw, config.maxStrengthSessionMinutes).adjusted
                workoutSets = budgeted.sumOf { it.sets }; workoutExercises = budgeted.size
            }
        }

        val targets = DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal)
        val dateText = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.forLanguageTag("pl-PL")).format(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))

        // NOWY INTERFEJS (flaga w Ustawieniach, domyślnie wyłączona): plansza „Dziś” (2b) — te same dane i silniki co poniżej; stary układ bez zmian.
        if (newUiOn) {
            val logs by dao.observeNutritionForDay(todayKey).collectAsState(initial = emptyList())
            val bioApp = context.applicationContext as com.bioos.BioOsApp
            val productsById by rememberLoadedState(emptyMap<Long, com.bioos.domain.products.ProductData>(), logs) {
                val ids = com.bioos.domain.nutrition.ExactMacroSums.referencedProductIds(logs)
                if (ids.isEmpty()) emptyMap() else runCatching {
                    ids.mapNotNull { id -> bioApp.productRepository.get(id)?.let { id to it } }.toMap()
                }.getOrDefault(emptyMap())
            }
            // brak wpisów dziennika = brak danych („—”), nie 0; ta sama dokładna suma co na ekranie Dieta
            val eaten = if (logs.isEmpty()) null else com.bioos.domain.nutrition.ExactMacroSums.sum(logs, productsById)
            // karta „Poranek” i pełny ekran „Dziś: check-in poranny” (2g1) dzielą jeden model (szkic, zapis, status); po zapisie karta zwija się do „Poranek zapisany ✓ · Zmień”
            val morningBundle = rememberMorning(collapseWhenSaved = true, prefillWeight = false, onChange = { navigateTo(com.bioos.ui.nav.AppRoute.MORNING.id) })
            val morning = morningBundle.state
            val day = readyPlan?.plan?.days?.getOrNull(readyPlan.nextDayIndex)
            val sets = workoutSets
            val hintPair: Pair<String?, com.bioos.ui.newui.BioTone> = if (readyPlan == null) null to com.bioos.ui.newui.BioTone.NEUTRAL else when (decision.plan) {
                DayPlan.FULL -> "Decyzja dnia: pełny plan." to com.bioos.ui.newui.BioTone.OK
                DayPlan.REDUCED -> ("Decyzja dnia: ok. 80% objętości" + (sets?.let { " (≈ ${(it * 0.8).roundToInt()} z $it serii)" } ?: "") + " — ciężary jak w planie, mniej serii.") to com.bioos.ui.newui.BioTone.NEUTRAL
                DayPlan.LIGHT -> "Decyzja dnia: lekki dzień — spacer, mobilność albo strefa 2 do 30 min zamiast pełnego treningu." to com.bioos.ui.newui.BioTone.WARN
                DayPlan.REST -> "Decyzja dnia: odpoczynek — bez treningu, sen i nawodnienie." to com.bioos.ui.newui.BioTone.DANGER
            }
            val openWorkouts by dao.observeOpenWorkouts().collectAsState(initial = emptyList())
            val strengthActive = openWorkouts.any { it.type == com.bioos.data.db.SessionType.STRENGTH }
            val exWord = com.bioos.domain.format.PolishNumbers.plural(workoutExercises, "ćwiczenie", "ćwiczenia", "ćwiczeń")
            val setsTxt = workoutSets?.let { "$it ${com.bioos.domain.format.PolishNumbers.plural(it, "seria", "serie", "serii")}" } ?: "— serii"
            val trainingState = com.bioos.ui.newui.NewTrainingState(
                summary = readyPlan?.let { "${day?.name ?: "Dzień planu"} (dzień ${it.nextDayIndex + 1} z ${it.plan.days.size}) • $workoutExercises $exWord, $setsTxt" },
                weekNote = week?.let { if (it.isDeload) "Tydzień deload — ${it.reason}" else "Tydzień ${it.weekInBlock} z ${it.accumulationWeeks} bloku" },
                hint = hintPair.first, hintTone = hintPair.second, loading = planState is PlanState.Loading || (readyPlan != null && sets == null), onOpen = { navigateTo("strength") },
                sessionActive = strengthActive
            )
            // karta „Serie” (2h): dzień aktywacji zapisany przy pierwszym pokazaniu; dane z day_status (strumień Room), bieżący dzień nieoceniany
            val appCtx = androidx.compose.ui.platform.LocalContext.current
            val activation = remember { com.bioos.data.history.SeriesActivation.ensure(appCtx, todayKey) }
            val statuses by dao.observeDayStatusSince(activation.minusDays(1).toString()).collectAsState(initial = emptyList())
            val excluded by remember(dao) { dao.observeIncompleteIntakes() }.collectAsState(initial = emptyList())
            val incomplete = remember(excluded) { excluded.map { it.dayKey }.toSet() }
            val seriesRows = com.bioos.domain.history.SeriesCard.build(
                activation, java.time.LocalDate.parse(todayKey),
                statuses.associate { java.time.LocalDate.parse(it.dayKey) to it.weightLogged },
                statuses.filterNot { it.dayKey in incomplete }.associate { java.time.LocalDate.parse(it.dayKey) to it.entriesComplete }
            )
            com.bioos.ui.newui.NewTodayScreen(
                header = { header(dateText) },
                series = seriesRows,
                estimateNote = when {
                    logs.any { Estimates.needsConfirmation(it.estimateSource, it.estimateConfirmed) } -> "Suma obejmuje wpisy do potwierdzenia."
                    logs.any { it.estimateSource == EstimateSource.AI || it.estimateSource == EstimateSource.OFFLINE } -> "Suma obejmuje wartości szacunkowe."
                    else -> null
                },
                targetKcal = targets.kcal, eatenKcal = eaten?.kcal,
                macros = listOf(
                    com.bioos.ui.newui.MacroBar("Białko", eaten?.proteinG, targets.proteinG, com.bioos.ui.newui.BioTokens.DataBlue),
                    com.bioos.ui.newui.MacroBar("Tłuszcz", eaten?.fatG, targets.fatG, com.bioos.ui.newui.BioTokens.Warn),
                    com.bioos.ui.newui.MacroBar("Węgle", eaten?.carbsG, targets.carbsG, com.bioos.ui.newui.BioTokens.Accent)
                ),
                goalLabel = profile.goal.label, morning = morning,
                hrv = { HrvEntry(baseline) },
                training = trainingState,
                more = {
                    val weights by profileRepo.weights.collectAsState()
                    val measurements by bodyRepo.measurements.collectAsState()
                    val hygiene = remember(todayKey, weights, records, measurements) {
                        com.bioos.domain.readiness.MeasurementGuide.evaluate(todayKey, weights, records, measurements)
                    }
                    MeasurementHygieneCard(hygiene, onOpenBody = { navigateTo("body_eval") })
                    H9Card(bus)
                    RemindersStatus(onOpenCheckIn = { navigateTo("checkin") })
                }
            )
            return
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Dziś", style = MaterialTheme.typography.titleLarge)
                Text(dateText, style = MaterialTheme.typography.bodySmall, color = GRAY)
            }

            // ---------- gotowość i decyzja dnia ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Gotowość na dziś", style = MaterialTheme.typography.titleSmall)
                        Text(decision.title, style = MaterialTheme.typography.titleLarge, color = planColor(decision.plan))
                        decision.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        if (todayRecord?.restingBpm != null) {
                            val med = restingMedian
                            Text(
                                "Tętno spoczynkowe dziś: ${todayRecord.restingBpm} BPM" + (med?.let { " (mediana 7 dni: $it)" } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = GRAY
                            )
                            if (med != null && med != config.restingBpm) {
                                TextButton(onClick = {
                                    val updated = config.copy(restingBpm = med)
                                    val (z2Min, z2Max) = HeartRateZones.zone2Karvonen(profile.ageYears, med, profile.effectiveMaxHr(config.hrMaxFormula), profile.sex)
                                    configRepo.updateConfig(updated.copy(zone2MinBpm = z2Min, zone2MaxBpm = z2Max))
                                    show("Tętno spoczynkowe w ustawieniach: $med BPM, strefa 2 przeliczona ($z2Min–$z2Max).", false)
                                }) { Text("Użyj $med BPM w strefach (teraz: ${config.restingBpm})") }
                            }
                        }
                        HorizontalDivider()
                        Text("Wpisz po przebudzeniu:", style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(
                            value = sleepText, onValueChange = { sleepText = it },
                            label = { Text("Sen tej nocy (godziny)") },
                            supportingText = { Text("Wpisujesz ręcznie — aplikacja nie mierzy snu.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Gotowość (1 = wyczerpany, 10 = pełen sił):", style = MaterialTheme.typography.bodySmall)
                        ReadinessPicker(selected = readinessPick, onPick = { readinessPick = it })
                        Button(
                            enabled = !saving,
                            onClick = {
                                val t = sleepText.trim().replace(',', '.')
                                val sleep = if (t.isEmpty()) null else t.toDoubleOrNull()
                                if (t.isNotEmpty() && sleep == null) { show("Sen: to nie jest liczba.", true); return@Button }
                                if (sleep == null && readinessPick == null) { show("Wpisz sen albo wybierz gotowość.", true); return@Button }
                                scope.launch {
                                    saving = true
                                    try {
                                        when (val r = readiness.recordSubjective(sleep, readinessPick)) {
                                            ReadinessRepository.SubjectiveOutcome.Saved -> show("Zapisano. Decyzja dnia przeliczona.", false)
                                            is ReadinessRepository.SubjectiveOutcome.Invalid -> show(r.message, true)
                                            is ReadinessRepository.SubjectiveOutcome.Failed -> show(r.message, true)
                                        }
                                    } finally { saving = false }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (saving) "Zapisuję…" else "Zapisz sen i gotowość") }
                        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (messageIsError) MaterialTheme.colorScheme.error else GREEN) }
                    }
                }
            }

            // ---------- poranny HRV ----------
            item { MorningHrvCard(morningHrv, bus, baseline, onNeedConnection = {}) }

            // ---------- trening dnia ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Trening dziś", style = MaterialTheme.typography.titleSmall)
                        when {
                            planState is PlanState.Loading -> Text("Wczytuję plan…", style = MaterialTheme.typography.bodySmall)
                            readyPlan == null -> Text("Nie masz jeszcze planu siłowego — wygeneruj go w zakładce Siła.", style = MaterialTheme.typography.bodySmall)
                            else -> {
                                val day = readyPlan.plan.days.getOrNull(readyPlan.nextDayIndex)
                                Text(
                                    "${day?.name ?: "Dzień planu"} (dzień ${readyPlan.nextDayIndex + 1} z ${readyPlan.plan.days.size}) • $workoutExercises ${com.bioos.domain.format.PolishNumbers.plural(workoutExercises, "ćwiczenie", "ćwiczenia", "ćwiczeń")}, ${workoutSets?.let { "$it ${com.bioos.domain.format.PolishNumbers.plural(it, "seria", "serie", "serii")}" } ?: "— serii"}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                week?.let { Text(if (it.isDeload) "Tydzień deload — ${it.reason}" else "Tydzień ${it.weekInBlock} z ${it.accumulationWeeks} bloku", style = MaterialTheme.typography.bodySmall, color = if (it.isDeload) YELLOW else GRAY) }
                                val sets = workoutSets
                                when (decision.plan) {
                                    DayPlan.FULL -> Text("Decyzja dnia: wykonaj plan bez zmian.", style = MaterialTheme.typography.bodySmall, color = GREEN)
                                    DayPlan.REDUCED -> Text(
                                        "Decyzja dnia: zrób ok. 80% objętości" + (sets?.let { " (≈ ${(it * 0.8).roundToInt()} z $it serii)" } ?: "") + " — ciężary jak w planie, mniej serii.",
                                        style = MaterialTheme.typography.bodySmall, color = planColor(DayPlan.REDUCED)
                                    )
                                    DayPlan.LIGHT -> Text("Decyzja dnia: lekki dzień — spacer, mobilność albo strefa 2 do 30 min zamiast pełnego treningu.", style = MaterialTheme.typography.bodySmall, color = YELLOW)
                                    DayPlan.REST -> Text("Decyzja dnia: odpoczynek — bez treningu, sen i nawodnienie.", style = MaterialTheme.typography.bodySmall, color = RED)
                                }
                                if (adjustments.isNotEmpty()) Text("Aktywne dodatkowe serie z Check-inu: " + adjustments.joinToString { "${it.group.label} +${it.extraSets}" }, style = MaterialTheme.typography.labelSmall, color = GRAY)
                            }
                        }
                        Text("Decyzja dnia jest podpowiedzią — plan w zakładce Siła nie zmienia się sam.", style = MaterialTheme.typography.labelSmall, color = GRAY)
                        Button(onClick = { navigateTo("strength") }, modifier = Modifier.fillMaxWidth()) { Text("Otwórz trening") }
                    }
                }
            }

            // ---------- jedzenie ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Cel żywieniowy na dziś (${profile.goal.label})", style = MaterialTheme.typography.titleSmall)
                        Text("${targets.kcal} kcal", style = MaterialTheme.typography.titleLarge)
                        Text("Białko ${targets.proteinG} g • tłuszcze ${targets.fatG} g • węglowodanów ${targets.carbsG} g", style = MaterialTheme.typography.bodyMedium)
                        Text("Te same liczby, co na ekranie Dieta (silnik adaptacyjnego TDEE).", style = MaterialTheme.typography.labelSmall, color = GRAY)
                        OutlinedButton(onClick = { navigateTo("nutrition") }, modifier = Modifier.fillMaxWidth()) { Text("Otwórz Dietę") }
                    }
                }
            }

            // ---------- H9 ----------
            item { H9Card(bus) }

            // ---------- przypomnienia ----------
            item { RemindersStatus(onOpenCheckIn = { navigateTo("checkin") }) }
        }
    }

    /** Wynik `ReadinessRepository.recordSubjective` na port „zapisano = null, inaczej komunikat błędu” ([com.bioos.domain.readiness.MorningSaver]). */
    private fun subjectiveError(r: ReadinessRepository.SubjectiveOutcome): String? = when (r) {
        ReadinessRepository.SubjectiveOutcome.Saved -> null
        is ReadinessRepository.SubjectiveOutcome.Invalid -> r.message
        is ReadinessRepository.SubjectiveOutcome.Failed -> r.message
    }

    @Composable
    private fun RemindersStatus(onOpenCheckIn: () -> Unit) {
        val context = LocalContext.current
        var tick by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val stop = CheckInReminder.observe(context) { tick++ }
            onDispose { stop() }
        }
        val status = remember(tick) { CheckInReminder.status(context) }
        val notifOk = remember(tick) { CheckInReminder.notificationsAllowed(context) }
        com.bioos.ui.newui.BioCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.bioos.ui.newui.BioSectionLabel("Przypomnienia")
                if (status.enabled) {
                    val next = status.nextAtMs?.let { DateTimeFormatter.ofPattern("EEEE dd.MM.yyyy HH:mm", Locale.forLanguageTag("pl-PL")).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }
                    Text("Niedzielne pomiary: WŁĄCZONE" + (next?.let { " • następne: $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.Accent)
                    if (!notifOk) Text("Powiadomienia dla BioOS są wyłączone — przypomnienie się nie pokaże.", style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.Danger)
                } else {
                    Text("Niedzielne pomiary: WYŁĄCZONE — można je włączyć w Postępy → Check-in.", style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.Warn)
                }
                status.lastStatus?.let { Text("Ostatnie zdarzenie: $it", style = MaterialTheme.typography.labelSmall, color = com.bioos.ui.newui.BioTokens.TextSecondary) }
                com.bioos.ui.newui.BioButton(
                    text = "Ustawienia przypomnień (Postępy → Check-in)",
                    onClick = onOpenCheckIn,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    kind = com.bioos.ui.newui.BioButtonKind.OUTLINED
                )
            }
        }
    }

    @Composable
    private fun MeasurementHygieneCard(
        status: com.bioos.domain.readiness.MeasurementHygieneStatus,
        onOpenBody: () -> Unit
    ) {
        val tone = when {
            status.allOptimal -> com.bioos.ui.newui.BioTone.OK
            status.checkInReady -> com.bioos.ui.newui.BioTone.NEUTRAL
            else -> com.bioos.ui.newui.BioTone.WARN
        }
        com.bioos.ui.newui.BioCard(tone = tone) {
            com.bioos.ui.newui.BioSectionLabel("Higiena pomiarów · 7 dni")
            Text(status.headline, style = MaterialTheme.typography.titleMedium, color = com.bioos.ui.newui.BioTokens.Text)
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                status.items.forEach { line ->
                    Text("• $line", style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.TextSecondary)
                }
            }
            if (!status.waistReady || !status.fullBodyReady) {
                com.bioos.ui.newui.BioButton(
                    text = "Uzupełnij obwody ciała",
                    onClick = onOpenBody,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    kind = com.bioos.ui.newui.BioButtonKind.OUTLINED
                )
            }
        }
    }
}
