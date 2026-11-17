package com.bioos.ui.products

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.products.CommunityImportService
import com.bioos.data.products.CommunityImportState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Polska baza społeczności (Open Food Facts przefiltrowany do Polski): status, import z pliku, pobranie oficjalnego eksportu (po zgodzie z rozmiarem), „Aktualizuj”. */
@Composable
fun CommunitySection(service: CommunityImportService) {
    val state by service.state.collectAsState()
    val count by service.count.collectAsState()
    val at by service.importedAt.collectAsState()
    val scope = rememberCoroutineScope()
    var askSize by remember { mutableStateOf<Long?>(null) }
    var askOpen by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { service.importFromUri(it.toString()) } }
    val running = state is CommunityImportState.Running

    if (askOpen) {
        AlertDialog(
            onDismissRequest = { askOpen = false },
            title = { Text("Pobrać oficjalny eksport Open Food Facts?") },
            text = {
                Text(
                    "Plik ma " + (askSize?.let { "ok. ${formatSize(it)}" } ?: "kilka GB (rozmiaru nie podano)") + " i zawiera produkty z całego świata; aplikacja przefiltruje z niego produkty sprzedawane w Polsce " +
                        "(końcowa baza jest dużo mniejsza). Pobieranie i filtrowanie może trwać długo i zużyje dużo danych — zalecane Wi-Fi i ładowarka. Import działa, dopóki aplikacja jest uruchomiona. " +
                        "Możesz zamiast tego wskazać plik już pobrany na telefon."
                )
            },
            confirmButton = { TextButton(onClick = { askOpen = false; service.downloadExport() }) { Text("Pobierz") } },
            dismissButton = { TextButton(onClick = { askOpen = false }) { Text("Anuluj") } }
        )
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Polska baza społeczności (Open Food Facts)", style = MaterialTheme.typography.titleSmall)
            Text(
                (count?.takeIf { it > 0 }?.let { "$it produktów" + (at?.let { t -> ", zaimportowano ${SimpleDateFormat("d MMM yyyy", Locale("pl", "PL")).format(Date(t))}" } ?: "") + ". Działa offline." }
                    ?: "Nie zaimportowano. Asystent używa jej przed internetem, gdy produktu nie ma w Twoich bazach."),
                style = MaterialTheme.typography.bodySmall
            )
            when (val s = state) {
                is CommunityImportState.Running -> {
                    Text(s.stage, style = MaterialTheme.typography.bodySmall)
                    if (s.fraction != null) LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = service::cancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj import") }
                }
                is CommunityImportState.Done -> Text(s.message, style = MaterialTheme.typography.bodySmall)
                is CommunityImportState.Failed -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                CommunityImportState.Idle -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Importuj z pliku") }
                OutlinedButton(onClick = { scope.launch { askSize = service.exportSizeBytes(); askOpen = true } }, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pobierz eksport") }
                if (count != null && count!! > 0) OutlinedButton(onClick = { service.update() }, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Aktualizuj") }
            }
            Text(CommunityImportService.LICENSE_TEXT, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun formatSize(bytes: Long): String = if (bytes >= 1_000_000_000L) String.format(Locale("pl", "PL"), "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"
