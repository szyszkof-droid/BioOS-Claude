package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.data.goals.*
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.MeasurementSeries
import com.bioos.domain.body.Site
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.nutrition.DailyTargets
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private fun endDate(c: Macrocycle) = LocalDate.parse(c.since.ifBlank { LocalDate.now().toString() })
    .plusWeeks(c.weeks.toLong()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))

@Composable
internal fun MacrocycleScreen(
    app: BioOsApp, profile: UserProfile, cycle: Macrocycle?, onEdit: (Macrocycle?) -> Unit
) {
    val store = app.macrocycles
    val active by store.active.collectAsState()
    val saved by store.draft.collectAsState()
    val weights by app.profileRepository.weights.collectAsState()
    val body by app.bodyRepository.measurements.collectAsState()
    val today = rememberDayKey()
    val currentWeight = weights.lastOrNull { it.dayKey <= today }?.weightKg ?: profile.weightKg
    var syncDiet by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    if (confirmEnd) AlertDialog(onDismissRequest = { confirmEnd = false }, containerColor = BioTokens.Surface,
        title = { Text("Zakończyć makrocykl?") }, text = { Text("Cel i jego szkic zostaną usunięte z zakładki Cele.") },
        confirmButton = { TextButton({ store.end(); confirmEnd = false }) { Text("Zakończ cel", color = BioTokens.Danger) } },
        dismissButton = { TextButton({ confirmEnd = false }) { Text("Anuluj") } })
    var pendingOverwrite by remember { mutableStateOf<Macrocycle?>(null) }
    var confirmAggressivePace by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun open(c: Macrocycle) { error = null; syncDiet = false; onEdit(c) }
    fun openCheckingDraft(c: Macrocycle) {
        if (saved != null) pendingOverwrite = c else open(c)
    }
    pendingOverwrite?.let { nextCycle ->
        AlertDialog(
            onDismissRequest = { pendingOverwrite = null },
            containerColor = BioTokens.Surface,
            title = { Text("Zastąpić zapisany szkic?") },
            text = { Text("Zapisany szkic makrocyklu (krok ${saved?.step ?: 1} z 3) zostanie nadpisany nowym wyborem.") },
            confirmButton = {
                BioButton("Zastąp szkic", {
                    pendingOverwrite = null
                    open(nextCycle)
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = {
                TextButton({ pendingOverwrite = null }) { Text("Anuluj") }
            }
        )
    }
    fun back() {
        if (cycle != null && !saving) {
            if (cycle.step == 1) { store.saveDraft(cycle); onEdit(null) }
            else onEdit(cycle.copy(step = cycle.step - 1))
        }
    }
    BackHandler(enabled = cycle != null) { back() }
    // Keep the draft when the bottom navigation changes or the activity is recreated.
    val latest by rememberUpdatedState(cycle)
    DisposableEffect(store) { onDispose { latest?.let(store::saveDraft) } }

    if (cycle == null) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val goal = active
                if (goal == null) {
                    BioCard {
                        BioSectionLabel("Cel główny")
                        Text("Brak aktywnych celów sylwetkowych i siłowych", style = MaterialTheme.typography.headlineSmall)
                        Text("Makrocykl łączy cel wagi, wyniki w ćwiczeniach i pomiary obwodów.", color = BioTokens.TextSecondary)
                    }
                    BioSectionLabel("Szablony makrocyklu")
                    Goal.entries.forEach { kind ->
                        GoalTemplate(kind, selected = false) { openCheckingDraft(Macrocycle.template(kind, currentWeight)) }
                    }
                    BioButton("Pobierz sugerowane z profilu", {
                        val c = Macrocycle.template(profile.goal, currentWeight)
                        val suggested = profile.targetWeightKg?.let { c.copy(target = goalDecimal(it)) }
                        openCheckingDraft(suggested?.takeIf { it.validWeight } ?: c)
                    }, Modifier.fillMaxWidth(), BioButtonKind.OUTLINED)
                } else {
                    GoalDashboard(app, goal, currentWeight, body)
                    TextButton({ confirmEnd = true }) { Text("Zakończ makrocykl") }
                }
                if (saved != null) BioButton("Wznów szkic · krok ${saved?.step} z 3", { saved?.let(::open) },
                    Modifier.fillMaxWidth(), BioButtonKind.OUTLINED)
            }
            BioBottomActionBar(solid = true) {
                BioButton(if (active == null) "Utwórz własny cel" else "Edytuj cel / dodaj kamień milowy",
                    { openCheckingDraft(active?.copy(step = 1) ?: Macrocycle.template(profile.goal, currentWeight)) }, Modifier.fillMaxWidth())
            }
        }
        return
    }

    val issues = if (syncDiet) ProfileValidation.validate(cycle.profileForCycle(profile)) else emptyList()
    val valid = when (cycle.step) {
        1 -> cycle.validWeight
        2 -> cycle.lifts.size in 1..6 && cycle.lifts.all { it.valid }
        else -> cycle.validMeasures && issues.isEmpty()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Nowy cel makrocyklu", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton({ store.saveDraft(cycle); onEdit(null) }, enabled = !saving) { Text("Zamknij i zachowaj szkic") }
        }
        key(cycle.step) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BioSectionLabel("Nowy cel makrocyklu · krok ${cycle.step} z 3")
                Text(listOf("Kierunek i waga", "Kamienie siłowe", "Limity i tempo")[cycle.step - 1],
                    style = MaterialTheme.typography.headlineSmall)
                LinearProgressIndicator(progress = { cycle.step / 3f }, modifier = Modifier.fillMaxWidth(),
                    color = BioTokens.Accent, trackColor = BioTokens.Outline)
                when (cycle.step) {
                    1 -> WeightGoalStep(cycle, onEdit)
                    2 -> StrengthGoalStep(app, cycle, onEdit)
                    3 -> {
                        LimitsStep(app, profile, cycle, body, syncDiet, { syncDiet = it }, onEdit)
                        issues.forEach { Text("! ${it.message}", color = BioTokens.Warn) }
                    }
                }
                error?.let { Text("! $it", color = BioTokens.Warn) }
                BioButton("Zapisz jako wersję roboczą", { store.saveDraft(cycle); onEdit(null) },
                    Modifier.fillMaxWidth(), BioButtonKind.OUTLINED, enabled = !saving)
            }
        }
        BioBottomActionBar(solid = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BioButton("Wstecz", ::back, kind = BioButtonKind.GHOST, enabled = !saving)
                val action = when (cycle.step) { 1 -> "Dalej · Kamienie siłowe"; 2 -> "Dalej · Limity i tempo"; else -> "Aktywuj makrocykl" }
                fun doActivate() {
                    if (saving) return
                    saving = true
                    scope.launch(kotlinx.coroutines.NonCancellable) {
                        try {
                            if (syncDiet) {
                                val result = app.profileRepository.save(cycle.profileForCycle(profile))
                                if (result is ProfileRepository.SaveResult.Invalid) {
                                    error = result.errors.joinToString { it.message }
                                    return@launch
                                }
                            }
                            store.activate(cycle)
                            onEdit(null)
                            if (syncDiet) app.calorieTargets.refresh()
                        } catch (e: java.io.IOException) {
                            com.bioos.core.log.BioLog.e("Cele: błąd aktywacji makrocyklu", e)
                            error = "Zapis nie powiódł się. Spróbuj ponownie."
                        } finally { saving = false }
                    }
                }
                if (confirmAggressivePace) {
                    AlertDialog(
                        onDismissRequest = { confirmAggressivePace = false },
                        containerColor = BioTokens.Surface,
                        title = { Text("Potwierdzić bardzo szybkie tempo?") },
                        text = { Text(cycle.paceWarning.orEmpty()) },
                        confirmButton = {
                            BioButton("Aktywuj mimo to", {
                                confirmAggressivePace = false
                                doActivate()
                            }, kind = BioButtonKind.DANGER)
                        },
                        dismissButton = {
                            TextButton({ confirmAggressivePace = false }) { Text("Zmień tempo") }
                        }
                    )
                }
                BioButton(action, {
                    if (cycle.step < 3) onEdit(cycle.copy(step = cycle.step + 1))
                    else if (cycle.paceWarning != null) confirmAggressivePace = true
                    else doActivate()
                }, Modifier.weight(1f), enabled = valid && !saving)
            }
        }
    }
}

@Composable
private fun GoalDashboard(app: BioOsApp, cycle: Macrocycle, weight: Float, body: List<BodyMeasurement>) {
    val start = cycle.start.goalNumber()!!
    val target = cycle.target.goalNumber()!!
    val delta = target - start
    BioCard {
        BioSectionLabel("Cel główny")
        Text(cycle.kind.cycleTitle, style = MaterialTheme.typography.headlineSmall)
        Text("${goalDecimal(start)} → ${goalDecimal(target)} kg", style = MaterialTheme.typography.headlineMedium, color = BioTokens.Accent)
        Text("Obecnie ${goalDecimal(weight)} kg · Do celu ${goalDecimal(abs(target - weight))} kg")
        if (delta != 0.0) {
            val progress = ((weight - start) / delta).toFloat().coerceIn(0f, 1f)
            Text("Stan realizacji · ${(progress * 100).roundToInt()}%")
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = BioTokens.Accent)
        }
        Text("${goalDecimal(cycle.pace)} kg/tydz. · ${cycle.weeks} tyg. · Do ${endDate(cycle)}", color = BioTokens.TextSecondary)
    }
    BioSectionLabel("Kamienie milowe w ćwiczeniach siłowych")
    cycle.lifts.forEach { lift -> key(lift.key) { LiftGoalCard(app, lift) } }
    GoalMeasures(cycle, body)
}

@Composable
private fun GoalMeasures(cycle: Macrocycle, measurements: List<BodyMeasurement>) {
    val targets = goalSites.filter { !cycle.measures[it].isNullOrBlank() }
    BioCard {
        BioSectionLabel("Cele obwodów sylwetki")
        if (targets.isEmpty()) Text("Brak celów obwodów", color = BioTokens.TextSecondary)
        targets.forEach { site ->
            val actual = MeasurementSeries.series(site, measurements).lastOrNull()?.second
            Text(site.label, style = MaterialTheme.typography.titleMedium)
            val label = if (site == Site.WAIST) "Limit" else "Cel"
            Text("$label ${cycle.measures[site]} cm · Ostatni pomiar ${actual?.let { goalDecimal(it) + " cm" } ?: "—"}")
        }
    }
}

@Composable
internal fun MacrocycleCheckIn(measurements: List<BodyMeasurement>) {
    val app = LocalContext.current.applicationContext as BioOsApp
    val cycle by app.macrocycles.active.collectAsState()
    cycle?.takeIf { it.checkIn && it.measures.values.any(String::isNotBlank) }?.let { GoalMeasures(it, measurements) }
}

@Composable
private fun LimitsStep(app: BioOsApp, profile: UserProfile, c: Macrocycle, body: List<BodyMeasurement>,
                       sync: Boolean, onSync: (Boolean) -> Unit, update: (Macrocycle) -> Unit) {
    BioCard {
        BioSectionLabel(c.kind.cycleTitle)
        Text("${c.start} → ${c.target} kg · ${goalDecimal(c.pace)} kg/tydz.")
        Text("${c.weeks} tyg. · Koniec ${endDate(c)} · Ćwiczenia ${c.lifts.size}", color = BioTokens.TextSecondary)
    }
    c.paceWarning?.let { warning ->
        BioCard(tone = BioTone.WARN) {
            BioSectionLabel("Uwaga: bardzo szybkie tempo", tone = BioTone.WARN)
            Text("! $warning", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
        }
    }
    BioCard {
        BioSectionLabel("Limit talii i docelowe obwody")
        goalSites.forEach { site ->
            val current = MeasurementSeries.series(site, body).lastOrNull()?.second
            val value = c.measures[site].orEmpty()
            val label = if (site == Site.WAIST) "Maksymalna talia (cm)" else "${site.label} (cm)"
            val invalidSite = value.isNotBlank() && value.goalNumber()?.let { it in site.min..site.max } != true
            GoalField(label, value, { update(c.copy(measures = c.measures + (site to it))) },
                hint = "Ostatni pomiar · ${current?.let { goalDecimal(it) + " cm" } ?: "—"}",
                invalid = invalidSite)
            if (invalidSite) {
                Text(
                    "! ${site.label}: wpisz poprawną liczbę od ${site.min.toInt()} do ${site.max.toInt()} cm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BioTokens.Warn
                )
            }
        }
        GoalToggle("Uwzględniaj obwody w check-inie", c.checkIn) { update(c.copy(checkIn = it)) }
    }
    val cfg by app.configRepository.config.collectAsState()
    val steps by app.eventBus.steps.collectAsState()
    val decision by app.calorieTargets.decision.collectAsState()
    val current = DailyTargets.forToday(profile, decision, steps.stepsToday, cfg.calorieAdjustmentKcal)
    BioCard {
        BioSectionLabel("Bilans kaloryczny")
        Text("Dzisiejszy cel w Diecie · ${current.kcal} kcal")
        Text("Białko ${current.proteinG} g · Tłuszcz ${current.fatG} g · Węgle ${current.carbsG} g", color = BioTokens.TextSecondary)
        GoalToggle("Zastosuj cel w profilu i Diecie", sync, onSync)
        if (sync) {
            val estimate = DailyTargets.forToday(c.profileForCycle(profile), null, steps.stepsToday, cfg.calorieAdjustmentKcal)
            Text("Szacunek ze wzoru · ${estimate.kcal} kcal. Po zapisie Dieta uwzględni bieżącą adaptację.",
                color = BioTokens.TextSecondary)
        }
    }
}
