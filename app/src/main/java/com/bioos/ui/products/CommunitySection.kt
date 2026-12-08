package com.bioos.ui.products

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Context
import android.net.ConnectivityManager
import com.bioos.data.products.CommunityImportService
import com.bioos.data.products.CommunityImportState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Polska baza społeczności (Open Food Facts przefiltrowany do Polski): status, import z pliku, pobranie oficjalnego eksportu (po zgodzie z rozmiarem), „Aktualizuj”. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunitySection(service: CommunityImportService) {
    val state by service.state.collectAsState()
    val count by service.count.collectAsState()
    val at by service.importedAt.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var askSize by remember { mutableStateOf<Long?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var warn by remember { mutableStateOf(false) }
    var understood by remember { mutableStateOf(false) }
    val label by service.sourceLabel.collectAsState()
    val lastResult by service.lastResult.collectAsState()
    var needsFile by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            // trwały dostęp do wskazanego pliku — dzięki niemu „Aktualizuj” działa także po restarcie aplikacji
            runCatching { context.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            service.importFromUri(it.toString())
        }
    }
    val running = state is CommunityImportState.Running
    val metered = remember(warn) { runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }.getOrDefault(true) }

    needsFile?.let { reason ->
        AlertDialog(
            onDismissRequest = { needsFile = null },
            title = { Text("Wskaż plik do aktualizacji") },
            text = { Text("$reason\n\nWskaż nowy plik ${CommunityImportService.EXPECTED_FILE} przygotowany skryptem na komputerze.\n\n${CommunityImportService.HOW_TO_PREPARE}") },
            confirmButton = { TextButton(onClick = { needsFile = null; picker.launch(arrayOf("*/*")) }) { Text("Wybierz plik") } },
            dismissButton = { TextButton(onClick = { needsFile = null }) { Text("Anuluj") } }
        )
    }

    if (warn) {
        AlertDialog(
            onDismissRequest = { warn = false },
            title = { Text("Pobieranie oficjalnego eksportu — uwaga") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Plik ma " + (askSize?.let { "ok. ${formatSize(it)}" } ?: "ok. 1,5 GB") + " i zawiera produkty z CAŁEGO świata. Telefon pobierze go w całości i odfiltruje produkty z Polski — " +
                            "to potrwa od kilkunastu minut do kilku godzin, zużyje dużo baterii i danych. Wymagane Wi-Fi, ładowarka i aplikacja otwarta na pierwszym planie. " +
                            "ZALECAMY zamiast tego import PRZYGOTOWANEGO pliku (kilka MB, przygotowany na komputerze skryptem tools/build_off_pl.py) przyciskiem „Importuj z pliku”."
                    )
                    if (metered) Text("Nie jesteś połączony z siecią bez limitu (Wi-Fi) — pobieranie jest zablokowane.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = understood, onCheckedChange = { understood = it })
                        Text("Rozumiem i chcę pobrać 1,5 GB", modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { warn = false; understood = false; service.downloadExport() }, enabled = understood && !metered) { Text("Pobierz") } },
            dismissButton = { TextButton(onClick = { warn = false; understood = false }) { Text("Anuluj") } }
        )
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Polska baza społeczności (Open Food Facts)", style = MaterialTheme.typography.titleSmall)
            Text(
                (count?.takeIf { it > 0 }?.let {
                    "Produktów: $it" + (at?.let { t -> " • ostatni import: ${com.bioos.domain.format.PolishDates.formatDateTime(t)}" } ?: "") +
                        " • źródło pliku: ${label ?: "nieznane (import sprzed tej wersji)"}. Działa offline."
                } ?: "Nie zaimportowano. Asystent używa jej przed internetem, gdy produktu nie ma w Twoich bazach."),
                style = MaterialTheme.typography.bodySmall
            )
            if (com.bioos.BuildConfig.BUILD_TYPE == "gpt") {
                val weekly by service.weeklyStatus.collectAsState()
                Text("Automatyczna aktualizacja co tydzień w sieci bez limitu danych (np. Wi-Fi).", style = MaterialTheme.typography.bodySmall)
                weekly?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            lastResult?.takeIf { state is CommunityImportState.Idle }?.let { Text("Ostatni wynik: $it", style = MaterialTheme.typography.bodySmall) }
            if (count != null && count!! > 0) Text(service.updateExplanation, style = MaterialTheme.typography.labelSmall)
            when (val s = state) {
                is CommunityImportState.Running -> {
                    Text(s.stage, style = MaterialTheme.typography.bodySmall)
                    if (s.fraction != null) LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = service::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Anuluj import") }
                }
                is CommunityImportState.Done -> Text(s.message, style = MaterialTheme.typography.bodySmall)
                is CommunityImportState.Failed -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                CommunityImportState.Idle -> Unit
            }
            // przyciski zawijają się do kolejnych wierszy zamiast się ściskać; napisy nie są ucinane
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Importuj z pliku") }
                if (count != null && count!! > 0) OutlinedButton(
                    onClick = { scope.launch { when (val r = service.update()) { is CommunityImportService.UpdateStart.NeedsFile -> needsFile = r.reason; CommunityImportService.UpdateStart.Started -> Unit } } },
                    enabled = !running, modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Aktualizuj z poprzedniego pliku") }
                TextButton(onClick = { advanced = !advanced }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (advanced) "Ukryj opcje zaawansowane" else "Opcje zaawansowane") }
            }
            if (advanced) {
                Text("Pobranie oficjalnego eksportu (1,5 GB) to rozwiązanie awaryjne — lepiej zaimportować przygotowany plik.", style = MaterialTheme.typography.labelSmall)
                OutlinedButton(
                    onClick = { scope.launch { askSize = service.exportSizeBytes(); warn = true } }, enabled = !running,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Pobierz oficjalny eksport (1,5 GB)…") }
            }
            Text(CommunityImportService.HOW_TO_PREPARE, style = MaterialTheme.typography.labelSmall)
            Text(CommunityImportService.LICENSE_TEXT, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun formatSize(bytes: Long): String = if (bytes >= 1_000_000_000L) String.format(Locale("pl", "PL"), "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"
