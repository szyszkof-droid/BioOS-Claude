package com.bioos.ui.cycle

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    val today = DayKeys.of(System.currentTimeMillis())
    val a = repo.assess(periods, today)

    fun report(r: CycleResult) { message = when (r) { is CycleResult.Ok -> r.message; is CycleResult.Rejected -> r.message } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Cykl (opcjonalnie)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dziennik początków miesiączki z prognozą. Jest wyłącznie informacyjny: nie zmienia automatycznie planu treningowego ani kalorii, " +
                "a jego dane nie są wysyłane do AI.",
            style = MaterialTheme.typography.bodySmall
        )
        SwitchRow("Śledzenie cyklu", settings.enabled) { v -> repo.updateSettings { it.copy(enabled = v) } }

        if (settings.enabled) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(a.status.label, style = MaterialTheme.typography.titleSmall)
                    Text(a.message, style = MaterialTheme.typography.bodySmall)
                    a.forecast?.let { f -> if (a.forecastActive) Text("Przedział: ${f.fromDayKey} – ${f.toDayKey}", style = MaterialTheme.typography.bodySmall) }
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
                OutlinedTextField(value = dateInput, onValueChange = { dateInput = it.trim() }, label = { Text("Inna data (RRRR-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { scope.launch { report(repo.addStart(dateInput)); if (message?.startsWith("Zapisano") == true) dateInput = "" } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            periods.sortedByDescending { it.startDayKey }.take(12).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("${p.startDayKey}" + (p.endDayKey?.let { " → $it" } ?: ""), modifier = Modifier.weight(1f))
                    if (p.endDayKey == null) TextButton(onClick = { scope.launch { report(repo.setEnd(p.startDayKey, today.takeIf { DayKeys.daysBetween(p.startDayKey, it) in 0..14 } ?: p.startDayKey)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Koniec dziś") }
                    TextButton(onClick = { scope.launch { report(repo.delete(p.startDayKey)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                }
            }

            Text("Przypomnienie o spodziewanym początku", style = MaterialTheme.typography.labelLarge)
            SwitchRow("Przypomnienie (opcja)", settings.reminderEnabled) { v -> repo.updateSettings { it.copy(reminderEnabled = v) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CycleParams.DAYS_BEFORE_RANGE.forEach { d ->
                    FilterChip(selected = settings.reminderDaysBefore == d, onClick = { repo.updateSettings { it.copy(reminderDaysBefore = d) } }, label = { Text("$d dni przed") })
                }
            }
            Text(
                "Działa tylko przy aktywnej prognozie (cykl regularny, wystarczająca liczba danych), o ${CycleParams.REMINDER_HOUR}:00. Powiadomienie jest neutralne: " +
                    "„Przypomnienie z BioOS”, bez treści i bez widoku na ekranie blokady. Alarm dokładny, zapas WorkManager i ustawienia baterii vivo: patrz Check-in → przypomnienia.",
                style = MaterialTheme.typography.labelSmall
            )
            if (settings.reminderEnabled && !a.forecastActive) Text("Teraz prognozy nie ma (${a.status.label.lowercase()}), więc przypomnienie nie zostanie wysłane.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)

            Text("Waga w Tygodniowej Korekcie", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
