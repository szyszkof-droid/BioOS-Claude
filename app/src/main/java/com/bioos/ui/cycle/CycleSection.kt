@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.ui.cycle

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.data.cycle.CycleRepository
import com.bioos.data.cycle.CycleResult
import com.bioos.domain.cycle.CycleEngine
import com.bioos.domain.cycle.CycleExplainer
import com.bioos.domain.format.PolishDates
import com.bioos.ui.common.DateField
import androidx.compose.material3.AlertDialog
import com.bioos.domain.cycle.CycleParams
import com.bioos.domain.cycle.CycleStatus
import com.bioos.domain.cycle.UncertainWeightPolicy
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.launch

/** Tekst wyjaśnienia kopii (przełącznik w ustawieniach cyklu i README mówią to samo). */
const val CYCLE_BACKUP_EXPLANATION =
    "Plik kopii zapasowej leży na telefonie (pamięć aplikacji) i może trafić na komputer, np. przy kopiowaniu przez USB. " +
        "Po wyłączeniu historia cyklu nie będzie w kopii i NIE odtworzy się po przywróceniu kopii. Pozostałe dane są w kopii bez zmian."

/** Ustawienia cyklu (w Ustawieniach, dla płci innej niż „mężczyzna”). Informacyjne: cykl nie zmienia automatycznie planu treningowego ani kalorii. */
@Composable
fun CycleSection(repo: CycleRepository) {
    val scope = rememberCoroutineScope()
    val settings by repo.settings.collectAsState()
    val periods by repo.observePeriods().collectAsState(initial = emptyList())
    var dateInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<com.bioos.data.cycle.CyclePeriod?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val today = DayKeys.of(System.currentTimeMillis())
    val a = repo.assess(periods, today)
    val view = CycleExplainer.describe(periods.map { it.startDayKey }, today, repo.effectiveSettings(), System.currentTimeMillis())

    fun report(r: CycleResult) { message = when (r) { is CycleResult.Ok -> r.message; is CycleResult.Rejected -> r.message } }

    editing?.let { p -> EditEntryDialog(p, onDismiss = { editing = null }, onSave = { start, end -> scope.launch { report(repo.edit(p.startDayKey, start, end)) }; editing = null }) }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false }, title = { Text("Usunąć wszystkie wpisy cyklu?") },
        text = { Text("Zniknie cała historia początków miesiączki (${periods.size} wpisów) — nie da się tego cofnąć, a prognozy i przypomnienie przestaną działać. Ustawienia cyklu zostają.") },
        confirmButton = { TextButton(onClick = { confirmAll = false; scope.launch { report(repo.deleteAll()) } }) { Text("Usuń wszystkie") } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Anuluj") } }
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Cykl (opcjonalnie)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dziennik początków miesiączki z prognozą. Jest wyłącznie informacyjny: nie zmienia automatycznie planu treningowego ani kalorii, " +
                "a jego dane nie są wysyłane do AI.",
            style = MaterialTheme.typography.bodySmall
        )
        SwitchRow("Śledzenie cyklu", settings.enabled) { v -> repo.updateSettings { it.copy(enabled = v) } }

        if (settings.enabled) {
            // stan prognozy: odstępy, średnia, status z uzasadnieniem, termin następnego początku i przypomnienia (albo powód braku)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Status: ${view.statusTitle}", style = MaterialTheme.typography.titleSmall)
                    Text(view.statusReason, style = MaterialTheme.typography.bodySmall)
                    view.intervalsLine?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    view.forecastLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(view.reminderLine, style = MaterialTheme.typography.bodySmall)
                }
            }

            SwitchRow("Wyłącz prognozy", settings.forecastsDisabled) { v -> repo.updateSettings { it.copy(forecastsDisabled = v) } }
            Text("Wyłącz, gdy prognozy nie mają sensu (np. ciąża, karmienie piersią, antykoncepcja hormonalna). Daty nadal można zapisywać.", style = MaterialTheme.typography.labelSmall)

            Text("Dodaj początek miesiączki", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { scope.launch { report(repo.addStart(today)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dziś") }
                OutlinedButton(onClick = { scope.launch { report(repo.addStart(DayKeys.plusDays(today, -1))) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wczoraj") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DateField(value = dateInput, onValueChange = { dateInput = it }, label = "Inna data (dd.mm.rrrr)", modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        val key = PolishDates.parseToDayKey(dateInput)
                        if (key == null) message = PolishDates.error(dateInput) ?: "Wpisz datę w formacie dd.mm.rrrr."
                        else scope.launch { report(repo.addStart(key)); if (message?.startsWith("Zapisano") == true) dateInput = "" }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Dodaj") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            Text("Wpisy (${periods.size})", style = MaterialTheme.typography.labelLarge)
            periods.sortedByDescending { it.startDayKey }.take(24).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(PolishDates.formatDayKey(p.startDayKey) + (p.endDayKey?.let { " → ${PolishDates.formatDayKey(it)}" } ?: ""), modifier = Modifier.weight(1f))
                    TextButton(onClick = { editing = p }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edytuj") }
                    TextButton(onClick = { scope.launch { report(repo.delete(p.startDayKey)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                }
            }
            if (periods.isNotEmpty()) OutlinedButton(onClick = { confirmAll = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń wszystkie wpisy cyklu") }

            Text("Przypomnienie o spodziewanym początku", style = MaterialTheme.typography.labelLarge)
            SwitchRow("Przypomnienie (opcja)", settings.reminderEnabled) { v -> repo.updateSettings { it.copy(reminderEnabled = v) } }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CycleParams.DAYS_BEFORE_RANGE.forEach { d ->
                    FilterChip(selected = settings.reminderDaysBefore == d, onClick = { repo.updateSettings { it.copy(reminderDaysBefore = d) } }, label = { Text("$d dni przed") })
                }
            }
            Text(
                "Działa tylko przy aktywnej prognozie (cykl regularny, wystarczająca liczba danych), o ${CycleParams.REMINDER_HOUR}:00. Powiadomienie jest neutralne: " +
                    "„Przypomnienie z BioOS”, bez treści i bez widoku na ekranie blokady. Alarm dokładny, zapas WorkManager i ustawienia baterii vivo: patrz Check-in → przypomnienia.",
                style = MaterialTheme.typography.labelSmall
            )
            ReminderTest(context)

            Text("Waga w Tygodniowej Korekcie", style = MaterialTheme.typography.labelLarge)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                UncertainWeightPolicy.entries.forEach { p ->
                    FilterChip(selected = settings.weightPolicy == p, onClick = { repo.updateSettings { it.copy(weightPolicy = p) } }, label = { Text(p.label) })
                }
            }
            Text(
                "Gdy porównywane tygodnie wagi wypadają w różnych fazach cyklu, sygnał wagi jest niepewny: zmiana OBNIŻAJĄCA kalorie (mniejsza nadwyżka lub większy deficyt) czeka tydzień " +
                    "albo wymaga zgodnego trendu z 4 tygodni (do wyboru; można wyłączyć). Podwyższenie kalorii nie czeka.",
                style = MaterialTheme.typography.labelSmall
            )

            SwitchRow("Uwzględnij dane cyklu w kopii zapasowej", settings.includeInBackup) { v -> repo.updateSettings { it.copy(includeInBackup = v) } }
            Text(CYCLE_BACKUP_EXPLANATION, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** „Przypomnienie testowe za 2 minuty”: prawdziwy alarm AlarmManager z neutralnym powiadomieniem — do sprawdzenia, czy alarm dochodzi na vivo (wynik widać poniżej). */
@Composable
private fun ReminderTest(context: android.content.Context) {
    var state by remember { mutableStateOf(com.bioos.reminder.CycleReminder.testState(context)) }
    var failed by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { state = com.bioos.reminder.CycleReminder.testState(context); kotlinx.coroutines.delay(2_000) } }
    OutlinedButton(
        onClick = { failed = com.bioos.reminder.CycleReminder.scheduleTest(context) == null; state = com.bioos.reminder.CycleReminder.testState(context) },
        modifier = Modifier.heightIn(min = 48.dp)
    ) { Text("Przypomnienie testowe za 2 minuty") }
    val sched = state.scheduledAtMs; val fired = state.firedAtMs
    val status = when {
        failed -> "Nie udało się ustawić alarmu testowego."
        sched == null -> "Test jeszcze nie był uruchamiany."
        fired != null && fired >= sched - 5_000 -> "Test przyszedł o ${PolishDates.formatDateTime(fired).takeLast(5)} (zaplanowany na ${PolishDates.formatDateTime(sched).takeLast(5)}, opóźnienie ${((fired - sched) / 1000).coerceAtLeast(0)} s)."
        else -> "Test zaplanowany na ${PolishDates.formatDateTime(sched)} — czekam na alarm (nie zamykaj aplikacji siłą; pokaż się powiadomienie „Przypomnienie z BioOS”)."
    }
    Text(status, style = MaterialTheme.typography.bodySmall)
    Text("Gdy powiadomienie nie przyjdzie: sprawdź zgodę na powiadomienia i „Alarmy i przypomnienia” oraz brak ograniczeń baterii dla BioOS (Check-in → przypomnienia, instrukcja vivo).", style = MaterialTheme.typography.labelSmall)
}

/** Edycja jednego wpisu: data początku i (opcjonalnie) końca w formacie dd.mm.rrrr. */
@Composable
private fun EditEntryDialog(p: com.bioos.data.cycle.CyclePeriod, onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var start by remember { mutableStateOf(PolishDates.formatDayKey(p.startDayKey)) }
    var end by remember { mutableStateOf(p.endDayKey?.let { PolishDates.formatDayKey(it) } ?: "") }
    val startKey = PolishDates.parseToDayKey(start)
    val endKey = if (end.isBlank()) null else PolishDates.parseToDayKey(end)
    val valid = startKey != null && (end.isBlank() || endKey != null)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Edytuj wpis") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(start, { start = it }, "Początek (dd.mm.rrrr)", Modifier.fillMaxWidth())
                DateField(end, { end = it }, "Koniec (dd.mm.rrrr, opcjonalnie)", Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(startKey!!, endKey) }, enabled = valid) { Text("Zapisz") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.heightIn(min = 48.dp))
    }
}

/**
 * Adnotacja pod wykresem wagi i w Check-inie: przy aktywnej prognozie — możliwe wahania wagi; przy statusie „Przerwa” — komunikat o konsultacji.
 * Pokazywana tylko na żywo (nie jest zapisywana w raportach).
 */
@Composable
fun CycleWeightNote() {
    val app = LocalContext.current.applicationContext as? BioOsApp ?: return
    val repo = app.cycleRepository
    val settings by repo.settings.collectAsState()
    if (!settings.enabled) return
    val periods by repo.observePeriods().collectAsState(initial = emptyList())
    val a = repo.assess(periods)
    when {
        a.forecastActive -> Text(
            "Możliwe wahania wagi związane z cyklem — oceniaj trend z kilku tygodni, nie pojedyncze odczyty.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        a.status == CycleStatus.GAP -> Text(a.message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        else -> Unit
    }
}
