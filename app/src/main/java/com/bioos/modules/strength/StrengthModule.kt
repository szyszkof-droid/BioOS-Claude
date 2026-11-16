package com.bioos.modules.strength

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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.data.db.BioDao
import com.bioos.data.db.BodyMeasurementEntity
import com.bioos.data.db.SessionType
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService
import com.bioos.domain.strength.ExerciseRef
import com.bioos.ui.profile.WeeklySplitCard
import com.bioos.ui.profile.collectProfile
import com.bioos.sensors.BioForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class PlannedExerciseItem(
    val exerciseName: String,
    val targetSets: Int,
    val targetReps: Int,
    val targetWeightKg: Float,
    val reasonNote: String,
    val swappedFrom: String? = null
)

class StrengthModule : BioModule {
    override val id = "strength"
    override val title = "Siła PRO"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository

    override fun bind(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService) {
        this.bus = bus; this.dao = dao; this.configRepo = configRepo; this.profileRepo = profileRepo
    }

    // Zamienniki dobrane tak, aby NIE obciazaly stawow kolanowych (ruch z biodra i tylnej tasmy)
    private val alternativesMap = mapOf(
        "Wyciskanie sztangi leżąc" to "Wyciskanie hantli skos dodatni",
        "Wyciskanie hantli skos dodatni" to "Wyciskanie hantli na ławce",
        "Wyciskanie hantli na ławce" to "Wyciskanie sztangi leżąc",
        "Martwy ciąg rumuński (RDL)" to "Hip Thrust ze sztangą (Biodra)",
        "Hip Thrust ze sztangą (Biodra)" to "Martwy ciąg rumuński (RDL)",
        "Uginanie nóg leżąc (Dwugłowe)" to "Wznosy tułowia na ławce rzymskiej",
        "Wznosy tułowia na ławce rzymskiej" to "Uginanie nóg leżąc (Dwugłowe)",
        "Box Squat płytki do ławki (Bezpieczne kolana)" to "Hip Thrust ze sztangą (Biodra)",
        "Wiosłowanie sztangą w opadzie" to "Wiosłowanie hantlem jednorącz",
        "Wiosłowanie hantlem jednorącz" to "Przyciąganie linki wyciągu dolnego",
        "Ściąganie drążka wyciągu górnego" to "Podciąganie na drążku",
        "Podciąganie na drążku" to "Ściąganie drążka wyciągu górnego",
        "Wyciskanie żołnierskie (OHP)" to "Wyciskanie hantli siedząc",
        "Wyciskanie hantli siedząc" to "Wznosy hantli bokiem",
        "Uginanie ramion ze sztangą/hantlami" to "Uginanie młotkowe",
        "Uginanie młotkowe" to "Uginanie ramion ze sztangą/hantlami",
        "Prostowanie ramion na wyciągu (Triceps)" to "Pompki na poręczach (Dipy)",
        "Pompki na poręczach (Dipy)" to "Prostowanie ramion na wyciągu (Triceps)"
    )

    // Szablony treningowe chroniace kolana (zero glebokich przysiadow, wykrokow i wyprostow na maszynie)
    private val workoutTemplates = linkedMapOf(
        "FBW A (Bezpieczne kolana)" to listOf(
            "Martwy ciąg rumuński (RDL)",
            "Wyciskanie hantli na ławce",
            "Wiosłowanie sztangą w opadzie",
            "Wyciskanie żołnierskie (OHP)",
            "Uginanie nóg leżąc (Dwugłowe)",
            "Uginanie ramion ze sztangą/hantlami"
        ),
        "FBW B (Bezpieczne kolana)" to listOf(
            "Hip Thrust ze sztangą (Biodra)",
            "Wyciskanie hantli skos dodatni",
            "Ściąganie drążka wyciągu górnego",
            "Wznosy tułowia na ławce rzymskiej",
            "Prostowanie ramion na wyciągu (Triceps)",
            "Wspięcia na palce (Łydki)"
        ),
        "Góra (Upper)" to listOf(
            "Wyciskanie sztangi leżąc",
            "Wiosłowanie sztangą w opadzie",
            "Wyciskanie hantli siedząc",
            "Ściąganie drążka wyciągu górnego",
            "Uginanie ramion ze sztangą/hantlami",
            "Prostowanie ramion na wyciągu (Triceps)"
        ),
        "Dół (Oszczędzający kolana)" to listOf(
            "Martwy ciąg rumuński (RDL)",
            "Hip Thrust ze sztangą (Biodra)",
            "Uginanie nóg leżąc (Dwugłowe)",
            "Box Squat płytki do ławki (Bezpieczne kolana)",
            "Wspięcia na palce (Łydki)",
            "Allahy / Spięcia brzucha"
        )
    )

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val hr by bus.heartRate.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val favorites by configRepo.favoriteExercises.collectAsState()

        val allSessions by dao.observeSessionsByType(SessionType.STRENGTH, limit = 40).collectAsState(initial = emptyList())
        val customExercises by dao.observeCustomExerciseNames().collectAsState(initial = emptyList())
        val bodyHistory by dao.observeBodyMeasurements(limit = 10).collectAsState(initial = emptyList())

        val catalog = remember(favorites, customExercises) {
            linkedMapOf(
                "★ Ulubione" to (favorites.map { ExerciseRef.fromKey(it).name }.sorted()),
                "Moje ostatnie" to (customExercises.ifEmpty { listOf("Wyciskanie hantli na ławce") }),
                "Klatka" to listOf(
                    "Wyciskanie hantli na ławce",
                    "Wyciskanie sztangi leżąc",
                    "Wyciskanie hantli skos dodatni",
                    "Rozpiętki na maszynie (Butterfly)",
                    "Pompki na poręczach (Dipy)"
                ),
                "Plecy" to listOf(
                    "Wiosłowanie sztangą w opadzie",
                    "Wiosłowanie hantlem jednorącz",
                    "Ściąganie drążka wyciągu górnego",
                    "Przyciąganie linki wyciągu dolnego",
                    "Podciąganie na drążku"
                ),
                "Nogi (Bezpieczne kolana)" to listOf(
                    "Martwy ciąg rumuński (RDL)",
                    "Hip Thrust ze sztangą (Biodra)",
                    "Uginanie nóg leżąc (Dwugłowe)",
                    "Wznosy tułowia na ławce rzymskiej",
                    "Box Squat płytki do ławki (Bezpieczne kolana)",
                    "Odwodzenie nóg na maszynie (Pośladki)",
                    "Wspięcia na palce (Łydki)"
                ),
                "Barki" to listOf(
                    "Wyciskanie żołnierskie (OHP)",
                    "Wyciskanie hantli siedząc",
                    "Wznosy hantli bokiem",
                    "Odwrotne rozpiętki / Face Pull"
                ),
                "Ramiona/Brzuch" to listOf(
                    "Uginanie ramion ze sztangą/hantlami",
                    "Uginanie młotkowe",
                    "Prostowanie ramion na wyciągu (Triceps)",
                    "Wyciskanie francuskie",
                    "Allahy / Spięcia brzucha"
                )
            )
        }

        var showHistoryTab by remember { mutableStateOf(false) }
        var showAtlas by remember { mutableStateOf(false) }
        var selectedPlanName by remember { mutableStateOf("FBW A (Bezpieczne kolana)") }
        var manualSwaps by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        var smartPlan by remember { mutableStateOf<List<PlannedExerciseItem>>(emptyList()) }
        var bodyPrioritySummary by remember { mutableStateOf("") }

        var selectedCategory by remember { mutableStateOf("★ Ulubione") }
        var activeSessionId by remember { mutableStateOf<Long?>(null) }
        var inspectedHistorySessionId by remember { mutableStateOf<Long?>(null) }

        var exerciseName by remember { mutableStateOf("Wyciskanie hantli na ławce") }
        var weightText by remember { mutableStateOf("24.0") }
        var repsText by remember { mutableStateOf("10") }
        var rirText by remember { mutableStateOf("2") }
        var autoProgressionNote by remember { mutableStateOf("") }

        val isCurrentFavorite = remember(exerciseName, favorites) {
            ExerciseRef.fromName(exerciseName).key in favorites
        }

        var lastExerciseSet by remember { mutableStateOf<StrengthSetEntity?>(null) }
        var recentExerciseHistory by remember { mutableStateOf<List<StrengthSetEntity>>(emptyList()) }
        var lastLoggedSetTimeMs by remember { mutableLongStateOf(0L) }
        var restSecondsElapsed by remember { mutableIntStateOf(0) }
        var peakBpmDuringSet by remember { mutableStateOf<Int?>(null) }
        var bpmAtRestStart by remember { mutableStateOf<Int?>(null) }
        var measuredHrr60Drop by remember { mutableStateOf<Int?>(null) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        LaunchedEffect(Unit) {
            val active = dao.getActiveSession(SessionType.STRENGTH)
            if (active != null) {
                activeSessionId = active.id
                val existingSets = dao.getSetsForSession(active.id)
                lastLoggedSetTimeMs = existingSets.lastOrNull()?.timestampMs ?: active.startedAtMs
            }
        }

        LaunchedEffect(selectedPlanName, bodyHistory, manualSwaps, profile.weightKg) {
            val (priorityNote, chestPriority, armsPriority) = analyzeBodyMeasurements(bodyHistory)
            bodyPrioritySummary = priorityNote

            val baseList = workoutTemplates[selectedPlanName].orEmpty().toMutableList()
            if (chestPriority && baseList.none { "Rozpiętki" in it }) baseList.add("Rozpiętki na maszynie (Butterfly)")
            if (armsPriority && baseList.none { "młotkowe" in it }) baseList.add("Uginanie młotkowe")

            val built = mutableListOf<PlannedExerciseItem>()
            for (rawEx in baseList) {
                val recentRaw = dao.getRecentSetsForExercise(rawEx)
                val isStagnant = checkExerciseStagnation(recentRaw)
                val manualAlt = manualSwaps[rawEx]

                val finalEx: String
                val swappedFrom: String?
                if (manualAlt != null) {
                    finalEx = manualAlt; swappedFrom = rawEx
                } else if (isStagnant && alternativesMap.containsKey(rawEx)) {
                    finalEx = alternativesMap[rawEx]!!; swappedFrom = rawEx
                } else {
                    finalEx = rawEx; swappedFrom = null
                }

                val prev = dao.getLastSetForExercise(finalEx)
                val (targetW, targetR, progReason) = computeTargetWeightAndReps(finalEx, prev, profile.weightKg, swappedFrom)

                val isChestEx = "Wyciskanie" in finalEx || "Rozpiętki" in finalEx
                val isArmEx = "Uginanie ramion" in finalEx || "młotkowe" in finalEx || "Wiosłowanie" in finalEx
                val setsCount = when {
                    chestPriority && isChestEx -> 4
                    armsPriority && isArmEx -> 4
                    else -> 3
                }

                built.add(PlannedExerciseItem(finalEx, setsCount, targetR, targetW, progReason, swappedFrom))
            }
            smartPlan = built
            if (built.isNotEmpty() && activeSessionId == null) {
                val first = built.first()
                exerciseName = first.exerciseName
                weightText = "%.1f".format(Locale.US, first.targetWeightKg)
                repsText = first.targetReps.toString()
                autoProgressionNote = first.reasonNote
            }
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(1000L)
                val now = System.currentTimeMillis()
                nowMs = now
                if (activeSessionId != null && lastLoggedSetTimeMs > 0L) {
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

        LaunchedEffect(hr) {
            if (hr.isFresh()) {
                val bpm = hr.bpm ?: return@LaunchedEffect
                val currentPeak = peakBpmDuringSet
                if (currentPeak == null || bpm > currentPeak) peakBpmDuringSet = bpm
            }
        }

        LaunchedEffect(exerciseName) {
            val clean = exerciseName.trim()
            if (clean.isNotEmpty()) {
                val prev = dao.getLastSetForExercise(clean)
                lastExerciseSet = prev
                recentExerciseHistory = dao.getRecentSetsForExercise(clean)
                val planMatch = smartPlan.firstOrNull { it.exerciseName.equals(clean, ignoreCase = true) }
                if (planMatch != null) {
                    weightText = "%.1f".format(Locale.US, planMatch.targetWeightKg)
                    repsText = planMatch.targetReps.toString()
                    autoProgressionNote = planMatch.reasonNote
                } else {
                    val (w, r, note) = computeTargetWeightAndReps(clean, prev, profile.weightKg, null)
                    weightText = "%.1f".format(Locale.US, w)
                    repsText = r.toString()
                    autoProgressionNote = note
                }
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

        val isFresh = hr.isFresh(nowMs)
        val liveBpm = if (isFresh) hr.bpm else null
        val ageSec = hr.ageSeconds(nowMs)
        val isHighHrAlert = isFresh && liveBpm != null && liveBpm >= config.hrAlertBpm
        val isBelowGate = isFresh && liveBpm != null && liveBpm <= config.strengthRestGateBpm

        val latestSet = activeSets.firstOrNull()
        val curW = weightText.replace(",", ".").toFloatOrNull() ?: 20f
        val suggestedLiveWeight = when {
            measuredHrr60Drop != null && measuredHrr60Drop!! < 12 -> (curW * 0.92f)
            latestSet != null && latestSet.rir == 0 -> (curW - 2.5f).coerceAtLeast(2.5f)
            latestSet != null && latestSet.rir >= 3 -> (curW + 2.5f)
            else -> null
        }

        val liveCoachAdvice = when {
            hr.rhythmJumpsCount > 0 ->
                "NADZOR RYTMU: Wykryto ${hr.rhythmJumpsCount} skok(i) odstepu R-R. Pilnuj plynnego wydechu i poczekaj na uspokojenie tetna."
            measuredHrr60Drop != null && measuredHrr60Drop!! < 12 ->
                "ADAPTACJA LIVE: Wolny spadek tetna w 60s (-${measuredHrr60Drop} BPM). Wydluz przerwe do 180s i zmniejsz ciezar na ${"%.1f".format(Locale.US, curW * 0.92f)} kg."
            latestSet != null && latestSet.rir == 0 ->
                "ADAPTACJA LIVE: Poprzednia seria na 0 RIR. Zdejmij 2.5 kg na kolejna serie."
            latestSet != null && latestSet.rir >= 3 && (measuredHrr60Drop == null || measuredHrr60Drop!! >= 18) ->
                "PROGRESJA LIVE: Szybka regeneracja i duzy zapas (RIR ${latestSet.rir}). Mozesz dolozyc +2.5 kg!"
            else ->
                "TRENER LIVE (Ochrona kolan i serca): Wykonuj ruch plynnie z biodra, bez szarpania w stawach kolanowych. Start serii ponizej ${config.strengthRestGateBpm} BPM."
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(if (isHighHrAlert) Color(0xFF3B1515) else Color.Transparent).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { WeeklySplitCard(profile) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(selected = !showHistoryTab, onClick = { showHistoryTab = false }, label = { Text("Trening i Auto-Planer") }, modifier = Modifier.weight(1f))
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
                            val status = if (ses.endedAtMs == null) "W TOKU" else "Zakonczona"
                            Text("Sesja #${ses.id} • ${fmt.format(Date(ses.startedAtMs))} ($status)", style = MaterialTheme.typography.titleSmall)
                            if (isSelected) {
                                if (inspectedHistorySets.isEmpty()) Text("Brak zapisanych serii.", style = MaterialTheme.typography.bodySmall)
                                else inspectedHistorySets.reversed().forEachIndexed { idx, s ->
                                    Text("${idx + 1}. ${s.exerciseName}: ${s.weightKg} kg × ${s.reps} (RIR ${s.rir}, przerwa ${s.restSecondsBeforeSet}s, szczyt ${s.peakBpm ?: "—"} BPM)", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Plan na Dzis (Ochrona Kolan + Obwody + Progresja):", style = MaterialTheme.typography.titleSmall)
                            Text(bodyPrioritySummary, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA))

                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                workoutTemplates.keys.forEach { planKey ->
                                    FilterChip(selected = selectedPlanName == planKey, onClick = { selectedPlanName = planKey }, label = { Text(planKey) })
                                }
                            }

                            smartPlan.forEachIndexed { idx, item ->
                                val doneCount = activeSets.count { it.exerciseName.equals(item.exerciseName, ignoreCase = true) }
                                val isCompleted = doneCount >= item.targetSets
                                val isActiveEx = exerciseName.equals(item.exerciseName, ignoreCase = true)

                                Row(
                                    modifier = Modifier.fillMaxWidth().background(if (isActiveEx) Color(0x334ADE80) else Color.Transparent)
                                        .clickable {
                                            exerciseName = item.exerciseName
                                            weightText = "%.1f".format(Locale.US, item.targetWeightKg)
                                            repsText = item.targetReps.toString()
                                            autoProgressionNote = item.reasonNote
                                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${idx + 1}. ${item.exerciseName} ($doneCount/${item.targetSets} • ${item.targetWeightKg} kg × ${item.targetReps})", color = if (isCompleted) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                                        Text(item.reasonNote, style = MaterialTheme.typography.bodySmall, color = if (item.swappedFrom != null) Color(0xFFFACC15) else Color.Gray)
                                    }
                                    if (isCompleted) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80))
                                    } else {
                                        val baseKey = item.swappedFrom ?: item.exerciseName
                                        val alt = alternativesMap[item.exerciseName] ?: alternativesMap[baseKey]
                                        if (alt != null) {
                                            IconButton(onClick = {
                                                val nextEx = if (manualSwaps[baseKey] == alt) baseKey else alt
                                                manualSwaps = manualSwaps.toMutableMap().apply { put(baseKey, nextEx) }
                                            }) { Icon(Icons.Default.SwapHoriz, contentDescription = "Podmien") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val bpmLabel = liveBpm?.let { "$it BPM" } ?: "Brak"
                            val hrvLabel = hr.rmssdMs?.let { "${"%.1f".format(it)} ms" } ?: "Zbieranie (${hr.rrCountInWindow}/10 R-R)"
                            Text("Tetno: $bpmLabel (Spoczynkowe: ${config.restingBpm}) | HRV: $hrvLabel")
                            Text("Przerwa: ${restSecondsElapsed}s | Szczyt: ${peakBpmDuringSet ?: "—"} BPM | Spadek HRR60: ${measuredHrr60Drop?.let { "-$it BPM" } ?: "—"}")
                            val gateText = when {
                                !isFresh && hr.lastPacketTimestampMs > 0L -> "POMIAR NIEAKTUALNY (${ageSec ?: "?"}s temu) — popraw pas"
                                !isFresh -> "BRAK SYGNALU (${hr.statusNote})"
                                isHighHrAlert -> "ALERT TETNA: $liveBpm >= ${config.hrAlertBpm} BPM — odloz ciezar!"
                                isBelowGate -> "ZIELONE SWIATLO ($liveBpm <= ${config.strengthRestGateBpm} BPM)"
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
                                OutlinedButton(onClick = { weightText = "%.1f".format(Locale.US, suggestedLiveWeight) }) {
                                    Text("Zastosuj korekte Live (${"%.1f".format(Locale.US, suggestedLiveWeight)} kg)")
                                }
                            }
                        }
                    }
                }

                item {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        catalog.keys.forEach { cat ->
                            FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) })
                        }
                    }
                    val categoryItems = catalog[selectedCategory].orEmpty()
                    if (categoryItems.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            categoryItems.forEach { ex ->
                                AssistChip(onClick = { exerciseName = ex }, label = { Text(ex) })
                            }
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { showAtlas = !showAtlas },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (showAtlas) "← Wróć z Atlasu do wpisywania serii" else "📖 Atlas Ćwiczeń: Jak wykonać „$exerciseName” (Ilustracja)")
                    }
                    if (showAtlas) {
                        Spacer(Modifier.height(8.dp))
                        ExerciseAtlasCard(
                            current = ExerciseRef.fromName(exerciseName),
                            onSelectExercise = { picked -> exerciseName = picked.name },
                            onCloseAtlas = { showAtlas = false }
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = exerciseName, onValueChange = { exerciseName = it },
                        label = { Text("Aktualne cwiczenie (kliknij ★ aby dodac do Ulubionych)") },
                        trailingIcon = {
                            IconButton(onClick = { configRepo.toggleFavoriteExercise(ExerciseRef.fromName(exerciseName).key) }) {
                                Icon(if (isCurrentFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = null, tint = if (isCurrentFavorite) Color(0xFFFACC15) else MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (autoProgressionNote.isNotEmpty()) Text(autoProgressionNote, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = weightText, onValueChange = { weightText = it }, label = { Text("Ciezar (kg)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repsText, onValueChange = { repsText = it }, label = { Text("Powt.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = rirText, onValueChange = { rirText = it }, label = { Text("Zapas (RIR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val now = System.currentTimeMillis()
                                    val sid = activeSessionId ?: dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = now)).also {
                                        activeSessionId = it; lastLoggedSetTimeMs = now
                                        ContextCompat.startForegroundService(context, Intent(context, BioForegroundService::class.java).apply { action = BioForegroundService.ACTION_START_BLE })
                                    }

                                    val cleanEx = exerciseName.trim().ifEmpty { "Cwiczenie" }
                                    val restSec = if (lastLoggedSetTimeMs > 0L) ((now - lastLoggedSetTimeMs) / 1000L).toInt().coerceAtLeast(0) else 0
                                    dao.insertStrengthSet(
                                        StrengthSetEntity(
                                            sessionId = sid, exerciseName = cleanEx,
                                            weightKg = weightText.replace(",", ".").toFloatOrNull() ?: 0f,
                                            reps = repsText.toIntOrNull() ?: 0,
                                            rir = (rirText.toIntOrNull() ?: 0).coerceIn(0, 10),
                                            restSecondsBeforeSet = restSec, peakBpm = peakBpmDuringSet ?: liveBpm,
                                            startBpm = liveBpm, hrr60DropBpm = measuredHrr60Drop, timestampMs = now,
                                            exerciseId = ExerciseRef.fromName(cleanEx).id
                                        )
                                    )
                                    lastLoggedSetTimeMs = now; restSecondsElapsed = 0; bpmAtRestStart = liveBpm; measuredHrr60Drop = null; peakBpmDuringSet = liveBpm

                                    val updatedSets = dao.getSetsForSession(sid)
                                    val doneForCurrent = updatedSets.count { it.exerciseName.equals(cleanEx, ignoreCase = true) }
                                    val currentPlanItem = smartPlan.firstOrNull { it.exerciseName.equals(cleanEx, ignoreCase = true) }

                                    if (currentPlanItem != null && doneForCurrent >= currentPlanItem.targetSets) {
                                        val nextUnfinished = smartPlan.firstOrNull { planItem ->
                                            updatedSets.count { it.exerciseName.equals(planItem.exerciseName, ignoreCase = true) } < planItem.targetSets
                                        }
                                        if (nextUnfinished != null) {
                                            exerciseName = nextUnfinished.exerciseName
                                            weightText = "%.1f".format(Locale.US, nextUnfinished.targetWeightKg)
                                            repsText = nextUnfinished.targetReps.toString()
                                            autoProgressionNote = "Kolejne cwiczenie z planu: ${nextUnfinished.reasonNote}"
                                        }
                                    } else {
                                        lastExerciseSet = dao.getLastSetForExercise(cleanEx)
                                        recentExerciseHistory = dao.getRecentSetsForExercise(cleanEx)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Zapisz serie (Start przerwy)") }

                        if (activeSessionId != null) {
                            OutlinedButton(onClick = {
                                val sid = activeSessionId ?: return@OutlinedButton
                                scope.launch { dao.finishSession(sid, System.currentTimeMillis()); activeSessionId = null; lastLoggedSetTimeMs = 0L; restSecondsElapsed = 0 }
                            }) { Text("Zakoncz") }
                        }
                    }
                }

                if (activeSets.isNotEmpty()) {
                    item { Text("Serie w dzisiejszym treningu:", style = MaterialTheme.typography.titleSmall) }
                    items(activeSets) { s ->
                        Text("• ${s.exerciseName}: ${s.weightKg} kg × ${s.reps} (RIR ${s.rir}, przerwa ${s.restSecondsBeforeSet}s, szczyt ${s.peakBpm ?: "—"} BPM)")
                    }
                }
            }
        }
    }

    private fun analyzeBodyMeasurements(history: List<BodyMeasurementEntity>): Triple<String, Boolean, Boolean> {
        if (history.size < 2) return Triple("Tryb bezpieczny dla kolan: dominacja biodra i tylnej tasmy (RDL, Hip Thrust, Dwuglowe).", false, false)
        val newest = history.first(); val older = history.last()
        val chestDiff = newest.chestCm - older.chestCm
        val bicDiff = newest.bicepsCm - older.bicepsCm
        val waistDiff = newest.waistCm - older.waistCm
        return when {
            chestDiff <= 0.1f && bicDiff > 0.2f -> Triple("Obwody: Klatka odstaje od Bicepsa -> PRIORYTET KLATKA (4 serie + Rozpietki).", true, false)
            bicDiff <= 0.1f && chestDiff > 0.2f -> Triple("Obwody: Ramiona odstaja od Klatki -> PRIORYTET PLECY & RAMIONA (4 serie + Mlotkowe).", false, true)
            waistDiff >= 0.8f -> Triple("Obwody: Pas +${"%.1f".format(waistDiff)} cm -> dodaj 15 min marszu w Strefie 2 po silowni.", false, false)
            else -> Triple("Obwody: Harmonijny progres (Klatka ${"%+.1f".format(chestDiff)} cm, Biceps ${"%+.1f".format(bicDiff)} cm) + ochrona kolan.", false, false)
        }
    }

    private fun checkExerciseStagnation(recentSets: List<StrengthSetEntity>): Boolean {
        if (recentSets.size < 3) return false
        val scoreNewest = recentSets[0].weightKg * (1f + recentSets[0].reps / 30f)
        val scoreOldest = recentSets[2].weightKg * (1f + recentSets[2].reps / 30f)
        return (scoreNewest <= scoreOldest + 0.1f) && recentSets[0].rir <= 1 && recentSets[1].rir <= 1
    }

    private fun computeTargetWeightAndReps(exercise: String, prev: StrengthSetEntity?, bodyWeightKg: Float, swappedFrom: String?): Triple<Float, Int, String> {
        if (prev != null) {
            val prefix = if (swappedFrom != null) "Podmiana za $swappedFrom • " else ""
            return when {
                prev.rir >= 3 -> Triple(prev.weightKg + 2.5f, prev.reps, "${prefix}Progres +2.5 kg (ostatnio RIR ${prev.rir})")
                prev.rir == 2 && prev.reps < 12 -> Triple(prev.weightKg, prev.reps + 1, "${prefix}Progres +1 powt. (ostatnio RIR 2)")
                else -> Triple(prev.weightKg, prev.reps, "${prefix}Cel wg ostatniego treningu (${prev.weightKg}kg×${prev.reps})")
            }
        }
        val lower = exercise.lowercase(Locale("pl", "PL"))
        val startW = when {
            "hip thrust" in lower || "martwy" in lower -> (bodyWeightKg * 0.60f).roundToInt().toFloat()
            "sztang" in lower || "box squat" in lower -> (bodyWeightKg * 0.50f).roundToInt().toFloat()
            "wyciąg" in lower || "ściąganie" in lower || "uginanie nóg" in lower -> (bodyWeightKg * 0.45f).roundToInt().toFloat()
            else -> (bodyWeightKg * 0.22f).roundToInt().toFloat()
        }
        val note = if (swappedFrom != null) "Auto-podmiana za stagnacje w: $swappedFrom" else "Startowy ciezar roboczy (bezpieczny dla stawow)"
        return Triple(startW, 10, note)
    }
}