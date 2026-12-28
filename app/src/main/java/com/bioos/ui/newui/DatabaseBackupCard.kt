package com.bioos.ui.newui

import android.app.Application
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bioos.BioOsApp
import com.bioos.data.export.DatabaseFormat
import com.bioos.data.export.exportDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class LastDatabaseExport(val at: Long, val bytes: Long, val rows: Long, val format: DatabaseFormat)
internal data class DatabaseBackupState(val last: LastDatabaseExport?, val busy: Boolean = false, val error: Boolean = false)

internal class DatabaseBackupModel(application: Application) : AndroidViewModel(application) {
    private val app = getApplication<BioOsApp>()
    private val prefs = app.getSharedPreferences("database_exports", 0)
    private val saved = prefs.getString("format", null)?.let { format ->
        DatabaseFormat.entries.find { it.name == format }?.let {
            LastDatabaseExport(prefs.getLong("timestamp", 0L), prefs.getLong("bytes", 0L), prefs.getLong("rows", 0L), it)
        }
    }
    private val state = MutableStateFlow(DatabaseBackupState(saved))
    val status = state.asStateFlow()
    val cycleSettings = app.cycleRepository.settings

    fun export(format: DatabaseFormat, uri: Uri) {
        if (state.value.busy) return
        state.value = state.value.copy(busy = true, error = false)
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    exportDatabase(app, app.database, cycleSettings.value.includeInBackup, format, uri)
                }
                val last = LastDatabaseExport(System.currentTimeMillis(), result.bytes, result.rows, format)
                prefs.edit().putLong("timestamp", last.at).putLong("bytes", last.bytes).putLong("rows", last.rows)
                    .putString("format", format.name).apply()
                state.value = DatabaseBackupState(last)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.value = state.value.copy(busy = false, error = true)
            }
        }
    }
}

internal const val BACKUP_SCOPE = "Kopia obejmuje dziennik, treningi, plan i pomiary. " +
    "Nie zawiera zdjęć sylwetki ani zdjęć ćwiczeń. Pozostają tylko wpisy o zdjęciach. " +
    "Poza kopią są biblioteka własnych ćwiczeń, harmonogram przypomnień i ustawienia, " +
    "w tym ręczna korekta kalorii. Nie przenosimy kluczy, zgód ani uprawnień."

@Composable
internal fun DatabaseBackupCard(model: DatabaseBackupModel) {
    val context = LocalContext.current
    val status by model.status.collectAsState()
    val cycle by model.cycleSettings.collectAsState()
    var picking by rememberSaveable { mutableStateOf(false) }
    fun accept(format: DatabaseFormat, uri: Uri?) {
        picking = false
        if (uri != null) model.export(format, uri)
    }
    val sqlite = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DatabaseFormat.SQLITE.mime)) {
        accept(DatabaseFormat.SQLITE, it)
    }
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DatabaseFormat.JSON.mime)) {
        accept(DatabaseFormat.JSON, it)
    }
    BioCard {
        BioSectionLabel("Lokalna baza danych")
        Text("Kopia bazy SQLite", style = MaterialTheme.typography.titleLarge)
        Text(BACKUP_SCOPE,
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        Text(if (cycle.includeInBackup) "Dane cyklu · w kopii" else "Dane cyklu · pominięte", color = BioTokens.TextSecondary)
        val last = status.last
        if (last == null) Text("Ostatni zapis · —") else {
            val date = Instant.ofEpochMilli(last.at).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.forLanguageTag("pl-PL")))
            Text("Ostatni zapis · $date · ${last.format.name}")
            Text("${Formatter.formatFileSize(context, last.bytes)} · ${last.rows} wpisów", color = BioTokens.TextSecondary)
        }
        if (status.busy) Text("Trwa zapisywanie bazy…", color = BioTokens.Accent)
        if (status.error) Text("! Nie ukończono zapisu. Sprawdź wolne miejsce i spróbuj ponownie.", color = BioTokens.Warn)
        BioButton("Zapisz kopię SQLite", { picking = true; sqlite.launch(DatabaseFormat.SQLITE.fileName()) },
            Modifier.fillMaxWidth(), enabled = !status.busy && !picking)
        BioButton("Eksportuj tabele do JSON", { picking = true; json.launch(DatabaseFormat.JSON.fileName()) },
            Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !status.busy && !picking)
    }
}
