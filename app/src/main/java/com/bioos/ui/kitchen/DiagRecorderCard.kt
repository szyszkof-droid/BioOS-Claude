package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.domain.voice.DiagKind
import com.bioos.domain.voice.DiagPlan
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import kotlinx.coroutines.delay

/**
 * Tryb diagnostyczny: „Nagraj do pliku” (L01–L10, C01, W01–W20, N01–N05) przez TĘ SAMĄ ścieżkę audio co rozmowa (to samo źródło, VAD i wyrównanie głośności).
 * Pliki: surowy i przetworzony wariant + opis, w pamięci aplikacji (dostępne dla `adb pull`), nigdzie nie wysyłane; „Usuń wszystkie” kasuje je po teście.
 */
@Composable
fun DiagRecorderCard() {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val rec = remember { app.createDiagRecorder() }
    DisposableEffect(rec) { onDispose { rec.release() } }
    val st by rec.state.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    val gate = rememberPermissionGate(Perms.microphone(), "Bez zgody na mikrofon nie nagram plików testowych.") { }

    LaunchedEffect(st.recording) {
        while (st.recording != null) { elapsedMs = android.os.SystemClock.elapsedRealtime() - st.startedAtMs; delay(500) }
        elapsedMs = 0L
    }

    if (confirmDeleteAll) AlertDialog(
        onDismissRequest = { confirmDeleteAll = false },
        title = { Text("Usunąć wszystkie nagrania testowe?") },
        text = { Text("Pliki surowe, przetworzone i opisy zostaną skasowane z telefonu. Tej operacji nie można cofnąć. Najpierw skopiuj je na komputer, jeśli są potrzebne.") },
        confirmButton = { TextButton(onClick = { confirmDeleteAll = false; rec.deleteAll() }) { Text("Usuń wszystkie") } },
        dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Anuluj") } }
    )

    if (session) DiagSessionScreen(onClose = { session = false })

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Nagrywanie testowe (do pliku)", style = MaterialTheme.typography.titleSmall)
        Button(onClick = { session = true }, enabled = st.recording == null, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Sesja nagrań (${DiagPlan.items.size} pozycji, ${com.bioos.domain.voice.DiagSession.summary(st.saved, emptySet())})") }
        Text(
            "Nagrywa przez tę samą ścieżkę audio co rozmowa (źródło dźwięku, czułość i VAD z ustawień powyżej). Dla każdego nagrania powstają: plik surowy, plik przetworzony (po programowym wyrównaniu głośności) i opis ze znacznikami VAD. " +
                "Nic nie jest wysyłane do sieci. Skopiuj na komputer: adb pull ${rec.path}   Potem usuń nagrania przyciskiem poniżej.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        st.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (st.messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        st.recording?.let { name ->
            val item = DiagPlan.byName(name)
            Text("NAGRYWAM $name — ${elapsedMs / 1000} s" + (item?.let { " (max ${it.kind.maxSeconds} s)" } ?: "") + (st.levelDb?.let { " • poziom ${it.toInt()} dBFS" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            item?.let { Text(it.instruction, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { rec.stop() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop i zapisz") }
                OutlinedButton(onClick = { rec.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj (bez zapisu)") }
            }
            // limit czasu: po przekroczeniu zatrzymujemy i zapisujemy (nagranie nie rośnie bez końca)
            LaunchedEffect(elapsedMs) { if (item != null && elapsedMs >= item.kind.maxSeconds * 1000L) rec.stop() }
        }
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (expanded) "Ukryj listę nagrań" else "Pokaż listę nagrań (${st.saved.size} z ${DiagPlan.items.size} zapisanych)") }
        if (expanded) {
            DiagPlan.items.forEach { item ->
                val done = item.name in st.saved
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.name} ${if (done) "✓ zapisane" else "— brak"}", style = MaterialTheme.typography.titleSmall)
                        Text(item.instruction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (st.recording == null) {
                        OutlinedButton(onClick = { gate { rec.start(item) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (done) "Nagraj ponownie" else "Nagraj") }
                        if (done) TextButton(onClick = { rec.delete(item.name) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                    }
                }
            }
        }
        if (st.saved.isNotEmpty()) OutlinedButton(onClick = { confirmDeleteAll = true }, enabled = st.recording == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Usuń wszystkie nagrania testowe (${st.saved.size})") }
    }
}
