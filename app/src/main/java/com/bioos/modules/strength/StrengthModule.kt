@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.modules.strength

import com.bioos.domain.strength.LivePanels
import com.bioos.reminder.StrengthRestTimer
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.*
import com.bioos.data.db.StrengthSetEntity
import com.bioos.ui.newui.SetContextControls
import com.bioos.domain.strength.LoadOptions
import com.bioos.domain.strength.LiveCoach
import com.bioos.domain.strength.SetRole
import com.bioos.domain.strength.ReturnState
import com.bioos.domain.strength.TrainingContext
import com.bioos.data.strength.TrainingService
import com.bioos.domain.strength.DoubleProgression
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.ProgressionDecision
import com.bioos.sensors.H9Control
import com.bioos.ui.profile.WeeklySplitCard
import com.bioos.ui.profile.collectProfile
import com.bioos.ui.newui.NewTrainingPlan
import com.bioos.ui.newui.ExtraExercisePicker
import com.bioos.ui.newui.ExerciseSwapScreen
import com.bioos.ui.newui.StrengthSummaryRoute
import com.bioos.domain.strength.PlanEditor
import com.bioos.domain.strength.PlanInputs
import com.bioos.ui.newui.ActiveSetScreen
import com.bioos.ui.newui.ActiveSetEditor
import com.bioos.ui.newui.ActiveSetHeart
import com.bioos.ui.newui.SetRestCard
import com.bioos.ui.newui.setKg
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioChipRow
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun stopH9AfterSession(status: com.bioos.core.bus.SensorStatus, stop: () -> Unit): Boolean {
    if (status != com.bioos.core.bus.SensorStatus.SCANNING && status != com.bioos.core.bus.SensorStatus.CONNECTING) return true
    return try {
        stop()
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}

// Zachowaj właściciela ostrzeżeń także w czasie odtwarzania aktywności, zanim Room zwróci dane.
private data class DraftWarnings(
    val movement: String, val session: Long?, val previousSet: Long, val stationRevision: Long,
    val technique: Boolean = false, val stop: Boolean = false
) : java.io.Serializable

private enum class StrengthPage { PLAN, SETTINGS, SERIES, PICK, SWAP, SUMMARY }

/**
 * Ekran Siła: trening dnia z planu (katalog ćwiczeń po stałych ID), rekomendacja ciężaru z double progression wraz z uzasadnieniem,
 * serie z objętości tygodnia, timer przerw, „Czuję się słabiej”, zamiennik jednym tapnięciem. Zalecenia są podpowiedzią —
 * każde pole można zmienić. Zostają: H9 live (tętno, bramka, HRR60), logowanie serii, historia sesji, Atlas ćwiczeń.
 */
class StrengthModule : BioModule {
    override val id = "strength"
    override val title = "Siła PRO"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var training: TrainingService
    private lateinit var readiness: com.bioos.data.readiness.ReadinessRepository
    private lateinit var navigateTo: (String) -> Unit

    override fun bind(deps: ModuleDeps) { attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets, deps.trainingService, deps.readiness); navigateTo = deps.navigateTo }

    private fun attach(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService, readinessRepo: com.bioos.data.readiness.ReadinessRepository) {
        this.bus = bus; this.dao = dao; this.configRepo = configRepo; this.profileRepo = profileRepo; this.training = trainingService; this.readiness = readinessRepo
    }

    private fun fmtKg(v: Float): String = com.bioos.domain.strength.StrengthFormat.kg(v)

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val hr by bus.heartRate.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val favorites by configRepo.favoriteExercises.collectAsState()
        val planState by training.plan.collectAsState()
        val week by training.week.collectAsState()

        val allSessions by dao.observeSessionsByType(SessionType.STRENGTH, limit = 40).collectAsState(initial = emptyList())
        val setCounts by dao.observeSetCounts().collectAsState(initial = emptyList())
        val customExercises by dao.observeCustomExerciseNames().collectAsState(initial = emptyList())

        // ---------- stan ekranu ----------
        var showHistoryTab by rememberSaveable { mutableStateOf(false) }
        var showAtlas by remember { mutableStateOf(false) }
        // nowy interfejs (3.2): „Atlas ćwiczeń” i ikona „i” otwierają osobną planszę Atlasu zamiast kart w ekranie; przy wyłączonej fladze bez zmian
        val appForAtlas = context.applicationContext as com.bioos.BioOsApp
        val newUiOn = com.bioos.ui.newui.rememberNewUi(appForAtlas.newUi)
        var page by rememberSaveable { mutableStateOf(StrengthPage.PLAN) }
        var swapOrigin by rememberSaveable { mutableStateOf(StrengthPage.PLAN) }
        var swapDay by rememberSaveable { mutableIntStateOf(0) }
        var swapPosition by rememberSaveable { mutableIntStateOf(0) }
        var swapId by rememberSaveable { mutableStateOf("") }
        var savingSwap by remember { mutableStateOf(false) }
        var swapError by remember { mutableStateOf<String?>(null) }
        fun openNewAtlas(ref: ExerciseRef) { appForAtlas.atlasOpenRequest.value = ref; navigateTo(com.bioos.ui.nav.AppRoute.ATLAS.id) }
        var selectedDay by rememberSaveable { mutableIntStateOf(-1) } // -1 = „następny” dzień planu
        var feelWeak by rememberSaveable { mutableStateOf(false) }
        var planMessage by remember { mutableStateOf<String?>(null) }
        val planFeedback = remember { SnackbarHostState() }
        var generating by remember { mutableStateOf(false) }
        var confirmRegenerate by remember { mutableStateOf(false) }
        var reloadTick by remember { mutableIntStateOf(0) }

        var sessionChecked by remember { mutableStateOf(false) }
        var activeSessionId by remember { mutableStateOf<Long?>(null) }
        var interrupted by remember { mutableStateOf<Pair<Long, Long>?>(null) }
        fun reviewIfInterrupted(id: Long, last: Long): Boolean {
            if (com.bioos.data.strength.SetWriter.continuous(last, System.currentTimeMillis())) return false
            interrupted = id to last
            return true
        }
        val activeSessionNow by rememberUpdatedState(activeSessionId)
        var inspectedHistorySessionId by rememberSaveable { mutableStateOf<Long?>(null) }
        var summaryFromHistory by rememberSaveable { mutableStateOf(false) }

        var selectedCategory by remember { mutableStateOf("★ Ulubione") }
        var exerciseName by rememberSaveable { mutableStateOf("") }
        var weightText by rememberSaveable { mutableStateOf("") }
        var repsText by rememberSaveable { mutableStateOf("") }
        var rirText by rememberSaveable { mutableStateOf("") }
        var skipDailyCorrectorToday by rememberSaveable { mutableStateOf(false) }
        var editedWeightFor by rememberSaveable { mutableStateOf<String?>(null) }
        var editedRepsFor by rememberSaveable { mutableStateOf<String?>(null) }
        var writing by remember { mutableStateOf(false) }
        var logMessage by remember { mutableStateOf<String?>(null) }

        var lastLoggedSetTimeMs by remember { mutableLongStateOf(0L) }
        var restSecondsElapsed by remember { mutableIntStateOf(0) }
        var rest by remember { mutableStateOf<StrengthRestTimer.Rest?>(null) }
        fun updateRest(value: StrengthRestTimer.Rest?) {
            rest = value
            StrengthRestTimer.update(context, value)
        }
        var peakBpmDuringSet by remember { mutableStateOf<Int?>(null) }
        var rirUnknown by rememberSaveable { mutableStateOf(false) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        val enteredRef = remember(exerciseName) { ExerciseRef.fromName(exerciseName) }
        val definitions by configRepo.customExerciseLibrary.definitions.collectAsState()
        val custom = definitions.firstOrNull { it.matchesName(enteredRef.key) }
        val currentRef = custom?.ref ?: enteredRef
        val preferences by remember(dao) { dao.observeStrengthPreferences() }.collectAsState(initial = null)
        val rows = preferences.orEmpty()
        val station = remember(currentRef.key, rows) { StationSettings.from(rows.find { it.movement == currentRef.key }) }
        val safety = rows.find { it.movement == StationSettings.READINESS }
        val condition = StationSettings.readiness(safety)
        val setContext = TrainingContext(station.current, condition, station.revision, safety?.revision ?: 0L)
        val stopped = condition == ReturnState.STOP
        val defaultRole = when {
            week?.isDeload == true -> SetRole.DELOAD
            feelWeak -> SetRole.LIGHT
            else -> SetRole.WORK
        }
        var role by rememberSaveable(currentRef.key, defaultRole) { mutableStateOf(defaultRole) }
        var warnings by rememberSaveable { mutableStateOf<DraftWarnings?>(null) }
        val effectiveRole = if (role == SetRole.WORK) defaultRole else role
        val latestKey by rememberUpdatedState(currentRef.key)
        val latestContext by rememberUpdatedState(setContext)
        var recommended by remember(currentRef.key, setContext) { mutableStateOf<ProgressionDecision?>(null) }
        val readyPlan = (planState as? PlanState.Ready)?.stored
        val dayIndex = readyPlan?.let { if (selectedDay in it.plan.days.indices) selectedDay else it.nextDayIndex } ?: 0
        var rawWorkout by remember(planState, dayIndex) { mutableStateOf<List<PlannedExercise>>(emptyList()) }
        val readinessRecords by readiness.records.collectAsState()
        val todayKey = com.bioos.ui.newui.rememberDayKey()
        val todayDecision = remember(readinessRecords, todayKey) {
            val todayRec = readinessRecords.firstOrNull { it.dayKey == todayKey }
            val base = com.bioos.domain.readiness.ReadinessMath.baseline(readinessRecords, todayKey)
            com.bioos.domain.readiness.DayDecider.decide(
                com.bioos.domain.readiness.DayInputs(todayRec?.rmssdMs, base?.meanMs, todayRec?.sleepHours, todayRec?.readiness)
            )
        }
        val dailyCorrectorResult = remember(rawWorkout, todayDecision, config.dailyStrengthCorrectorEnabled, skipDailyCorrectorToday) {
            com.bioos.domain.strength.DailyStrengthCorrector.apply(
                workout = rawWorkout,
                decision = todayDecision,
                enabled = config.dailyStrengthCorrectorEnabled,
                skippedToday = skipDailyCorrectorToday
            )
        }
        val budgetResult = remember(dailyCorrectorResult.adjusted, config.maxStrengthSessionMinutes) {
            com.bioos.domain.strength.SessionTimeEstimator.applyBudget(
                workout = dailyCorrectorResult.adjusted,
                maxMinutes = config.maxStrengthSessionMinutes
            )
        }
        val workout = budgetResult.adjusted
        var exerciseTrends by remember(planState, dayIndex) { mutableStateOf<Map<String, com.bioos.domain.strength.ExerciseTrend>>(emptyMap()) }
        var loadingWorkout by remember(planState, dayIndex) { mutableStateOf(true) }
        var workoutError by remember(planState, dayIndex) { mutableStateOf(false) }
        val ownRest = custom?.restSeconds?.takeIf { newUiOn }
        val currentRest: IntRange = ownRest?.let { it..it } ?: currentRef.exercise?.restSeconds ?: com.bioos.ui.newui.OWN_REST_SECONDS..180

        fun shownWeight(w: Float) = if (feelWeak && w > 0f)
            LoadOptions.lighter(w, 0.9f, station.current) ?: w else w
        fun selectable(d: ProgressionDecision) =
            !stopped && d.displayedLoad(feelWeak, station.current) != null
        fun weakMode(enabled: Boolean) {
            if (feelWeak == enabled) return
            feelWeak = enabled
            weightText = ""
            editedWeightFor = null
            recommended = null
        }

        // ---------- ładowanie ----------
        LaunchedEffect(Unit) {
            val active = dao.getActiveSession(SessionType.STRENGTH)
            if (active != null) {
                activeSessionId = active.id
                val existing = dao.getSetsForSession(active.id)
                val latest = existing.lastOrNull()
                lastLoggedSetTimeMs = latest?.timestampMs ?: active.startedAtMs
                if (!reviewIfInterrupted(active.id, lastLoggedSetTimeMs) && latest != null) {
                    rest = StrengthRestTimer.restore(context, active.id, latest.id, latest.timestampMs)
                    restSecondsElapsed = ((System.currentTimeMillis() - latest.timestampMs) / 1000L)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                }
            }
            sessionChecked = true
        }

        // blok treningowy (tydzień narastania / deload, w tym automatyczny przy objawach przemęczenia) — rusza dopiero, gdy istnieje plan lub trwająca sesja
        LaunchedEffect(profile.experience, profile.priorities, planState, activeSessionId, reloadTick) {
            if (planState is PlanState.Ready || activeSessionId != null) training.refreshBlock()
        }

        // trening dnia: serie z objętości tygodnia + rekomendacje z progresji; trwająca sesja nie wpływa na rekomendacje
        LaunchedEffect(planState, dayIndex, week, sessionChecked, reloadTick, rows, activeSessionId) {
            if (!sessionChecked) return@LaunchedEffect
            loadingWorkout = true
            workoutError = false
            try {
                if (planState is PlanState.Ready) {
                    rawWorkout = training.workoutFor(dayIndex, activeSessionNow)
                    exerciseTrends = training.exerciseTrends(activeSessionNow)
                } else {
                    rawWorkout = emptyList()
                    exerciseTrends = emptyMap()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (!newUiOn) throw e
                rawWorkout = emptyList()
                exerciseTrends = emptyMap()
                workoutError = true
            } finally { loadingWorkout = false }
        }

        // podpowiedź dla aktualnego ćwiczenia (z planu albo z historii ćwiczenia spoza planu)
        com.bioos.ui.strength.RecommendationSync(
            exerciseKey = currentRef.key, exerciseName = currentRef.name, workout = workout, feelWeak = feelWeak, sessionChecked = sessionChecked,
            historyRevision = reloadTick,
            scopeKey = setContext,
            recommendationFor = {
                val decision = training.recommendationFor(currentRef, activeSessionNow)
                if (newUiOn && custom != null && station.current == null && decision.kind == com.bioos.domain.strength.ProgressionKind.START)
                    decision.copy(weightKg = custom.startKg ?: decision.weightKg, targetReps = custom.startReps ?: decision.targetReps)
                else decision
            }, shownWeight = { shownWeight(it) }
        ) { d, w, r ->
            recommended = d
            if (d != null && !selectable(d) && (stopped || editedWeightFor != currentRef.key)) {
                weightText = ""
            } else if (w != null && editedWeightFor != currentRef.key) {
                weightText = if (newUiOn && d != null) setKg(shownWeight(d.weightKg)) else w
                editedWeightFor = null
            }
            if (r != null && (!newUiOn || editedRepsFor != currentRef.key)) {
                repsText = r
                editedRepsFor = null
            }
        }

        // pierwszy dzień z planu jako aktualne ćwiczenie
        LaunchedEffect(workout) {
            if (exerciseName.isBlank() && activeSessionId == null) workout.firstOrNull()?.let { exerciseName = it.ref.name }
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(1000L)
                val now = System.currentTimeMillis()
                nowMs = now
                if (activeSessionNow != null && lastLoggedSetTimeMs > 0L) {
                    val sec = ((now - lastLoggedSetTimeMs) / 1000L).toInt().coerceAtLeast(0)
                    restSecondsElapsed = sec

                } else restSecondsElapsed = 0
            }
        }

        LaunchedEffect(hr) {
            if (hr.isFresh()) {
                val bpm = hr.bpm ?: return@LaunchedEffect
                val currentPeak = peakBpmDuringSet
                if (currentPeak == null || bpm > currentPeak) peakBpmDuringSet = bpm
            }
        }

        // ćwiczenie wybrane w Atlasie („Użyj w treningu”) albo przywracane po powrocie z niego: ustawiane jako bieżące, jednorazowo
        val pendingExercise by appForAtlas.pendingExercise.collectAsState()
        LaunchedEffect(pendingExercise) { pendingExercise?.let {
            exerciseName = it.name
            if (newUiOn) page = StrengthPage.SERIES
            appForAtlas.pendingExercise.value = null
        } }

        val loadedSets = androidx.compose.runtime.key(activeSessionId) {
            val sid = activeSessionId
            if (sid == null) emptyList() else remember(dao, sid) {
                dao.observeSetsForSession(sid)
            }.collectAsState(initial = null).value
        }
        val activeSets = loadedSets.orEmpty()
        val draftReady = sessionChecked && preferences != null && loadedSets != null
        val owner = DraftWarnings(currentRef.key, activeSessionId, activeSets.firstOrNull()?.id ?: 0L, station.revision)
        val flags = warnings?.takeIf { it.copy(technique = false, stop = false) == owner }
        val differentDraft = warnings != null && flags == null
        val issue = flags?.technique == true
        val stop = flags?.stop == true
        fun updateFlags(technique: Boolean? = null, halted: Boolean? = null) {
            if (writing || !draftReady || differentDraft) return
            val current = warnings ?: owner
            val next = current.copy(technique = technique ?: current.technique, stop = halted ?: current.stop)
            warnings = next.takeIf { it.technique || it.stop }
        }

        val inspectedHistorySets by remember(inspectedHistorySessionId, showHistoryTab, page) {
            val sid = inspectedHistorySessionId
            if (sid != null && showHistoryTab && page != StrengthPage.SUMMARY) dao.observeSetsForSession(sid) else flowOf(emptyList())
        }.collectAsState(initial = emptyList())

        val doneByKey = activeSets.filter { it.role.countsForVolume }.groupingBy { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key }.eachCount()

        val isFresh = hr.isFresh(nowMs)
        val liveBpm = if (isFresh) hr.bpm else null
        val ageSec = hr.ageSeconds(nowMs)
        val firstSetOpen = newUiOn && page == StrengthPage.SERIES && sessionChecked && activeSessionId == null
        DisposableEffect(bus, firstSetOpen) {
            bus.setFirstStrengthSetOpen(firstSetOpen)
            onDispose { bus.setFirstStrengthSetOpen(false) }
        }
        val zoneAlert by bus.strengthZoneAlert.collectAsState()
        val zone5Threshold = zoneAlert?.takeIf { it.sessionId == activeSessionId && isFresh && config.zone5AlertEnabled }?.threshold
        val isHighHrAlert = isFresh && liveBpm != null && liveBpm >= config.hrAlertBpm
        val isBelowGate = isFresh && liveBpm != null && liveBpm <= config.strengthRestGateBpm

        val latestSet = activeSets.firstOrNull()
        LaunchedEffect(latestSet, activeSessionId, hr.lastPacketTimestampMs) {
            val row = latestSet ?: return@LaunchedEffect
            val at = hr.lastPacketTimestampMs
            if (row.sessionId == activeSessionId && row.startBpm != null && row.hrrSampleAtMs == null &&
                at - row.timestampMs in 58_000L..65_999L && System.currentTimeMillis() - at in 0L..5_000L) {
                try { dao.recordRecovery(row, at, hr.bpm ?: return@LaunchedEffect) }
                catch (_: android.database.SQLException) { logMessage = "Nie zapisano pomiaru HRR60." }
            }
        }
        val liveSet = latestSet?.takeIf {
            it.matchesLive(activeSessionId, currentRef.key, station.current?.identity) &&
                SetWriter.continuous(it.timestampMs, nowMs.coerceAtLeast(lastLoggedSetTimeMs)) &&
                !stopped && !stop && !issue && effectiveRole == SetRole.WORK
        }
        val measuredHrr60Drop = liveSet?.takeIf { it.hrrSampleAtMs != null }?.hrr60DropBpm
        val curW = weightText.replace(",", ".").toFloatOrNull() ?: 0f
        var applied by rememberSaveable { mutableStateOf<Long?>(null) }
        val consumed = applied != null && applied == liveSet?.id
        val suggestedLiveWeight = if (consumed || hr.rhythmJumpsCount > 0) null
            else LiveCoach.suggestedWeight(curW, measuredHrr60Drop, liveSet?.reserve, station.current)
        val liveCoachAdvice = when {
            stopped || stop -> "STOP. Nie kontynuuj serii."
            consumed -> "Zastosowano korektę ciężaru. Przed kolejną serią sprawdź ustawienia."
            else -> LiveCoach.advice(hr.rhythmJumpsCount, measuredHrr60Drop, curW, liveSet?.reserve, config.strengthRestGateBpm, station.current)
        }
        val liveNow by rememberUpdatedState(liveSet)
        val suggestionNow by rememberUpdatedState(suggestedLiveWeight)
        fun applyLive(value: Float) {
            val row = liveSet ?: return
            val current = weightText.replace(",", ".").toFloatOrNull()
            if (writing || applied == row.id || current != curW || latestKey != currentRef.key || latestContext != setContext ||
                liveNow != row || value != suggestionNow || !SetWriter.continuous(row.timestampMs, System.currentTimeMillis())) return
            weightText = if (newUiOn) setKg(value) else fmtKg(value)
            editedWeightFor = currentRef.key
            applied = row.id
        }

        val ownCatalog = remember(favorites, customExercises) {
            linkedMapOf<String, List<String>>().apply {
                put("★ Ulubione", favorites.map { ExerciseRef.fromKey(it).name }.sorted())
                put("Moje ostatnie", customExercises.take(20))
                MuscleGroup.entries.forEach { g -> put(g.label, ExerciseCatalog.byGroup(g).map { it.namePl }) }
            }
        }

        fun clearRestState() {
            lastLoggedSetTimeMs = 0L
            restSecondsElapsed = 0
            updateRest(null)
        }
        fun stopScanningH9IfIdle() {
            if (!stopH9AfterSession(bus.heartRate.value.status) { H9Control.stop(context) }) {
                // Przejście do podsumowania zastępuje komunikat sesji. Zgłoś błąd pasa niezależnie.
                android.widget.Toast.makeText(context, "Nie udało się zatrzymać wyszukiwania pasa H9. Sprawdź połączenie.",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }

        fun swap(item: PlannedExercise) {
            if (newUiOn) {
                swapId = item.ref.id ?: return
                swapDay = dayIndex
                swapPosition = item.position
                swapOrigin = page
                swapError = null
                page = StrengthPage.SWAP
                return
            }
            scope.launch {
                val feedback = when (val r = training.swapExercise(dayIndex, item.position)) {
                    is TrainingService.SwapOutcome.Swapped -> "Zamieniono ${item.ref.name} na ${r.newName}."
                    is TrainingService.SwapOutcome.NoAlternative -> r.message
                }
                planMessage = feedback
            }
        }

        fun backToPlan() { page = StrengthPage.PLAN; showHistoryTab = false }
        fun openHistory() { page = StrengthPage.SETTINGS; showHistoryTab = true }
        fun openSummary(id: Long, fromHistory: Boolean) {
            inspectedHistorySessionId = id
            summaryFromHistory = fromHistory
            page = StrengthPage.SUMMARY
        }
        fun writeWorkout(block: suspend () -> Unit) {
            if (writing || !sessionChecked) return
            writing = true
            scope.launch {
                try { withContext(NonCancellable) { block() } }
                catch (_: com.bioos.data.strength.WorkoutChanged) {
                    logMessage = "Stan treningu się zmienił. Sprawdź ostatnią serię przed ponowieniem."
                }
                catch (e: android.database.SQLException) { logMessage = "! Błąd bazy danych. Sprawdź listę zapisanych serii." }
                finally { writing = false }
            }
        }
        interrupted?.let { (id, last) ->
            fun later() { interrupted = null; backToPlan() }
            AlertDialog(
                onDismissRequest = ::later,
                title = { Text("Niedokończony wcześniejszy trening") },
                text = { Text("Ostatni zapis · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last))}. Przerwa trwa co najmniej dobę lub zmienił się zegar. Zakończ poprzednią sesję na ostatnim zapisie, aby zacząć nową. Serie pozostaną w historii.") },
                confirmButton = {
                    TextButton(onClick = {
                        writeWorkout {
                            if (dao.closeInterruptedStrength(id, last)) {
                                activeSessionId = null
                                clearRestState()
                                stopScanningH9IfIdle()
                                reloadTick++
                                logMessage = "Poprzednia sesja jest w historii. Możesz zacząć nowy trening."
                            } else logMessage = "Sesja uległa zmianie. Sprawdź historię."
                            later()
                        }
                    }, enabled = sessionChecked && !writing) { Text("Zakończ poprzednią") }
                },
                dismissButton = { TextButton(onClick = ::later, enabled = !writing) { Text("Wróć do planu") } }
            )
        }
        fun changeTechnique(set: StrengthSetEntity) = writeWorkout {
            logMessage = if (dao.reviseTechnique(set, set.techniqueIssue != true)) {
                reloadTick++
                "Zmieniono oznaczenie techniki."
            } else "Seria się zmieniła. Sprawdź stan."
        }
        var pendingStation by remember(owner, warnings) { mutableStateOf<StationSettings?>(null) }
        fun applyStation(next: StationSettings) = writeWorkout {
            if (dao.setStrengthPreference(currentRef.key, next.encode(), station.revision)) {
                warnings = null
                weightText = ""
                editedWeightFor = null
                applied = null
                reloadTick++
                logMessage = "Zmieniono sprzęt. Sprawdź ciężar przed zapisem."
            } else logMessage = "Sprzęt się zmienił. Wybierz ponownie."
        }
        pendingStation?.let { next ->
            AlertDialog(
                onDismissRequest = { pendingStation = null },
                title = { Text("Zmienić sprzęt i odrzucić oznaczenia?") },
                text = { Text("Niezapisany STOP lub problem z techniką dotyczy obecnej serii. Zapisz ją przed zmianą sprzętu, jeśli chcesz zachować oznaczenia.") },
                confirmButton = {
                    TextButton(onClick = { pendingStation = null; applyStation(next) }, enabled = !writing) {
                        Text("Odrzuć oznaczenia i zmień sprzęt")
                    }
                },
                dismissButton = { TextButton(onClick = { pendingStation = null }) { Text("Zachowaj serię") } }
            )
        }
        @Composable
        fun contextPanel() {
            if (!draftReady) return
            if (differentDraft) {
                Text("Niezapisane oznaczenia dotyczą innej serii. Wróć do niej lub je odrzuć.")
                TextButton(onClick = { warnings = null }, enabled = !writing) { Text("Odrzuć poprzednie oznaczenia") }
                return
            }
            SetContextControls(currentRef.key, station, condition, effectiveRole, { role = it },
                issue, { updateFlags(technique = it) }, stop, { updateFlags(halted = it) },
                onStation = { next ->
                    if (next.current != station.current && !writing) {
                        if (flags != null) pendingStation = next else applyStation(next)
                    }
                },
                onReturn = { mode -> writeWorkout {
                    if (dao.setStrengthPreference(StationSettings.READINESS, mode.name, setContext.safetyRevision)) {
                        editedWeightFor = null
                        weightText = ""
                        reloadTick++
                        logMessage = mode.reason ?: "Zmieniono gotowość."
                    } else logMessage = "Gotowość się zmieniła. Sprawdź stan."
                } },
                last = activeSets.firstOrNull { it.movementKey == currentRef.key && it.loadIdentity == station.current?.identity },
                onFlag = ::changeTechnique
            )
            if (effectiveRole != role) Text("Dziś serie robocze zapiszą się jako ${effectiveRole.label.lowercase()}.")
            recommended?.displayedReason(feelWeak)?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        var pendingWeightConfirm by remember(currentRef.key, setContext, weightText, repsText, rirText, role, issue, stop) { mutableStateOf<String?>(null) }

        fun saveSet(forceConfirmed: Boolean = false) {
            if (!draftReady || differentDraft || pendingStation != null) return
            activeSessionId?.let { if (lastLoggedSetTimeMs > 0 && reviewIfInterrupted(it, lastLoggedSetTimeMs)) return }
            if (stopped) { logMessage = condition.reason; return }
            val name = currentRef.name
            when (val entry = com.bioos.domain.strength.SetEntry.validate(name, weightText, repsText, if (rirUnknown) "0" else rirText)) {
                is com.bioos.domain.strength.SetEntryResult.Error -> logMessage = entry.message
                is com.bioos.domain.strength.SetEntryResult.Ok -> {
                    val kg = entry.weightKg; val reps = entry.reps; val rir = if (rirUnknown) -1 else entry.rir
                    if (station.current?.let { it.levels.isNotEmpty() && kg !in it.levels } == true) {
                        logMessage = "Wybierz dostępny ciężar lub sprawdź sprzęt."
                        return
                    }
                    val recKg = recommended?.weightKg?.let { shownWeight(it) }
                    if (!forceConfirmed) {
                        when {
                            com.bioos.domain.strength.SetEntry.isSuspiciousWeight(kg, recKg) -> {
                                pendingWeightConfirm = "Wpisano ${setKg(kg)} kg — to ponad 2× zalecany ciężar (${setKg(recKg!!)} kg). Na pewno zapisać?"
                                return
                            }
                            com.bioos.domain.strength.SetEntry.isZeroOnWeighted(kg, recKg) -> {
                                pendingWeightConfirm = "Wpisano 0 kg przy ćwiczeniu z zalecanym obciążeniem (${setKg(recKg!!)} kg). Na pewno zapisać?"
                                return
                            }
                        }
                    }
                    // Jednorazowy zamiennik lub ruch spoza dzisiejszego planu nie dziedziczy jego wersji.
                    val planned = readyPlan?.takeIf { plan ->
                        plan.plan.days.getOrNull(dayIndex)?.items?.any { it.exerciseId == currentRef.id } == true
                    }
                    val intent = SetWriter.Intent(currentRef.key, setContext, effectiveRole, planned?.createdAtMs,
                        issue, stop, expectedPlan = planned, previousSetId = owner.previousSet)
                    writeWorkout {
                        val now = System.currentTimeMillis()
                        var h9NoPermission = false
                        val saved = com.bioos.data.strength.SetWriter(dao).save(
                            activeSessionId = activeSessionId, lastLoggedMs = lastLoggedSetTimeMs, nowMs = now,
                            exerciseName = name, exerciseId = currentRef.id, weightKg = kg, reps = reps, rir = rir,
                            peakBpm = peakBpmDuringSet, liveBpm = liveBpm, hrr60DropBpm = null,
                            intent = intent
                        ) {
                            // pas H9 łączymy tylko, gdy jest zgoda Bluetooth (proszona na ekranie Dziś); brak zgody to komunikat, nie cisza
                            h9NoPermission = !H9Control.start(context)
                        }
                        val sid = saved.sessionId
                        activeSessionId = sid
                        com.bioos.core.log.BioLog.i("Siła: zapisano serię")
                        lastLoggedSetTimeMs = now
                        restSecondsElapsed = 0
                        updateRest(StrengthRestTimer.Rest(sid, saved.setId, now, currentRest.first))
                        peakBpmDuringSet = liveBpm
                        val autoAdvance = !intent.stop && !intent.techniqueIssue && intent.role != SetRole.WARMUP
                        warnings = null
                        rirUnknown = false
                        weightText = if (newUiOn) setKg(kg) else fmtKg(kg)
                        rirText = ""
                        logMessage = "Zapisano: ${custom?.name ?: name} ${if (newUiOn) setKg(kg) else fmtKg(kg)} kg × $reps (RIR ${rir.takeIf { it >= 0 } ?: "—"})." +
                            when {
                                saved.observerFailed -> " Nie udało się uruchomić pasa H9. Połącz go na ekranie Dziś."
                                h9NoPermission -> " Brak zgody Bluetooth. Połącz pas H9 na ekranie Dziś."
                                else -> ""
                            }
                        // po wykonaniu zaplanowanych serii przechodzimy do następnego ćwiczenia z planu
                        val updated = dao.getSetsForSession(sid)
                        val doneNow = updated.filter { it.role.countsForVolume }.groupingBy { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key }.eachCount()
                        if (autoAdvance) com.bioos.domain.strength.SetEntry.nextAfterSet(workout, doneNow, currentRef.key)?.let { next ->
                            exerciseName = next.ref.name
                            logMessage = (logMessage ?: "") + " Następne: ${next.ref.name}."
                        }
                    }
                }
            }
        }

        if (pendingWeightConfirm != null) {
            AlertDialog(
                onDismissRequest = { pendingWeightConfirm = null },
                containerColor = BioTokens.Surface,
                title = { Text("Potwierdź ciężar", color = BioTokens.Text) },
                text = { Text(pendingWeightConfirm ?: "", color = BioTokens.TextSecondary) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingWeightConfirm = null
                        saveSet(forceConfirmed = true)
                    }) { Text("Zapisz", color = BioTokens.Accent) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingWeightConfirm = null }) { Text("Popraw") }
                }
            )
        }

        fun undoLastSet() {
            val last = activeSets.firstOrNull() ?: return
            val sid = activeSessionId ?: return
            writeWorkout {
                if (dao.removeStrengthSet(last, false, true)) {
                    com.bioos.core.log.BioLog.i("Siła: cofnięto ostatnią serię")
                    updateRest(null)
                    val remaining = dao.getSetsForSession(sid)
                    if (remaining.isEmpty()) clearRestState()
                    else lastLoggedSetTimeMs = remaining.last().timestampMs
                    logMessage = "Cofnięto ostatnią serię (${last.exerciseName})."
                } else logMessage = "Seria się zmieniła. Sprawdź bieżący stan przed ponowieniem."
            }
        }

        fun editLoggedSet(set: com.bioos.data.db.StrengthSetEntity, kg: Float, reps: Int, rir: Int) {
            writeWorkout {
                if (dao.reviseStrengthSet(set, false, kg, reps, rir)) {
                    com.bioos.core.log.BioLog.i("Siła: zaktualizowano serię")
                    logMessage = "Zaktualizowano serię: ${setKg(kg)} kg × $reps (RIR ${rir.takeIf { it >= 0 } ?: "—"})."
                } else logMessage = "Nie zapisano zmiany. Sprawdź serię i zakres sprzętu użytego w tej serii."
            }
        }

        fun deleteLoggedSet(set: com.bioos.data.db.StrengthSetEntity) {
            val sid = activeSessionId ?: return
            writeWorkout {
                if (dao.removeStrengthSet(set, false, false)) {
                    com.bioos.core.log.BioLog.i("Siła: usunięto serię")
                    updateRest(null)
                    val remaining = dao.getSetsForSession(sid)
                    if (remaining.isEmpty()) clearRestState()
                    else lastLoggedSetTimeMs = remaining.last().timestampMs
                    logMessage = "Usunięto serię (${set.exerciseName})."
                } else logMessage = "Seria się zmieniła. Sprawdź bieżący stan przed ponowieniem."
            }
        }

        fun cancelSession() {
            val sid = activeSessionId ?: return
            writeWorkout {
                dao.deleteStrengthSession(sid)
                com.bioos.core.log.BioLog.i("Siła: anulowano i usunięto sesję")
                activeSessionId = null; clearRestState(); stopScanningH9IfIdle()
                if (newUiOn) {
                    editedWeightFor = null
                    editedRepsFor = null
                    weightText = ""
                    repsText = ""
                    backToPlan()
                    planFeedback.currentSnackbarData?.dismiss()
                    scope.launch { planFeedback.showSnackbar("Anulowano i usunięto sesję treningową.", duration = SnackbarDuration.Short) }
                }
                reloadTick++
                logMessage = "Sesja została anulowana i usunięta."
            }
        }

        fun finishSession() {
            val sid = activeSessionId ?: return
            if (lastLoggedSetTimeMs > 0 && reviewIfInterrupted(sid, lastLoggedSetTimeMs)) return
            val hadSets = activeSets.isNotEmpty()
            val onlyWarmUps = hadSets && activeSets.none { it.role.countsForVolume }
            val plannedKeys = workout.map { it.ref.key }.toSet()
            val hadPlannedSets = if (plannedKeys.isNotEmpty()) {
                activeSets.any { it.role.countsForVolume && it.movementKey in plannedKeys }
            } else hadSets && !onlyWarmUps
            val day = dayIndex
            writeWorkout {
                dao.finishSession(sid, System.currentTimeMillis())
                com.bioos.core.log.BioLog.i("Siła: zakończono sesję")
                activeSessionId = null; clearRestState(); stopScanningH9IfIdle()
                if (newUiOn) {
                    editedWeightFor = null
                    editedRepsFor = null
                    weightText = ""
                    repsText = ""
                }
                if (hadPlannedSets && readyPlan != null) training.finishDay(day) // rotacja do następnego dnia planu tylko przy wykonaniu pozycji z planu
                selectedDay = -1
                if (newUiOn) openSummary(sid, false)
                reloadTick++
                logMessage = when {
                    onlyWarmUps -> "Zapisano rozgrzewkę. Dzień planu pozostaje ten sam."
                    hadPlannedSets -> "Sesja zakończona. Następny dzień planu wybrany automatycznie."
                    hadSets -> "Sesja zakończona (tylko ćwiczenia spoza planu — dzień planu pozostaje ten sam)."
                    else -> "Sesja zakończona (bez serii)."
                }
            }
        }

        fun leaveSwap() { if (!savingSwap) page = swapOrigin }
        androidx.activity.compose.BackHandler(enabled = newUiOn && page != StrengthPage.PLAN) {
            when {
                page == StrengthPage.SWAP -> leaveSwap()
                page == StrengthPage.SUMMARY && summaryFromHistory -> openHistory()
                else -> backToPlan()
            }
        }
        if (newUiOn && page == StrengthPage.SUMMARY) {
            DisposableEffect(Unit) { onDispose { reloadTick++ } }
            val clearDeletedSummary: () -> Unit = {
                inspectedHistorySessionId = null
                if (summaryFromHistory) openHistory() else backToPlan()
            }
            StrengthSummaryRoute(dao, inspectedHistorySessionId, ::openHistory, ::backToPlan, definitions,
                onSystemBack = { if (summaryFromHistory) openHistory() else backToPlan() },
                onDeleted = clearDeletedSummary,
                onMissing = { inspectedHistorySessionId = null; backToPlan() })
            return
        }
        if (newUiOn && page == StrengthPage.SWAP) {
            val current = ExerciseCatalog.get(swapId)
            if (current == null) {
                LaunchedEffect(Unit) { backToPlan() }
                return
            }
            val day = readyPlan?.plan?.days?.getOrNull(swapDay)
            val sameItem = day?.items?.getOrNull(swapPosition)?.exerciseId == swapId
            val planned = workout.find { it.position == swapPosition && it.ref.id == swapId }
            val available = sameItem && dayIndex == swapDay && planned != null &&
                (doneByKey[planned.ref.key] ?: 0) < planned.sets && sessionChecked && !loadingWorkout
            val options = remember(readyPlan, swapDay, swapPosition, profile, sameItem) {
                if (sameItem) PlanEditor.alternatives(readyPlan.plan, swapDay, swapPosition, PlanInputs.from(profile))
                else emptyList()
            }
            ExerciseSwapScreen(current, options, day?.name ?: "Plan dnia", available, savingSwap, swapError, ::leaveSwap,
                onSingle = { replacement ->
                    if (available && !savingSwap && replacement in options) {
                        exerciseName = replacement.namePl
                        editedWeightFor = null
                        editedRepsFor = null
                        rirText = ""
                        rirUnknown = false
                        page = StrengthPage.SERIES
                        logMessage = "Seria jednorazowa. Plan pozostaje bez zmian."
                    }
                }) { candidate ->
                if (available && !savingSwap) {
                    savingSwap = true
                    scope.launch {
                        try {
                            when (val result = training.swapExercise(swapDay, swapPosition, swapId, candidate.id)) {
                                is TrainingService.SwapOutcome.NoAlternative -> swapError = result.message
                                is TrainingService.SwapOutcome.Swapped -> {
                                    val message = "Zamieniono ${current.namePl} na ${result.newName}."
                                    page = swapOrigin
                                    if (swapOrigin == StrengthPage.SERIES) {
                                        exerciseName = result.newName
                                        logMessage = message
                                    } else {
                                        planFeedback.currentSnackbarData?.dismiss()
                                        scope.launch { planFeedback.showSnackbar(message, duration = SnackbarDuration.Short) }
                                    }
                                }
                            }
                        } finally { savingSwap = false }
                    }
                }
            }
            return
        }
        if (newUiOn && page == StrengthPage.PLAN) {
            val plannedKeys = remember(workout) { workout.map { it.ref.key }.toSet() }
            val extraExercisesDone = remember(activeSets, plannedKeys, definitions) {
                activeSets.asReversed()
                    .filter { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key !in plannedKeys }
                    .groupBy { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key }
                    .map { (key, list) ->
                        val display = definitions.firstOrNull { it.ref.key == key }?.name ?: list.first().exerciseName
                        display to list.size
                    }
            }
            NewTrainingPlan(
                planState = planState, dayIndex = dayIndex, week = week, workout = workout, done = doneByKey,
                loading = loadingWorkout || !draftReady, loadError = workoutError, onRetry = { reloadTick++ },
                feelWeak = feelWeak, onWeak = ::weakMode, sessionActive = activeSessionId != null,
                alertBpm = liveBpm.takeIf { isHighHrAlert }, message = planMessage, feedback = planFeedback,
                onSelect = { exerciseName = it.ref.name; page = StrengthPage.SERIES },
                onStart = {
                    if (activeSessionId != null && activeSets.isNotEmpty()) {
                        val last = activeSets.first()
                        val lastKey = ExerciseRef.fromStored(last.exerciseId, last.exerciseName).key
                        val lastPlanned = workout.firstOrNull { it.ref.key == lastKey }
                        exerciseName = when {
                            lastPlanned == null -> last.exerciseName
                            (doneByKey[lastKey] ?: 0) < lastPlanned.sets -> lastPlanned.ref.name
                            else -> workout.firstOrNull { (doneByKey[it.ref.key] ?: 0) < it.sets }?.ref?.name ?: last.exerciseName
                        }
                    } else {
                        val next = workout.firstOrNull { (doneByKey[it.ref.key] ?: 0) < it.sets }
                        if (next != null) exerciseName = next.ref.name
                        else if (exerciseName.isBlank()) exerciseName = activeSets.firstOrNull()?.exerciseName.orEmpty()
                    }
                    page = StrengthPage.SERIES
                },
                onAtlas = { openNewAtlas(it.ref) }, onSwap = ::swap,
                onAdd = { page = StrengthPage.PICK }, onSettings = { page = StrengthPage.SETTINGS },
                trends = exerciseTrends,
                budgetResult = budgetResult,
                maxSessionMinutes = config.maxStrengthSessionMinutes,
                dailyCorrector = dailyCorrectorResult,
                onToggleSkipDailyCorrector = { skipDailyCorrectorToday = !skipDailyCorrectorToday },
                activeSessionStartMs = allSessions.firstOrNull { it.id == activeSessionId }?.startedAtMs,
                nowMs = nowMs,
                totalSessionSets = activeSets.size,
                extraExercisesDone = extraExercisesDone,
                onSelectExtra = { name -> exerciseName = name; page = StrengthPage.SERIES }
            )
            return
        }
        if (newUiOn && page == StrengthPage.PICK) {
            ExtraExercisePicker(
                library = configRepo.customExerciseLibrary, dao = dao,
                favorites = favorites, recentNames = customExercises, alertBpm = liveBpm.takeIf { isHighHrAlert },
                onChoose = { exerciseName = it; logMessage = null; page = StrengthPage.SERIES },
                onAtlas = { openNewAtlas(currentRef) }, onBack = ::backToPlan
            )
            return
        }
        if (newUiOn && page == StrengthPage.SERIES) {
            val planned = workout.find { it.ref.key == currentRef.key }
            val smallSteps = com.bioos.domain.profile.SexParams.smallStepsEnabled(profile)
            val kgStep = currentRef.exercise?.loadStep(smallSteps) ?: com.bioos.domain.strength.ProgressionSpec.CUSTOM.loadStepKg
            val sets = activeSets.filter { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key == currentRef.key }.asReversed()
            val target = recommended?.let {
                if (!selectable(it)) return@let it.selectionMessage(feelWeak)
                val load = "${setKg(shownWeight(it.weightKg))} kg × ${it.targetReps}"
                if (custom?.startReps != null && it.kind == com.bioos.domain.strength.ProgressionKind.START) load else "$load · zakres ${it.repRange}"
            }
            val rirMissing = !rirUnknown && rirText.isBlank()
            // Walidujemy ciężar i powtórzenia osobno; informacja o wyborze RIR jest wyświetlana raz — bezpośrednio pod chipami RIR (N4).
            val validation = com.bioos.domain.strength.SetEntry.validate(currentRef.name, weightText, repsText, if (rirMissing || rirUnknown) "2" else rirText)
            val nonRirError = when {
                validation is com.bioos.domain.strength.SetEntryResult.Error -> validation.message
                weightText.replace(',', '.').toFloatOrNull()?.isFinite() != true -> "Podaj skończoną wartość ciężaru."
                else -> null
            }
            val rirCalibrationHint = remember(sets) {
                com.bioos.domain.strength.RirCalibrator.feedback(
                    sets.filter { it.reserve != null && it.role.isBase && it.loadIdentity == station.current?.identity }
                        .map { com.bioos.domain.strength.RirCalibrator.LoggedSetSample(it.weightKg, it.reps, it.rir, it.restSecondsBeforeSet) }
                )
            }
            ActiveSetScreen(
                exerciseName = custom?.name ?: exerciseName, onName = { exerciseName = it; logMessage = null }, planned = planned, ownSetCount = custom?.workingSets,
                sets = sets, sessionSets = activeSets.asReversed(), target = target, stopped = stopped,
                message = if (stopped) recommended?.stoppedHistory() else nonRirError?.takeIf { recommended != null } ?: logMessage,
                bpm = liveBpm, alert = isHighHrAlert, alertThreshold = config.hrAlertBpm, zone5Threshold = zone5Threshold,
                sessionStart = allSessions.firstOrNull { it.id == activeSessionId }?.startedAtMs, nowMs = nowMs,
                favorite = currentRef.key in favorites, onFavorite = { configRepo.toggleFavoriteExercise(currentRef.key) },
                onBack = ::backToPlan, onAtlas = { openNewAtlas(currentRef) }, onSave = { saveSet() },
                onSwap = planned?.takeIf { sets.count { row -> row.role.countsForVolume } < it.sets && !writing }?.let { { swap(it) } },
                canSave = !stopped && !rirMissing && nonRirError == null && !writing && draftReady && !differentDraft && recommended != null,
                onFinish = if (activeSessionId != null && !writing) ::finishSession else null,
                rirHint = rirCalibrationHint,
                onUndoLastSet = if (activeSessionId != null && activeSets.isNotEmpty() && !writing) ::undoLastSet else null,
                onTechnique = if (!writing) ::changeTechnique else null,
                    onEditSet = if (!writing) ::editLoggedSet else null,
                onDeleteSet = if (activeSessionId != null && !writing) ::deleteLoggedSet else null,
                onCancelSession = if (activeSessionId != null && !writing) ::cancelSession else null,
                editor = {
                    contextPanel()
                    ActiveSetEditor(weightText, repsText, if (rirUnknown) "—" else rirText, kgStep,
                        equipment = station.current,
                        onWeight = { weightText = it; applied = null; editedWeightFor = currentRef.key; logMessage = null },
                        onReps = { repsText = it; editedRepsFor = currentRef.key; logMessage = null },
                        onRir = { rirUnknown = it == "—"; rirText = if (rirUnknown) "" else it; logMessage = null },
                        onReset = recommended?.takeIf { selectable(it) }?.let { d -> {
                            applied = null
                            weightText = setKg(shownWeight(d.weightKg)); repsText = d.targetReps.toString()
                            editedWeightFor = null; editedRepsFor = null
                        } })
                },
                rest = {
                    val current = rest?.takeIf { it.sessionId == activeSessionId && it.startMs == lastLoggedSetTimeMs }
                    SetRestCard(current?.seconds ?: 0, restSecondsElapsed, current != null, currentRest,
                        onAdjust = { seconds ->
                            if (current != null && rest == current) {
                                val elapsed = ((System.currentTimeMillis() - current.startMs) / 1000L)
                                    .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                                val target = com.bioos.domain.strength.RestAdjustment.target(current.seconds, elapsed, seconds)
                                updateRest(current.copy(seconds = target))
                            }
                        },
                        onSkip = {
                            if (current != null && rest == current) updateRest(current.copy(seconds = 0))
                        })
                },
                live = {
                    if (LivePanels.liveVisible(activeSessionId != null, isFresh)) ActiveSetHeart(
                        hr, liveBpm, ageSec, config.strengthRestGateBpm, config.restingBpm, peakBpmDuringSet, measuredHrr60Drop,
                        liveCoachAdvice, suggestedLiveWeight, onCorrection = ::applyLive)
                }
            )
            return
        }
        val settingsVisible = !newUiOn || page == StrengthPage.SETTINGS
        val editorVisible = !newUiOn
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(if (isHighHrAlert) Color(0xFF3B1515) else Color.Transparent).padding(16.dp).testTag("strength_details"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (newUiOn) item { BioButton("Wróć do planu dnia", ::backToPlan, kind = BioButtonKind.GHOST) }
            if (settingsVisible && (!newUiOn || !showHistoryTab)) item { WeeklySplitCard(profile) }
            if (settingsVisible && (!newUiOn || !showHistoryTab)) item {
                BioCard(modifier = Modifier.fillMaxWidth().testTag("strength_autopilot_card")) {
                    BioSectionLabel("Autopilot siły")
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Dzienny korektor objętości (HRV / sen)", style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                            Text("Domyślnie wyłączony. Gdy HRV lub sen są niskie, proponuje −20% serii (z możliwością pominięcia).", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        Switch(
                            checked = config.dailyStrengthCorrectorEnabled,
                            onCheckedChange = { enabled -> configRepo.updateConfig(config.copy(dailyStrengthCorrectorEnabled = enabled)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BioTokens.OnAccent,
                                checkedTrackColor = BioTokens.Accent,
                                uncheckedThumbColor = BioTokens.TextSecondary,
                                uncheckedTrackColor = BioTokens.SurfaceRaised,
                                uncheckedBorderColor = BioTokens.TextSecondary
                            )
                        )
                    }
                    Text("Limit długości sesji", style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                    BioChipRow {
                        for (limit in com.bioos.domain.strength.SessionTimeEstimator.ALLOWED_LIMITS) {
                            val selected = config.maxStrengthSessionMinutes == limit
                            BioChip(
                                text = if (limit == 0) "Bez limitu" else "$limit\u00A0min",
                                onClick = { configRepo.updateConfig(config.copy(maxStrengthSessionMinutes = limit)) },
                                tone = if (selected) BioTone.OK else BioTone.NEUTRAL
                            )
                        }
                    }
                }
            }
            if (settingsVisible) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    BioChip(
                        text = "Trening dnia",
                        onClick = { showHistoryTab = false },
                        modifier = Modifier.weight(1f),
                        tone = if (!showHistoryTab) BioTone.OK else BioTone.NEUTRAL
                    )
                    BioChip(
                        text = "Historia sesji (${allSessions.size})",
                        onClick = { showHistoryTab = true; if (inspectedHistorySessionId == null) inspectedHistorySessionId = allSessions.firstOrNull()?.id },
                        modifier = Modifier.weight(1f),
                        tone = if (showHistoryTab) BioTone.OK else BioTone.NEUTRAL
                    )
                }
            }

            if (showHistoryTab) {
                item { BioSectionLabel("Zapisane sesje w bazie telefonu") }
                if (allSessions.isEmpty()) item {
                    BioCard {
                        Text("Brak zapisanych sesji.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    }
                }
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                items(allSessions) { ses ->
                    val isSelected = inspectedHistorySessionId == ses.id
                    BioCard(
                        modifier = Modifier.fillMaxWidth().testTag("history_session_${ses.id}").clickable {
                            if (newUiOn && ses.endedAtMs != null) openSummary(ses.id, true)
                            else inspectedHistorySessionId = ses.id
                        },
                        tone = if (isSelected) BioTone.OK else BioTone.NEUTRAL
                    ) {
                        val status = if (ses.endedAtMs == null) "W TOKU" else "Zakończona"
                        Text("Sesja • ${fmt.format(Date(ses.startedAtMs))} ($status)", style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                        val cnt = setCounts.firstOrNull { it.sessionId == ses.id }
                        val setsNum = cnt?.sets ?: 0
                        val volKg = cnt?.volumeKg ?: 0.0
                        val durPart = ses.endedAtMs?.let { end ->
                            val sec = ((end - ses.startedAtMs) / 1000L).coerceAtLeast(0L)
                            if (sec >= 60L) "${sec / 60} min" else "$sec s"
                        }
                        if (setsNum > 0 || durPart != null) {
                            val setsTxt = "$setsNum ${com.bioos.domain.format.PolishNumbers.plural(setsNum, "seria", "serie", "serii")}"
                            val volTxt = if (volKg > 0.0) " · ${com.bioos.domain.format.PolishNumbers.trimmed(volKg)} kg" else ""
                            val head = listOfNotNull(durPart, setsTxt).joinToString(" · ") + volTxt
                            Text(head, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        com.bioos.domain.strength.SessionHistory.note(ses.startedAtMs, ses.endedAtMs, setsNum, cnt?.hrSets ?: 0)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary) }
                        if (newUiOn && ses.endedAtMs != null) Text("Otwórz podsumowanie", style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
                        if (isSelected && (!newUiOn || ses.endedAtMs == null)) {
                            if (inspectedHistorySets.isEmpty()) Text("Brak zapisanych serii.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                            else inspectedHistorySets.reversed().forEachIndexed { idx, s ->
                                val restTxt = if (s.restSecondsBeforeSet > 0) "${s.restSecondsBeforeSet} s" else "—"
                                Text("${idx + 1}. ${s.exerciseName}: ${setKg(s.weightKg)} kg × ${s.reps} (${s.role.label}, RIR ${s.reserve ?: "—"} = RPE ${s.reserve?.let { 10 - it } ?: "—"}, przerwa $restTxt, szczyt ${s.peakBpm ?: "—"} BPM)", style = MaterialTheme.typography.bodySmall, color = BioTokens.Text)
                            }
                        }
                    }
                }
            } else {
                // ---------- tydzień w bloku ----------
                if (settingsVisible) item {
                    week?.takeIf { LivePanels.blockCardVisible(planState is PlanState.Ready, true) }?.let { w ->
                        BioCard(
                            tone = if (w.isDeload) BioTone.WARN else BioTone.NEUTRAL,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            BioSectionLabel(if (w.isDeload) "Tydzień odciążenia" else "Blok treningowy", tone = if (w.isDeload) BioTone.WARN else BioTone.NEUTRAL)
                            Text(w.reason, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                    }
                }

                // ---------- plan ----------
                if (settingsVisible) item {
                    BioCard(modifier = Modifier.fillMaxWidth()) {
                        when (val ps = planState) {
                            PlanState.Loading -> Text("Wczytuję plan…", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                            PlanState.None -> {
                                BioSectionLabel("Plan tygodnia")
                                Text(
                                    "Nie masz jeszcze planu siłowego. Wygeneruję go z Twoich priorytetów, dni, sprzętu i ograniczeń z Profilu " +
                                        "(Full Body / Góra-Dół / Push-Pull-Nogi zależnie od liczby dni siłowych). Plan możesz potem edytować jednym tapnięciem.",
                                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary
                                )
                            }
                            is PlanState.Ready -> {
                                val stored = ps.stored
                                BioSectionLabel("Plan tygodnia")
                                Text("${stored.plan.split.label} (${stored.plan.days.size} dni siłowych)", style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                                if (training.isStale(stored, profile)) {
                                    Text(
                                        "Ustawienia w Profilu zmieniły się od wygenerowania planu (dni, sprzęt, ograniczenia lub wykluczenia). Wygeneruj plan od nowa, jeśli ma to uwzględnić — Twoje edycje planu zostaną wtedy zastąpione.",
                                        style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn
                                    )
                                }
                                BioChipRow {
                                    stored.plan.days.forEachIndexed { idx, d ->
                                        BioChip(
                                            text = "${idx + 1}. ${d.name}" + if (idx == stored.nextDayIndex) " ★" else "",
                                            onClick = { selectedDay = idx; if (newUiOn) backToPlan() },
                                            tone = if (dayIndex == idx) BioTone.OK else BioTone.NEUTRAL
                                        )
                                    }
                                }
                                Text("★ = następny dzień w rotacji", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
                            }
                        }
                        val canGenerate = !generating && planState !is PlanState.Loading
                        if (planState is PlanState.Ready && !confirmRegenerate) {
                            BioButton("Wygeneruj plan od nowa", { confirmRegenerate = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = canGenerate)
                        } else if (planState !is PlanState.Loading) {
                            if (confirmRegenerate) Text("To zastąpi obecny plan wraz z Twoimi zamiennikami. Na pewno?", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                            BioButton(
                                text = if (generating) "Generuję…" else if (planState is PlanState.None) "Wygeneruj plan tygodnia" else "Tak, wygeneruj od nowa",
                                onClick = {
                                    scope.launch {
                                        generating = true
                                        try {
                                            when (val r = training.generatePlan()) {
                                                is TrainingService.GenerateOutcome.Created -> {
                                                    selectedDay = -1
                                                    if (newUiOn) backToPlan()
                                                    planMessage = (listOf("Plan wygenerowany.") + r.notes).joinToString("\n")
                                                }
                                                is TrainingService.GenerateOutcome.Failed -> planMessage = r.message
                                            }
                                        } finally { generating = false; confirmRegenerate = false }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                kind = BioButtonKind.PRIMARY,
                                enabled = canGenerate
                            )
                        }
                        planMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.DataBlue) }
                    }
                }

                // ---------- trening dnia ----------
                if (!newUiOn && readyPlan != null) {
                    item {
                        com.bioos.ui.strength.PlanDayCardView(
                            dayName = readyPlan.plan.days.getOrNull(dayIndex)?.name.orEmpty(), workout = workout, doneByKey = doneByKey, currentKey = currentRef.key, feelWeak = feelWeak,
                            shownWeight = { shownWeight(it) },
                            onFeelWeak = ::weakMode,
                            onSelect = { exerciseName = it.ref.name },
                            onInfo = { exerciseName = it.ref.name; showAtlas = true },
                            onSwap = ::swap
                        )
                    }
                }

                // ---------- tętno live (tylko przy sesji albo świeżym odczycie z H9) ----------
                if (LivePanels.liveVisible(activeSessionId != null, isFresh)) item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val bpmLabel = liveBpm?.let { "$it BPM" } ?: "Brak"
                            val hrvLabel = hr.rmssdMs?.let { "${"%.1f".format(it)} ms" } ?: "Zbieranie (${hr.rrCountInWindow}/10 R-R)"
                            Text("Tętno: $bpmLabel (spoczynkowe: ${config.restingBpm}) | HRV: $hrvLabel")
                            val rest = restSecondsElapsed
                            val restTxt = when {
                                activeSessionId == null || lastLoggedSetTimeMs == 0L -> "—"
                                rest >= currentRest.first -> "$rest s ✓ (zalecane ${currentRest.first}–${currentRest.last} s)"
                                else -> "$rest s / min. ${currentRest.first} s (zalecane ${currentRest.first}–${currentRest.last} s)"
                            }
                            Text("Przerwa: $restTxt | Szczyt: ${peakBpmDuringSet ?: "—"} BPM | Spadek HRR60: ${measuredHrr60Drop?.let { "-$it BPM" } ?: "—"}")
                            val gateText = when {
                                !isFresh && hr.lastPacketTimestampMs > 0L -> "POMIAR NIEAKTUALNY (${ageSec ?: "?"}s temu) — popraw pas"
                                !isFresh -> "BRAK SYGNAŁU (${hr.statusNote})"
                                isHighHrAlert -> "ALERT TĘTNA: $liveBpm >= ${config.hrAlertBpm} BPM — odłóż ciężar!"
                                isBelowGate -> "ZIELONE ŚWIATŁO ($liveBpm <= ${config.strengthRestGateBpm} BPM)"
                                else -> "ODPOCZYNEK ($liveBpm > ${config.strengthRestGateBpm} BPM)"
                            }
                            val gateCol = when {
                                !isFresh -> Color(0xFF9CA3AF)
                                isHighHrAlert -> Color(0xFFFF6B6B)
                                isBelowGate -> Color(0xFF4ADE80)
                                else -> Color(0xFFFACC15)
                            }
                            Text(gateText, color = gateCol)
                        }
                    }
                }

                if (LivePanels.liveVisible(activeSessionId != null, isFresh)) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(liveCoachAdvice, style = MaterialTheme.typography.bodyMedium)
                            if (suggestedLiveWeight != null) {
                                OutlinedButton(onClick = { applyLive(suggestedLiveWeight) }) {
                                    Text("Zastosuj korektę live (${fmtKg(suggestedLiveWeight)} kg)")
                                }
                            }
                        }
                    }
                }

                // ---------- wybór ćwiczenia poza planem ----------
                if (editorVisible) item {
                    Text("Inne ćwiczenie (poza planem):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ownCatalog.keys.forEach { cat ->
                            FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) })
                        }
                    }
                    val categoryItems = ownCatalog[selectedCategory].orEmpty()
                    if (categoryItems.isNotEmpty()) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            categoryItems.forEach { ex -> AssistChip(onClick = { exerciseName = ex }, label = { Text(ex) }) }
                        }
                    }
                }

                if (editorVisible) item {
                    OutlinedButton(onClick = { showAtlas = !showAtlas }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showAtlas) "← Wróć z Atlasu do wpisywania serii" else "📖 Atlas ćwiczeń: technika „${currentRef.name.ifBlank { "wybierz ćwiczenie" }}”")
                    }
                    if (showAtlas) {
                        Spacer(Modifier.height(8.dp))
                        ExerciseAtlasCard(
                            current = currentRef,
                            onSelectExercise = { picked -> exerciseName = picked.name },
                            onCloseAtlas = { showAtlas = false }
                        )
                    }
                }

                // ---------- logowanie serii ----------
                if (editorVisible) item {
                    val isFavorite = currentRef.key in favorites
                    OutlinedTextField(
                        value = exerciseName, onValueChange = { exerciseName = it; logMessage = null },
                        label = { Text("Aktualne ćwiczenie (★ = ulubione)") },
                        trailingIcon = {
                            IconButton(onClick = { configRepo.toggleFavoriteExercise(currentRef.key) }) {
                                Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = null, tint = if (isFavorite) Color(0xFFFACC15) else MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    recommended?.let { d ->
                        if (!selectable(d)) { Text(d.selectionMessage(feelWeak)); return@let }
                        val w = shownWeight(d.weightKg)
                        Text(
                            "Zalecenie: ${if (d.weightKg == 0f && w == 0f) "masa ciała" else "${fmtKg(w)} kg"} × ${d.targetReps} (zakres ${d.repRange}). ${d.displayedReason(feelWeak)}",
                            style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80)
                        )
                        OutlinedButton(onClick = { weightText = fmtKg(w); repsText = d.targetReps.toString() }) { Text("Użyj zalecenia") }
                    }
                }

                if (editorVisible) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = weightText, onValueChange = { weightText = it; applied = null; editedWeightFor = currentRef.key; logMessage = null }, label = { Text("Ciężar (kg)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repsText, onValueChange = { repsText = it; logMessage = null }, label = { Text("Powt.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = rirText, onValueChange = { rirUnknown = false; rirText = it; logMessage = null }, label = { Text("RIR") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    contextPanel()
                    val rirNow = rirText.toIntOrNull()
                    Text(
                        "RIR = ile powtórzeń zostało w zapasie; RPE = 10 − RIR" + if (rirNow != null && rirNow in 0..10) " (teraz RPE ${10 - rirNow})" else "",
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray
                    )
                }

                if (editorVisible) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { saveSet() }, enabled = draftReady && !writing && !stopped && !differentDraft,
                            modifier = Modifier.weight(1f)
                        ) { Text("Zapisz serię (start przerwy)") }

                        if (activeSessionId != null) {
                            OutlinedButton(onClick = ::finishSession) { Text("Zakończ") }
                        }
                    }
                    logMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA)) }
                }

                if (editorVisible && activeSets.isNotEmpty()) {
                    item { Text("Serie w dzisiejszym treningu:", style = MaterialTheme.typography.titleSmall) }
                    items(activeSets) { s ->
                        Text("• ${s.exerciseName}: ${s.weightKg} kg × ${s.reps} (${s.role.label}, RIR ${s.reserve ?: "—"} = RPE ${s.reserve?.let { 10 - it } ?: "—"}, przerwa ${s.restSecondsBeforeSet}s, szczyt ${s.peakBpm ?: "—"} BPM)")
                    }
                }
            }
        }
    }
}
