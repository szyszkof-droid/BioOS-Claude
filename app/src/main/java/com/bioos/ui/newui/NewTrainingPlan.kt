package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.data.strength.PlanState
import com.bioos.domain.strength.DoubleProgression
import com.bioos.domain.strength.ExerciseTrend
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.ProgressionKind
import com.bioos.domain.strength.DailyStrengthCorrector
import com.bioos.domain.strength.SessionTimeEstimator
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.strength.StrengthFormat
import com.bioos.domain.strength.WeekInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewTrainingPlan(
    planState: PlanState, dayIndex: Int, week: WeekInfo?, workout: List<PlannedExercise>, done: Map<String, Int>,
    loading: Boolean, loadError: Boolean, onRetry: () -> Unit,
    feelWeak: Boolean, onWeak: (Boolean) -> Unit, sessionActive: Boolean, alertBpm: Int?, message: String?, feedback: SnackbarHostState,
    onSelect: (PlannedExercise) -> Unit, onStart: () -> Unit, onAtlas: (PlannedExercise) -> Unit,
    onSwap: (PlannedExercise) -> Unit, onAdd: () -> Unit, onSettings: () -> Unit,
    trends: Map<String, ExerciseTrend> = emptyMap(),
    budgetResult: SessionTimeEstimator.BudgetResult? = null,
    maxSessionMinutes: Int = SessionTimeEstimator.DEFAULT_MAX_MINUTES,
    dailyCorrector: DailyStrengthCorrector.Result? = null,
    onToggleSkipDailyCorrector: (() -> Unit)? = null,
    activeSessionStartMs: Long? = null,
    nowMs: Long = 0L,
    totalSessionSets: Int = 0,
    extraExercisesDone: List<Pair<String, Int>> = emptyList(),
    onSelectExtra: ((String) -> Unit)? = null
) {
    val stopped = workout.any { it.decision.stopped }
    val plan = (planState as? PlanState.Ready)?.stored?.plan
    val day = plan?.days?.getOrNull(dayIndex)
    var infoKey by rememberSaveable(dayIndex) { mutableStateOf<String?>(null) }
    val info = workout.firstOrNull { it.ref.key == infoKey }
    val stalledExercises = remember(workout, done, trends) {
        workout.filter { ex ->
            (done[ex.ref.key] ?: 0) < ex.sets &&
                (ex.decision.stalledSessions >= DoubleProgression.STALL_NOTICE_AFTER ||
                    trends[ex.ref.key]?.needsSwapOrDeload == true)
        }
    }
    val background = if (alertBpm != null) BioTokens.DangerContainer else BioTokens.Background
    Column(Modifier.fillMaxSize().background(background).testTag("training_plan")) {
        if (alertBpm != null) Text("! Alert tętna: $alertBpm BPM · odłóż ciężar", Modifier.padding(12.dp),
            style = MaterialTheme.typography.titleMedium, color = BioTokens.Danger)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BioCard {
                    if (day != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Dzień ${dayIndex + 1} z ${plan.days.size}", style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
                            IconButton(onClick = onSettings, modifier = Modifier.size(BioTokens.MinTouch).testTag("training_plan_settings_icon")) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Ustawienia planu i autopilot", tint = BioTokens.TextSecondary)
                            }
                        }
                        Text(day.name, style = MaterialTheme.typography.headlineMedium)
                        if (!loading && !loadError) {
                            val estMin = budgetResult?.estimatedMinutes ?: SessionTimeEstimator.estimateMinutes(workout)
                            val timePart = if (estMin > 0) " · Szac.\u00A0czas:\u00A0~$estMin\u00A0min" else ""
                            Text("Ćwiczenia: ${workout.size} · Serie robocze: ${workout.sumOf { it.sets }}$timePart",
                                style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
                            if (budgetResult != null && budgetResult.overBudget && maxSessionMinutes > 0) {
                                val trimPart = if (budgetResult.trimmedSets > 0) {
                                    " (przycięto −${budgetResult.trimmedSets}\u00A0${PolishNumbers.plural(budgetResult.trimmedSets, "seria", "serie", "serii")})"
                                } else ""
                                Text("Nie mieści się w $maxSessionMinutes\u00A0min (minimum 2 serie na ćwiczenie) — szac. ~${budgetResult.estimatedMinutes}\u00A0min$trimPart.",
                                    style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                            } else if (budgetResult != null && budgetResult.trimmedSets > 0) {
                                val setsWord = PolishNumbers.plural(budgetResult.trimmedSets, "seria", "serie", "serii")
                                Text("Dopasowano do limitu $maxSessionMinutes\u00A0min (−${budgetResult.trimmedSets}\u00A0$setsWord; bazowo ~${budgetResult.originalMinutes}\u00A0min).",
                                    style = MaterialTheme.typography.bodySmall, color = BioTokens.Accent)
                            }
                        }
                        week?.let {
                            val total = it.accumulationWeeks
                            Text(if (it.isDeload) "Tydzień odciążenia" else "Akumulacja · tydzień ${it.weekInBlock} z $total",
                                Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                            LinearProgressIndicator(progress = { (it.weekInBlock.toFloat() / total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), color = BioTokens.Accent, trackColor = BioTokens.Outline)
                            Text(it.reason, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Dzisiejszy plan", style = MaterialTheme.typography.headlineMedium)
                            IconButton(onClick = onSettings, modifier = Modifier.size(BioTokens.MinTouch).testTag("training_plan_settings_icon")) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Ustawienia planu i autopilot", tint = BioTokens.TextSecondary)
                            }
                        }
                        Text(if (planState is PlanState.Loading) "Wczytywanie planu…" else "Brak planu siłowego.",
                            color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (sessionActive) {
                item(key = "active_session_banner") {
                    val elapsedSec = activeSessionStartMs?.let { ((nowMs - it) / 1000L).coerceAtLeast(0L) }
                    val elapsedText = elapsedSec?.let { String.format(java.util.Locale.ROOT, "%02d:%02d", it / 60, it % 60) } ?: "—"
                    val setsWord = PolishNumbers.plural(totalSessionSets, "seria", "serie", "serii")
                    BioCard(tone = BioTone.OK, modifier = Modifier.testTag("active_session_banner")) {
                        BioSectionLabel("Sesja w toku", tone = BioTone.OK)
                        Text("Czas: $elapsedText · Zapisane: $totalSessionSets $setsWord",
                            style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
                        if (extraExercisesDone.isNotEmpty()) {
                            Text("Ćwiczenia spoza planu:", style = MaterialTheme.typography.labelMedium, color = BioTokens.TextSecondary,
                                modifier = Modifier.padding(top = 6.dp))
                            extraExercisesDone.forEach { (name, count) ->
                                val extraWord = PolishNumbers.plural(count, "seria", "serie", "serii")
                                Text(
                                    "• $name · $count $extraWord",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BioTokens.Accent,
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable(enabled = onSelectExtra != null) { onSelectExtra?.invoke(name) }
                                        .padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (day != null) {
                item {
                    BioCard {
                        Row(Modifier.fillMaxWidth().heightIn(min = BioTokens.MinTouch).toggleable(feelWeak, role = Role.Switch, onValueChange = onWeak),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Słabszy dzień", style = MaterialTheme.typography.titleMedium)
                                Text("Około −10%, zależnie od dostępnych ciężarów", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                            }
                            Switch(
                                checked = feelWeak,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = BioTokens.OnAccent,
                                    checkedTrackColor = BioTokens.Accent,
                                    uncheckedThumbColor = BioTokens.TextSecondary,
                                    uncheckedTrackColor = BioTokens.SurfaceRaised,
                                    uncheckedBorderColor = BioTokens.TextSecondary
                                )
                            )
                        }
                    }
                }
                if (!loading && !loadError && dailyCorrector != null && (dailyCorrector.applied || dailyCorrector.skippedByUser)) {
                    item {
                        BioCard(tone = if (dailyCorrector.applied) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("daily_corrector_card")) {
                            BioSectionLabel(if (dailyCorrector.applied) "Dzienny korektor (HRV / sen)" else "Dzienny korektor")
                            dailyCorrector.headline?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                            dailyCorrector.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary) }
                            if (onToggleSkipDailyCorrector != null) {
                                BioButton(
                                    if (dailyCorrector.applied) "Pomiń dziś (pełny plan)" else "Przywróć dzienny korektor",
                                    onToggleSkipDailyCorrector,
                                    kind = BioButtonKind.OUTLINED
                                )
                            }
                        }
                    }
                }
                if (!loading && !loadError && stalledExercises.isNotEmpty()) {
                    item {
                        val firstStalled = stalledExercises.first()
                        val names = stalledExercises.joinToString { it.ref.name }
                        BioCard(tone = BioTone.WARN, modifier = Modifier.testTag("stagnation_rotation_card")) {
                            BioSectionLabel("Rotacja ćwiczeń · Stagnacja")
                            Text(
                                "Brak postępu od ≥ ${DoubleProgression.STALL_NOTICE_AFTER} sesji: $names. Rozważ podmianę na zamiennik w nowym bloku lub deload.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BioTokens.Text
                            )
                            BioButton(
                                text = "Wybierz zamiennik: ${firstStalled.ref.name}",
                                onClick = { onSwap(firstStalled) },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("stagnation_swap_btn"),
                                kind = BioButtonKind.OUTLINED,
                                icon = Icons.Outlined.SwapHoriz
                            )
                        }
                    }
                }
                item { BioSectionLabel("Kolejność wykonywania") }
                when {
                    loadError -> item {
                        Text("! Nie udało się wczytać ćwiczeń.", color = BioTokens.Warn)
                        BioButton("Spróbuj ponownie", onRetry, kind = BioButtonKind.OUTLINED)
                    }
                    loading -> item { Text("Wczytywanie ćwiczeń…", color = BioTokens.TextSecondary) }
                    workout.isEmpty() -> item { Text("Brak ćwiczeń w tym dniu.", color = BioTokens.TextSecondary) }
                    else -> items(workout, key = { it.position }) { exercise ->
                        ExercisePlanRow(
                            exercise = exercise,
                            done = done[exercise.ref.key] ?: 0,
                            weak = feelWeak,
                            trend = trends[exercise.ref.key],
                            onSelect = onSelect,
                            onInfo = { infoKey = it.ref.key },
                            onSwap = onSwap
                        )
                    }
                }
            }
            if (message != null) item { Text(message, style = MaterialTheme.typography.bodySmall, color = BioTokens.Text) }
            item {
                BioButton("Dodaj ćwiczenie spoza planu", onAdd, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, icon = Icons.Outlined.Add)
            }
            item { BioButton("Plan tygodnia i historia", onSettings, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST) }
        }
        SnackbarHost(feedback)
        BioBottomActionBar(solid = true) {
            val noPlan = planState is PlanState.None && !sessionActive
            BioButton(when { stopped -> "STOP · sprawdź gotowość w ćwiczeniu"; sessionActive -> "Kontynuuj trening"; noPlan -> "Ustaw plan tygodnia"; else -> "Zacznij trening" },
                if (noPlan) onSettings else onStart, Modifier.fillMaxWidth().testTag("training_start"),
                // Kontynuacja korzysta z ostatniej serii. Zaczekaj na dane sesji nawet przy braku planu.
                enabled = !stopped && !loading && (sessionActive || noPlan || (!loadError && workout.isNotEmpty())),
                icon = if (noPlan) null else Icons.Outlined.PlayArrow)
        }
    }
    if (info != null) ModalBottomSheet(onDismissRequest = { infoKey = null }, containerColor = BioTokens.Surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(info.ref.name, style = MaterialTheme.typography.titleLarge)
            BioSectionLabel(if (info.decision.stopped) "Trening wstrzymany" else "Dlaczego ten ciężar")
            val initialEstimate = feelWeak && info.decision.kind == ProgressionKind.START
            if (initialEstimate) BioSectionLabel("Punkt wyjścia przed korektą")
            val explanation = if (initialEstimate) info.decision.reason else info.decision.displayedReason(feelWeak)
            Text(StrengthFormat.polishReason(explanation), style = MaterialTheme.typography.bodyMedium)
            info.decision.stoppedHistory()?.let { Text(it, color = BioTokens.TextSecondary) }
            if (!info.decision.stopped && feelWeak && info.decision.weightKg > 0) {
                val today = info.decision.displayedLoad(true, info.equipment)
                Text(today?.let { "Dzisiaj po korekcie: ${setKg(it)} kg." }
                    ?: info.decision.selectionMessage(true), color = BioTokens.Accent)
            }
            info.ref.exercise?.cues?.takeIf { it.isNotEmpty() }?.let { cues ->
                BioSectionLabel("Technika")
                cues.take(3).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            BioButton("Otwórz w Atlasie", { infoKey = null; onAtlas(info) }, Modifier.fillMaxWidth())
            if ((done[info.ref.key] ?: 0) < info.sets) BioButton("Zamień ćwiczenie", { infoKey = null; onSwap(info) },
                Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        }
    }
}

@Composable
private fun ExercisePlanRow(exercise: PlannedExercise, done: Int, weak: Boolean, trend: ExerciseTrend?,
                            onSelect: (PlannedExercise) -> Unit,
                            onInfo: (PlannedExercise) -> Unit, onSwap: (PlannedExercise) -> Unit) {
    val d = exercise.decision
    val kg = d.displayedLoad(weak, exercise.equipment)
    val load = when (kg) {
        null -> d.selectionMessage(weak)
        0f -> "masa ciała × ${d.targetReps}"
        else -> "${StrengthFormat.kg(kg).replace('.', ',')} kg × ${d.targetReps}"
    }
    val stalledCount = maxOf(d.stalledSessions, trend?.stalledSessions ?: 0)
    val isStalled = stalledCount >= DoubleProgression.STALL_NOTICE_AFTER || trend?.needsSwapOrDeload == true
    BioCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).heightIn(min = BioTokens.MinTouch).clickable(onClickLabel = "Otwórz serię") { onSelect(exercise) }) {
                Text("${exercise.position + 1}. ${exercise.ref.name}", style = MaterialTheme.typography.titleMedium)
                exercise.equipment?.let { Text("${it.key} · ${it.unit.label}", style = MaterialTheme.typography.bodySmall) }
                Text("$done/${exercise.sets} serii · $load", style = MaterialTheme.typography.bodyMedium, color = BioTokens.Accent)
                Text("Zakres ${d.repRange}", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                if (!d.stopped && isStalled && done < exercise.sets) {
                    val unit = if (stalledCount in 2..4) "sesje" else "sesji"
                    Text(
                        "! Stagnacja ($stalledCount $unit bez postępu) — rozważ zamiennik",
                        style = MaterialTheme.typography.bodySmall,
                        color = BioTokens.Warn
                    )
                }
            }
            IconButton({ onInfo(exercise) }, Modifier.size(BioTokens.MinTouch)) {
                Icon(Icons.Outlined.Info, "Informacje: ${exercise.ref.name}", tint = BioTokens.TextSecondary)
            }
            if (done < exercise.sets) IconButton({ onSwap(exercise) }, Modifier.size(BioTokens.MinTouch)) {
                Icon(Icons.Outlined.SwapHoriz, "Zamień: ${exercise.ref.name}", tint = if (isStalled) BioTokens.Warn else BioTokens.TextSecondary)
            } else Icon(Icons.Outlined.Check, "Serie zakończone", Modifier.size(BioTokens.MinTouch).padding(12.dp), tint = BioTokens.Accent)
        }
        Text("Przerwa ${exercise.restSeconds.first}–${exercise.restSeconds.last} s", Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelMedium, color = BioTokens.TextSecondary)
    }
}
