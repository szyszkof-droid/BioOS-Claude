package com.bioos.modules.today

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
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayKeys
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
    private lateinit var calorieTargets: CalorieTargetService
    private lateinit var training: TrainingService
    private lateinit var readiness: ReadinessRepository
    private lateinit var morningHrv: MorningHrvService
    private lateinit var navigateTo: (String) -> Unit

    override fun bind(deps: ModuleDeps) {
        bus = deps.bus; configRepo = deps.configRepo; profileRepo = deps.profileRepo; calorieTargets = deps.calorieTargets
        training = deps.trainingService; readiness = deps.readiness; morningHrv = deps.morningHrv; navigateTo = deps.navigateTo
    }

    private fun planColor(p: DayPlan) = when (p) {
        DayPlan.FULL -> GREEN
        DayPlan.REDUCED -> Color(0xFF60A5FA)
        DayPlan.LIGHT -> YELLOW
        DayPlan.REST -> RED
    }

    @Composable
    override fun RenderScreen() {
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
        val todayKey = DayKeys.of(nowMs)
        val todayRecord = records.firstOrNull { it.dayKey == todayKey }
        val baseline = ReadinessMath.baseline(records, todayKey)
        val restingMedian = ReadinessMath.restingBaseline(records, todayKey)
        val decision = DayDecider.decide(DayInputs(todayRecord?.rmssdMs, baseline?.meanMs, todayRecord?.sleepHours, todayRecord?.readiness))

        LaunchedEffect(profile) { calorieTargets.refresh() }
        LaunchedEffect(Unit) { readiness.refresh(); training.refreshBlock() }

        // pola wpisu snu i gotowości (podpowiedź z dzisiejszego zapisu)
        var sleepText by remember(todayRecord?.sleepHours) { mutableStateOf(todayRecord?.sleepHours?.let { "%.1f".format(Locale.US, it) } ?: "") }
        var readinessPick by remember(todayRecord?.readiness) { mutableStateOf(todayRecord?.readiness) }
        var message by remember { mutableStateOf<String?>(null) }
        var messageIsError by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        fun show(t: String, error: Boolean) { message = t; messageIsError = error }

        // trening dnia z planu (ten sam silnik co ekran Siła)
        val readyPlan = (planState as? PlanState.Ready)?.stored
        var workoutSets by remember { mutableStateOf<Int?>(null) }
        var workoutExercises by remember { mutableIntStateOf(0) }
        LaunchedEffect(planState, week, adjustments) {
            val plan = (planState as? PlanState.Ready)?.stored
            if (plan == null) { workoutSets = null; workoutExercises = 0 }
            else {
                val w = training.workoutFor(plan.nextDayIndex)
                workoutSets = w.sumOf { it.sets }; workoutExercises = w.size
            }
        }

        val targets = DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal)
        val dateText = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.forLanguageTag("pl-PL")).format(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))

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
                                    val (z2Min, z2Max) = HeartRateZones.zone2Karvonen(profile.ageYears, med, profile.hrMaxBpm, profile.sex)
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            (1..10).forEach { n ->
                                FilterChip(
                                    selected = readinessPick == n, onClick = { readinessPick = n },
                                    label = { Text("$n") }, modifier = Modifier.weight(1f)
                                )
                            }
                        }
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
                                    "${day?.name ?: "Dzień planu"} (dzień ${readyPlan.nextDayIndex + 1} z ${readyPlan.plan.days.size}) • $workoutExercises ćwiczeń, ${workoutSets ?: "—"} serii",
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
                        Button(onClick = { navigateTo("strength") }, modifier = Modifier.fillMaxWidth()) { Text("Otwórz Siłę") }
                    }
                }
            }

            // ---------- jedzenie ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Cel żywieniowy na dziś (${profile.goal.label})", style = MaterialTheme.typography.titleSmall)
                        Text("${targets.kcal} kcal", style = MaterialTheme.typography.titleLarge)
                        Text("Białko ${targets.proteinG} g • tłuszcze ${targets.fatG} g • węglowodany ${targets.carbsG} g", style = MaterialTheme.typography.bodyMedium)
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
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Przypomnienia", style = MaterialTheme.typography.titleSmall)
                if (status.enabled) {
                    val next = status.nextAtMs?.let { DateTimeFormatter.ofPattern("EEEE dd.MM.yyyy HH:mm", Locale.forLanguageTag("pl-PL")).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }
                    Text("Niedzielne pomiary: WŁĄCZONE" + (next?.let { " • następne: $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = GREEN)
                    if (!notifOk) Text("Powiadomienia dla BioOS są wyłączone — przypomnienie się nie pokaże.", style = MaterialTheme.typography.bodySmall, color = RED)
                } else {
                    Text("Niedzielne pomiary: WYŁĄCZONE — włączysz je w zakładce Check-in.", style = MaterialTheme.typography.bodySmall, color = YELLOW)
                }
                status.lastStatus?.let { Text("Ostatnie zdarzenie: $it", style = MaterialTheme.typography.labelSmall, color = GRAY) }
                TextButton(onClick = onOpenCheckIn) { Text("Ustawienia przypomnień (Check-in)") }
            }
        }
    }
}
