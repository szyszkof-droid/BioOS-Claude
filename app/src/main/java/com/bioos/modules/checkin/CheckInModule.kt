package com.bioos.modules.checkin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.bioos.ui.newui.defaultNewUi
import com.bioos.ui.newui.weeklyCheckInItems
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.body.BodyRepository
import com.bioos.data.checkin.CheckInService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService
import com.bioos.domain.readiness.ReadinessMath
import com.bioos.domain.body.MeasurementSeries
import com.bioos.domain.body.Site
import com.bioos.domain.body.WeightSeries
import com.bioos.domain.checkin.Change
import com.bioos.domain.checkin.DecisionStatus
import com.bioos.domain.checkin.StoredReport
import com.bioos.domain.checkin.VerdictKind
import com.bioos.ui.charts.ChartPoint
import com.bioos.ui.charts.TrendChart
import com.bioos.ui.profile.collectProfile
import kotlinx.coroutines.launch

/**
 * Check-in niedzielny (Tygodniowa Korekta): wykresy trendu, werdykt jednym zdaniem, lista zmian (max 2) do przyjęcia lub odrzucenia,
 * „co zostaje bez zmian i dlaczego”. Przyjęcie zmiany WYKONUJE ją istniejącym mechanizmem (silnik kalorii / planer objętości / blok treningowy).
 */
class CheckInModule : BioModule {
    override val id = "checkin"
    override val title = "Check-in"

    private lateinit var checkIn: CheckInService
    private lateinit var profileRepo: ProfileRepository
    private lateinit var body: BodyRepository
    private lateinit var training: TrainingService
    private lateinit var readiness: com.bioos.data.readiness.ReadinessRepository
    private lateinit var dao: com.bioos.data.db.BioDao

    override fun bind(deps: ModuleDeps) {
        checkIn = deps.checkIn; profileRepo = deps.profileRepo; body = deps.bodyRepository; training = deps.trainingService
        readiness = deps.readiness; dao = deps.dao
    }

    private fun kindColor(k: VerdictKind) = when (k) {
        VerdictKind.IDEAL -> Color(0xFF4ADE80)
        VerdictKind.CHANGES -> Color(0xFF60A5FA)
        VerdictKind.DELOAD, VerdictKind.ADHERENCE_FIRST, VerdictKind.SAFETY_HOLD -> Color(0xFFFACC15)
        VerdictKind.INSUFFICIENT_DATA, VerdictKind.NO_CHANGE, VerdictKind.NO_RULES_FOR_GOAL -> Color(0xFF9CA3AF)
    }

    private fun changeLabel(c: Change) = when (c) {
        is Change.KcalOffset -> "Kalorie"
        is Change.Volume -> "Objętość treningu"
        is Change.Deload -> "Deload"
        is Change.StepsAdvice -> "Kroki"
    }

    @Composable
    override fun RenderScreen() {
        val scope = rememberCoroutineScope()
        val profile = profileRepo.collectProfile() ?: return
        val current by checkIn.current.collectAsState()
        val history by checkIn.history.collectAsState()
        val measurements by body.measurements.collectAsState()
        val weights by profileRepo.weights.collectAsState()
        val adjustments by training.adjustments.collectAsState()

        val morningRecords by readiness.records.collectAsState()
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var messageIsError by remember { mutableStateOf(false) }
        var confirmRecalc by remember { mutableStateOf(false) }

        val newUi = defaultNewUi()
        val snackbar = remember { SnackbarHostState() }

        fun show(text: String, error: Boolean) { message = text; messageIsError = error }

        fun generate(existing: StoredReport?) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    when (val r = checkIn.generate(force = existing != null)) {
                        is CheckInService.GenerateOutcome.Created -> if (newUi) message = null else show("Raport gotowy.", false)
                        is CheckInService.GenerateOutcome.Existing -> show(r.reason, false)
                        is CheckInService.GenerateOutcome.Failed -> show(r.message, true)
                    }
                } finally { busy = false; confirmRecalc = false }
            }
        }

        fun decide(report: StoredReport, index: Int, accept: Boolean) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    when (val r = checkIn.decide(report.weekKey, index, accept, expected = report)) {
                        is CheckInService.DecideOutcome.Applied -> show("Przyjęto i wykonano. ${r.note}", false)
                        CheckInService.DecideOutcome.Rejected -> show("Odrzucono korektę.", false)
                        is CheckInService.DecideOutcome.Failed -> show(r.message, true)
                    }
                } finally { busy = false }
            }
        }

        if (newUi && confirmRecalc) AlertDialog(
            onDismissRequest = { confirmRecalc = false },
            title = { Text("Przeliczyć raport?") },
            text = { Text("Aktualne pomiary posłużą do wyznaczenia nowych propozycji na ten tydzień.") },
            confirmButton = { TextButton(onClick = { confirmRecalc = false; generate(current) }) { Text("Przelicz") } },
            dismissButton = { TextButton(onClick = { confirmRecalc = false }) { Text("Anuluj") } }
        )
        if (newUi) LaunchedEffect(message) {
            message?.let { snackbar.showSnackbar(if (messageIsError) "! $it" else it); message = null }
        }
        val micronutrients: @Composable () -> Unit = {
            val low = com.bioos.ui.nutrition.rememberLowMicroFlags(dao, com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis()), profile.sex, profile.ageYears, history.size)
            com.bioos.ui.nutrition.LowMicroCard(low, profile.sex)
        }
        val report = current
        Box(Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize().testTag("weekly_checkin"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (newUi) {
                    item { com.bioos.ui.newui.MacrocycleCheckIn(measurements) }
                    weeklyCheckInItems(report, profile.goal, weights, measurements, morningRecords, busy,
                        onGenerate = { if (report == null) generate(null) else confirmRecalc = true },
                        onDecide = { i, accept -> if (report != null) decide(report, i, accept) },
                        weightNote = { com.bioos.ui.cycle.CycleWeightNote() })
                } else {
                    item { Text("Check-in tygodniowy", style = MaterialTheme.typography.titleLarge) }
                    item {
                        Text(
                            "Najlepiej w niedzielę, po pomiarach (Ciało). Aplikacja porównuje trend wagi i obwodów z celem „${profile.goal.label}”, " +
                                "sprawdza adherence i proponuje maks. 2 zmiany — Ty je przyjmujesz albo odrzucasz.",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray
                        )
                    }

                    item { ReminderSection() }

                    item { micronutrients() }

                    // ---------- wykresy ----------
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                TrendChart(
                                    "Waga (średnia 7 dni)", "kg",
                                    WeightSeries.movingAverage(weights.takeLast(60)).map { ChartPoint(it.first, it.second) },
                                    secondary = weights.takeLast(60).map { ChartPoint(it.dayKey, it.weightKg.toDouble()) }
                                )
                                listOf(Site.WAIST, Site.BICEPS, Site.CHEST).forEach { s ->
                                    TrendChart(s.label, "cm", MeasurementSeries.series(s, measurements).map { ChartPoint(it.first, it.second) })
                                }
                            }
                        }
                    }

                    // ---------- generowanie ----------
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                // HRV i sen to TE SAME dane co na ekranie Dziś (poranne zapisy) — tu tylko pokazujemy, ile ich jest.
                                val today = com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis())
                                val hrvDays = morningRecords.count { it.rmssdMs != null && it.dayKey >= com.bioos.domain.nutrition.DayKeys.plusDays(today, -20) }
                                val sleepN = ReadinessMath.sleepEntries(morningRecords, today)
                                val sleepAvg = ReadinessMath.averageSleep(morningRecords, today)
                                Text(
                                    "Dane do reguły deloadu (HRV spada 2 tyg. + sen < 6 h) — z ekranu Dziś: HRV z $hrvDays pomiarów w 3 tygodniach; " +
                                        (if (sleepAvg != null) "sen: średnio ${"%.1f".format(sleepAvg)} h z $sleepN dni." else "sen: $sleepN z 3 wymaganych wpisów w 7 dniach — reguła nieaktywna."),
                                    style = MaterialTheme.typography.bodySmall, color = Color.Gray
                                )
                                val existing = current
                                // raport dla innego celu żywieniowego niż obecny jest nieaktualny — można go zastąpić także po decyzjach
                                val goalChanged = existing != null && existing.report.goal != profile.goal
                                val label = when {
                                    busy -> "Liczę…"
                                    existing == null -> "Wygeneruj raport tygodnia"
                                    confirmRecalc -> "Tak, przelicz od nowa"
                                    goalChanged -> "Raport nieaktualny (zmiana celu) — wygeneruj nowy"
                                    existing.anyDecided -> "Raport tygodnia (decyzje podjęte)"
                                    else -> "Przelicz raport ponownie"
                                }
                                Button(
                                    enabled = !busy && (goalChanged || !(existing?.anyDecided ?: false)),
                                    onClick = {
                                        if (existing != null && !confirmRecalc) { confirmRecalc = true; return@Button }
                                        generate(existing)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(label) }
                                if (confirmRecalc) Text("Raport zostanie policzony od nowa z aktualnych danych (nic jeszcze nie przyjęto).", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15))
                                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (messageIsError) MaterialTheme.colorScheme.error else Color(0xFF4ADE80)) }
                            }
                        }
                    }

                    // ---------- raport ----------
                    if (report == null) {
                        item { Text("Brak raportu na ten tydzień. Zrób pomiary (Ciało), a potem wygeneruj raport.", style = MaterialTheme.typography.bodyMedium) }
                    } else {
                        item { ReportCards(report, onDecide = { index, accept ->
                            decide(report, index, accept)
                        }, busy = busy) }
                    }

                }

                if (newUi) {
                    item { ReminderSection() }
                    item { micronutrients() }
                }

                // ---------- aktywne korekty objętości ----------
                if (adjustments.isNotEmpty()) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Aktywne dodatkowe serie (z przyjętych korekt)", style = MaterialTheme.typography.titleSmall)
                                adjustments.forEach { a ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Text("${a.group.label}: +${a.extraSets} serie/tydz." + if (a.moveFirst) ", na początku sesji" else "", style = MaterialTheme.typography.bodySmall)
                                        TextButton(onClick = {
                                            scope.launch { if (training.removeVolume(a.group)) show("Cofnięto dodatkowe serie dla „${a.group.label}”.", false) else show("Nie udało się cofnąć zmiany.", true) }
                                        }) { Text("Cofnij") }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------- historia ----------
                val past = history.filter { it.weekKey != report?.weekKey }
                if (past.isNotEmpty()) {
                    item { Text("Poprzednie raporty", style = MaterialTheme.typography.titleSmall) }
                    past.take(8).forEach { r ->
                        item(key = r.weekKey) {
                            val weekTitle = "Tydzień od ${com.bioos.domain.format.PolishDates.formatDayKey(r.weekKey)} • ${r.report.goal.label}"
                            if (newUi) {
                                com.bioos.ui.newui.BioCard {
                                    Text(weekTitle, style = MaterialTheme.typography.labelLarge)
                                    Text(r.report.verdict, style = MaterialTheme.typography.bodySmall, color = kindColor(r.report.verdictKind))
                                    r.report.changes.forEachIndexed { i, c ->
                                        val st = r.decisions.getOrNull(i)?.status
                                        Text("• ${changeLabel(c)}: " + when (st) { DecisionStatus.ACCEPTED -> "przyjęto"; DecisionStatus.REJECTED -> "odrzucono"; else -> "bez decyzji" }, style = MaterialTheme.typography.labelSmall, color = com.bioos.ui.newui.BioTokens.TextSecondary)
                                    }
                                }
                            } else {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(weekTitle, style = MaterialTheme.typography.labelLarge)
                                        Text(r.report.verdict, style = MaterialTheme.typography.bodySmall, color = kindColor(r.report.verdictKind))
                                        r.report.changes.forEachIndexed { i, c ->
                                            val st = r.decisions.getOrNull(i)?.status
                                            Text("• ${changeLabel(c)}: " + when (st) { DecisionStatus.ACCEPTED -> "przyjęto"; DecisionStatus.REJECTED -> "odrzucono"; else -> "bez decyzji" }, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (newUi) SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
        }
    }

    @Composable
    private fun ReportCards(stored: StoredReport, onDecide: (Int, Boolean) -> Unit, busy: Boolean) {
        val r = stored.report
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Werdykt (${com.bioos.domain.format.PolishDates.formatDayKey(stored.dayKey)})", style = MaterialTheme.typography.labelLarge, color = Color.Gray)
                    Text(r.verdict, style = MaterialTheme.typography.titleMedium, color = kindColor(r.verdictKind))
                    Text(com.bioos.domain.checkin.WeeklyCorrection.FLUCTUATION_NOTE, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    com.bioos.ui.cycle.CycleWeightNote()
                    stored.sleepHours?.let { Text("Podany średni sen: ${"%.1f".format(it)} h", style = MaterialTheme.typography.labelSmall, color = Color.Gray) }
                }
            }

            if (r.changes.isNotEmpty()) {
                Text("Proponowane zmiany (max 2)", style = MaterialTheme.typography.titleSmall)
                r.changes.forEachIndexed { i, c ->
                    val decision = stored.decisions.getOrNull(i)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${i + 1}. ${changeLabel(c)}" + if (c.rule > 0) " (reguła ${if (r.goal == com.bioos.domain.profile.Goal.MAINTAIN) "M" else ""}${c.rule})" else "", style = MaterialTheme.typography.titleSmall)
                            Text(c.text, style = MaterialTheme.typography.bodyMedium)
                            when (decision?.status) {
                                DecisionStatus.ACCEPTED -> Text("✓ Przyjęto. ${decision.note.orEmpty()}", color = Color(0xFF4ADE80), style = MaterialTheme.typography.bodySmall)
                                DecisionStatus.REJECTED -> Text("✗ Odrzucono — bez zmian.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onDecide(i, true) }, enabled = !busy) { Text("Przyjmij") }
                                    OutlinedButton(onClick = { onDecide(i, false) }, enabled = !busy) { Text("Odrzuć") }
                                }
                            }
                        }
                    }
                }
            }

            if (r.deferred.isNotEmpty()) {
                SectionCard("Odłożone", r.deferred.map { "${it.text} — ${it.reason}" })
            }
            if (r.advice.isNotEmpty()) SectionCard("Zalecenia (bez zmiany ustawień)", r.advice)
            SectionCard("Co zostaje bez zmian i dlaczego", r.unchanged)
            if (r.trends.isNotEmpty()) SectionCard("Liczby, na których oparto raport", r.trends)
        }
    }

    @Composable
    private fun SectionCard(title: String, lines: List<String>) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
