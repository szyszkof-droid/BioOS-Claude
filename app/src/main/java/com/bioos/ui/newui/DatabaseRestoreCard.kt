package com.bioos.ui.newui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bioos.BioOsApp
import com.bioos.RestoreRestartActivity
import com.bioos.data.db.BIO_DB_VERSION
import com.bioos.data.db.DatabaseRestore
import com.bioos.data.db.RestorePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class DatabaseRestoreModel(application: Application) : AndroidViewModel(application) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var preview by mutableStateOf<RestorePreview?>(null)
        private set

    fun inspect(uri: Uri) {
        if (busy) return
        cancel()
        busy = true
        val app = getApplication<BioOsApp>()
        viewModelScope.launch {
            try {
                preview = withContext(Dispatchers.IO) { DatabaseRestore.prepare(app, app.database, uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Nie udało się otworzyć kopii. Wybierz pełną kopię SQLite BioOS w wersji $BIO_DB_VERSION i sprawdź wolne miejsce."
            } finally { busy = false }
        }
    }

    fun cancel() {
        preview?.candidate?.delete()
        preview = null
        error = null
    }

    fun confirm(context: Context) {
        val candidate = preview?.candidate ?: return
        error = restartWithDatabase(context, candidate)
        if (error == null) preview = null
    }
}

@Suppress("DEPRECATION")
private fun restartWithDatabase(context: Context, candidate: File?): String? {
    val manager = context.getSystemService(ActivityManager::class.java)
    if (manager.getRunningServices(Int.MAX_VALUE).any { it.foreground && it.service.packageName == context.packageName }) {
        return "Przed ponownym uruchomieniem zakończ aktywne nagrywanie lub pomiar."
    }
    try {
        DatabaseRestore.queue(context, candidate)
    } catch (e: Exception) { return "Nie udało się przygotować operacji. Sprawdź wolne miejsce." }
    context.startActivity(Intent(context, RestoreRestartActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("previousPid", Process.myPid()))
    return null
}

@Composable
internal fun DatabaseRestoreCard(model: DatabaseRestoreModel) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::inspect) }
    var undo by rememberSaveable { mutableStateOf(false) }
    BioCard(tone = BioTone.WARN) {
        BioSectionLabel("Odtwarzanie bazy · zastępuje bieżące dane")
        Text("Przywróć kopię SQLite", style = MaterialTheme.typography.titleLarge)
        Text(
            "Podmienia całą lokalną bazę danych (przed podmianą tworzona jest migawka do cofnięcia).",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary
        )
        if (model.busy) Text("Sprawdzanie pliku…", color = BioTokens.Accent)
        if (model.preview == null) model.error?.let { Text("! $it", color = BioTokens.Warn) }
        BioButton("Wybierz kopię SQLite", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(),
            kind = BioButtonKind.DANGER, enabled = !model.busy)
        if (DatabaseRestore.hasUndo(context)) {
            BioButton("Cofnij do poprzedniej migawki", { undo = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        }
    }
    model.preview?.let { preview ->
        var agreed by rememberSaveable(preview.candidate.name) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = model::cancel, containerColor = BioTokens.Surface,
            title = { Text("Przywrócić bazę?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preview.name, style = MaterialTheme.typography.titleMedium)
                    Text("${Formatter.formatFileSize(context, preview.size)} · wersja pliku ${preview.sourceVersion} → wersja bazy $BIO_DB_VERSION", color = BioTokens.Accent)
                    Text("Teraz → w kopii", style = MaterialTheme.typography.labelLarge)
                    DatabaseRestore.counters.keys.forEachIndexed { index, label ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label)
                            Text("${preview.current[index]} → ${preview.incoming[index]}")
                        }
                    }
                    Text("! Kopia zastąpi wszystkie tabele, także dane cyklu. Pełna migawka obecnej bazy pozostanie na telefonie do cofnięcia. Aplikacja uruchomi się ponownie.", color = BioTokens.Warn)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(agreed, role = Role.Checkbox) { agreed = it },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(agreed, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Potwierdzam zastąpienie danych")
                    }
                    model.error?.let { Text(it, color = BioTokens.Warn) }
                }
            },
            confirmButton = { BioButton("Utwórz migawkę i przywróć", { model.confirm(context) }, enabled = agreed) },
            dismissButton = { BioButton("Anuluj", model::cancel, kind = BioButtonKind.GHOST) })
    }
    if (undo) UndoRestoreDialog { undo = false }
}

@Composable
private fun UndoRestoreDialog(close: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = close, containerColor = BioTokens.Surface,
        title = { Text("Wrócić do migawki?") },
        text = { Text(error ?: "Baza wróci do stanu sprzed przywrócenia lub resetu. Wpisy dodane później zostaną zastąpione. Aplikacja uruchomi się ponownie.") },
        confirmButton = { BioButton("Przywróć migawkę", { error = restartWithDatabase(context, null) }) },
        dismissButton = { BioButton("Anuluj", close, kind = BioButtonKind.GHOST) })
}

@Composable
internal fun RestoreOutcome(app: BioOsApp) {
    var result by remember { mutableStateOf(DatabaseRestore.result(app)) }
    var undo by rememberSaveable { mutableStateOf(false) }
    fun close() { DatabaseRestore.dismiss(app); result = null }
    if (undo) {
        UndoRestoreDialog { undo = false }
    } else result?.let { status ->
        val restored = status == "restored"
        AlertDialog(onDismissRequest = ::close, containerColor = BioTokens.Surface,
            title = { Text(when (status) {
                "restored" -> "Przywrócono bazę"
                "undone" -> "Cofnięto przywrócenie"
                else -> "Nie udało się przywrócić bazy"
            }) },
            text = { Text(when (status) {
                "restored" -> "Migawka sprzed przywrócenia jest dostępna także w ustawieniach kopii zapasowej."
                "undone" -> "Dostępne są dane sprzed ostatniego przywrócenia."
                else -> "Poprzednia baza jest nadal dostępna. Sprawdź wolne miejsce i wybierz kopię ponownie."
            }) },
            confirmButton = { BioButton("Gotowe", ::close) },
            dismissButton = { if (restored) BioButton("Cofnij przywrócenie", { undo = true }, kind = BioButtonKind.OUTLINED) })
    }
}
