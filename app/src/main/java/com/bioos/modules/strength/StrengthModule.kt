package com.bioos.modules.strength

import android.content.Intent
import android.view.HapticFeedbackConstants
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.PlanState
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    override fun bind(deps: ModuleDeps) = attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets, deps.trainingService)

    private fun attach(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService) {
        this.bus = bus; this.dao = dao; this.configRepo = configRepo; this.profileRepo = profileRepo; this.training = trainingService
    }

    private fun fmtKg(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(Locale.US, v)

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val hr by bus.heartRate.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val favorites by configRepo.favoriteExercises.collectAsState()
        val planState by training.plan.collectAsState()
        val week by training.week.collectAsState()

        val allSessions by dao.observeSessionsByType(SessionType.STRENGTH, limit = 40).collectAsState(initial = emptyList())
        val customExercises by dao.observeCustomExerciseNames().collectAsState(initial = emptyList())

        // ---------- stan ekranu ----------
        var showHistoryTab by remember { mutableStateOf(false) }
        var showAtlas by remember { mutableStateOf(false) }
        var selectedDay by rememberSaveable { mutableIntStateOf(-1) } // -1 = „następny” dzień planu
        var feelWeak by rememberSaveable { mutableStateOf(false) }
        var planMessage by remember { mutableStateOf<String?>(null) }
        var generating by remember { mutableStateOf(false) }
        var confirmRegenerate by remember { mutableStateOf(false) }
        var reloadTick by remember { mutableIntStateOf(0) }

        var sessionChecked by remember { mutableStateOf(false) }
        var activeSessionId by remember { mutableStateOf<Long?>(null) }
        val activeSessionNow by rememberUpdatedState(activeSessionId)
        var inspectedHistorySessionId by remember { mutableStateOf<Long?>(null) }
        var workout by remember { mutableStateOf<List<PlannedExercise>>(emptyList()) }

        var selectedCategory by remember { mutableStateOf("★ Ulubione") }
        var exerciseName by remember { mutableStateOf("") }
        var weightText by remember { mutableStateOf("") }
        var repsText by remember { mutableStateOf("") }
        var rirText by remember { mutableStateOf("2") }
        var recommended by remember { mutableStateOf<ProgressionDecision?>(null) }
        var logMessage by remember { mutableStateOf<String?>(null) }

        var lastLoggedSetTimeMs by remember { mutableLongStateOf(0L) }
        var restSecondsElapsed by remember { mutableIntStateOf(0) }
        var restBuzzed by remember { mutableStateOf(false) }
        var peakBpmDuringSet by remember { mutableStateOf<Int?>(null) }
        var bpmAtRestStart by remember { mutableStateOf<Int?>(null) }
        var measuredHrr60Drop by remember { mutableStateOf<Int?>(null) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        val currentRef = remember(exerciseName) { ExerciseRef.fromName(exerciseName) }
        val readyPlan = (planState as? PlanState.Ready)?.stored
        val dayIndex = readyPlan?.let { if (selectedDay in it.plan.days.indices) selectedDay else it.nextDayIndex } ?: 0
        val currentRest: IntRange = currentRef.exercise?.restSeconds ?: 90..180

        fun shownWeight(w: Float) = if (feelWeak) DoubleProgression.feelWeakWeight(w) else w

        // ---------- ładowanie ----------
        LaunchedEffect(Unit) {
            val active = dao.getActiveSession(SessionType.STRENGTH)
            if (active != null) {
                activeSessionId = active.id
                val existing = dao.getSetsForSession(active.id)
                lastLoggedSetTimeMs = existing.lastOrNull()?.timestampMs ?: active.startedAtMs
            }
            sessionChecked = true
        }

        // blok treningowy (tydzień narastania / deload, w tym automatyczny przy objawach przemęczenia)
        LaunchedEffect(profile.experience, profile.priorities, planState, reloadTick) { training.refreshBlock() }

        // trening dnia: serie z objętości tygodnia + rekomendacje z progresji; trwająca sesja nie wpływa na rekomendacje
        LaunchedEffect(planState, dayIndex, week, sessionChecked, reloadTick) {
            if (!sessionChecked) return@LaunchedEffect
            workout = if (planState is PlanState.Ready) training.workoutFor(dayIndex, activeSessionNow) else emptyList()
        }

        // podpowiedź dla aktualnego ćwiczenia (z planu albo z historii ćwiczenia spoza planu)
        LaunchedEffect(currentRef.key, workout, feelWeak, sessionChecked) {
            if (!sessionChecked || currentRef.name.isBlank()) { recommended = null; return@LaunchedEffect }
            val d = workout.firstOrNull { it.ref.key == currentRef.key }?.decision ?: training.recommendationFor(currentRef, activeSessionNow)
            recommended = d
            weightText = fmtKg(shownWeight(d.weightKg))
            repsText = d.targetReps.toString()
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
                    val startBpm = bpmAtRestStart
                    val curBpm = if (hr.isFresh(now)) hr.bpm else null
                    if (sec in 58..65 && startBpm != null && curBpm != null && measuredHrr60Drop == null) {
                        measuredHrr60Drop = (startBpm - curBpm).coerceAtLeast(0)
                    }
                } else restSecondsElapsed = 0
            }
        }

        // haptyka raz, gdy minie minimalna przerwa dla ćwiczenia
        LaunchedEffect(restSecondsElapsed, currentRest) {
            if (activeSessionNow != null && !restBuzzed && lastLoggedSetTimeMs > 0L && restSecondsElapsed >= currentRest.first) {
                restBuzzed = true
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }

        LaunchedEffect(hr) {
            if (hr.isFresh()) {
                val bpm = hr.bpm ?: return@LaunchedEffect
                val currentPeak = peakBpmDuringSet
                if (currentPeak == null || bpm > currentPeak) peakBpmDuringSet = bpm
            }
        }

        val activeSets by remember(activeSessionId) {
            val sid = activeSessionId
            if (sid != null) dao.observeSetsForSession(sid) else flowOf(emptyList())
        }.collectAsState(initial = emptyList())

        val inspectedHistorySets by remember(inspectedHistorySessionId) {
            val sid = inspectedHistorySessionId
            if (sid != null) dao.observeSetsForSession(sid) else flowOf(emptyList())
        }.collectAsState(initial = emptyList())

        val doneByKey = activeSets.groupingBy { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key }.eachCount()

        val isFresh = hr.isFresh(nowMs)
        val liveBpm = if (isFresh) hr.bpm else null
        val ageSec = hr.ageSeconds(nowMs)
        val isHighHrAlert = isFresh && liveBpm != null && liveBpm >= config.hrAlertBpm
        val isBelowGate = isFresh && liveBpm != null && liveBpm <= config.strengthRestGateBpm

        val latestSet = activeSets.firstOrNull()
        val curW = weightText.replace(",", ".").toFloatOrNull() ?: 0f
        // W trakcie sesji korygujemy tylko W DÓŁ (zmęczenie); dokładanie ciężaru robi progresja między sesjami.
        val suggestedLiveWeight = when {
            curW <= 0f -> null
            measuredHrr60Drop != null && measuredHrr60Drop!! < 12 -> DoubleProgression.feelWeakWeight(curW, 0.92f)
            latestSet != null && latestSet.rir == 0 -> (curW - 2.5f).coerceAtLeast(2.5f)
            else -> null
        }
        val liveCoachAdvice = when {
            hr.rhythmJumpsCount > 0 ->
                "NADZOR RYTMU: wykryto ${hr.rhythmJumpsCount} skok(i) odstępu R-R. Pilnuj płynnego wydechu i poczekaj na uspokojenie tętna."
            measuredHrr60Drop != null && measuredHrr60Drop!! < 12 ->
                "ADAPTACJA LIVE: wolny spadek tętna w 60 s (−$measuredHrr60Drop BPM). Wydłuż przerwę do 180 s i rozważ ciężar ${fmtKg(DoubleProgression.feelWeakWeight(curW, 0.92f))} kg."
            latestSet != null && latestSet.rir == 0 ->
                "ADAPTACJA LIVE: poprzednia seria na 0 RIR (RPE 10). Zdejmij ok. 2,5 kg albo wydłuż przerwę."
            else ->
                "TRENER LIVE: wykonuj ruch płynnie i kontrolowanie. Start serii poniżej ${config.strengthRestGateBpm} BPM. Ból lub dyskomfort w stawie → przerwij i skonsultuj się z lekarzem lub fizjoterapeutą."
        }

        val ownCatalog = remember(favorites, customExercises) {
            linkedMapOf<String, List<String>>().apply {
                put("★ Ulubione", favorites.map { ExerciseRef.fromKey(it).name }.sorted())
                put("Moje ostatnie", customExercises.take(20))
                MuscleGroup.entries.forEach { g -> put(g.label, ExerciseCatalog.byGroup(g).map { it.namePl }) }
            }
        }

        fun clearRestState() { lastLoggedSetTimeMs = 0L; restSecondsElapsed = 0; restBuzzed = false }

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(if (isHighHrAlert) Color(0xFF3B1515) else Color.Transparent).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { WeeklySplitCard(profile) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(selected = !showHistoryTab, onClick = { showHistoryTab = false }, label = { Text("Trening dnia") }, modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = showHistoryTab,
                        onClick = { showHistoryTab = true; if (inspectedHistorySessionId == null) inspectedHistorySessionId = allSessions.firstOrNull()?.id },
                        label = { Text("Historia sesji (${allSessions.size})") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (showHistoryTab) {
                item { Text("Zapisane sesje w bazie telefonu:", style = MaterialTheme.typography.titleMedium) }
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                items(allSessions) { ses ->
                    val isSelected = inspectedHistorySessionId == ses.id
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { inspectedHistorySessionId = ses.id },
                        colors = CardDefaults.cardColors(containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val status = if (ses.endedAtMs == null) "W TOKU" else "Zakończona"
                            Text("Sesja #${ses.id} • ${fmt.format(Date(ses.startedAtMs))} ($status)", style = MaterialTheme.typography.titleSmall)
                            if (isSelected) {
                                if (inspectedHistorySets.isEmpty()) Text("Brak zapisanych serii.", style = MaterialTheme.typography.bodySmall)
                                else inspectedHistorySets.reversed().forEachIndexed { idx, s ->
                                    Text("${idx + 1}. ${s.exerciseName}: ${s.weightKg} kg × ${s.reps} (RIR ${s.rir} = RPE ${10 - s.rir}, przerwa ${s.restSecondsBeforeSet}s, szczyt ${s.peakBpm ?: "—"} BPM)", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            } else {
                // ---------- tydzień w bloku ----------
                item {
                    week?.let { w ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = if (w.isDeload) Color(0xFF3A2F12) else MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(if (w.isDeload) "Tydzień DELOAD" else "Blok treningowy", style = MaterialTheme.typography.titleSmall)
                                Text(w.reason, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                // ---------- plan ----------
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            when (val ps = planState) {
                                PlanState.Loading -> Text("Wczytuję plan…", style = MaterialTheme.typography.bodySmall)
                                PlanState.None -> {
                                    Text("Plan tygodnia", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Nie masz jeszcze planu siłowego. Wygeneruję go z Twoich priorytetów, dni, sprzętu i ograniczeń z Profilu " +
                                            "(Full Body / Góra-Dół / Push-Pull-Nogi zależnie od liczby dni siłowych). Plan możesz potem edytować jednym tapnięciem.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                is PlanState.Ready -> {
                                    val stored = ps.stored
                                    Text("Plan: ${stored.plan.split.label} (${stored.plan.days.size} dni siłowych)", style = MaterialTheme.typography.titleSmall)
                                    if (training.isStale(stored, profile)) {
                                        Text(
                                            "Ustawienia w Profilu zmieniły się od wygenerowania planu (dni, sprzęt, ograniczenia lub wykluczenia). Wygeneruj plan od nowa, jeśli ma to uwzględnić — Twoje edycje planu zostaną wtedy zastąpione.",
                                            style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15)
                                        )
                                    }
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        stored.plan.days.forEachIndexed { idx, d ->
                                            FilterChip(
                                                selected = dayIndex == idx,
                                                onClick = { selectedDay = idx },
                                                label = { Text("${idx + 1}. ${d.name}" + if (idx == stored.nextDayIndex) " ★" else "") }
                                            )
                                        }
                                    }
                                    Text("★ = następny dzień w rotacji", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                            }
                            val canGenerate = !generating && planState !is PlanState.Loading
                            if (planState is PlanState.Ready && !confirmRegenerate) {
                                OutlinedButton(onClick = { confirmRegenerate = true }, enabled = canGenerate, modifier = Modifier.fillMaxWidth()) {
                                    Text("Wygeneruj plan od nowa")
                                }
                            } else if (planState !is PlanState.Loading) {
                                if (confirmRegenerate) Text("To zastąpi obecny plan wraz z Twoimi zamiennikami. Na pewno?", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15))
                                Button(
                                    onClick = {
                                        scope.launch {
                                            generating = true
                                            try {
                                                when (val r = training.generatePlan()) {
                                                    is TrainingService.GenerateOutcome.Created -> {
                                                        selectedDay = -1
                                                        planMessage = (listOf("Plan wygenerowany.") + r.notes).joinToString("\n")
                                                    }
                                                    is TrainingService.GenerateOutcome.Failed -> planMessage = r.message
                                                }
                                            } finally { generating = false; confirmRegenerate = false }
                                        }
                                    },
                                    enabled = canGenerate, modifier = Modifier.fillMaxWidth()
                                ) { Text(if (generating) "Generuję…" else if (planState is PlanState.None) "Wygeneruj plan tygodnia" else "Tak, wygeneruj od nowa") }
                            }
                            planMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA)) }
                        }
                    }
                }

                // ---------- trening dnia ----------
                if (readyPlan != null) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val dayName = readyPlan.plan.days.getOrNull(dayIndex)?.name.orEmpty()
                                Text("Dzisiejszy trening: $dayName", style = MaterialTheme.typography.titleSmall)
                                if (workout.isNotEmpty()) {
                                    Text("${workout.size} ćwiczeń, ${workout.sumOf { it.sets }} serii roboczych", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = feelWeak, onCheckedChange = { feelWeak = it })
                                    Spacer(Modifier.width(8.dp))
                                    Text("Czuję się słabiej: −10% ciężarów na dziś")
                                }
                                if (workout.isEmpty()) Text("Ładuję trening…", style = MaterialTheme.typography.bodySmall)

                                workout.forEach { item ->
                                    val done = doneByKey[item.ref.key] ?: 0
                                    val completed = done >= item.sets
                                    val isActive = currentRef.key == item.ref.key
                                    val d = item.decision
                                    Row(
                                        modifier = Modifier.fillMaxWidth().background(if (isActive) Color(0x334ADE80) else Color.Transparent)
                                            .clickable { exerciseName = item.ref.name }.padding(vertical = 4.dp, horizontal = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${item.position + 1}. ${item.ref.name}",
                                                color = if (completed) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            val w = shownWeight(d.weightKg)
                                            val wTxt = if (d.weightKg == 0f && w == 0f) "masa ciała" else "${fmtKg(w)} kg"
                                            Text(
                                                "$done/${item.sets} serii • $wTxt × ${d.targetReps} (zakres ${d.repRange}) • przerwa ${item.restSeconds.first}–${item.restSeconds.last} s" +
                                                    if (feelWeak && d.weightKg > 0f) " • −10%" else "",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text("Dlaczego: ${d.reason}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                        }
                                        Row {
                                            IconButton(onClick = { exerciseName = item.ref.name; showAtlas = true }) { Icon(Icons.Default.Info, contentDescription = "Technika (Atlas)") }
                                            if (completed) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80))
                                            } else {
                                                IconButton(onClick = {
                                                    scope.launch {
                                                        planMessage = when (val r = training.swapExercise(dayIndex, item.position)) {
                                                            is TrainingService.SwapOutcome.Swapped -> "Zamieniono ${item.ref.name} na ${r.newName}."
                                                            is TrainingService.SwapOutcome.NoAlternative -> r.message
                                                        }
                                                    }
                                                }) { Icon(Icons.Default.SwapHoriz, contentDescription = "Podmień ćwiczenie") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------- tętno live ----------
                item {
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

                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(liveCoachAdvice, style = MaterialTheme.typography.bodyMedium)
                            if (suggestedLiveWeight != null) {
                                OutlinedButton(onClick = { weightText = fmtKg(suggestedLiveWeight) }) {
                                    Text("Zastosuj korektę live (${fmtKg(suggestedLiveWeight)} kg)")
                                }
                            }
                        }
                    }
                }

                // ---------- wybór ćwiczenia poza planem ----------
                item {
                    Text("Inne ćwiczenie (poza planem):", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ownCatalog.keys.forEach { cat ->
                            FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) })
                        }
                    }
                    val categoryItems = ownCatalog[selectedCategory].orEmpty()
                    if (categoryItems.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            categoryItems.forEach { ex -> AssistChip(onClick = { exerciseName = ex }, label = { Text(ex) }) }
                        }
                    }
                }

                item {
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
                item {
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
                        val w = shownWeight(d.weightKg)
                        Text(
                            "Zalecenie: ${if (d.weightKg == 0f && w == 0f) "masa ciała" else "${fmtKg(w)} kg"} × ${d.targetReps} (zakres ${d.repRange}). ${d.reason}",
                            style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80)
                        )
                        OutlinedButton(onClick = { weightText = fmtKg(w); repsText = d.targetReps.toString() }) { Text("Użyj zalecenia") }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = weightText, onValueChange = { weightText = it; logMessage = null }, label = { Text("Ciężar (kg)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repsText, onValueChange = { repsText = it; logMessage = null }, label = { Text("Powt.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = rirText, onValueChange = { rirText = it; logMessage = null }, label = { Text("RIR") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    val rirNow = rirText.toIntOrNull()
                    Text(
                        "RIR = ile powtórzeń zostało w zapasie; RPE = 10 − RIR" + if (rirNow != null && rirNow in 0..10) " (teraz RPE ${10 - rirNow})" else "",
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray
                    )
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val kg = weightText.trim().replace(",", ".").toFloatOrNull()
                                val reps = repsText.trim().toIntOrNull()
                                val rir = rirText.trim().toIntOrNull()
                                val name = currentRef.name
                                when {
                                    name.isBlank() -> logMessage = "Wybierz ćwiczenie."
                                    kg == null || kg < 0f -> logMessage = "Podaj ciężar w kg (0 dla ruchu z masą ciała)."
                                    reps == null || reps !in 1..200 -> logMessage = "Podaj liczbę powtórzeń (1–200)."
                                    rir == null || rir !in 0..10 -> logMessage = "RIR (zapas powtórzeń) musi być w zakresie 0–10."
                                    else -> scope.launch {
                                        withContext(NonCancellable) {
                                            val now = System.currentTimeMillis()
                                            var h9NoPermission = false
                                            val sid = activeSessionId ?: dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = now)).also {
                                                activeSessionId = it; lastLoggedSetTimeMs = now
                                                // pas H9 łączymy tylko, gdy jest zgoda Bluetooth (proszona na ekranie Dziś); brak zgody to komunikat, nie cisza
                                                h9NoPermission = !H9Control.start(context)
                                            }
                                            val restSec = if (lastLoggedSetTimeMs > 0L) ((now - lastLoggedSetTimeMs) / 1000L).toInt().coerceAtLeast(0) else 0
                                            dao.insertStrengthSet(
                                                StrengthSetEntity(
                                                    sessionId = sid, exerciseName = name, weightKg = kg, reps = reps, rir = rir,
                                                    restSecondsBeforeSet = restSec, peakBpm = peakBpmDuringSet ?: liveBpm,
                                                    startBpm = liveBpm, hrr60DropBpm = measuredHrr60Drop, timestampMs = now,
                                                    exerciseId = currentRef.id
                                                )
                                            )
                                            lastLoggedSetTimeMs = now; restSecondsElapsed = 0; restBuzzed = false
                                            bpmAtRestStart = liveBpm; measuredHrr60Drop = null; peakBpmDuringSet = liveBpm
                                            logMessage = "Zapisano: $name ${fmtKg(kg)} kg × $reps (RIR $rir)." +
                                                if (h9NoPermission) " Pas H9 nie został połączony: brak zgody Bluetooth — połącz go na ekranie Dziś." else ""

                                            // po wykonaniu zaplanowanych serii przechodzimy do następnego ćwiczenia z planu
                                            val updated = dao.getSetsForSession(sid)
                                            val doneNow = updated.groupingBy { ExerciseRef.fromStored(it.exerciseId, it.exerciseName).key }.eachCount()
                                            val planned = workout.firstOrNull { it.ref.key == currentRef.key }
                                            if (planned != null && (doneNow[planned.ref.key] ?: 0) >= planned.sets) {
                                                workout.firstOrNull { (doneNow[it.ref.key] ?: 0) < it.sets }?.let { next ->
                                                    exerciseName = next.ref.name
                                                    logMessage = (logMessage ?: "") + " Następne: ${next.ref.name}."
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Zapisz serię (start przerwy)") }

                        if (activeSessionId != null) {
                            OutlinedButton(onClick = {
                                val sid = activeSessionId ?: return@OutlinedButton
                                val hadSets = activeSets.isNotEmpty()
                                val day = dayIndex
                                scope.launch {
                                    withContext(NonCancellable) {
                                        dao.finishSession(sid, System.currentTimeMillis())
                                        activeSessionId = null; clearRestState()
                                        if (hadSets && readyPlan != null) training.finishDay(day) // rotacja do następnego dnia planu
                                        selectedDay = -1
                                        reloadTick++
                                        logMessage = if (hadSets) "Sesja zakończona. Następny dzień planu wybrany automatycznie." else "Sesja zakończona (bez serii)."
                                    }
                                }
                            }) { Text("Zakończ") }
                        }
                    }
                    logMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA)) }
                }

                if (activeSets.isNotEmpty()) {
                    item { Text("Serie w dzisiejszym treningu:", style = MaterialTheme.typography.titleSmall) }
                    items(activeSets) { s ->
                        Text("• ${s.exerciseName}: ${s.weightKg} kg × ${s.reps} (RIR ${s.rir} = RPE ${10 - s.rir}, przerwa ${s.restSecondsBeforeSet}s, szczyt ${s.peakBpm ?: "—"} BPM)")
                    }
                }
            }
        }
    }
}
