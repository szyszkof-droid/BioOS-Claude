package com.bioos.ui.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.ModelCatalog
import com.bioos.core.ai.TestReport

/** Lista modeli pobrana z konta: dotknięcie nazwy dodaje ją do listy tekstowej i wybiera. Nazwy pochodzą od dostawcy, nie z aplikacji. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FetchedModelsSection(fetched: ModelCatalog.Fetched, current: List<String>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Modele tekstowe dostępne na koncie (${fetched.chat.size})", style = MaterialTheme.typography.titleSmall)
            Text(
                "Dotknij nazwy, żeby ją wybrać. Pominięto ${fetched.hidden} pozycji, które nie służą do zwykłego czatu tekstowego (głosowe, obrazy, osadzenia, mowa).",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray
            )
            if (fetched.chat.isEmpty()) Text("Dostawca nie zwrócił żadnego modelu tekstowego dla tego klucza.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                fetched.chat.forEach { name ->
                    FilterChip(selected = name == selected, onClick = { onPick(name) }, label = { Text(name + if (name in current && name != selected) " ✓" else "") })
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zamknij listę") }
        }
    }
}

/** Raport testu/błędu: czytelny komunikat, pod „Szczegóły” surowy błąd z kopiowaniem. */
@Composable
fun AiReportCard(report: TestReport) {
    var show by remember(report) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(report.message, color = if (report.ok) Color(0xFF4ADE80) else Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
            if (report.details.isNotBlank()) {
                TextButton(onClick = { show = !show }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (show) "Ukryj szczegóły" else "Szczegóły") }
                if (show) {
                    Text(report.details, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { clipboard.setText(AnnotatedString(report.details)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kopiuj szczegóły") }
                }
            }
        }
    }
}
